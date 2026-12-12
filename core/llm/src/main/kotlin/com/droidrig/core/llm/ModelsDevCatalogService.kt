package com.droidrig.core.llm

import com.droidrig.core.model.CatalogModel
import com.droidrig.core.model.ModelCatalogService
import com.droidrig.core.model.ProviderType
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

class ModelsDevCatalogService(
    private val httpClient: HttpClient,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : ModelCatalogService {
    override fun fallbackModels(providerType: ProviderType) = bundledModels(providerType).withSupportedAliases()

    override suspend fun fetchCatalog(): Result<Map<ProviderType, List<CatalogModel>>> {
        return try {
            val body = withTimeoutOrNull(30_000L) {
                val response = httpClient.get("https://models.dev/api.json")
                check(response.status.isSuccess()) { "Catalog HTTP ${response.status.value}" }
                response.bodyAsText()
            } ?: return Result.failure(IllegalStateException("Catalog request timed out"))
            val root = json.parseToJsonElement(body).jsonObject
            val catalog = ProviderType.entries.filter { it.modelsDevKey != null }
                .associateWith { parseProviderModels(root, it) }
                .filterValues { it.isNotEmpty() }
            check(catalog.isNotEmpty()) { "No compatible models in catalog" }
            Result.success(catalog)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    internal fun parseProviderModels(root: JsonObject, providerType: ProviderType): List<CatalogModel> {
        val key = providerType.modelsDevKey ?: return emptyList()
        val models = (root[key] as? JsonObject)?.get("models") as? JsonObject ?: return emptyList()
        return models.entries.mapNotNull { (id, elem) ->
            val model = elem as? JsonObject ?: return@mapNotNull null
            if (id.isBlank() || model.string("status") == "deprecated") return@mapNotNull null
            if ((model["tool_call"] as? JsonPrimitive)?.booleanOrNull != true) return@mapNotNull null
            val output = (model["modalities"] as? JsonObject)?.get("output") as? JsonArray
            if (output != null && JsonPrimitive("text") !in output) return@mapNotNull null
            if (unsupportedIds.containsMatchIn(id)) return@mapNotNull null

            // Zen also lists models requiring separate Google, Messages or Responses endpoints.
            val sdk = (model["provider"] as? JsonObject)?.string("npm")
            if (providerType == ProviderType.OPENCODE && sdk != null && sdk != "@ai-sdk/openai-compatible") {
                return@mapNotNull null
            }
            CatalogModel(id, model.string("name") ?: id, providerType, model.string("release_date").orEmpty())
        }.sortedWith(compareByDescending<CatalogModel> { it.releaseDate }.thenBy { it.id }).withSupportedAliases()
    }

    private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

    private val unsupportedIds = Regex("healthcare|-image|-legal|^deep-research-|-live-preview|safeguard", RegexOption.IGNORE_CASE)
}
