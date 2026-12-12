package com.droidrig.core.root

import android.os.Build
import com.droidrig.core.model.AppClock
import com.droidrig.core.model.AppDispatchers
import com.droidrig.core.model.RootAccess
import com.droidrig.core.model.RootProviderKind
import com.droidrig.core.model.RootStatus
import com.droidrig.core.model.ShellCommandRequest
import com.droidrig.core.model.ShellEnvironment
import com.droidrig.core.model.ShellExecutor
import com.droidrig.core.model.ShellResult
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicReference

class LibsuShellExecutor(
    private val dispatchers: AppDispatchers,
    private val clock: AppClock,
    private val access: RootAccess,
) : ShellExecutor {

    private val activeShellRef = AtomicReference<Shell?>(null)
    @Volatile
    private var cachedStatus: RootStatus? = null

    override suspend fun checkRootStatus(forceRefresh: Boolean): RootStatus {
        if (!forceRefresh) {
            cachedStatus?.let { return it }
        }
        return withContext(dispatchers.io) {
            try {
                val rootShell = Shell.Builder.create()
                    .setFlags(Shell.FLAG_MOUNT_MASTER)
                    .setTimeout(10)
                    .build()

                if (!rootShell.isRoot) {
                    rootShell.close()
                    val denied = RootStatus(
                        isGranted = false,
                        provider = RootProviderKind.NONE,
                        deviceSummary = deviceSummary(),
                        errorMessage = "Superuser access was denied or no root manager is installed.",
                    )
                    cachedStatus = denied
                    return@withContext denied
                }

                val probe = rootShell.newJob().add(
                    "echo UID=\$(id -u)",
                    "echo SUVER=\$(su -v 2>/dev/null || su -V 2>/dev/null || echo unknown)",
                    "echo KSU=\$([ -d /data/adb/ksu ] && echo 1 || echo 0)",
                    "echo APATCH=\$([ -d /data/adb/ap ] && echo 1 || echo 0)",
                    "echo MAGISK=\$([ -d /data/adb/magisk ] && echo 1 || echo 0)",
                    "echo TERMUX=\$([ -x /data/data/com.termux/files/usr/bin/sh ] && echo 1 || echo 0)",
                ).exec()
                rootShell.close()

                val kv = probe.out.mapNotNull { line ->
                    val idx = line.indexOf('=')
                    if (idx > 0) line.substring(0, idx) to line.substring(idx + 1).trim() else null
                }.toMap()

                val suVer = kv["SUVER"].orEmpty()
                val provider = when {
                    kv["KERNELSU"] == "1" || kv["KSU"] == "1" || suVer.contains("KernelSU", ignoreCase = true) -> RootProviderKind.KERNELSU
                    kv["APATCH"] == "1" || suVer.contains("APatch", ignoreCase = true) -> RootProviderKind.APATCH
                    kv["MAGISK"] == "1" || suVer.contains("MAGISK", ignoreCase = true) -> RootProviderKind.MAGISK
                    else -> RootProviderKind.GENERIC_SU
                }

                val status = RootStatus(
                    isGranted = true,
                    provider = provider,
                    suVersion = suVer,
                    uid = kv["UID"]?.toIntOrNull() ?: 0,
                    termuxDetected = kv["TERMUX"] == "1",
                    deviceSummary = deviceSummary(),
                )
                cachedStatus = status
                status
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                val failed = RootStatus(
                    isGranted = false,
                    provider = RootProviderKind.NONE,
                    deviceSummary = deviceSummary(),
                    errorMessage = e.message ?: "Unable to probe su binary.",
                )
                cachedStatus = failed
                failed
            }
        }
    }

    override suspend fun execute(request: ShellCommandRequest): ShellResult = withContext(dispatchers.io) {
        if (!access.granted) return@withContext ShellResult(1, "", "Rooted mode is not active.", 0)
        val start = clock.nowEpochMillis()
        val script = buildExecutionScript(request)
        val shell = createShellFor(request.environment)
        activeShellRef.set(shell)

        try {
            if (!access.granted) return@withContext ShellResult(1, "", "Rooted mode was disabled.", 0)
            withTimeout(request.timeoutMillis) {
                val outList = mutableListOf<String>()
                val errList = mutableListOf<String>()
                val result = shell.newJob()
                    .add(script)
                    .to(outList, errList)
                    .exec()
                ShellResult(
                    exitCode = result.code,
                    stdout = outList.joinToString("\n"),
                    stderr = errList.joinToString("\n"),
                    durationMillis = (clock.nowEpochMillis() - start).coerceAtLeast(0L),
                    timedOut = false,
                )
            }
        } catch (_: TimeoutCancellationException) {
            closeQuietly(shell)
            ShellResult(
                exitCode = 124,
                stdout = "",
                stderr = "Command timed out after ${request.timeoutMillis / 1000}s.",
                durationMillis = (clock.nowEpochMillis() - start).coerceAtLeast(0L),
                timedOut = true,
            )
        } catch (ce: CancellationException) {
            closeQuietly(shell)
            throw ce
        } catch (e: Exception) {
            ShellResult(
                exitCode = 1,
                stdout = "",
                stderr = e.message ?: "Shell execution failed",
                durationMillis = (clock.nowEpochMillis() - start).coerceAtLeast(0L),
            )
        } finally {
            activeShellRef.compareAndSet(shell, null)
            closeQuietly(shell)
        }
    }

    override suspend fun killActiveCommand() {
        withContext(dispatchers.io) {
            val active = activeShellRef.getAndSet(null)
            if (active != null) {
                closeQuietly(active)
            }
        }
    }

    private fun createShellFor(environment: ShellEnvironment): Shell {
        val builder = Shell.Builder.create().setTimeout(15)
        return when (environment) {
            ShellEnvironment.ANDROID_USER -> builder.setFlags(Shell.FLAG_NON_ROOT_SHELL).build()
            ShellEnvironment.ANDROID_ROOT,
            ShellEnvironment.TERMUX_ROOT,
            -> builder.setFlags(Shell.FLAG_MOUNT_MASTER).build()
        }
    }

    private fun buildExecutionScript(request: ShellCommandRequest): String = buildString {
        if (request.environment == ShellEnvironment.TERMUX_ROOT) {
            appendLine("export PREFIX=/data/data/com.termux/files/usr")
            appendLine("export HOME=/data/data/com.termux/files/home")
            appendLine("export TMPDIR=/data/data/com.termux/files/usr/tmp")
            appendLine("export LD_LIBRARY_PATH=/data/data/com.termux/files/usr/lib")
            appendLine("export PATH=/data/data/com.termux/files/usr/bin:/data/data/com.termux/files/usr/bin/applets:\$PATH")
        }
        val wd = request.workingDir?.trim()
        if (!wd.isNullOrEmpty()) {
            val quoted = "'" + wd.replace("'", "'\"'\"'") + "'"
            appendLine("cd $quoted || exit 1")
        }
        append(request.command)
    }

    private fun closeQuietly(shell: Shell) {
        try {
            shell.close()
        } catch (_: Exception) {
            // Best-effort cleanup during cancellation or completion
        }
    }

    private fun deviceSummary(): String =
        "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT}, ${Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"})"
}
