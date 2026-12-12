package com.droidrig.core.llm

import com.droidrig.core.model.LlmProvider
import com.droidrig.core.model.ProviderType

class ProviderRegistry(
    providers: List<LlmProvider>,
) {
    private val map: Map<ProviderType, LlmProvider> = buildMap {
        for (provider in providers) {
            for (type in provider.supportedTypes) {
                put(type, provider)
            }
        }
    }

    fun resolve(type: ProviderType): LlmProvider =
        map[type] ?: error("No LlmProvider registered for $type")
}
