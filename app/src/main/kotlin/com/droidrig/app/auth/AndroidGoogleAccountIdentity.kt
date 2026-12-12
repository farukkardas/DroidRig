package com.droidrig.app.auth

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import androidx.activity.result.ActivityResult
import com.droidrig.core.auth.GoogleAccountIdentity
import com.droidrig.core.model.AppClock
import com.droidrig.core.model.OAuthTokenBundle
import com.droidrig.core.model.ProviderType
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Google resolves the Android OAuth client using package name and signing certificate. */
@Singleton
class AndroidGoogleAccountIdentity @Inject constructor(
    @ApplicationContext context: Context,
    private val http: HttpClient,
    private val json: Json,
    private val clock: AppClock,
) : GoogleAccountIdentity {
    private val google by lazy { Identity.getAuthorizationClient(context) }
    private val requests = Channel<PendingIntent>(Channel.RENDEZVOUS)
    internal val resolutions = requests.receiveAsFlow()
    private var waiting: CompletableDeferred<ActivityResult>? = null

    internal fun complete(result: ActivityResult) {
        waiting?.complete(result)
    }

    internal fun unavailable() {
        waiting?.completeExceptionally(GoogleConsentRequired())
    }

    private suspend fun consent(action: PendingIntent): ActivityResult {
        val response = CompletableDeferred<ActivityResult>()
        check(waiting == null)
        waiting = response
        return try {
            requests.send(action)
            response.await()
        } finally {
            waiting = null
        }
    }

    override suspend fun signIn(): Result<OAuthTokenBundle> = try {
        val account = withTimeoutOrNull(240_000) {
            val request = AuthorizationRequest.builder()
                .setRequestedScopes(listOf(Scope(EMAIL_SCOPE)))
                .build()
            val initial = withTimeoutOrNull(15_000L) {
                google.authorize(request).awaitResult()
            } ?: throw GoogleConsentRequired(CommonStatusCodes.TIMEOUT)
            val grant = if (initial.hasResolution()) {
                val result = consent(requireNotNull(initial.pendingIntent))
                val data = result.data ?: throw GoogleConsentCancelled()
                val parsed = google.getAuthorizationResultFromIntent(data)
                if (result.resultCode != Activity.RESULT_OK) throw GoogleConsentCancelled()
                parsed
            } else initial
            val token = grant.accessToken
            if (token.isNullOrBlank()) throw GoogleConsentRequired()
            val email = withTimeoutOrNull(12_000L) {
                val info = http.get("https://www.googleapis.com/oauth2/v3/userinfo") {
                    header(HttpHeaders.Authorization, "Bearer $token")
                }
                if (!info.status.isSuccess()) throw GoogleConsentRequired()
                json.parseToJsonElement(info.bodyAsText()).jsonObject["email"]?.jsonPrimitive?.contentOrNull
            }
            if (email.isNullOrBlank()) throw GoogleConsentRequired()
            OAuthTokenBundle(
                providerType = ProviderType.GEMINI,
                accessToken = token,
                expiresAtMillis = clock.nowEpochMillis() + 50 * 60_000L,
                accountEmail = email,
                identityOnly = true,
            )
        } ?: throw GoogleConsentRequired(CommonStatusCodes.TIMEOUT)
        Result.success(account)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (e: GoogleAuthorizationError) {
        Result.failure(e)
    } catch (e: ApiException) {
        Result.failure(when (e.statusCode) {
            CommonStatusCodes.CANCELED, 12501 -> GoogleConsentCancelled(e.statusCode)
            // Play services may wrap an unregistered Android client as INTERNAL_ERROR on return.
            // The numeric status alone does not establish a network failure.
            CommonStatusCodes.DEVELOPER_ERROR, CommonStatusCodes.INTERNAL_ERROR -> GoogleRegistrationCheck(e.statusCode)
            CommonStatusCodes.SIGN_IN_REQUIRED, CommonStatusCodes.NETWORK_ERROR,
            CommonStatusCodes.TIMEOUT -> GoogleConsentRequired(e.statusCode)
            else -> GoogleConsentIncomplete(e.statusCode)
        })
    } catch (_: Exception) {
        Result.failure(GoogleConsentRequired())
    }

    override suspend fun clear(token: OAuthTokenBundle) {
        try {
            google.clearToken(ClearTokenRequest.builder().setToken(token.accessToken).build()).awaitResult()
        } catch (e: CancellationException) {
            throw e
        } catch (_: ApiException) {
            // Offline sign-out must still remove the encrypted local copy.
        }
    }

    private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { continuation ->
        addOnCompleteListener { task ->
            if (task.isSuccessful) continuation.resume(task.result)
            else continuation.resumeWithException(task.exception ?: GoogleConsentCancelled())
        }
    }

    private companion object {
        const val EMAIL_SCOPE = "https://www.googleapis.com/auth/userinfo.email"
    }
}

sealed class GoogleAuthorizationError(val status: Int? = null) : Exception()
class GoogleConsentCancelled(code: Int? = null) : GoogleAuthorizationError(code)
class GoogleConsentIncomplete(code: Int) : GoogleAuthorizationError(code)
class GoogleRegistrationCheck(code: Int) : GoogleAuthorizationError(code)
class GoogleConsentRequired(code: Int? = null) : GoogleAuthorizationError(code)
