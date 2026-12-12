package com.droidrig.app.ui.state

import com.droidrig.core.model.AuthMode
import com.droidrig.core.model.ModelProfile
import com.droidrig.core.model.ProviderType
import java.util.UUID

// The Add and onboarding forms share this persistent ID namespace. Selecting a
// catalog model in chat also creates a profile, but does not count as adding one.
private const val CUSTOM_PROFILE_PREFIX = "custom_"

internal fun newCustomProfile() = ModelProfile(
    id = CUSTOM_PROFILE_PREFIX + UUID.randomUUID().toString().take(8),
    name = "Custom Profile",
    providerType = ProviderType.CUSTOM_OPENAI,
    modelId = ProviderType.CUSTOM_OPENAI.defaultModelId,
    baseUrl = ProviderType.CUSTOM_OPENAI.defaultBaseUrl,
)

internal val MainUiState.userProfiles: List<ModelProfile>
    get() = profiles.filter { profile ->
        val type = profile.providerType
        when {
            type.capabilities.managedAgent -> false
            profile.id in configuredKeyIds -> true
            profile.authMode != AuthMode.API_KEY -> false
            else -> profile.id.startsWith(CUSTOM_PROFILE_PREFIX) ||
                profile.baseUrl.trimEnd('/') != type.defaultBaseUrl.trimEnd('/') ||
                profile.customHeaders.isNotEmpty()
        }
    }
