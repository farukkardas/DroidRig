package com.droidrig.app.antigravity

import android.content.Context
import com.droidrig.core.agent.acp.AcpCatalog
import com.droidrig.core.agent.acp.AcpFailure
import com.droidrig.core.agent.acp.AcpIssue
import com.droidrig.core.agent.acp.AcpSession
import com.droidrig.core.agent.acp.AcpTransport
import com.droidrig.core.model.AgentEvent
import com.droidrig.core.model.AppDispatchers
import com.droidrig.core.model.LlmMessage
import com.droidrig.core.model.SecretStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** One foreground ACP operation at a time. The official process owns sign-in
 * and model calls. No Google credentials are supplied to the LLM adapters.
 */
@Singleton
class AntigravityAgent @Inject constructor(
    @ApplicationContext context: Context,
    private val dispatchers: AppDispatchers,
    secrets: SecretStore,
) {
    private val native = File(context.applicationInfo.nativeLibraryDir)
    private val root = context.noBackupFilesDir.resolve("acp")
    private val home = AgentHome(root, secrets)
    private val lane = Mutex()

    suspend fun hasAccount(): Boolean = withContext(dispatchers.io) {
        lane.withLock {
            home.clean()
            home.saved()
        }
    }

    suspend fun disconnect() = withContext(dispatchers.io) { lane.withLock { home.forget() } }

    suspend fun catalog(
        model: String? = null,
        browser: ((AgentSignIn) -> Unit)? = null,
    ): AcpCatalog = runAgent(browser) { client, available ->
        if (model != null && available.models.any { it.id == model }) client.select(model, null)
        else available
    }

    fun chat(
        model: String,
        level: String?,
        history: List<LlmMessage>,
        failureMessage: (AcpIssue) -> String,
    ): Flow<AgentEvent> = channelFlow {
        try {
            runAgent(null) { client, _ ->
                client.select(model, level)
                client.prompt(history) { send(it) }
            }
        } catch (error: AcpFailure) {
            send(AgentEvent.Error(failureMessage(error.issue)))
        }
    }

    private suspend fun <T : Any> runAgent(
        browser: ((AgentSignIn) -> Unit)?,
        action: suspend (AcpSession, AcpCatalog) -> T,
    ): T = withContext(dispatchers.io) {
        lane.withLock {
            try {
                home.prepare(browser != null)
                val timeout = if (browser == null) 300_000L else SIGN_IN_TIMEOUT_MS + 60_000L
                val result = withTimeoutOrNull(timeout) { process(browser, action) }
                    ?: throw AcpFailure(AcpIssue.UNAVAILABLE)
                home.seal()
                result
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: AcpFailure) {
                throw failure
            } catch (_: Exception) {
                // Never surface raw protocol errors, provider URLs or stderr.
                throw AcpFailure(AcpIssue.UNAVAILABLE)
            } finally {
                home.clean()
            }
        }
    }

    private suspend fun <T : Any> process(
        browser: ((AgentSignIn) -> Unit)?,
        action: suspend (AcpSession, AcpCatalog) -> T,
    ): T = coroutineScope {
        val bridge = AndroidDnsBridge(this)
        try {
            bridge.start()
            // Android cannot start the Linux musl runtime directly. PRoot provides
            // userspace compatibility under this app's UID, with no elevation or host mounts.
            val builder = ProcessBuilder(
                native.resolve("libproot.so").path, "--kill-on-exit", "-w", home.workspace.path,
                native.resolve("libantigravity.so").path, "acp", "--stdio", "--disable-telemetry",
                "--include-default-customizations=false", "--cli_log_file=/dev/null",
            ).directory(home.workspace).redirectError(ProcessBuilder.Redirect.to(File("/dev/null")))
            val temp = root.resolve("tmp").apply { mkdirs() }
            val env = builder.environment()
            env.clear()
            env["HOME"] = root.path
            env["TMPDIR"] = temp.path
            // APK native libraries end in .so. Expose talloc's versioned SONAME
            // inside this short-lived home without copying executable code.
            Files.createSymbolicLink(home.bin.resolve("libtalloc.so.2").toPath(), native.resolve("libtalloc.so").toPath())
            env["LD_LIBRARY_PATH"] = native.path + ":" + home.bin.path
            env["PROOT_LOADER"] = native.resolve("libproot_loader.so").path
            env["PROOT_TMP_DIR"] = temp.path
            env["PATH"] = home.bin.path
            env["HTTPS_PROXY"] = bridge.endpoint
            env["NO_PROXY"] = "localhost,127.0.0.1,::1"
            env["SSL_CERT_DIR"] = "/apex/com.android.conscrypt/cacerts:/system/etc/security/cacerts"
            if (browser != null) {
                Files.createSymbolicLink(home.bin.resolve("xdg-open").toPath(), native.resolve("libdroidrig_open.so").toPath())
                // Advertise the Activity-backed xdg-open handler only for deliberate sign-in.
                env["DISPLAY"] = ":0"
            }
            val process = try {
                builder.start()
            } catch (_: IOException) {
                throw AcpFailure(AcpIssue.STARTUP)
            }
            val lines = Channel<String>(32)
            val reader = launch {
                try {
                    process.inputStream.bufferedReader().use { input ->
                        while (true) lines.send(input.readLine() ?: break)
                    }
                } catch (_: IOException) {
                    // EOF or Stop forcibly closed the child's pipe.
                } finally {
                    lines.close()
                }
            }
            val opener = if (browser == null) null else launch {
                // ACP opens the welcome page, then asks xdg-open again after the user
                // chooses Google. Keep listening for retries until authentication ends.
                var previous: AgentSignIn? = null
                while (true) {
                    while (!home.link.isFile) delay(80)
                    val page = AgentSignIn.next(previous, home.link.readText())
                    if (!home.link.delete()) throw AcpFailure(AcpIssue.SIGN_IN)
                    previous = page.browserOpened()
                    withContext(dispatchers.main) { browser(page) }
                }
            }
            try {
                val writer = process.outputStream.bufferedWriter()
                val client = AcpSession(object : AcpTransport {
                    private var started = false
                    private fun closed() = AcpFailure(if (started) AcpIssue.UNAVAILABLE else AcpIssue.STARTUP)

                    override suspend fun write(line: String) {
                        try {
                            writer.write(line)
                            writer.newLine()
                            writer.flush()
                        } catch (_: IOException) {
                            throw closed()
                        }
                    }
                    override suspend fun read(): String {
                        val frame = lines.receiveCatching().getOrNull() ?: throw closed()
                        started = true
                        return frame
                    }
                })
                val available = withTimeoutOrNull(if (browser == null) 35_000L else SIGN_IN_TIMEOUT_MS) {
                    client.open(home.workspace.path)
                } ?: throw AcpFailure(if (browser == null) AcpIssue.UNAVAILABLE else AcpIssue.SIGN_IN)
                opener?.cancel()
                action(client, available)
            } finally {
                opener?.cancel()
                reader.cancel()
                try { process.outputStream.close() } catch (_: IOException) { /* process exited */ }
                if (!process.waitFor(350, TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly()
                    process.waitFor(1, TimeUnit.SECONDS)
                }
                lines.cancel()
            }
        } finally {
            bridge.close()
        }
    }

    private companion object {
        // Account verification may involve a second trip to the browser.
        const val SIGN_IN_TIMEOUT_MS = 12 * 60_000L
    }
}
