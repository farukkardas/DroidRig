package com.droidrig.core.auth

import com.droidrig.core.model.AppClock
import com.droidrig.core.model.AppDispatchers
import com.droidrig.core.model.OAuthTokenBundle
import com.droidrig.core.model.ProviderType
import com.droidrig.core.model.SecretStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OAuthAccountManagerTest {
    @Test
    fun `only matching subscription credentials can be restored`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dispatchers = object : AppDispatchers {
            override val io = dispatcher
            override val main = dispatcher
            override val default = dispatcher
        }
        val clock = object : AppClock { override fun nowEpochMillis() = 100L }
        val account = OAuthTokenBundle(ProviderType.OPENAI, "fixture", expiresAtMillis = 100_000L)
        val store = object : SecretStore {
            override suspend fun getSecret(key: String): String? = when (key) {
                "oauth_bundle_openai", "oauth_bundle_claude" -> Json.encodeToString(account)
                "oauth_bundle_deepseek" -> error("No subscription storage for API key providers")
                else -> null
            }
            override suspend fun saveSecret(key: String, value: String) = Unit
            override suspend fun deleteSecret(key: String) = Unit
            override suspend fun allSecretValues() = emptyList<String>()
        }
        HttpClient(OkHttp).use { client ->
            val manager = OAuthAccountManager(
                store,
                GoogleGeminiOAuthClient(client, clock, Json),
                OpenAiOAuthClient(client, dispatchers, clock, Json),
                ClaudeOAuthClient(client, clock, Json),
                clock,
            )
            assertTrue(manager.signInWithLoopback(ProviderType.GEMINI) { error("Unexpected browser launch") }.isFailure)
            manager.loadSavedAccounts()
            assertEquals(mapOf(ProviderType.OPENAI to account), manager.accounts.value)
            assertEquals(account, manager.getValidToken(ProviderType.OPENAI).getOrThrow())
            assertTrue(manager.getValidToken(ProviderType.CLAUDE).isFailure)
            assertTrue(manager.getValidToken(ProviderType.DEEPSEEK).isFailure)
        }
    }
}
