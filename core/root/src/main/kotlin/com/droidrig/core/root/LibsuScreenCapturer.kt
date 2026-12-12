package com.droidrig.core.root

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.droidrig.core.model.AppDispatchers
import com.droidrig.core.model.ScreenCaptureResult
import com.droidrig.core.model.ScreenCapturer
import com.droidrig.core.model.ShellCommandRequest
import com.droidrig.core.model.ShellEnvironment
import com.droidrig.core.model.ShellExecutor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

class LibsuScreenCapturer(
    private val cacheDir: File,
    private val shellExecutor: ShellExecutor,
    private val dispatchers: AppDispatchers,
) : ScreenCapturer {

    override suspend fun captureScreen(includeUiTree: Boolean): Result<ScreenCaptureResult> =
        withContext(dispatchers.io) {
            val outFile = File(cacheDir, "root_screencap_${System.currentTimeMillis()}.png")
            try {
                val capPath = outFile.absolutePath
                val quoted = "'" + capPath.replace("'", "'\"'\"'") + "'"
                val capRes = shellExecutor.execute(
                    ShellCommandRequest(
                        command = "screencap -p $quoted && chmod 644 $quoted",
                        environment = ShellEnvironment.ANDROID_ROOT,
                        timeoutMillis = 15_000L,
                    )
                )
                if (!capRes.isSuccess || !outFile.exists()) {
                    return@withContext Result.failure(
                        IllegalStateException(capRes.stderr.ifBlank { "screencap failed (exit ${capRes.exitCode})" })
                    )
                }

                val decoded = BitmapFactory.decodeFile(capPath)
                    ?: return@withContext Result.failure(IllegalStateException("Unable to decode captured screenshot."))
                val origW = decoded.width
                val origH = decoded.height
                val scaled = scaleDown(decoded, MAX_DIM)
                val baos = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 78, baos)
                if (scaled !== decoded) scaled.recycle()
                decoded.recycle()

                val base64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)

                val uiSummary = if (includeUiTree) {
                    val xmlRes = shellExecutor.execute(
                        ShellCommandRequest(
                            command = "uiautomator dump /data/local/tmp/ra_ui.xml >/dev/null 2>&1 && cat /data/local/tmp/ra_ui.xml && rm -f /data/local/tmp/ra_ui.xml",
                            environment = ShellEnvironment.ANDROID_ROOT,
                            timeoutMillis = 10_000L,
                        )
                    )
                    if (xmlRes.isSuccess) extractUiTexts(xmlRes.stdout) else ""
                } else ""

                Result.success(
                    ScreenCaptureResult(
                        imageBase64 = base64,
                        mimeType = "image/jpeg",
                        width = origW,
                        height = origH,
                        uiSummary = uiSummary,
                    )
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                outFile.delete()
            }
        }

    private fun scaleDown(bitmap: Bitmap, maxDim: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxDim && h <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / maxOf(w, h).toFloat()
        return Bitmap.createScaledBitmap(bitmap, (w * ratio).toInt().coerceAtLeast(1), (h * ratio).toInt().coerceAtLeast(1), true)
    }

    private fun extractUiTexts(xml: String): String {
        val matches = Regex("""text="([^"]+)"|content-desc="([^"]+)"""").findAll(xml)
        return matches
            .map { (it.groupValues[1].ifBlank { it.groupValues[2] }).trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(60)
            .joinToString("\n")
    }

    companion object {
        private const val MAX_DIM = 1280
    }
}
