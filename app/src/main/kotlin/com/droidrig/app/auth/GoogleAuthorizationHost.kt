package com.droidrig.app.auth

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect

@Composable
internal fun GoogleAuthorizationHost(identity: AndroidGoogleAccountIdentity) {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        // Google may return an ApiException in the intent even when the result was cancelled.
        identity.complete(it)
    }
    LaunchedEffect(identity) {
        identity.resolutions.collect { action ->
            try {
                launcher.launch(IntentSenderRequest.Builder(action).build())
            } catch (_: ActivityNotFoundException) {
                identity.unavailable()
            }
        }
    }
}
