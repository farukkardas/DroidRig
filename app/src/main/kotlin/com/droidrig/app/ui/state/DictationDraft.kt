package com.droidrig.app.ui.state

import com.droidrig.core.agent.DictationModels
import com.droidrig.core.agent.DictationResult
import com.droidrig.core.model.AuthMode
import com.droidrig.core.model.ModelProfile

data class PendingDictation(
    val original: String,
    val profile: ModelProfile,
    val start: Int,
)

internal fun MainUiState.dictationTarget(): ModelProfile? {
    val profile = activeProfile ?: return null
    if (!settings.autoCorrectDictation || isRunning) return null
    return correctionProfile(profile)
}

private fun MainUiState.correctionProfile(profile: ModelProfile): ModelProfile? {
    val type = profile.providerType
    if (profile.authMode == AuthMode.API_KEY) {
        return profile.takeIf { it.id in configuredKeyIds || type.capabilities.apiKeyOptional }
    }
    if (type !in modelAccounts) return null
    val model = DictationModels.select(type, subscriptionModels[type].orEmpty()) ?: return null
    return profile.forSubscription().copy(modelId = model.id, name = model.name)
}

internal val MainUiState.dictationModelSummary: String
    get() {
        val current = activeProfile ?: return "Select a chat profile to use correction."
        val target = correctionProfile(current)
            ?: return "No eligible correction model available. Dictation will keep the original text."
        val billing = when {
            target.authMode == AuthMode.OAUTH_SUBSCRIPTION -> "OAuth"
            target.id in configuredKeyIds -> "API key"
            else -> "Selected model"
        }
        val model = if (target.authMode == AuthMode.OAUTH_SUBSCRIPTION) target.name else target.modelId
        return "$billing · ${target.providerType.displayName} · $model"
    }

internal fun ModelProfile.forSubscription() = copy(
    authMode = AuthMode.OAUTH_SUBSCRIPTION,
    baseUrl = providerType.defaultBaseUrl,
    customHeaders = emptyMap(),
)

internal fun MainUiState.draftWithDictation(transcript: String): String {
    if (transcript.isBlank()) return composerText
    val space = if (composerText.isEmpty() || composerText.last().isWhitespace()) "" else " "
    return composerText + space + transcript.trim()
}

internal fun MainUiState.receiveDictation(
    transcript: String,
    target: ModelProfile? = dictationTarget(),
): MainUiState {
    val original = transcript.trim()
    if (original.isEmpty() || dictation != null) return this
    val draft = draftWithDictation(original)
    val pending = target?.takeIf { it == dictationTarget() }?.let {
        PendingDictation(original, it, draft.length - original.length)
    }
    return copy(composerText = draft, dictation = pending)
}

internal fun MainUiState.editDraft(text: String) = copy(
    composerText = text,
    dictation = dictation?.takeIf { text.startsWith(it.original, it.start) },
)

internal fun MainUiState.finishDictation(pending: PendingDictation, result: DictationResult): MainUiState {
    if (dictation !== pending) return this
    val draft = if (result is DictationResult.Suggestion && dictationTarget() == pending.profile &&
        composerText.startsWith(pending.original, pending.start)
    ) {
        composerText.replaceRange(pending.start, pending.start + pending.original.length, result.text)
    } else composerText
    return copy(composerText = draft, dictation = null)
}
