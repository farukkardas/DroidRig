package com.droidrig.core.tools

import com.droidrig.core.model.*
import kotlinx.serialization.json.*

class CreateDocumentTool(private val writer: DocumentWriter, private val json: Json) : UnprivilegedTool {
    override val definition = ToolDefinition(
        name = "create_document",
        description = """Create a real downloadable PDF, Word (docx), Excel (xlsx) or PowerPoint (pptx) file in chat.
            |Provide a title without extension (up to 120 characters) and full content in the user's language.
            |PDF/Word: plain paragraphs, optional # headings. Excel: tab-separated columns, one row per line,
            |header first, decimal point for numbers, no formulas. PowerPoint: separate slides with a line
            |containing only ---, first line of each slide is its heading, then up to 8 short lines.
            |Include all data. Never claim a file exists until the tool succeeds.""".trimMargin(),
        parametersSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("format") {
                    put("type", "string")
                    putJsonArray("enum") { ArtifactFormat.entries.filterNot { it == ArtifactFormat.PNG }.forEach { add(it.name.lowercase()) } }
                }
                putJsonObject("title") { put("type", "string") }
                putJsonObject("content") { put("type", "string") }
            }
            putJsonArray("required") { add("format"); add("title"); add("content") }
            put("additionalProperties", false)
        },
    )

    private fun parse(raw: String): DocumentSpec? = try {
        require(raw.length <= 250_000)
        val obj = json.parseToJsonElement(raw).jsonObject
        DocumentSpec(
            obj.getValue("title").jsonPrimitive.content.trim(),
            ArtifactFormat.valueOf(obj.getValue("format").jsonPrimitive.content.uppercase()),
            obj.getValue("content").jsonPrimitive.content.replace("\r\n", "\n").replace('\r', '\n'),
        )
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: NoSuchElementException) {
        null
    }

    override fun inspectCommandSummary(argumentsJson: String) =
        parse(argumentsJson)?.let { "Create ${it.format} · ${it.content.length} characters" } ?: "Create document"

    override fun assessBaseRisk(argumentsJson: String) = RiskAssessment(
        RiskTier.TIER_1_MUTATING, listOf("Create a new private file in this chat."), inspectCommandSummary(argumentsJson),
    )

    override suspend fun execute(argumentsJson: String): ToolExecutionOutput {
        val document = parse(argumentsJson)
            ?: return ToolExecutionOutput("Provide format, title and content (up to 60,000 characters).", isError = true)
        val file = writer.create(document)
        return ToolExecutionOutput("Created ${file.format} in chat. The user can save it from the file card.", artifact = file)
    }
}
