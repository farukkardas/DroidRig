package com.droidrig.core.root

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.util.Base64
import com.droidrig.core.model.AppClock
import com.droidrig.core.model.AppDispatchers
import com.droidrig.core.model.RootAccess
import com.droidrig.core.model.FileEntry
import com.droidrig.core.model.FileOperator
import com.droidrig.core.model.ShellCommandRequest
import com.droidrig.core.model.ShellEnvironment
import com.droidrig.core.model.ShellExecutor
import com.topjohnwu.superuser.ipc.RootService
import com.topjohnwu.superuser.nio.FileSystemManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

class LibsuFileOperator(
    private val context: Context,
    private val shellExecutor: ShellExecutor,
    private val dispatchers: AppDispatchers,
    private val clock: AppClock,
    private val access: RootAccess,
) : FileOperator {

    @Volatile
    private var fsManager: FileSystemManager? = null

    private suspend fun getFsManagerOrNull(): FileSystemManager? {
        if (!access.granted) return null
        fsManager?.let { return it }
        return withContext(dispatchers.main) {
            if (!access.granted) return@withContext null
            val deferred = CompletableDeferred<FileSystemManager?>()
            val connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    val manager = service?.let { FileSystemManager.getRemote(it) }
                    fsManager = manager
                    if (!deferred.isCompleted) deferred.complete(manager)
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    fsManager = null
                }
            }
            try {
                val intent = Intent(context, RootIpcService::class.java)
                RootService.bind(intent, connection)
                withTimeoutOrNull(3_000L) { deferred.await() }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                null
            }
        }
    }

    override suspend fun readText(path: String, maxBytes: Int): Result<String> {
        val manager = getFsManagerOrNull()
        if (manager != null) {
            return withContext(dispatchers.io) {
                try {
                    val file = manager.getFile(path)
                    if (!file.exists()) {
                        return@withContext Result.failure(IllegalArgumentException("File does not exist: $path"))
                    }
                    val buffer = ByteArrayOutputStream()
                    file.newInputStream().use { input ->
                        val chunk = ByteArray(8192)
                        var total = 0
                        while (total < maxBytes) {
                            val read = input.read(chunk, 0, minOf(chunk.size, maxBytes - total))
                            if (read <= 0) break
                            buffer.write(chunk, 0, read)
                            total += read
                        }
                    }
                    Result.success(buffer.toString(StandardCharsets.UTF_8.name()))
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }
        }

        val quoted = shellQuote(path)
        val res = shellExecutor.execute(
            ShellCommandRequest(
                command = "head -c $maxBytes $quoted",
                environment = ShellEnvironment.ANDROID_ROOT,
            )
        )
        return if (res.isSuccess) Result.success(res.stdout)
        else Result.failure(IllegalStateException(res.stderr.ifBlank { "Unable to read $path" }))
    }

    override suspend fun writeText(path: String, content: String, createBackup: Boolean): Result<String?> {
        val backupDir = "/data/local/tmp/droidrig_backups"
        var backupPath: String? = null

        val manager = getFsManagerOrNull()
        if (manager != null) {
            return withContext(dispatchers.io) {
                try {
                    val target = manager.getFile(path)
                    if (createBackup && target.exists() && target.isFile) {
                        val bDir = manager.getFile(backupDir)
                        bDir.mkdirs()
                        val safeName = path.replace('/', '_').trimStart('_')
                        val bFile = manager.getFile("$backupDir/${safeName}.${clock.nowEpochMillis()}.bak")
                        target.newInputStream().use { input ->
                            bFile.newOutputStream().use { output ->
                                input.copyTo(output)
                            }
                        }
                        val metaFile = manager.getFile("${bFile.absolutePath}.meta")
                        metaFile.newOutputStream().use { out ->
                            out.write(path.toByteArray(StandardCharsets.UTF_8))
                        }
                        backupPath = bFile.absolutePath
                    }
                    target.parentFile?.mkdirs()
                    target.newOutputStream().use { out ->
                        out.write(content.toByteArray(StandardCharsets.UTF_8))
                    }
                    Result.success(backupPath)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }
        }

        // Safe base64 write fallback (zero shell injection)
        val b64 = Base64.encodeToString(content.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)
        val quotedTarget = shellQuote(path)
        val cmd = buildString {
            if (createBackup) {
                val safeName = path.replace('/', '_').trimStart('_')
                backupPath = "$backupDir/${safeName}.${clock.nowEpochMillis()}.bak"
                val quotedBackup = shellQuote(backupPath!!)
                val quotedMeta = shellQuote("${backupPath!!}.meta")
                appendLine("if [ -f $quotedTarget ]; then mkdir -p $backupDir && cp -p $quotedTarget $quotedBackup && printf '%s' $quotedTarget > $quotedMeta; fi")
            }
            append("printf '%s' '$b64' | base64 -d > $quotedTarget")
        }
        val res = shellExecutor.execute(ShellCommandRequest(cmd, ShellEnvironment.ANDROID_ROOT))
        return if (res.isSuccess) Result.success(backupPath)
        else Result.failure(IllegalStateException(res.stderr.ifBlank { "Unable to write $path" }))
    }

    override suspend fun listDirectory(path: String): Result<List<FileEntry>> {
        val manager = getFsManagerOrNull()
        if (manager != null) {
            return withContext(dispatchers.io) {
                try {
                    val dir = manager.getFile(path)
                    if (!dir.exists() || !dir.isDirectory) {
                        return@withContext Result.failure(IllegalArgumentException("Not a directory: $path"))
                    }
                    val children = dir.listFiles().orEmpty()
                        .sortedWith(compareByDescending<java.io.File> { it.isDirectory }.thenBy { it.name })
                        .map { f ->
                            FileEntry(
                                name = f.name,
                                path = f.absolutePath,
                                isDirectory = f.isDirectory,
                                sizeBytes = if (f.isFile) f.length() else 0L,
                            )
                        }
                    Result.success(children)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }
        }

        val res = shellExecutor.execute(
            ShellCommandRequest(
                command = "cd -- ${shellQuote(path)} || exit 1\n${DirectoryListing.command}",
                environment = ShellEnvironment.ANDROID_ROOT,
            )
        )
        return if (res.isSuccess) {
            try {
                Result.success(DirectoryListing.decode(path, res.stdout))
            } catch (invalid: IllegalArgumentException) {
                Result.failure(invalid)
            }
        } else {
            Result.failure(IllegalStateException(res.stderr.ifBlank { "Unable to list $path" }))
        }
    }

    override suspend fun exists(path: String): Boolean {
        val manager = getFsManagerOrNull()
        if (manager != null) {
            return withContext(dispatchers.io) {
                try {
                    manager.getFile(path).exists()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    false
                }
            }
        }
        val res = shellExecutor.execute(
            ShellCommandRequest("[ -e ${shellQuote(path)} ]", ShellEnvironment.ANDROID_ROOT)
        )
        return res.isSuccess
    }

    private fun shellQuote(input: String): String = "'" + input.replace("'", "'\"'\"'") + "'"
}
