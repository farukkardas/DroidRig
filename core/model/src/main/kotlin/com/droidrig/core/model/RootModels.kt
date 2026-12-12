package com.droidrig.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class RootProviderKind(val label: String) {
    MAGISK("Magisk"),
    KERNELSU("KernelSU"),
    APATCH("APatch"),
    GENERIC_SU("su"),
    NONE("None"),
}

data class RootStatus(
    val isGranted: Boolean,
    val provider: RootProviderKind,
    val suVersion: String = "",
    val uid: Int = -1,
    val termuxDetected: Boolean = false,
    val deviceSummary: String = "",
    val errorMessage: String? = null,
)

enum class ShellEnvironment {
    ANDROID_ROOT,
    ANDROID_USER,
    TERMUX_ROOT,
}

data class ShellCommandRequest(
    val command: String,
    val environment: ShellEnvironment = ShellEnvironment.ANDROID_ROOT,
    val workingDir: String? = null,
    val timeoutMillis: Long = 30_000L,
)

data class ShellResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val durationMillis: Long,
    val timedOut: Boolean = false,
) {
    val isSuccess: Boolean get() = exitCode == 0 && !timedOut
}

data class FileEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val permissions: String = "",
)

sealed interface RootError {
    val message: String

    data class NotGranted(override val message: String) : RootError
    data class ExecutionFailed(override val message: String) : RootError
    data class Timeout(override val message: String) : RootError
    data class IoError(override val message: String) : RootError
}

@Serializable
enum class DeviceMode { DEFAULT, ROOTED }

class RootAccess {
    @Volatile var granted = false
        private set

    fun update(mode: DeviceMode?, status: RootStatus? = null) {
        granted = mode == DeviceMode.ROOTED && status?.isGranted == true && status.uid == 0
    }
}

@Serializable
enum class AgentMode(val label: String) {
    ROOT("Root"),
    PLAN("Plan"),
}

@Serializable
enum class AppLanguage(val label: String, val tag: String) {
    SYSTEM("System", "system"),
    ENGLISH("English", "en"),
    TURKISH("Türkçe", "tr"),
    GERMAN("Deutsch", "de"),
    SPANISH("Español", "es"),
    FRENCH("Français", "fr"),
    PORTUGUESE("Português", "pt"),
    RUSSIAN("Русский", "ru"),
    ARABIC("العربية", "ar"),
    JAPANESE("日本語", "ja"),
    CHINESE("简体中文", "zh"),
    ITALIAN("Italiano", "it"),
    KOREAN("한국어", "ko"),
}

@Serializable
data class BackupSnapshot(
    val id: String,
    val originalPath: String,
    val backupPath: String,
    val createdAtMillis: Long,
    val sizeBytes: Long,
)

data class ScreenCaptureResult(
    val imageBase64: String,
    val mimeType: String = "image/jpeg",
    val width: Int = 0,
    val height: Int = 0,
    val uiSummary: String = "",
)

interface ScreenCapturer {
    suspend fun captureScreen(includeUiTree: Boolean = true): Result<ScreenCaptureResult>
}

interface SnapshotManager {
    suspend fun listSnapshots(): List<BackupSnapshot>
    suspend fun restoreSnapshot(snapshot: BackupSnapshot): Result<String>
    suspend fun deleteSnapshot(snapshot: BackupSnapshot): Result<Unit>
}

interface WebFetcher {
    suspend fun search(query: String, maxResults: Int = 5): Result<String>
    suspend fun fetchUrl(url: String, maxChars: Int = 12_000): Result<String>
}

interface ShellExecutor {
    suspend fun checkRootStatus(forceRefresh: Boolean = false): RootStatus
    suspend fun execute(request: ShellCommandRequest): ShellResult
    suspend fun killActiveCommand()
}

interface FileOperator {
    suspend fun readText(path: String, maxBytes: Int = 128 * 1024): Result<String>
    suspend fun writeText(path: String, content: String, createBackup: Boolean = true): Result<String?>
    suspend fun listDirectory(path: String): Result<List<FileEntry>>
    suspend fun exists(path: String): Boolean
}
