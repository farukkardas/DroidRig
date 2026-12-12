package com.droidrig.core.auth

import com.droidrig.core.model.AppClock
import com.droidrig.core.model.ManualOAuthChallenge
import com.droidrig.core.model.OAuthTokenBundle
import com.droidrig.core.model.ProviderType
import io.ktor.client.HttpClient
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Anthropic Claude OAuth PKCE client.
 * Claude uses an out-of-band callback page that returns `code#state` for the user to paste.
 */
class ClaudeOAuthClient(
    private val httpClient: HttpClient,
    private val clock: AppClock,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    fun beginChallenge(): ManualOAuthChallenge {
        val verifier = PkceUtils.generateRandomToken(48)
        val challenge = PkceUtils.generateS256Challenge(verifier)
        val state = verifier

        val url = buildString {
            append(AUTHORIZE_URL)
            append("?code=true")
            append("&client_id=").append(PkceUtils.urlEncode(CLIENT_ID))
            append("&response_type=code")
            append("&redirect_uri=").append(PkceUtils.urlEncode(REDIRECT_URI))
            append("&scope=").append(PkceUtils.urlEncode(SCOPES))
            append("&code_challenge=").append(PkceUtils.urlEncode(challenge))
            append("&code_challenge_method=S256")
            append("&state=").append(PkceUtils.urlEncode(state))
        }

        return ManualOAuthChallenge(
            providerType = ProviderType.CLAUDE,
            authorizeUrl = url,
            codeVerifier = verifier,
            state = state,
        )
    }

    suspend fun completeChallenge(
        challenge: ManualOAuthChallenge,
        pastedCodeInput: String,
    ): Result<OAuthTokenBundle> {
        val trimmed = pastedCodeInput.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Authorization code cannot be empty."))
        }
        val parts = trimmed.split('#', limit = 2)
        val code = parts[0].trim()
        val returnedState = parts.getOrNull(1)?.trim().orEmpty().ifBlank { challenge.state }

        return try {
            val payload = buildJsonObject {
                put("code", code)
                put("state", returnedState)
                put("grant_type", "authorization_code")
                put("client_id", CLIENT_ID)
                put("redirect_uri", REDIRECT_URI)
                put("code_verifier", challenge.codeVerifier)
            }
            val response = httpClient.post(TOKEN_URL) {
                contentType(ContentType.Application.Json)
                setBody(payload.toString())
            }
            val body = response.bodyAsText()
            if (!response.status.isSuccess()) {
                return Result.failure(IllegalStateException("Claude token exchange failed (${response.status.value}): ${body.take(300)}"))
            }
            val obj = json.parseToJsonElement(body).jsonObject
            val access = obj["access_token"]?.jsonPrimitive?.contentOrNull
                ?: return Result.failure(IllegalStateException("Missing access_token in Claude response"))
            val refresh = obj["refresh_token"]?.jsonPrimitive?.contentOrNull
            val expiresIn = obj["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600L
            val email = obj["account"]?.jsonObject?.get("email_address")?.jsonPrimitive?.contentOrNull

            Result.success(
                OAuthTokenBundle(
                    providerType = ProviderType.CLAUDE,
                    accessToken = access,
                    refreshToken = refresh,
                    expiresAtMillis = clock.nowEpochMillis() + (expiresIn * 1000L),
                    accountEmail = email,
                    clientId = CLIENT_ID,
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun refresh(existing: OAuthTokenBundle): Result<OAuthTokenBundle> {
        val refreshToken = existing.refreshToken
            ?: return Result.failure(IllegalStateException("Missing Claude refresh token. Please sign in again."))

        return try {
            val payload = buildJsonObject {
                put("grant_type", "refresh_token")
                put("refresh_token", refreshToken)
                put("client_id", CLIENT_ID)
            }
            val response = httpClient.post(TOKEN_URL) {
                contentType(ContentType.Application.Json)
                setBody(payload.toString())
            }
            val body = response.bodyAsText()
            if (!response.status.isSuccess()) {
                return Result.failure(IllegalStateException("Claude token refresh failed (${response.status.value}): ${body.take(300)}"))
            }
            val obj = json.parseToJsonElement(body).jsonObject
            val access = obj["access_token"]?.jsonPrimitive?.contentOrNull
                ?: return Result.failure(IllegalStateException("Missing access_token in refresh response"))
            val expiresIn = obj["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600L

            Result.success(
                existing.copy(
                    accessToken = access,
                    refreshToken = obj["refresh_token"]?.jsonPrimitive?.contentOrNull ?: refreshToken,
                    expiresAtMillis = clock.nowEpochMillis() + (expiresIn * 1000L),
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    internal suspend fun fetchAvailableModels(token: OAuthTokenBundle) =
        SubscriptionModelList.CLAUDE.fetch(httpClient, token)

    companion object {
        private const val AUTHORIZE_URL = "https://claude.ai/oauth/authorize"
        private const val TOKEN_URL = "https://console.anthropic.com/v1/oauth/token"
        private const val REDIRECT_URI = "https://console.anthropic.com/oauth/code/callback"
        private const val CLIENT_ID = "9d1c250a-e61b-44d9-88ed-5944d1962f5e"
        private const val SCOPES = "org:create_api_key user:profile user:inference"
    }
}
