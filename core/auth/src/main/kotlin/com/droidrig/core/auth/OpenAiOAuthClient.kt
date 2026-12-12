package com.droidrig.core.auth

import com.droidrig.core.model.AppClock
import com.droidrig.core.model.AppDispatchers
import com.droidrig.core.model.OAuthTokenBundle
import com.droidrig.core.model.ProviderType
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Parameters
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.util.UUID

/**
 * ChatGPT OAuth PKCE client using dynamic agent registration.
 */
class OpenAiOAuthClient(
    private val httpClient: HttpClient,
    private val dispatchers: AppDispatchers,
    private val clock: AppClock,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    suspend fun signIn(
        existingClientId: String?,
        hostId: String,
        openBrowser: suspend (String) -> Unit,
    ): Result<OAuthTokenBundle> {
        val state = PkceUtils.generateRandomToken(24)
        val nonce = PkceUtils.generateRandomToken(24)
        val verifier = PkceUtils.generateRandomToken(48)
        val challenge = PkceUtils.generateS256Challenge(verifier)

        return try {
            LoopbackCallbackServer("/callback", dispatchers).use { server ->
                val authUrl = buildString {
                    append(AUTHORIZE_URL)
                    append("?client_id=").append(PkceUtils.urlEncode(existingClientId ?: DYNAMIC_CLIENT))
                    append("&ext_agent_host_id=").append(PkceUtils.urlEncode(hostId))
                    append("&response_type=code")
                    append("&redirect_uri=").append(PkceUtils.urlEncode(server.redirectUri))
                    append("&scope=").append(PkceUtils.urlEncode(SCOPES))
                    append("&resource=").append(PkceUtils.urlEncode(RESOURCE))
                    append("&state=").append(PkceUtils.urlEncode(state))
                    append("&nonce=").append(PkceUtils.urlEncode(nonce))
                    append("&code_challenge=").append(PkceUtils.urlEncode(challenge))
                    append("&code_challenge_method=S256")
                    if (existingClientId == null) {
                        append("&agent_name_hint=").append(PkceUtils.urlEncode("DroidRig"))
                    }
                }

                openBrowser(authUrl)
                val callback = server.awaitCallback()
                if (callback.error != null) {
                    return Result.failure(IllegalStateException("ChatGPT sign-in failed: ${callback.error}"))
                }
                if (callback.state != state || callback.code.isNullOrBlank()) {
                    return Result.failure(IllegalStateException("ChatGPT sign-in state mismatch or missing code."))
                }
                val issuedClientId = callback.params["client_id"]
                    ?.takeIf { it.isNotBlank() && it != DYNAMIC_CLIENT }
                    ?: existingClientId
                    ?: return Result.failure(IllegalStateException("ChatGPT did not return an agent client_id."))

                var response = httpClient.submitForm(
                    url = TOKEN_URL,
                    formParameters = Parameters.build {
                        append("grant_type", "authorization_code")
                        append("client_id", issuedClientId)
                        append("code", callback.code)
                        append("code_verifier", verifier)
                        append("redirect_uri", server.redirectUri)
                        append("resource", RESOURCE)
                    },
                )
                for (attempt in 1..2) {
                    if (response.status.isSuccess()) break
                    delay(700L * attempt)
                }
                val body = response.bodyAsText()
                if (!response.status.isSuccess()) {
                    return Result.failure(IllegalStateException("ChatGPT token exchange failed (${response.status.value}): ${body.take(300)}"))
                }

                val obj = json.parseToJsonElement(body).jsonObject
                val access = obj["access_token"]?.jsonPrimitive?.contentOrNull
                    ?: return Result.failure(IllegalStateException("Missing access_token in ChatGPT response"))
                val refresh = obj["refresh_token"]?.jsonPrimitive?.contentOrNull
                val expiresIn = obj["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600L
                val email = obj["id_token"]?.jsonPrimitive?.contentOrNull?.let(::extractEmailFromJwt)

                Result.success(
                    OAuthTokenBundle(
                        providerType = ProviderType.OPENAI,
                        accessToken = access,
                        refreshToken = refresh,
                        expiresAtMillis = clock.nowEpochMillis() + (expiresIn * 1000L),
                        accountEmail = email,
                        clientId = issuedClientId,
                    )
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun refresh(existing: OAuthTokenBundle): Result<OAuthTokenBundle> {
        val refreshToken = existing.refreshToken
            ?: return Result.failure(IllegalStateException("Missing ChatGPT refresh token. Please sign in again."))
        val clientId = existing.clientId
            ?: return Result.failure(IllegalStateException("Missing ChatGPT client registration. Please sign in again."))

        return try {
            val response = httpClient.submitForm(
                url = TOKEN_URL,
                formParameters = Parameters.build {
                    append("grant_type", "refresh_token")
                    append("client_id", clientId)
                    append("refresh_token", refreshToken)
                    append("resource", RESOURCE)
                },
            )
            val body = response.bodyAsText()
            if (!response.status.isSuccess()) {
                return Result.failure(IllegalStateException("ChatGPT token refresh failed (${response.status.value}): ${body.take(300)}"))
            }
            val obj = json.parseToJsonElement(body).jsonObject
            val access = obj["access_token"]?.jsonPrimitive?.contentOrNull
                ?: return Result.failure(IllegalStateException("Missing access_token in refresh response"))
            val expiresIn = obj["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600L
            val email = obj["id_token"]?.jsonPrimitive?.contentOrNull?.let(::extractEmailFromJwt) ?: existing.accountEmail

            Result.success(
                existing.copy(
                    accessToken = access,
                    refreshToken = obj["refresh_token"]?.jsonPrimitive?.contentOrNull ?: refreshToken,
                    expiresAtMillis = clock.nowEpochMillis() + (expiresIn * 1000L),
                    accountEmail = email,
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun extractEmailFromJwt(jwt: String): String? {
        val payload = PkceUtils.decodeJwtPayload(jwt) ?: return null
        return try {
            json.parseToJsonElement(payload).jsonObject["email"]?.jsonPrimitive?.contentOrNull
        } catch (_: Exception) {
            null
        }
    }

    internal suspend fun fetchAvailableModels(token: OAuthTokenBundle) =
        SubscriptionModelList.CHATGPT.fetch(httpClient, token)

    companion object {
        private const val ISSUER = "https://auth.openai.com"
        private const val AUTHORIZE_URL = "$ISSUER/api/accounts/authorize"
        private const val TOKEN_URL = "$ISSUER/api/accounts/oauth/token"
        private const val RESOURCE = "https://api.openai.com/v1"
        private const val DYNAMIC_CLIENT = "dynamic_agent_client"
        private const val SCOPES = "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct"

        fun newHostId(): String = "urn:uuid:${UUID.randomUUID()}"
    }
}
