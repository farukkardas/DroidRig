package com.droidrig.core.agent.acp

import com.droidrig.core.model.CatalogModel
import com.droidrig.core.model.ProviderType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

internal fun JsonObject.string(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
internal fun JsonObject.objects(key: String) = (get(key) as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

data class AcpChoice(val value: String, val label: String)

/** Options are scoped to a live session and can change after every model switch. */
data class AcpCatalog(
    val models: List<CatalogModel>,
    val selectedId: String?,
    val modelConfigId: String?,
    val reasoning: List<AcpChoice>,
    val reasoningId: String?,
    val reasoningConfigId: String?,
) {
    companion object {
        fun parse(session: JsonObject): AcpCatalog {
            val options = session.objects("configOptions")
            val model = options.firstOrNull { it.string("id") == "model" || it.string("category") == "model" }
            val thinking = options.firstOrNull { it.string("category") == "thought_level" }
            val legacy = session["models"] as? JsonObject
            val names = mutableSetOf<String>()
            val choices = model?.choices() ?: legacy?.objects("availableModels").orEmpty().mapNotNull {
                val id = it.string("modelId") ?: return@mapNotNull null
                AcpChoice(id, it.string("name") ?: id)
            }
            val models = choices.distinctBy { it.value }.map {
                val label = if (names.add(it.label)) it.label else "${it.label} (${it.value})"
                CatalogModel(it.value, label, ProviderType.ANTIGRAVITY)
            }
            return AcpCatalog(
                models, model?.string("currentValue") ?: legacy?.string("currentModelId"),
                model?.string("id"), thinking?.choices().orEmpty(),
                thinking?.string("currentValue"), thinking?.string("id"),
            )
        }

        private fun JsonObject.choices(): List<AcpChoice> = objects("options")
            .flatMap { if ("value" in it) listOf(it) else it.objects("options") }
            .mapNotNull {
                val value = it.string("value") ?: return@mapNotNull null
                AcpChoice(value, it.string("name") ?: value)
            }.distinctBy { it.value }
    }
}
