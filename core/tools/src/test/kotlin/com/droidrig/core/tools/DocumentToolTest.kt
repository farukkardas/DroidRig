package com.droidrig.core.tools

import com.droidrig.core.model.*
import com.droidrig.core.tools.office.OfficeWriter
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class DocumentToolTest {
    private fun parts(format: ArtifactFormat, content: String): Map<String, String> {
        val bytes = ByteArrayOutputStream()
        OfficeWriter.write(DocumentSpec("Nota & 東京", format, content), bytes)
        val parts = mutableMapOf<String, String>()
        ZipInputStream(bytes.toByteArray().inputStream()).use { zip ->
            while (true) {
                val name = zip.nextEntry?.name ?: break
                val data = zip.readBytes()
                DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
                    .newDocumentBuilder().parse(data.inputStream())
                parts[name] = data.decodeToString()
            }
        }
        assertTrue(parts.keys.containsAll(listOf("[Content_Types].xml", "_rels/.rels")))
        return parts
    }

    @Test fun producesUnicodeDocumentsAndMultipleEditableSlides() {
        val word = parts(ArtifactFormat.DOCX, "مرحبا & <1>\u0002🚀").getValue("word/document.xml")
        assertTrue(word.contains("مرحبا &amp; &lt;1&gt;🚀"))
        assertTrue(word.contains("<w:bidi/>"))
        val slides = parts(ArtifactFormat.PPTX, "Welcome\nOne\n---\nRésumé\nTokyo & 東京")
        assertTrue(slides.getValue("ppt/slides/slide2.xml").contains("Tokyo &amp; 東京"))
        assertTrue(slides.containsKey("ppt/slides/_rels/slide2.xml.rels"))
        assertTrue(slides.getValue("ppt/_rels/presentation.xml.rels").contains("slides/slide2.xml"))
    }

    @Test fun spreadsheetKeepsNumericValuesAndNeverExecutesInput() {
        val workbook = parts(ArtifactFormat.XLSX, "Name\tCode\tCost\n=1+2\t004\t-42.5")
        val sheet = workbook.getValue("xl/worksheets/sheet1.xml")
        val strings = workbook.getValue("xl/sharedStrings.xml")
        assertTrue(strings.contains(">=1+2</t>"))
        assertTrue(strings.contains(">004</t>"))
        assertTrue(sheet.contains("<v>-42.5</v>"))
        assertFalse(sheet.contains("<f>"))
    }

    @Test fun spreadsheetDeclaresUsedRangeAndEveryCellForMobileViewers() {
        val input = (0..50).joinToString("\n") { i -> "Row\t$i\t004\tA & B\t東京\t \t\tÅ" }
        val workbook = parts(ArtifactFormat.XLSX, input)
        val sheet = workbook.getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheet.contains("""<dimension ref="A1:H51"/>"""))
        val cells = Regex("""<c r="([A-Z]+[0-9]+)"""").findAll(sheet).map { it.groupValues[1] }.toList()
        assertEquals((1..51).flatMap { row -> ('A'..'H').map { col -> "$col$row" } }, cells)
        assertTrue(sheet.contains("""<c r="B51" t="n"><v>50</v></c>"""))
        assertTrue(workbook.getValue("xl/_rels/workbook.xml.rels").contains("""Target="sharedStrings.xml""""))
        assertTrue(workbook.getValue("[Content_Types].xml").contains("spreadsheetml.sharedStrings+xml"))
        val strings = workbook.getValue("xl/sharedStrings.xml")
        assertTrue(strings.contains("""count="358" uniqueCount="8""""))
        assertTrue(strings.contains("A &amp; B"))
        assertTrue(strings.contains("東京"))
    }

    @Test fun multiLetterColumnsAndSparseRowsKeepTheirPositions() {
        val sheet = parts(ArtifactFormat.XLSX, "A\n" + "\t".repeat(26) + "x")
            .getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheet.contains("""<dimension ref="A1:AA2"/>"""))
        assertTrue(sheet.contains("""<c r="AA2" t="s""""))
        assertEquals("XFD", excelColumnName(16384))
    }

    @Test fun validatesBeforeWritingAndReturnsAnArtifactInsteadOfBytes() = runTest {
        var writes = 0
        val tool = CreateDocumentTool(DocumentWriter {
            writes++
            ChatArtifact("id", "example.pdf", it.format, 12L)
        }, Json)
        for (invalid in listOf("{}", "[]", """{"title":"x","format":"exe","content":"a"}""")) {
            assertTrue(tool.execute(invalid).isError)
        }
        val args = """{"title":"résumé","format":"pdf","content":"private document body"}"""
        assertEquals(RiskTier.TIER_1_MUTATING, tool.assessBaseRisk(args).tier)
        assertFalse(tool.inspectCommandSummary(args).contains("private"))
        assertEquals("example.pdf", tool.execute(args).artifact?.name)
        assertEquals(1, writes)
    }
}
