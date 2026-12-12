package com.droidrig.app.studio

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import android.util.Base64
import com.droidrig.app.apk.ApkReader
import com.droidrig.core.model.ApkReview
import com.droidrig.core.model.AppDispatchers
import com.droidrig.core.model.AppStudio
import com.droidrig.core.model.SignerMatch
import com.droidrig.core.model.StudioAction
import com.droidrig.core.model.StudioRequest
import com.droidrig.core.model.ToolExecutionOutput
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Singleton
class AndroidStudioWorkspace @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dispatchers: AppDispatchers,
    private val compiler: NativeBuilder,
    private val reader: ApkReader,
    private val launcher: StudioLauncher,
) : AppStudio {
    private val projects get() = context.noBackupFilesDir.resolve("studio")
    private val builds get() = context.filesDir.resolve("studio-apks")
    private val lock = Mutex()

    override suspend fun run(request: StudioRequest): ToolExecutionOutput = withContext(dispatchers.io) {
        lock.withLock {
            try {
                perform(request)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                ToolExecutionOutput(failure.message ?: failure.javaClass.simpleName, isError = true)
            } catch (failure: LinkageError) {
                ToolExecutionOutput("Build tool unavailable: ${failure.message}", isError = true)
            }
        }
    }

    /** Check and commit under the same lock used by agent writes. */
    suspend fun saveEditor(request: StudioRequest, original: String) = withContext(dispatchers.io) {
        require(request.action == StudioAction.WRITE)
        lock.withLock {
            val file = projects.resolve(request.project).resolve(request.file)
            check(file.isFile && file.readText() == original) {
                "This file changed in chat. Copy your edits, then reopen the project to load the new version."
            }
            perform(request)
        }
    }

    data class SavedBuild(val id: String, val installed: Boolean)

    suspend fun latest(name: String): SavedBuild? = withContext(dispatchers.io) {
        lock.withLock {
            val appId = projectId(name)
            val apk = builds.resolve("$appId.apk")
            if (!apk.exists() || projects.resolve(name).resolve("dirty").exists()) return@withLock null
            val id = hash(apk)
            val installed = try {
                val info = context.packageManager.getApplicationInfo(appId, 0)
                hash(File(info.sourceDir)) == id
            } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
                false
            }
            SavedBuild(id, installed)
        }
    }

    private fun projectId(name: String) = "com.droidrig.project.p" + digest(name.toByteArray()).take(16)

    data class Document(val files: List<String>, val source: String)
    data class BuiltApk(val id: String, val report: String)

    private fun projectNames() = projects.listFiles().orEmpty().filter { it.isDirectory }
        .sortedByDescending { it.lastModified() }.map { it.name }

    suspend fun listProjects(): List<String> = withContext(dispatchers.io) { lock.withLock { projectNames() } }

    suspend fun readEditor(request: StudioRequest): Document = withContext(dispatchers.io) {
        require(request.action == StudioAction.READ)
        lock.withLock { readDocument(request) }
    }

    private fun readDocument(request: StudioRequest): Document {
        val project = projects.resolve(request.project)
        val files = project.listFiles().orEmpty().filter { it.extension == "java" && it.isFile }.map { it.name }
        require(request.file in files) { "Choose one of: ${files.joinToString()}" }
        return Document(files, project.resolve(request.file).readText())
    }

    suspend fun buildEditor(request: StudioRequest): BuiltApk = withContext(dispatchers.io) {
        require(request.action == StudioAction.BUILD)
        lock.withLock {
            try {
                buildLocked(request.project)
            } catch (error: LinkageError) {
                throw IllegalStateException("Build tool unavailable.", error)
            }
        }
    }

    private suspend fun buildLocked(name: String): BuiltApk {
        val project = projects.resolve(name)
        require(project.isDirectory) { "Create the project first." }
        val appId = projectId(name)
        val apk = builds.resolve("$appId.apk")
        val versionFile = project.resolve("revision")
        val version = (if (versionFile.exists()) versionFile.readText().toInt() else 0) + 1
        check(builds.isDirectory || builds.mkdirs())
        val temp = builds.resolve("$appId.pending.apk")
        return try {
            compiler.build(project, appId, name, version, temp)
            currentCoroutineContext().ensureActive()
            val report = inspect(temp, appId)
            check(temp.renameTo(apk))
            versionFile.writeText(version.toString())
            project.resolve("dirty").delete()
            val id = hash(apk)
            BuiltApk(id, "APK signed and verified · $name\n$appId · v$version\n" +
                "minSdk ${report.candidate.minSdk} · targetSdk ${report.candidate.targetSdk} · device API ${report.deviceSdk}\n" +
                "Requested permissions: ${report.candidate.permissions.size} · signer vs installed: ${report.signerMatch}\n" +
                "buildId=$id")
        } finally {
            temp.delete()
        }
    }

    private suspend fun perform(request: StudioRequest): ToolExecutionOutput {
        val name = request.project
        if (request.action == StudioAction.LIST) {
            return ToolExecutionOutput(projectNames().joinToString("\n"))
        }
        val project = projects.resolve(name)
        val file = project.resolve(request.file)
        val appId = projectId(name)
        val apk = builds.resolve("$appId.apk")
        if (request.action == StudioAction.CREATE) {
            require(!project.exists()) { "Project already exists. Read it to continue." }
            val sample = context.assets.open("studio/MainActivity.java").bufferedReader().use { it.readText() }
            check(project.mkdirs())
            project.resolve("MainActivity.java").writeText(sample)
            return ToolExecutionOutput("Created $name · $appId\n$sample")
        }
        require(project.isDirectory) { "Create the project first." }
        return when (request.action) {
            StudioAction.READ -> {
                val doc = readDocument(request)
                ToolExecutionOutput("Files: ${doc.files.joinToString()}\n${doc.source}")
            }
            StudioAction.WRITE -> {
                require(request.source.isNotBlank()) { "Provide the full Java source." }
                require(file.exists() || project.listFiles().orEmpty().count { it.extension == "java" } < 40) { "Project file limit reached." }
                if (file.isFile && file.readText() == request.source) return ToolExecutionOutput("Source unchanged.")
                if (file.isFile) file.copyTo(project.resolve("${file.name}.previous"), overwrite = true)
                project.resolve("dirty").writeText("Source modified")
                val target = AtomicFile(file)
                val output = target.startWrite()
                try {
                    output.write(request.source.toByteArray())
                    target.finishWrite(output)
                } catch (error: java.io.IOException) {
                    target.failWrite(output)
                    throw error
                }
                ToolExecutionOutput("Saved ${file.name}. Build to check the new revision.")
            }
            StudioAction.BUILD -> ToolExecutionOutput(buildLocked(name).report)
            StudioAction.INSTALL, StudioAction.VERIFY -> {
                require(apk.isFile && !project.resolve("dirty").exists() && hash(apk) == request.buildId) { "Build changed. Check the latest build first." }
                val report = inspect(apk, appId)
                val installing = request.action == StudioAction.INSTALL
                if (installing) launcher.install(apk)
                val installed = context.packageManager.getApplicationInfo(appId, 0)
                check(hash(File(installed.sourceDir)) == request.buildId) { "Installed APK differs from this build." }
                if (installing) {
                    ToolExecutionOutput("Android installed $appId v${report.candidate.versionCode}. APK hash matches. Run verify.")
                } else {
                    val result = launcher.preview(appId, request.click, request.expect)
                    val data = result.data
                    val text = data?.getStringExtra("report")?.take(6000)
                    val image = data?.getByteArrayExtra("image")?.takeIf { it.size in 1..400000 }
                    val ok = result.resultCode == Activity.RESULT_OK && data?.getBooleanExtra("passed", false) == true &&
                        !text.isNullOrBlank() && image != null
                    ToolExecutionOutput(
                        content = (if (ok) "PASS" else "FAILED") + " · $appId v${report.candidate.versionCode}\n" +
                            (text ?: "No report. The app may have crashed, exited early or been closed.") +
                            if (image == null) "\nNo screenshot available." else "",
                        isError = !ok,
                        imageBase64 = image?.let { Base64.encodeToString(it, Base64.NO_WRAP) },
                        imageMimeType = if (image != null) "image/jpeg" else null,
                    )
                }
            }
            else -> error("Unexpected studio action")
        }
    }

    suspend fun export(name: String, id: String, uri: Uri) = withContext(dispatchers.io) {
        lock.withLock {
            require(uri.scheme == "content")
            val apk = builds.resolve("${projectId(name)}.apk")
            require(!projects.resolve(name).resolve("dirty").exists() && hash(apk) == id) { "Build changed. Build again before export." }
            val stream = context.contentResolver.openOutputStream(uri, "wt") ?: error("Cannot write the selected file.")
            stream.use { output -> apk.inputStream().use { it.copyTo(output) } }
        }
    }

    private fun inspect(apk: File, appId: String): ApkReview {
        val report = reader.inspectBuild(apk)
        check(report.candidate.packageName == appId && report.candidate.signers.size == 1)
        check(!report.abiMismatch && !report.needsNewerAndroid) { "Device compatibility check failed." }
        check(!report.isDowngrade && report.signerMatch != SignerMatch.DIFFERENT) {
            "Installed version is newer or signed with another key. Use another project name."
        }
        check(report.candidate.permissions.isEmpty()) { "Unexpected permissions in project APK." }
        return report
    }

    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it) }

    private fun hash(file: File) = digest(file.readBytes())
}
