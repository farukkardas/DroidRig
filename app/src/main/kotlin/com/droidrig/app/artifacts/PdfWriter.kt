package com.droidrig.app.artifacts

import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.droidrig.core.model.DocumentSpec
import java.io.OutputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal suspend fun writePdf(spec: DocumentSpec, output: OutputStream) {
    val document = PdfDocument()
    try {
        var number = 0
        fun newPage(): PdfDocument.Page {
            require(number < 120) { "Use fewer than 120 pages." }
            return document.startPage(PdfDocument.PageInfo.Builder(595, 842, ++number).create())
        }
        var page = newPage()
        var y = 52
        try {
            val blocks = sequenceOf(spec.title) + spec.content.lineSequence().filter { it.isNotBlank() }
            for ((i, block) in blocks.withIndex()) {
                currentCoroutineContext().ensureActive()
                val heading = i == 0 || block.startsWith('#')
                val text = if (i == 0) block else block.trimStart('#').trimStart()
                val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
                    color = if (heading) 0xff183859.toInt() else 0xff242b34.toInt()
                    textSize = if (i == 0) 24f else if (heading) 16f else 12f
                    typeface = if (heading) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                }
                val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, 491)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(2f, 1.15f).build()
                var start = 0
                while (start < layout.lineCount) {
                    val top = layout.getLineTop(start)
                    var end = start
                    while (end < layout.lineCount && y + layout.getLineBottom(end) - top <= 790) end++
                    if (end == start) {
                        check(y > 52 && number < 120) { "PDF layout exceeds the page limit." }
                        document.finishPage(page)
                        page = newPage()
                        y = 52
                        continue
                    }
                    val height = layout.getLineBottom(end - 1) - top
                    page.canvas.apply {
                        save()
                        translate(52f, y.toFloat())
                        clipRect(0, 0, 491, height)
                        translate(0f, -top.toFloat())
                        layout.draw(this)
                        restore()
                    }
                    y += height
                    start = end
                }
                y += if (heading) 13 else 7
            }
        } finally {
            document.finishPage(page)
        }
        document.writeTo(output)
    } finally {
        document.close()
    }
}
