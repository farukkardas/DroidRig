package com.droidrig.core.auth

import com.droidrig.core.model.CatalogModel
import com.droidrig.core.model.OAuthTokenBundle
import com.droidrig.core.model.ProviderType
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

internal enum class SubscriptionModelList(
    private val type: ProviderType,
    private val path: String,
    private val collection: String,
    private val idField: String,
    private val headers: Map<String, String> = emptyMap(),
) {
    CHATGPT(ProviderType.OPENAI, "/models", "models", "slug") {
        override fun visible(item: JsonObject) = item.string("visibility") == "list"
    },
    CLAUDE(
        ProviderType.CLAUDE, "/v1/models?limit=100", "data", "id",
        mapOf("anthropic-version" to "2023-06-01", "anthropic-beta" to "oauth-2025-04-20"),
    );

    protected open fun visible(item: JsonObject): Boolean = true

    suspend fun fetch(client: HttpClient, token: OAuthTokenBundle): Result<List<CatalogModel>> {
        if (token.providerType != type) return Result.failure(IllegalArgumentException("Account mismatch"))
        return try {
            val response = client.get(type.defaultBaseUrl + path) {
                header(HttpHeaders.Authorization, "Bearer ${token.accessToken}")
                this@SubscriptionModelList.headers.forEach { (name, value) -> header(name, value) }
            }
            check(response.status.isSuccess()) { "Account model list returned HTTP ${response.status.value}" }
            Result.success(parse(Json.parseToJsonElement(response.bodyAsText()).jsonObject))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    fun parse(root: JsonObject): List<CatalogModel> {
        // Some OAuth grants return the standard Models API envelope. Only use
        // this shape when the curated list (including an empty one) is absent.
        if (this == CHATGPT && collection !in root) {
            return (root["data"] as? JsonArray).orEmpty().mapNotNull { element ->
                val item = element as? JsonObject ?: return@mapNotNull null
                if ("visibility" in item && !visible(item)) return@mapNotNull null
                val id = item.string("id")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                if (!chatFamily.matches(id) || nonChat.containsMatchIn(id)) return@mapNotNull null
                CatalogModel(id, item.string("display_name")?.takeIf(String::isNotBlank) ?: id, type)
            }.distinctBy { it.id }
        }
        val items = root[collection] as? JsonArray ?: return emptyList()
        return items.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            if (!visible(item)) return@mapNotNull null
            val id = item.string(idField)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            CatalogModel(id, item.string("display_name") ?: id, type)
        }.distinctBy { it.id }
    }

    private companion object {
        val chatFamily = Regex("(?:gpt-[0-9].*|o[0-9].*|chatgpt-[0-9].*|codex-.+)", RegexOption.IGNORE_CASE)
        val nonChat = Regex("-(?:audio|image|transcribe|realtime|tts|search|instruct)(?:-|$)", RegexOption.IGNORE_CASE)
    }
}

private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
