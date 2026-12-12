package com.droidrig.app.media

import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.util.zip.ZipFile
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.ext.DefaultHandler2

/** Read only workbook parts, without unpacking archive paths or resolving links. */
internal class WorkbookArchive(
    private val zip: ZipFile,
    private val checkActive: () -> Unit,
) {
    private var remaining = 48L * 1024 * 1024
    private val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }

    fun parse(path: String, handler: WorkbookHandler) {
        val entry = zip.getEntry(path) ?: throw SAXException("Missing workbook part.")
        require(entry.size in 0..remaining)
        val reader = factory.newSAXParser().xmlReader
        reader.contentHandler = handler
        reader.entityResolver = handler
        reader.errorHandler = handler
        reader.setProperty("http://xml.org/sax/properties/lexical-handler", handler)
        val bounded = object : FilterInputStream(zip.getInputStream(entry)) {
            private fun consume(n: Int) {
                checkActive()
                if (n > 0) {
                    remaining -= n
                    require(remaining >= 0)
                }
            }
            override fun read(): Int = super.read().also { if (it >= 0) consume(1) }
            override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also(::consume)
        }
        bounded.use { reader.parse(InputSource(it)) }
    }

    companion object {
        const val MAX_BYTES = 16 * 1024 * 1024

        fun read(input: InputStream, cache: File, checkActive: () -> Unit): WorkbookText {
            val temp = File.createTempFile("workbook-", ".zip", cache)
            try {
                temp.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        checkActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_BYTES) throw AttachmentFailure(AttachmentProblem.TOO_LARGE)
                        output.write(buffer, 0, count)
                    }
                }
                return ZipFile(temp).use { archive ->
                    require(archive.size() in 1..4096)
                    ExcelReader(WorkbookArchive(archive, checkActive)).read()
                }
            } finally {
                temp.delete()
            }
        }
    }
}

internal abstract class WorkbookHandler : DefaultHandler2() {
    private var depth = 0
    final override fun startDTD(name: String?, publicId: String?, systemId: String?) {
        throw SAXException("Document type declarations are not accepted.")
    }
    final override fun resolveEntity(publicId: String?, systemId: String?): InputSource =
        throw SAXException("External entities are not accepted.")

    final override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
        require(++depth <= 64 && attributes.length <= 128)
        start(localName, attributes)
    }

    final override fun endElement(uri: String, localName: String, qName: String) {
        end(localName)
        depth--
    }

    open fun start(tag: String, attrs: Attributes) = Unit
    open fun end(tag: String) = Unit
}

internal operator fun Attributes.get(key: String): String? {
    for (i in 0 until length) if (getLocalName(i) == key) return getValue(i)
    return null
}
