package com.droidrig.core.tools.office

import com.droidrig.core.model.ArtifactFormat
import com.droidrig.core.model.DocumentSpec
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal const val DOC_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
internal const val DRAW_NS = "http://schemas.openxmlformats.org/drawingml/2006/main"
internal const val PRES_NS = "http://schemas.openxmlformats.org/presentationml/2006/main"
internal const val SHEET_NS = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"

internal fun String.xml(): String = buildString {
    for (c in this@xml) when (c) {
        '&' -> append("&amp;")
        '<' -> append("&lt;")
        '>' -> append("&gt;")
        '"' -> append("&quot;")
        else -> if (c == '\n' || c == '\t' || c in ' '..'\uFFFD') append(c)
    }
}

object OfficeWriter {
    fun write(spec: DocumentSpec, output: OutputStream) {
        ZipOutputStream(output).use { zip ->
            val pkg = OfficePackage(zip)
            when (spec.format) {
                ArtifactFormat.DOCX -> pkg.word(spec)
                ArtifactFormat.XLSX -> pkg.excel(spec)
                ArtifactFormat.PPTX -> pkg.powerPoint(spec)
                else -> error("Unsupported Office format.")
            }
            pkg.finish()
        }
    }
}

internal class OfficePackage(private val zip: ZipOutputStream) {
    private val types = StringBuilder()

    fun part(path: String, type: String, xml: String) {
        types.append("""<Override PartName="/$path" ContentType="application/vnd.openxmlformats-officedocument.$type+xml"/>""")
        entry(path, xml)
    }

    fun relations(from: String, vararg targets: Pair<String, String>) {
        val name = if (from.isEmpty()) "_rels/.rels" else from.substringBeforeLast('/') + "/_rels/" + from.substringAfterLast('/') + ".rels"
        entry(name, buildString {
            append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
            targets.forEachIndexed { i, (kind, target) ->
                append("""<Relationship Id="rId${i + 1}" Type="$DOC_NS/$kind" Target="$target"/>""")
            }
            append("</Relationships>")
        })
    }

    private fun entry(path: String, xml: String) {
        zip.putNextEntry(ZipEntry(path))
        zip.write("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""".toByteArray())
        zip.write(xml.toByteArray())
        zip.closeEntry()
    }

    fun finish() = entry("[Content_Types].xml", """
        <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
          <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
          <Default Extension="xml" ContentType="application/xml"/>
          $types
        </Types>""".trimIndent())
}
