package com.droidrig.app.ui.state

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.droidrig.app.artifacts.ArtifactFiles
import com.droidrig.core.model.ChatArtifact
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class SaveState { WRITING, DONE, FAILED }

@HiltViewModel
class ArtifactViewModel @Inject constructor(private val files: ArtifactFiles) : ViewModel() {
    private val saves = MutableStateFlow<Map<String, SaveState>>(emptyMap())
    val states = saves.asStateFlow()

    suspend fun preview(file: ChatArtifact) = files.preview(file)

    fun save(file: ChatArtifact, uri: Uri) {
        if (saves.value[file.id] == SaveState.WRITING) return
        saves.update { it + (file.id to SaveState.WRITING) }
        viewModelScope.launch {
            val result = try {
                files.export(file, uri)
                SaveState.DONE
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                SaveState.FAILED
            }
            saves.update { it + (file.id to result) }
        }
    }
}
