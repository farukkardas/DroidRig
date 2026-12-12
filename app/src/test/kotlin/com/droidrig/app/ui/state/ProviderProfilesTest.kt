package com.droidrig.app.ui.state

import com.droidrig.core.model.AuthMode
import com.droidrig.core.model.ModelProfile
import com.droidrig.core.model.ProviderType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderProfilesTest {
    private fun preset(type: ProviderType, id: String = "default_" + type.name.lowercase()) =
        ModelProfile(id, type.displayName, type, type.defaultModelId, type.defaultBaseUrl)

    @Test fun hidesPresetsAndAutomaticSelectionsOnlyInSettings() {
        val profiles = listOf(
            preset(ProviderType.CUSTOM_OPENAI, "default_custom"),
            preset(ProviderType.CLAUDE).copy(authMode = AuthMode.OAUTH_SUBSCRIPTION),
            preset(ProviderType.DEEPSEEK),
            preset(ProviderType.OLLAMA, "picker-selection"),
            preset(ProviderType.ANTIGRAVITY, "managed_antigravity"),
        )
        val state = MainUiState(profiles = profiles)
        assertTrue(state.userProfiles.isEmpty())
        assertEquals(profiles.first(), state.preferredProfile(ProviderType.CUSTOM_OPENAI))
    }

    @Test fun keepsConfiguredPresetsAndExplicitLocalProfiles() {
        val keyed = preset(ProviderType.DEEPSEEK)
        val local = newCustomProfile().copy(providerType = ProviderType.OLLAMA,
            baseUrl = ProviderType.OLLAMA.defaultBaseUrl)
        val edited = preset(ProviderType.CUSTOM_OPENAI, "default_custom")
            .copy(baseUrl = "http://localhost:8080/v1")
        val state = MainUiState(
            profiles = listOf(keyed, preset(ProviderType.OPENROUTER), local, edited),
            configuredKeyIds = setOf(keyed.id),
        )
        assertEquals(listOf(keyed, local, edited), state.userProfiles)
        assertEquals(listOf(local, edited), state.copy(configuredKeyIds = emptySet()).userProfiles)
    }
}
