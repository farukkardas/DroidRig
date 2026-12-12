package com.droidrig.app.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import com.droidrig.core.model.AppDispatchers
import com.droidrig.core.model.ChatAttachment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.UUID

enum class AttachmentProblem { UNREADABLE, WORKBOOK, TOO_LARGE }

internal class AttachmentFailure(val problem: AttachmentProblem) : Exception()

class AttachmentReader(
    private val context: Context,
    private val dispatchers: AppDispatchers,
) {
    suspend fun readFromUri(uri: Uri): Result<ChatAttachment> = withContext(dispatchers.io) {
        try {
            val resolver = context.contentResolver
            val mimeType = resolver.getType(uri)?.substringBefore(';')?.trim()?.lowercase() ?: "application/octet-stream"
            val meta = queryMeta(uri)
            if (isWorkbook(mimeType, meta.name)) {
                if (meta.sizeBytes > WorkbookArchive.MAX_BYTES) throw AttachmentFailure(AttachmentProblem.TOO_LARGE)
                val caller = currentCoroutineContext()
                val attachment = resolver.openInputStream(uri)?.use { input ->
                    readWorkbook(input, context.cacheDir, meta.name, mimeType, meta.sizeBytes) { caller.ensureActive() }
                } ?: throw AttachmentFailure(AttachmentProblem.WORKBOOK)
                Result.success(attachment)
            } else if (mimeType.startsWith("image/")) {
                val base64 = encodeResizedImage(uri)
                    ?: return@withContext Result.failure(IllegalStateException("Unable to decode image."))
                Result.success(
                    ChatAttachment(
                        id = UUID.randomUUID().toString(),
                        name = meta.name,
                        mimeType = "image/jpeg",
                        sizeBytes = meta.sizeBytes,
                        isImage = true,
                        base64Data = base64,
                    )
                )
            } else {
                val text = readTextIfReadable(uri, mimeType, meta.name)
                if (text.isNullOrBlank()) throw AttachmentFailure(AttachmentProblem.UNREADABLE)
                Result.success(
                    ChatAttachment(
                        id = UUID.randomUUID().toString(),
                        name = meta.name,
                        mimeType = mimeType,
                        sizeBytes = meta.sizeBytes,
                        isImage = false,
                        textContent = text,
                    )
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun encodeResizedImage(uri: Uri): String? {
        val resolver = context.contentResolver
        val original = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: return null
        val scaled = scaleDown(original, MAX_IMAGE_DIM)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
        if (scaled !== original) scaled.recycle()
        original.recycle()
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun scaleDown(bitmap: Bitmap, maxDim: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxDim && h <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / maxOf(w, h).toFloat()
        val targetW = (w * ratio).toInt().coerceAtLeast(1)
        val targetH = (h * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    private fun readTextIfReadable(uri: Uri, mimeType: String, name: String): String? {
        val ext = name.substringAfterLast('.', "").lowercase()
        val likelyText = mimeType.startsWith("text/") ||
            mimeType in TEXT_MIMES ||
            ext in TEXT_EXTENSIONS
        if (!likelyText) return null

        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val buf = ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            var total = 0
            while (total < MAX_TEXT_BYTES) {
                val read = input.read(chunk, 0, minOf(chunk.size, MAX_TEXT_BYTES - total))
                if (read <= 0) break
                buf.write(chunk, 0, read)
                total += read
            }
            buf.toByteArray()
        } ?: return null

        // Guard against binary files mislabeled as text
        val nullCount = bytes.count { it == 0.toByte() }
        if (nullCount > 2) return null

        val text = String(bytes, StandardCharsets.UTF_8)
        return if (bytes.size >= MAX_TEXT_BYTES) "$text\n... [file truncated at 64KB]" else text
    }

    private fun queryMeta(uri: Uri): FileMeta {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "attachment"
        var size = 0L
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) cursor.getString(nameIdx)?.let { name = it }
                if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
            }
        }
        return FileMeta(name, size)
    }

    private data class FileMeta(val name: String, val sizeBytes: Long)

    companion object {
        internal fun readWorkbook(
            input: InputStream,
            cache: File,
            name: String,
            mimeType: String,
            sizeBytes: Long,
            checkActive: () -> Unit,
        ): ChatAttachment {
            val workbook = try {
                WorkbookArchive.read(input, cache, checkActive)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: AttachmentFailure) {
                throw failure
            } catch (_: Exception) {
                checkActive()
                throw AttachmentFailure(AttachmentProblem.WORKBOOK)
            }
            return ChatAttachment(
                id = UUID.randomUUID().toString(),
                name = name,
                mimeType = mimeType,
                sizeBytes = sizeBytes,
                isImage = false,
                textContent = workbook.text,
                partial = workbook.partial,
            )
        }

        internal fun isWorkbook(mimeType: String, name: String): Boolean {
            val ext = name.trim().substringAfterLast('.', "").lowercase()
            if (ext == "csv" || ext == "tsv") return false
            return ext in setOf("xlsx", "xlsm", "xltx", "xltm", "xls", "xlsb") ||
                mimeType.startsWith("application/vnd.openxmlformats-officedocument.spreadsheetml.") ||
                mimeType.startsWith("application/vnd.ms-excel")
        }

        private const val MAX_IMAGE_DIM = 1536
        private const val MAX_TEXT_BYTES = 64 * 1024
        private val TEXT_MIMES = setOf(
            "application/json",
            "application/xml",
            "application/javascript",
            "application/x-sh",
            "application/x-yaml",
            "application/toml",
        )
        private val TEXT_EXTENSIONS = setOf(
            "txt", "md", "log", "json", "xml", "yaml", "yml", "toml", "ini", "conf", "cfg", "prop",
            "sh", "bash", "zsh", "kt", "kts", "java", "py", "js", "ts", "c", "cpp", "h", "rs", "go",
            "html", "css", "sql", "csv", "tsv", "gradle", "properties",
        )
    }
}
