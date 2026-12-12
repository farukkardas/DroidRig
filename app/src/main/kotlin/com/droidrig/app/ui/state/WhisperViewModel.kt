package com.droidrig.app.ui.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.droidrig.app.speech.ModelStatus
import com.droidrig.app.speech.WhisperModelStore
import com.droidrig.core.data.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@HiltViewModel
class WhisperViewModel @Inject constructor(
    private val models: WhisperModelStore,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val mutable = MutableStateFlow<ModelStatus>(ModelStatus.Checking)
    val state = mutable.asStateFlow()
    private val failure = MutableStateFlow<String?>(null)
    val error = failure.asStateFlow()
    private var job: Job? = null

    init {
        runAction { if (models.status() !is ModelStatus.Ready) settings.setUseWhisper(false) }
    }

    fun select(enabled: Boolean) = runAction {
        if (!enabled || models.status() == ModelStatus.Ready) settings.setUseWhisper(enabled)
    }

    fun download() {
        val status = mutable.value as? ModelStatus.Missing ?: return
        runAction {
            mutable.value = ModelStatus.Downloading(status.bytes)
            models.download { mutable.value = it }
        }
    }

    fun cancel() {
        if (mutable.value is ModelStatus.Downloading || mutable.value is ModelStatus.Verifying) job?.cancel()
    }

    fun remove() = runAction {
        settings.setUseWhisper(false)
        models.remove()
    }

    private fun runAction(action: suspend () -> Unit) {
        if (job?.isCompleted == false) return
        job = viewModelScope.launch {
            failure.value = null
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failure.value = "Could not finish. Check storage and connection, then retry."
            } finally {
                withContext(NonCancellable) {
                    mutable.value = models.status()
                }
            }
        }
    }
}
