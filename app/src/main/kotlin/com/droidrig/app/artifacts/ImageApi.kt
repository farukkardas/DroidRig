package com.droidrig.app.artifacts

import com.droidrig.core.model.ImageService
import io.ktor.client.HttpClient
import io.ktor.client.request.*
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.utils.io.readRemaining
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.readByteArray
import kotlinx.serialization.json.*

/** The chat provider and model cannot select a URL, credential, price tier or number of images. */
class ImageApi(private val client: HttpClient, private val json: Json) {
    private val adapters = listOf(GoogleImages, OpenAiImages).associateBy { it.service }

    suspend fun generate(service: ImageService, key: String, prompt: String): ImageResponse {
        val adapter = adapters.getValue(service)
        return try {
            withTimeoutOrNull(180_000L) {
                client.preparePost(adapter.url) {
                    contentType(ContentType.Application.Json)
                    adapter.authorize(this, key)
                    setBody(adapter.request(prompt).toString())
                }.execute { response ->
                    if (!response.status.isSuccess()) return@execute ImageResponse.Rejected(response.status.value)
                    val limit = 16L * 1024 * 1024
                    val body = response.bodyAsChannel().readRemaining(limit + 1L).readByteArray()
                    if (body.size > limit) return@execute ImageResponse.Invalid
                    val data = json.parseToJsonElement(body.decodeToString()).jsonObject
                    val encoded = adapter.image(data) ?: return@execute ImageResponse.Invalid
                    ImageResponse.Content(Base64.getDecoder().decode(encoded))
                }
            } ?: ImageResponse.Unavailable
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IllegalArgumentException) {
            ImageResponse.Invalid
        } catch (_: Exception) {
            ImageResponse.Unavailable
        }
    }
}

sealed interface ImageResponse {
    class Content(val bytes: ByteArray) : ImageResponse
    data class Rejected(val code: Int) : ImageResponse
    data object Invalid : ImageResponse
    data object Unavailable : ImageResponse
}

private interface ImageAdapter {
    val service: ImageService
    val url: String
    fun authorize(builder: HttpRequestBuilder, key: String)
    fun request(prompt: String): JsonObject
    fun image(data: JsonObject): String?
}

private object GoogleImages : ImageAdapter {
    override val service = ImageService.GOOGLE
    override val url = "https://generativelanguage.googleapis.com/v1/models/${service.model}:generateContent"
    override fun authorize(builder: HttpRequestBuilder, key: String) {
        builder.header("x-goog-api-key", key)
    }
    override fun request(prompt: String) = buildJsonObject {
        putJsonArray("contents") {
            addJsonObject { putJsonArray("parts") { addJsonObject { put("text", prompt) } } }
        }
        putJsonObject("generationConfig") {
            putJsonArray("responseModalities") { add("TEXT"); add("IMAGE") }
            putJsonObject("imageConfig") { put("imageSize", "1K") }
        }
    }
    override fun image(data: JsonObject): String? {
        val candidate = data["candidates"]?.jsonArray?.firstOrNull()?.jsonObject ?: return null
        val parts = candidate["content"]?.jsonObject?.get("parts")?.jsonArray ?: return null
        return parts.firstNotNullOfOrNull { element ->
            val part = element.jsonObject
            if (part["thought"]?.jsonPrimitive?.booleanOrNull == true) return@firstNotNullOfOrNull null
            val inline = (part["inlineData"] ?: part["inline_data"])?.jsonObject
            inline?.get("data")?.jsonPrimitive?.contentOrNull
        }
    }
}

private object OpenAiImages : ImageAdapter {
    override val service = ImageService.OPENAI
    override val url = "https://api.openai.com/v1/images/generations"
    override fun authorize(builder: HttpRequestBuilder, key: String) { builder.bearerAuth(key) }
    override fun request(prompt: String) = buildJsonObject {
        put("model", service.model)
        put("prompt", prompt)
        put("size", "1024x1024")
        put("quality", "low")
        put("output_format", "png")
        put("n", 1)
    }
    override fun image(data: JsonObject) =
        data["data"]?.jsonArray?.firstOrNull()?.jsonObject?.get("b64_json")?.jsonPrimitive?.contentOrNull
}
