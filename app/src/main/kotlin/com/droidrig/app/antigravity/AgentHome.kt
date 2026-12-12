package com.droidrig.app.antigravity

import com.droidrig.core.model.SecretStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** The agent owns its auth format. Seal its small private profile as one opaque
 * archive with the existing Android Keystore store between process lifetimes.
 * Never persist workspaces, logs, conversations or transient browser links.
 */
internal class AgentHome(private val root: File, private val secrets: SecretStore) {
    private val cli = root.resolve(".gemini/antigravity-cli")
    val workspace = root.resolve("workspace")
    val bin = root.resolve("bin")
    val link = root.resolve("browser.url")

    suspend fun saved() = secrets.getSecret(KEY) != null

    suspend fun forget() {
        secrets.deleteSecret(KEY)
        clean()
    }

    fun clean() {
        if (!root.exists()) return
        // Do not follow the xdg-open link or any runtime-created symbolic links.
        Files.walk(root.toPath()).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }

    suspend fun prepare(login: Boolean) {
        clean()
        check(workspace.mkdirs() && bin.mkdirs() && cli.mkdirs())
        if (!login) {
            val archive = secrets.getSecret(KEY) ?: throw com.droidrig.core.agent.acp.AcpFailure(
                com.droidrig.core.agent.acp.AcpIssue.SIGN_IN,
            )
            ZipInputStream(Base64.getDecoder().decode(archive).inputStream()).use { input ->
                while (true) {
                    val entry = input.nextEntry ?: break
                    val path = root.resolve(entry.name).canonicalFile
                    check(path.toPath().startsWith(root.canonicalFile.toPath()))
                    path.parentFile?.mkdirs()
                    path.outputStream().use { input.copyTo(it) }
                }
            }
        }
        cli.resolve("settings.json").writeText(
            """{"permissions":{"deny":["command(*)","unsandboxed(*)","read_file(*)","write_file(*)","mcp(*)","execute_url(*)","read_url(*)"]}}""",
        )
    }

    suspend fun seal() {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            root.walkTopDown().onEnter {
                !Files.isSymbolicLink(it.toPath()) && (it == root || it.name !in EXCLUDED)
            }.filter {
                !Files.isSymbolicLink(it.toPath()) && it.isFile && it.name !in EXCLUDED &&
                    it.extension !in setOf("db", "log", "lock", "tmp", "db-wal", "db-shm")
            }.forEach { file ->
                zip.putNextEntry(ZipEntry(file.relativeTo(root).invariantSeparatorsPath))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        check(bytes.size() in 1..2_000_000)
        secrets.saveSecret(KEY, Base64.getEncoder().encodeToString(bytes.toByteArray()))
    }

    private companion object {
        const val KEY = "antigravity_private_profile"
        val EXCLUDED = setOf("workspace", "bin", "browser.url", "browser.tmp", "settings.json", "brain", "builtin", "crashes",
            "implicit", "conversations", "logs", "scratch", "tmp", ".cache", "artifacts", "history")
    }
}
