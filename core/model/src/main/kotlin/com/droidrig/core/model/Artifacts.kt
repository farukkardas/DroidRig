package com.droidrig.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ImageService(val label: String, val model: String) {
    GOOGLE("Google · Nano Banana 3", "gemini-nano-banana-3"),
    OPENAI("OpenAI · GPT Image 2.6 Flare", "gpt-image-2.6-flare"),
}

@Serializable
enum class ArtifactFormat(val mime: String) {
    PDF("application/pdf"),
    DOCX("application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    XLSX("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    PPTX("application/vnd.openxmlformats-officedocument.presentationml.presentation"),
    PNG("image/png"),
}

@Serializable
data class ChatArtifact(val id: String, val name: String, val format: ArtifactFormat, val sizeBytes: Long)

data class DocumentSpec(val title: String, val format: ArtifactFormat, val content: String) {
    init {
        require(format != ArtifactFormat.PNG)
        require(title.isNotBlank() && title.length <= 120)
        require(content.isNotBlank() && content.length <= 60_000)
    }
}

fun interface DocumentWriter {
    suspend fun create(document: DocumentSpec): ChatArtifact
}

/** One-based column names for Excel cell references (A through XFD). */
fun excelColumnName(index: Int): String {
    require(index in 1..16384)
    var column = index
    return buildString {
        while (column > 0) {
            column--
            append('A' + column % 26)
            column /= 26
        }
        reverse()
    }
}
