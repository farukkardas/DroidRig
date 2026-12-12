package com.droidrig.app.ui.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.droidrig.app.speech.VOICE_KEY
import com.droidrig.core.data.SettingsRepository
import com.droidrig.core.model.ProviderType
import com.droidrig.core.model.SecretStore
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal val MainUiState.openAiVoiceProfile
    get() = preferredProfile(ProviderType.OPENAI)?.takeIf { it.id in configuredKeyIds }

@HiltViewModel
class PaidDictationViewModel @Inject constructor(
    private val secrets: SecretStore,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val lock = Mutex()
    private val saved = MutableStateFlow(false)
    val hasKey = saved.asStateFlow()
    private val message = MutableStateFlow<String?>(null)
    val error = message.asStateFlow()

    init { update {} }

    fun enable(key: String) = update {
        if (key.isNotBlank()) secrets.saveSecret(VOICE_KEY, key.trim())
        check(!secrets.getSecret(VOICE_KEY).isNullOrBlank())
        settings.selectPaidTranscription(VOICE_KEY)
    }

    fun useProfile(profileId: String) = update {
        val ref = MainViewModel.secretKeyFor(profileId)
        check(!secrets.getSecret(ref).isNullOrBlank())
        settings.selectPaidTranscription(ref)
    }

    fun disable() = update { settings.selectPaidTranscription(null) }

    fun remove(active: Boolean) = update {
        if (active) settings.selectPaidTranscription(null)
        secrets.deleteSecret(VOICE_KEY)
    }

    private fun update(action: suspend () -> Unit) {
        viewModelScope.launch {
            lock.withLock {
                try {
                    message.value = null
                    action()
                    saved.value = !secrets.getSecret(VOICE_KEY).isNullOrBlank()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    message.value = "Could not access the OpenAI key. Check Voice settings."
                }
            }
        }
    }
}
