package com.droidrig.core.auth

import com.droidrig.core.model.AppClock
import com.droidrig.core.model.CatalogModel
import com.droidrig.core.model.OAuthTokenBundle
import com.droidrig.core.model.ProviderType
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.Parameters
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** Refresh and model discovery for accounts linked by earlier releases only. */
class GoogleGeminiOAuthClient(
    private val httpClient: HttpClient,
    private val clock: AppClock,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    suspend fun refresh(existing: OAuthTokenBundle, secret: String?): Result<OAuthTokenBundle> {
        val id = existing.clientId
        if (id.isNullOrBlank() || secret.isNullOrBlank()) {
            return Result.failure(IllegalStateException("Sign in again with your Google OAuth client."))
        }
        val refreshToken = existing.refreshToken
            ?: return Result.failure(IllegalStateException("Missing Google refresh token. Please sign in again."))
        return try {
            val response = httpClient.submitForm(
                url = TOKEN_URL,
                formParameters = Parameters.build {
                    append("client_id", id)
                    append("client_secret", secret)
                    append("refresh_token", refreshToken)
                    append("grant_type", "refresh_token")
                },
            )
            if (!response.status.isSuccess()) {
                return Result.failure(IllegalStateException("Google token refresh failed (${response.status.value})"))
            }
            val obj = json.parseToJsonElement(response.bodyAsText()).jsonObject
            val newAccess = obj["access_token"]?.jsonPrimitive?.contentOrNull
                ?: return Result.failure(IllegalStateException("Missing access_token in refresh response"))
            val expiresIn = obj["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600L

            Result.success(
                ensureProjectResolved(existing.copy(
                    accessToken = newAccess,
                    refreshToken = obj["refresh_token"]?.jsonPrimitive?.contentOrNull ?: refreshToken,
                    expiresAtMillis = clock.nowEpochMillis() + (expiresIn * 1000L),
                    clientId = id,
                ))
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun ensureProjectResolved(existing: OAuthTokenBundle): OAuthTokenBundle {
        if (existing.identityOnly || !existing.projectId.isNullOrBlank()) return existing
        return existing.copy(projectId = resolveManagedProject(existing.accessToken))
    }

    suspend fun fetchAvailableModels(bundle: OAuthTokenBundle): Result<List<CatalogModel>> {
        return try {
            val projectId = bundle.projectId?.takeIf { it.isNotBlank() } ?: error("Missing Google project.")
            val body = buildJsonObject { put("project", projectId) }
            val resp = httpClient.post("$ANTIGRAVITY_ENDPOINT/v1internal:fetchAvailableModels") {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Authorization, "Bearer ${bundle.accessToken}")
                setBody(body.toString())
            }
            if (!resp.status.isSuccess()) {
                return Result.failure(IllegalStateException("fetchAvailableModels HTTP ${resp.status.value}"))
            }
            val root = json.parseToJsonElement(resp.bodyAsText()).jsonObject
            val modelsObj = root["models"]?.jsonObject ?: return Result.success(emptyList())

            // Extract curated selectable agent models order from agentModelSorts if present
            val sortedIds = linkedSetOf<String>()
            root["agentModelSorts"]?.jsonArray?.forEach { sortElem ->
                val groups = (sortElem as? JsonObject)?.get("groups")?.jsonArray ?: return@forEach
                groups.forEach { groupElem ->
                    val ids = (groupElem as? JsonObject)?.get("modelIds")?.jsonArray ?: return@forEach
                    ids.forEach { idElem ->
                        idElem.jsonPrimitive.contentOrNull?.takeIf { it.isNotBlank() }?.let { sortedIds.add(it) }
                    }
                }
            }

            fun toCatalogModel(id: String, obj: JsonObject): CatalogModel? {
                if (obj["disabled"]?.jsonPrimitive?.booleanOrNull == true) return null
                if (id.startsWith("tab_") || id.startsWith("chat_") || id.contains("-image", ignoreCase = true)) {
                    return null
                }
                val displayName = obj["displayName"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?: return null
                return CatalogModel(
                    id = id,
                    name = displayName,
                    providerType = ProviderType.GEMINI,
                )
            }

            val ordered = mutableListOf<CatalogModel>()
            val seen = mutableSetOf<String>()
            for (id in sortedIds) {
                val obj = modelsObj[id] as? JsonObject ?: continue
                toCatalogModel(id, obj)?.let {
                    ordered.add(it)
                    seen.add(id)
                }
            }
            // Append any other non-internal displayable models not listed in agentModelSorts
            for ((id, elem) in modelsObj.entries) {
                if (id in seen) continue
                val obj = elem as? JsonObject ?: continue
                if (sortedIds.isNotEmpty()) continue
                toCatalogModel(id, obj)?.let { ordered.add(it) }
            }

            Result.success(ordered)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun resolveManagedProject(accessToken: String): String? {
        return try {
            val loadResp = httpClient.post("$ANTIGRAVITY_ENDPOINT/v1internal:loadCodeAssist") {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                setBody("{}")
            }
            if (!loadResp.status.isSuccess()) return null
            val loadObj = json.parseToJsonElement(loadResp.bodyAsText()).jsonObject
            extractProjectId(loadObj["cloudaicompanionProject"])?.let { return it }

            // A missing project does not imply a plan. Only use an explicit server default.
            val tierId = loadObj["allowedTiers"]?.jsonArray?.filterIsInstance<JsonObject>()
                ?.singleOrNull { it["isDefault"]?.jsonPrimitive?.booleanOrNull == true }
                ?.get("id")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
            val onboardBody = buildJsonObject { put("tier_id", tierId) }

            for (attempt in 1..4) {
                val onboardResp = httpClient.post("$ANTIGRAVITY_ENDPOINT/v1internal:onboardUser") {
                    contentType(ContentType.Application.Json)
                    header(HttpHeaders.Authorization, "Bearer $accessToken")
                    setBody(onboardBody.toString())
                }
                if (!onboardResp.status.isSuccess()) break
                val lroObj = json.parseToJsonElement(onboardResp.bodyAsText()).jsonObject
                if (lroObj["done"]?.jsonPrimitive?.booleanOrNull == true) {
                    return extractProjectId(
                        lroObj["response"]?.jsonObject?.get("cloudaicompanionProject")
                    )
                }
                delay(2_000L)
            }
            null
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    private fun extractProjectId(element: JsonElement?): String? {
        if (element == null) return null
        return when (element) {
            is JsonPrimitive -> element.contentOrNull
            is JsonObject -> element["id"]?.jsonPrimitive?.contentOrNull
            else -> null
        }?.takeIf { it.isNotBlank() }
    }

    private companion object {
        private const val TOKEN_URL = "https://oauth2.googleapis.com/token"
        const val ANTIGRAVITY_ENDPOINT = "https://daily-cloudcode-pa.googleapis.com"
    }
}
