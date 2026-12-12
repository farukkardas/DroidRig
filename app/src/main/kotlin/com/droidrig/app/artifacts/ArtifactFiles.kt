package com.droidrig.app.artifacts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.droidrig.core.model.AppDispatchers
import com.droidrig.core.model.ArtifactFormat
import com.droidrig.core.model.ChatArtifact
import com.droidrig.core.model.DocumentSpec
import com.droidrig.core.model.DocumentWriter
import com.droidrig.core.model.takeSafe
import com.droidrig.core.tools.office.OfficeWriter
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.OutputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Only random internal identifiers become paths. A suggested name is only used by the system picker. */
@Singleton
class ArtifactFiles @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dispatchers: AppDispatchers,
) : DocumentWriter {
    private val directory = context.noBackupFilesDir.resolve("artifacts")
    private fun fileFor(id: String) = directory.resolve(UUID.fromString(id).toString())

    override suspend fun create(document: DocumentSpec) = write(document.title, document.format) { output ->
        if (document.format == ArtifactFormat.PDF) writePdf(document, output)
        else OfficeWriter.write(document, output)
    }

    suspend fun saveImage(title: String, bitmap: Bitmap) = write(title, ArtifactFormat.PNG) {
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) { "Could not encode image." }
    }

    private suspend fun write(title: String, format: ArtifactFormat, render: suspend (OutputStream) -> Unit) =
        withContext(dispatchers.io) {
            check(directory.isDirectory || directory.mkdirs()) { "Cannot open the private file directory." }
            val id = UUID.randomUUID().toString()
            val file = fileFor(id)
            val label = title.replace(Regex("""[\\/:*?"<>|\p{Cc}\p{Cf}]"""), " ").trim(' ', '.')
                .takeSafe(80).ifBlank { format.name }
            val pending = directory.resolve("$id.partial")
            try {
                pending.outputStream().buffered().use { render(it) }
                currentCoroutineContext().ensureActive()
                check(pending.length() > 0 && pending.renameTo(file)) { "Could not finish file." }
                ChatArtifact(id, label + "." + format.name.lowercase(), format, file.length())
            } finally {
                pending.delete()
            }
        }

    suspend fun preview(artifact: ChatArtifact) = withContext(dispatchers.io) {
        require(artifact.format == ArtifactFormat.PNG)
        val path = fileFor(artifact.id).path
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, opts)
        opts.inJustDecodeBounds = false
        while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize.coerceAtLeast(1) > 1000) {
            opts.inSampleSize = opts.inSampleSize.coerceAtLeast(1) * 2
        }
        BitmapFactory.decodeFile(path, opts)
    }

    suspend fun export(artifact: ChatArtifact, target: Uri) = withContext(dispatchers.io) {
        require(target.scheme == "content")
        fileFor(artifact.id).inputStream().use { input ->
            checkNotNull(context.contentResolver.openOutputStream(target, "wt")).use { output ->
                check(input.copyTo(output) == artifact.sizeBytes)
            }
        }
    }

    suspend fun remove(artifacts: List<ChatArtifact>) = withContext(dispatchers.io) {
        artifacts.forEach { fileFor(it.id).delete() }
    }
}
