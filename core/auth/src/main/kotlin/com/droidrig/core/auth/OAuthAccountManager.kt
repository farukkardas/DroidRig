package com.droidrig.core.auth

import com.droidrig.core.model.AppClock
import com.droidrig.core.model.CatalogModel
import com.droidrig.core.model.ManualOAuthChallenge
import com.droidrig.core.model.OAuthTokenBundle
import com.droidrig.core.model.ProviderType
import com.droidrig.core.model.SecretStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class OAuthAccountManager(
    private val secretStore: SecretStore,
    private val geminiClient: GoogleGeminiOAuthClient,
    private val openAiClient: OpenAiOAuthClient,
    private val claudeClient: ClaudeOAuthClient,
    private val clock: AppClock,
    private val json: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true },
    private val googleIdentity: GoogleAccountIdentity? = null,
) {
    private val mutex = Mutex()
    private val _accounts = MutableStateFlow<Map<ProviderType, OAuthTokenBundle>>(emptyMap())
    val accounts: StateFlow<Map<ProviderType, OAuthTokenBundle>> = _accounts.asStateFlow()

    suspend fun loadSavedAccounts() {
        mutex.withLock {
            val loaded = mutableMapOf<ProviderType, OAuthTokenBundle>()
            for (type in SUPPORTED_PROVIDERS) {
                val raw = secretStore.getSecret(storageKey(type)) ?: continue
                try {
                    val bundle = decodeAccount(raw)
                    if (bundle.providerType != type) continue
                    loaded[type] = bundle
                } catch (_: Exception) {
                    // Ignore corrupted entries
                }
            }
            _accounts.value = loaded.toMap()
        }
    }

    suspend fun signInWithLoopback(
        providerType: ProviderType,
        openBrowser: suspend (String) -> Unit,
    ): Result<OAuthTokenBundle> {
        val result = when (providerType) {
            ProviderType.GEMINI -> googleIdentity?.signIn()
                ?: Result.failure(IllegalStateException("Google sign-in is unavailable on this device."))
            ProviderType.OPENAI -> {
                val hostId = getOrCreateOpenAiHostId()
                val existingClientId = _accounts.value[ProviderType.OPENAI]?.clientId
                openAiClient.signIn(existingClientId, hostId, openBrowser)
            }
            else -> Result.failure(IllegalArgumentException("Loopback sign-in not supported for $providerType"))
        }

        result.onSuccess { bundle -> saveBundle(bundle) }
        return result
    }

    fun beginManualSignIn(providerType: ProviderType): ManualOAuthChallenge {
        require(providerType == ProviderType.CLAUDE) { "Manual OAuth only used for Claude" }
        return claudeClient.beginChallenge()
    }

    suspend fun completeManualSignIn(
        challenge: ManualOAuthChallenge,
        pastedCode: String,
    ): Result<OAuthTokenBundle> {
        val result = claudeClient.completeChallenge(challenge, pastedCode)
        result.onSuccess { bundle -> saveBundle(bundle) }
        return result
    }

    suspend fun getValidToken(providerType: ProviderType): Result<OAuthTokenBundle> = mutex.withLock {
        if (!providerType.capabilities.supportsOAuth) {
            return Result.failure(IllegalArgumentException("Sign-in is unavailable for ${providerType.displayName}."))
        }
        val existing = _accounts.value[providerType]
            ?: run {
                val raw = secretStore.getSecret(storageKey(providerType))
                    ?: return Result.failure(IllegalStateException("No ${providerType.displayName} account connected. Sign in under Settings > Providers."))
                try {
                    decodeAccount(raw)
                } catch (e: Exception) {
                    return Result.failure(IllegalStateException("Saved credentials invalid. Please sign in again."))
                }
            }

        if (existing.providerType != providerType) {
            return Result.failure(IllegalStateException("Saved account does not match the provider."))
        }
        if (existing.identityOnly) {
            return Result.failure(IllegalStateException("Configure Gemini model access in Settings."))
        }
        val now = clock.nowEpochMillis()
        if (existing.expiresAtMillis > now + 60_000L && existing.accessToken.isNotBlank()) {
            if (providerType == ProviderType.GEMINI && existing.projectId.isNullOrBlank()) {
                val resolved = geminiClient.ensureProjectResolved(existing)
                if (resolved != existing) {
                    secretStore.saveSecret(storageKey(providerType), json.encodeToString(resolved))
                    _accounts.value = _accounts.value + (providerType to resolved)
                }
                return Result.success(resolved)
            }
            return Result.success(existing)
        }

        val refreshed = try {
            when (providerType) {
                ProviderType.GEMINI -> geminiClient.refresh(existing, secretStore.getSecret(GOOGLE_CLIENT_SECRET_KEY))
                ProviderType.OPENAI -> openAiClient.refresh(existing)
                ProviderType.CLAUDE -> claudeClient.refresh(existing)
                else -> Result.failure(IllegalStateException("OAuth refresh unsupported for $providerType"))
            }
        } catch (ce: CancellationException) {
            throw ce
        }

        refreshed.onSuccess { updated ->
            secretStore.saveSecret(storageKey(providerType), json.encodeToString(updated))
            _accounts.value = _accounts.value + (providerType to updated)
        }
        return refreshed
    }

    private val modelSources = mapOf(
        ProviderType.GEMINI to geminiClient::fetchAvailableModels,
        ProviderType.OPENAI to openAiClient::fetchAvailableModels,
        ProviderType.CLAUDE to claudeClient::fetchAvailableModels,
    )

    suspend fun fetchAccountModels(type: ProviderType): Result<List<CatalogModel>> {
        val source = modelSources[type] ?: return Result.failure(IllegalArgumentException("No account catalog"))
        val token = getValidToken(type).getOrElse { return Result.failure(it) }
        return source(token)
    }

    suspend fun signOut(providerType: ProviderType) {
        mutex.withLock {
            _accounts.value[providerType]?.takeIf { it.identityOnly }?.let { googleIdentity?.clear(it) }
            secretStore.deleteSecret(storageKey(providerType))
            if (providerType == ProviderType.GEMINI) secretStore.deleteSecret(GOOGLE_CLIENT_SECRET_KEY)
            _accounts.value = _accounts.value - providerType
        }
    }

    private fun decodeAccount(raw: String): OAuthTokenBundle {
        val bundle = json.decodeFromString<OAuthTokenBundle>(raw)
        // Previously saved Android accounts lack the credentials of a project-backed session.
        if (bundle.providerType == ProviderType.GEMINI && bundle.clientId.isNullOrBlank() &&
            bundle.refreshToken.isNullOrBlank() && bundle.projectId.isNullOrBlank()
        ) return bundle.copy(identityOnly = true)
        return bundle
    }

    private suspend fun saveBundle(bundle: OAuthTokenBundle) {
        mutex.withLock {
            if (bundle.identityOnly) secretStore.deleteSecret(GOOGLE_CLIENT_SECRET_KEY)
            secretStore.saveSecret(storageKey(bundle.providerType), json.encodeToString(bundle))
            _accounts.value = _accounts.value + (bundle.providerType to bundle)
        }
    }

    private suspend fun getOrCreateOpenAiHostId(): String {
        val existing = secretStore.getSecret(OPENAI_HOST_ID_KEY)
        if (!existing.isNullOrBlank()) return existing
        val created = OpenAiOAuthClient.newHostId()
        secretStore.saveSecret(OPENAI_HOST_ID_KEY, created)
        return created
    }

    companion object {
        private val SUPPORTED_PROVIDERS = ProviderType.entries.filter { it.capabilities.supportsOAuth }
        private const val GOOGLE_CLIENT_SECRET_KEY = "oauth_google_client_secret"
        private const val OPENAI_HOST_ID_KEY = "oauth_openai_host_id"
        private fun storageKey(type: ProviderType): String = "oauth_bundle_${type.name.lowercase()}"
    }
}
