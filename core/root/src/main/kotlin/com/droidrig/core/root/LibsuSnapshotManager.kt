package com.droidrig.core.root

import com.droidrig.core.model.AppDispatchers
import com.droidrig.core.model.BackupSnapshot
import com.droidrig.core.model.ShellCommandRequest
import com.droidrig.core.model.ShellEnvironment
import com.droidrig.core.model.ShellExecutor
import com.droidrig.core.model.SnapshotManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

class LibsuSnapshotManager(
    private val shellExecutor: ShellExecutor,
    private val dispatchers: AppDispatchers,
) : SnapshotManager {

    override suspend fun listSnapshots(): List<BackupSnapshot> = withContext(dispatchers.io) {
        try {
            val res = shellExecutor.execute(
                ShellCommandRequest(
                    command = "if [ -d $BACKUP_DIR ]; then for f in $BACKUP_DIR/*.bak; do [ -f \"\$f\" ] || continue; sz=\$(stat -c %s \"\$f\" 2>/dev/null || echo 0); orig=\$(cat \"\$f.meta\" 2>/dev/null || echo ''); echo \"\$f|\$sz|\$orig\"; done; fi",
                    environment = ShellEnvironment.ANDROID_ROOT,
                    timeoutMillis = 10_000L,
                )
            )
            if (!res.isSuccess || res.stdout.isBlank()) return@withContext emptyList()
            res.stdout.lines().mapNotNull { line ->
                val parts = line.split('|', limit = 3)
                if (parts.size < 2) return@mapNotNull null
                val backupPath = parts[0].trim()
                if (backupPath.isEmpty()) return@mapNotNull null
                val size = parts[1].trim().toLongOrNull() ?: 0L
                val fileName = backupPath.substringAfterLast('/')
                val ts = fileName.removeSuffix(".bak").substringAfterLast('.').toLongOrNull() ?: 0L
                val original = parts.getOrNull(2)?.trim().orEmpty().ifBlank {
                    "/" + fileName.substringBeforeLast('.').substringBeforeLast('.').replace('_', '/')
                }
                BackupSnapshot(
                    id = fileName,
                    originalPath = original,
                    backupPath = backupPath,
                    createdAtMillis = ts,
                    sizeBytes = size,
                )
            }.sortedByDescending { it.createdAtMillis }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            emptyList()
        }
    }

    override suspend fun restoreSnapshot(snapshot: BackupSnapshot): Result<String> = withContext(dispatchers.io) {
        val src = shellQuote(snapshot.backupPath)
        val dst = shellQuote(snapshot.originalPath)
        val res = shellExecutor.execute(
            ShellCommandRequest(
                command = "cp -p $src $dst",
                environment = ShellEnvironment.ANDROID_ROOT,
                timeoutMillis = 15_000L,
            )
        )
        if (res.isSuccess) {
            Result.success("Restored ${snapshot.originalPath}")
        } else {
            Result.failure(IllegalStateException(res.stderr.ifBlank { "Restore failed (exit ${res.exitCode})" }))
        }
    }

    override suspend fun deleteSnapshot(snapshot: BackupSnapshot): Result<Unit> = withContext(dispatchers.io) {
        val src = shellQuote(snapshot.backupPath)
        val meta = shellQuote("${snapshot.backupPath}.meta")
        val res = shellExecutor.execute(
            ShellCommandRequest(
                command = "rm -f $src $meta",
                environment = ShellEnvironment.ANDROID_ROOT,
                timeoutMillis = 10_000L,
            )
        )
        if (res.isSuccess) Result.success(Unit)
        else Result.failure(IllegalStateException(res.stderr.ifBlank { "Delete failed" }))
    }

    private fun shellQuote(input: String): String = "'" + input.replace("'", "'\"'\"'") + "'"

    companion object {
        const val BACKUP_DIR = "/data/local/tmp/droidrig_backups"
    }
}
