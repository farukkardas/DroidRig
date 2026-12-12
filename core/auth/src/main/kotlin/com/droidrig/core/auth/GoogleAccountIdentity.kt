package com.droidrig.core.auth

import com.droidrig.core.model.OAuthTokenBundle

/** Links a Google account without requesting permission to use a model. */
interface GoogleAccountIdentity {
    suspend fun signIn(): Result<OAuthTokenBundle>
    suspend fun clear(token: OAuthTokenBundle)
}
