package com.droidrig.app.speech

import android.content.Context
import com.droidrig.core.model.AppDispatchers
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.readAvailable
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal const val MODEL_BYTES = 487_601_967L
private const val MODEL_URL = "https://huggingface.co/ggerganov/whisper.cpp/resolve/5359861c739e955e79d9a303bcbc70fb988958b1/ggml-small.bin"
private const val MODEL_HASH = "1be3a9b2063867b937e64e2ec7483364a79917e157fa98c5d94b5c1fffea987b"

sealed interface ModelStatus {
    data object Checking : ModelStatus
    data object Unsupported : ModelStatus
    data class Missing(val bytes: Long) : ModelStatus
    data class Downloading(val bytes: Long) : ModelStatus
    data object Verifying : ModelStatus
    data object Ready : ModelStatus
}

@Singleton
class WhisperModelStore @Inject constructor(
    @ApplicationContext context: Context,
    private val client: HttpClient,
    private val dispatchers: AppDispatchers,
) {
    internal val model = File(context.noBackupFilesDir, "whisper-small.bin")
    private val partial = File(context.noBackupFilesDir, "whisper-small.part")

    suspend fun status(): ModelStatus = withContext(dispatchers.io) {
        val supported = try { WhisperNative.available() } catch (_: LinkageError) { false }
        if (!supported) ModelStatus.Unsupported
        else if (model.length() == MODEL_BYTES) ModelStatus.Ready
        else ModelStatus.Missing(partial.length().coerceIn(0, MODEL_BYTES))
    }

    suspend fun remove() = withContext(dispatchers.io) {
        for (file in listOf(partial, model)) {
            if (file.exists() && !file.delete()) throw IOException("Could not remove the model.")
        }
    }

    suspend fun download(update: (ModelStatus) -> Unit) = withContext(dispatchers.io) {
        ModelFileTransfer(client, MODEL_URL, MODEL_BYTES, MODEL_HASH).save(partial, model, update)
    }
}

internal class ModelFileTransfer(
    private val client: HttpClient,
    private val url: String,
    private val bytes: Long,
    private val hash: String,
) {
    suspend fun save(partial: File, model: File, update: (ModelStatus) -> Unit) {
        if (partial.length() > bytes && !partial.delete()) throw IOException("Invalid partial download.")
        val offset = partial.length()
        if (partial.parentFile!!.usableSpace < bytes - offset + 16_777_216L) {
            throw IOException("Not enough storage.")
        }
        if (offset < bytes) {
            client.prepareGet(url) {
                if (offset > 0) header(HttpHeaders.Range, "bytes=$offset-")
            }.execute { response ->
                val append = response.status == HttpStatusCode.PartialContent
                if (append) {
                    val range = response.headers[HttpHeaders.ContentRange]
                    if (range != "bytes $offset-${bytes - 1}/$bytes") throw IOException("Invalid range.")
                } else if (response.status != HttpStatusCode.OK) throw IOException("Download unavailable.")
                val input = response.bodyAsChannel()
                val buffer = ByteArray(64 * 1024)
                var total = if (append) offset else 0L
                var reported = total
                java.io.FileOutputStream(partial, append).use { out ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = withTimeoutOrNull(45_000) { input.readAvailable(buffer, 0, buffer.size) }
                            ?: throw IOException("Transfer stalled.")
                        if (read < 0) break
                        total += read
                        if (total > bytes) throw IOException("Unexpected download size.")
                        out.write(buffer, 0, read)
                        if (total - reported >= 512 * 1024) {
                            update(ModelStatus.Downloading(total))
                            reported = total
                        }
                    }
                    out.fd.sync()
                }
            }
        }
        if (partial.length() != bytes) throw IOException("Incomplete download.")
        update(ModelStatus.Verifying)
        val digest = MessageDigest.getInstance("SHA-256")
        partial.inputStream().use { stream ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = stream.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        if (digest.digest().joinToString("") { "%02x".format(it) } != hash) {
            partial.delete()
            throw IOException("Model checksum mismatch.")
        }
        currentCoroutineContext().ensureActive()
        if (!partial.renameTo(model)) throw IOException("Could not save the model.")
    }
}
