package com.droidrig.core.root

import com.droidrig.core.model.AppDispatchers
import com.droidrig.core.model.RootAccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets

enum class TerminalLineKind { OUTPUT, COMMAND, STATUS, ERROR }
data class TerminalLine(val text: String, val kind: TerminalLineKind)

data class TerminalSessionState(
    val isConnected: Boolean = false,
    val useTermuxEnv: Boolean = false,
    val lines: List<TerminalLine> = emptyList(),
)

/**
 * Persistent interactive root shell (su --mount-master) with live stdout/stderr streaming,
 * optional Termux PATH injection, Ctrl+C interrupt / restart, and bounded scrollback buffer.
 */
class InteractiveRootTerminal(
    private val dispatchers: AppDispatchers,
    private val access: RootAccess,
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatchers.io)
    private val _state = MutableStateFlow(TerminalSessionState())
    val state: StateFlow<TerminalSessionState> = _state.asStateFlow()

    @Volatile
    private var process: Process? = null
    @Volatile
    private var writer: BufferedWriter? = null
    private var readerJob: Job? = null

    fun ensureStarted(useTermuxEnv: Boolean = _state.value.useTermuxEnv) {
        if (process?.isAlive == true && _state.value.useTermuxEnv == useTermuxEnv) return
        restart(useTermuxEnv)
    }

    fun restart(useTermuxEnv: Boolean = _state.value.useTermuxEnv) {
        stopInternal()
        _state.update {
            it.copy(
                isConnected = false,
                useTermuxEnv = useTermuxEnv,
                lines = it.lines + TerminalLine("--- Starting interactive root shell (${if (useTermuxEnv) "Termux + root" else "Android root"}) ---", TerminalLineKind.STATUS),
            )
        }
        scope.launch {
            try {
                if (!access.granted) return@launch
                val pb = ProcessBuilder("su", "--mount-master")
                pb.redirectErrorStream(true)
                val proc = pb.start()
                process = proc
                if (!access.granted) {
                    proc.destroyForcibly()
                    return@launch
                }
                val w = BufferedWriter(OutputStreamWriter(proc.outputStream, StandardCharsets.UTF_8))
                writer = w

                if (useTermuxEnv) {
                    w.write("export PREFIX=/data/data/com.termux/files/usr\n")
                    w.write("export HOME=/data/data/com.termux/files/home\n")
                    w.write("export TMPDIR=/data/data/com.termux/files/usr/tmp\n")
                    w.write("export LD_LIBRARY_PATH=/data/data/com.termux/files/usr/lib\n")
                    w.write("export PATH=/data/data/com.termux/files/usr/bin:/data/data/com.termux/files/usr/bin/applets:\$PATH\n")
                }
                w.write("echo \"Connected: \$(id) | \$(pwd)\"\n")
                w.flush()

                _state.update { it.copy(isConnected = true) }

                readerJob = launch {
                    BufferedReader(InputStreamReader(proc.inputStream, StandardCharsets.UTF_8)).use { reader ->
                        while (isActive) {
                            val line = reader.readLine() ?: break
                            appendLine(line)
                        }
                    }
                    _state.update { it.copy(isConnected = false) }
                    appendLine("[shell exited]", TerminalLineKind.STATUS)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _state.update { it.copy(isConnected = false) }
                appendLine("[error] Unable to start su shell: ${e.message}", TerminalLineKind.ERROR)
            }
        }
    }

    fun sendCommand(command: String) {
        val trimmed = command.trimEnd()
        if (trimmed.isEmpty()) return
        appendLine("# $trimmed", TerminalLineKind.COMMAND)
        scope.launch {
            try {
                if (!access.granted) return@launch
                val w = writer
                if (w == null || process?.isAlive != true) {
                    appendLine("[shell disconnected — tap Restart]", TerminalLineKind.ERROR)
                    return@launch
                }
                w.write(trimmed)
                w.write("\n")
                w.flush()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                appendLine("[write error] ${e.message}", TerminalLineKind.ERROR)
            }
        }
    }

    fun interruptAndRestart() {
        appendLine("^C (interrupting session)", TerminalLineKind.ERROR)
        restart(_state.value.useTermuxEnv)
    }

    fun clearOutput() {
        _state.update { it.copy(lines = emptyList()) }
    }

    fun disconnect() {
        stopInternal()
        _state.value = TerminalSessionState()
    }

    fun release() {
        stopInternal()
        scope.cancel()
    }

    private fun stopInternal() {
        readerJob?.cancel()
        readerJob = null
        try {
            writer?.close()
        } catch (_: Exception) {
        }
        writer = null
        try {
            process?.destroyForcibly()
        } catch (_: Exception) {
        }
        process = null
    }

    private fun appendLine(line: String, kind: TerminalLineKind = TerminalLineKind.OUTPUT) {
        _state.update { cur ->
            val next = cur.lines + TerminalLine(line, kind)
            cur.copy(lines = if (next.size > MAX_SCROLLBACK) next.takeLast(MAX_SCROLLBACK) else next)
        }
    }

    companion object {
        private const val MAX_SCROLLBACK = 600
    }
}
