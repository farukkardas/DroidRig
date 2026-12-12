package com.droidrig.app.media

import com.droidrig.core.llm.OpenAiCompatibleProvider
import com.droidrig.core.model.ArtifactFormat
import com.droidrig.core.model.AuthMode
import com.droidrig.core.model.DocumentSpec
import com.droidrig.core.model.LlmMessage
import com.droidrig.core.model.LlmRequest
import com.droidrig.core.model.LlmRole
import com.droidrig.core.model.ModelProfile
import com.droidrig.core.model.OAuthTokenBundle
import com.droidrig.core.model.ProviderType
import com.droidrig.core.tools.office.OfficeWriter
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.content.TextContent
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ExcelReaderTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun read(bytes: ByteArray, check: () -> Unit = {}) =
        AttachmentReader.readWorkbook(
            bytes.inputStream(), temporary.root, "Sales.xlsx", ArtifactFormat.XLSX.mime, bytes.size.toLong(), check,
        )

    @Test fun spreadsheetIsDetectedEvenWithGenericMimeAndCsvStaysText() {
        assertTrue(AttachmentReader.isWorkbook("application/octet-stream", "DATA.XLSX"))
        assertTrue(AttachmentReader.isWorkbook("application/octet-stream", "DATA.xlsm"))
        assertTrue(AttachmentReader.isWorkbook(ArtifactFormat.XLSX.mime, "attachment"))
        assertFalse(AttachmentReader.isWorkbook("application/vnd.ms-excel", "Sales.CSV"))
    }

    @Test fun generatedExcelCellsAndPromptReachSubscriptionRequest() = runBlocking {
        val bytes = ByteArrayOutputStream()
        OfficeWriter.write(DocumentSpec("Sales", ArtifactFormat.XLSX, "Item\tCount\nApple\t42"), bytes)
        val attachment = read(bytes.toByteArray())
        assertFalse(attachment.partial)
        assertTrue(temporary.root.list().orEmpty().isEmpty())
        val provider = ProviderType.OPENAI
        val request = LlmRequest(
            profile = ModelProfile(
                "test", "Test", provider, "gpt-6.1-sol", "https://example.invalid", AuthMode.OAUTH_SUBSCRIPTION,
            ),
            apiKey = "",
            oauthToken = OAuthTokenBundle(provider, "fixture"),
            systemPrompt = "",
            messages = listOf(LlmMessage(LlmRole.USER, "Review this file", listOf(attachment))),
            tools = emptyList(),
        )
        var payload = ""
        HttpClient(MockEngine {
            payload = (it.body as TextContent).text
            respond("data: {\"type\":\"response.completed\"}\n\n")
        }).use { OpenAiCompatibleProvider(it).stream(request).toList() }
        val input = Json.parseToJsonElement(payload).jsonObject.getValue("input").jsonArray
        val content = input.single().jsonObject.getValue("content").jsonArray
        val file = content.first().jsonObject
        assertEquals("input_text", file.getValue("type").jsonPrimitive.content)
        val text = file.getValue("text").jsonPrimitive.content
        assertTrue(text.contains("Sales.xlsx"))
        assertTrue(text.contains("[Sheet: Sheet1]"))
        assertTrue(text.contains("A1=Item\tB1=Count\nA2=Apple\tB2=42"))
        assertEquals("Review this file", content.last().jsonObject.getValue("text").jsonPrimitive.content)
    }

    @Test fun readsRichStringsSparseCellsDatesPercentsAndCachedFormulas() {
        val result = read(makeFile("""
            <row r="4"><c r="C4" t="s"><v>0</v></c><c s="1"><v>45292</v></c>
            <c r="F4" s="2"><v>0.125</v></c><c t="b"><v>1</v></c></row>
            <row><c><f>SUM(A1:A4)</f><v>45</v></c><c><f>1+1</f></c></row>
        """))
        val text = result.textContent.orEmpty()
        assertTrue(text.contains("[Sheet: Sales & 東京]"))
        assertTrue(text.contains("C4=Café\tD4=2024-01-01\tF4=12.5%\tG4=TRUE"))
        assertTrue(text.contains("A5=45 (formula: =SUM(A1:A4))\tB5=formula: =1+1 (no cached value)"))
        assertTrue(text.contains("[Sheet: Summary]\nA1=Total"))
        assertFalse(result.partial)
    }

    @Test fun hiddenSheetsAreExcludedAndEmptyTypedCellsDoNotBecomeData() {
        val result = read(makeFile("""
            <row><c t="s"/><c t="b"/><c><v>7</v></c></row>
        """, hidden = true))
        val text = result.textContent.orEmpty()
        assertTrue(result.partial)
        assertFalse(text.contains("Summary"))
        assertFalse(text.contains("Total"))
        assertFalse(text.contains("FALSE"))
        assertTrue(text.contains("C1=7"))
    }

    @Test fun oversizedSheetIsMarkedAndStillLeavesRoomForLaterSheets() {
        val row = "<row><c t=\"inlineStr\"><is><t>" + "x".repeat(24_000) + "</t></is></c></row>"
        val result = read(makeFile(row.repeat(3)))
        val text = result.textContent.orEmpty()
        assertTrue(result.partial)
        assertTrue(text.length < 65_536)
        assertTrue(text.contains("Partial workbook"))
        assertTrue(text.contains("[Sheet: Summary]\nA1=Total"))
    }

    @Test fun unreadableOrUnsafeFilesFailAndCancellationCleansUp() {
        val unsafe = makeFile("", """<!DOCTYPE worksheet [<!ENTITY x "unsafe">]>""")
        for (data in listOf(unsafe, "invalid".toByteArray())) {
            val failure = assertThrows(AttachmentFailure::class.java) { read(data) }
            assertEquals(AttachmentProblem.WORKBOOK, failure.problem)
        }
        assertThrows(CancellationException::class.java) { read(makeFile("")) { throw CancellationException() } }
        assertTrue(temporary.root.list().orEmpty().isEmpty())
    }

    private fun makeFile(rows: String, prefix: String = "", hidden: Boolean = false): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            fun part(name: String, xml: String) {
                zip.putNextEntry(ZipEntry("xl/$name"))
                zip.write(xml.toByteArray())
                zip.closeEntry()
            }
            val rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
            part("_rels/workbook.xml.rels", """
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="r1" Type="$rel/worksheet" Target="/xl/worksheets/sheet42.xml"/>
                  <Relationship Id="r2" Type="$rel/worksheet" Target="worksheets/sheet2.xml"/>
                  <Relationship Id="r3" Type="$rel/sharedStrings" Target="sharedStrings.xml"/>
                  <Relationship Id="r4" Type="$rel/styles" Target="styles.xml"/>
                </Relationships>""")
            part("workbook.xml", """
                <workbook xmlns:r="$rel"><sheets>
                  <sheet name="Sales &amp; 東京" r:id="r1"/><sheet name="Summary" state="${if (hidden) "hidden" else "visible"}" r:id="r2"/>
                </sheets></workbook>""")
            part("sharedStrings.xml", "<sst><si><r><t>Caf</t></r><r><t>é</t></r></si></sst>")
            part("styles.xml", """
                <styleSheet><cellXfs><xf numFmtId="0"/><xf numFmtId="14"/><xf numFmtId="10"/></cellXfs></styleSheet>""")
            part("worksheets/sheet42.xml", "$prefix<worksheet><sheetData>$rows</sheetData></worksheet>")
            part("worksheets/sheet2.xml", """
                <worksheet><sheetData><row><c t="inlineStr"><is><t>Total</t></is></c></row></sheetData></worksheet>""")
        }
        return bytes.toByteArray()
    }
}
