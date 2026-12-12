package com.droidrig.app.ui.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.droidrig.app.artifacts.keyRef
import com.droidrig.core.data.SettingsRepository
import com.droidrig.core.model.ImageService
import com.droidrig.core.model.SecretStore
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@HiltViewModel
class ImageSettingsViewModel @Inject constructor(
    private val secrets: SecretStore,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val lock = Mutex()
    private val failure = MutableStateFlow(false)
    val failed = failure.asStateFlow()

    fun select(service: ImageService?, key: String = "") {
        viewModelScope.launch {
            lock.withLock {
                failure.value = false
                try {
                    if (service != null) {
                        require(key.isNotBlank())
                        secrets.saveSecret(service.keyRef, key.trim())
                    }
                    settings.setImageService(service)
                    ImageService.entries.filterNot { it == service }.forEach { secrets.deleteSecret(it.keyRef) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failure.value = true
                }
            }
        }
    }
}
