package com.droidrig.core.agent

import com.droidrig.core.model.CatalogModel
import com.droidrig.core.model.ProviderType

/** Only account-visible, lower-cost families are eligible for subscription dictation. */
object DictationModels {
    private val choices = mapOf(
        ProviderType.OPENAI to listOf("gpt-6-luna", "gpt-5.6-luna", "gpt-5.4-mini", "gpt-6.1-terra"),
        ProviderType.CLAUDE to listOf("claude-haiku-5-5", "claude-haiku-4-5", "claude-haiku-4-5-20251001"),
        ProviderType.GEMINI to listOf(
            "gemini-2.5-flash-lite", "gemini-3.5-flash-lite", "gemini-flash-lite-latest",
            "gemini-3.8-flash", "gemini-3.6-flash", "gemini-flash-latest", "gemini-4-hydrogen",
        ),
    )

    private val tierSuffixes = listOf("-minimal", "-low", "")

    fun select(type: ProviderType, available: List<CatalogModel>): CatalogModel? {
        val candidates = available.filter { it.providerType == type }
        for (id in choices[type].orEmpty()) {
            if (!type.capabilities.usesTieredModelIds) {
                candidates.firstOrNull { it.id == id }?.let { return it }
                continue
            }
            // Account catalogs can use opaque backend IDs. Match a complete display name
            // and keep the exact account ID, including the lowest available thinking tier.
            for (suffix in tierSuffixes) {
                val key = id + suffix
                candidates.firstOrNull { it.id.equals(key, ignoreCase = true) }?.let { return it }
                candidates.firstOrNull {
                    !higherTier.containsMatchIn(it.id) && normalize(it.name) == key
                }?.let { return it }
            }
        }
        return null
    }

    private val higherTier = Regex("-(medium|high|xhigh|max)$", RegexOption.IGNORE_CASE)
    private val separators = Regex("[ ()-]+")
    private fun normalize(name: String) = name.lowercase().replace(separators, "-").trim('-')
}
