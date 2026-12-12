package com.droidrig.app.artifacts

import android.graphics.BitmapFactory
import com.droidrig.core.agent.SecretRedactor
import com.droidrig.core.data.SettingsRepository
import com.droidrig.core.model.*
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

internal val ImageService.keyRef get() = "image_service_$name"

class ImageGeneration @Inject constructor(
    private val api: ImageApi,
    private val settings: SettingsRepository,
    private val secrets: SecretStore,
    private val redactor: SecretRedactor,
    private val files: ArtifactFiles,
    private val dispatchers: AppDispatchers,
    private val json: Json,
) {
    fun tools(service: ImageService?): List<ImageGenerationTool> =
        if (service == null) emptyList() else listOf(GenerateImageTool(service, json) { prompt ->
            generate(service, prompt)
        })

    private suspend fun generate(service: ImageService, prompt: String): ToolExecutionOutput {
        if (settings.settings.first().imageService != service) return failure("Image settings changed. Stop here.")
        val key = secrets.getSecret(service.keyRef)?.takeIf(String::isNotBlank)
            ?: return failure("Missing image API key in Agent settings.")
        if (redactor.redact(prompt, secrets.allSecretValues()) != prompt) {
            return failure("Private credentials detected. The prompt was not sent.")
        }
        return withContext(dispatchers.io) {
            when (val response = api.generate(service, key, prompt)) {
                is ImageResponse.Content -> store(response.bytes)
                is ImageResponse.Rejected -> failure("Image service returned HTTP ${response.code}. Check the API key, quota and model access.")
                ImageResponse.Unavailable -> failure("Image service timed out or could not be reached.")
                ImageResponse.Invalid -> failure("No final image returned. The service may have declined this request.")
            }
        }
    }

    private suspend fun store(bytes: ByteArray): ToolExecutionOutput {
        val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, info)
        if (info.outWidth !in 1..4096 || info.outHeight !in 1..4096 ||
            info.outWidth.toLong() * info.outHeight > 4_194_304) return failure("Unsupported image dimensions.")
        val image = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return failure("Invalid image.")
        return try {
            val file = files.saveImage("Image", image)
            ToolExecutionOutput("Created a ${image.width} × ${image.height} PNG. The image and Save button are in chat.", artifact = file)
        } finally {
            image.recycle()
        }
    }
}

private fun failure(message: String) = ToolExecutionOutput("$message Do not retry automatically.", isError = true)

internal class GenerateImageTool(
    private val service: ImageService,
    private val json: Json,
    private val generate: suspend (String) -> ToolExecutionOutput,
) : ImageGenerationTool {
    override val definition = ToolDefinition(
        "generate_image",
        "Create one image with ${service.label} and attach it in chat. Use only for user-requested images. " +
            "Write a self-contained visual prompt up to 2500 characters without private data. Requires approval. Never retry automatically.",
        buildJsonObject {
            put("type", "object")
            putJsonObject("properties") { putJsonObject("prompt") { put("type", "string") } }
            putJsonArray("required") { add("prompt") }
            put("additionalProperties", false)
        },
    )

    override fun prompt(argumentsJson: String): String? = try {
        json.parseToJsonElement(argumentsJson).jsonObject["prompt"]?.jsonPrimitive?.takeIf { it.isString }
            ?.content?.trim()?.takeIf { it.length in 1..2500 }
    } catch (_: IllegalArgumentException) {
        null
    }

    override fun inspectCommandSummary(argumentsJson: String) = "${service.label} · 1K"
    override fun assessBaseRisk(argumentsJson: String) = RiskAssessment(
        RiskTier.TIER_1_MUTATING, emptyList(), inspectCommandSummary(argumentsJson), alwaysAsk = true,
    )
    override suspend fun execute(argumentsJson: String): ToolExecutionOutput {
        val text = prompt(argumentsJson) ?: return failure("Provide a prompt of 1 to 2500 characters.")
        return generate(text)
    }
}
