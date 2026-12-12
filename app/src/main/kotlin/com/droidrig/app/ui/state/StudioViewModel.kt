package com.droidrig.app.ui.state

import com.droidrig.core.model.takeSafe
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.droidrig.app.studio.AndroidStudioWorkspace
import com.droidrig.core.model.StudioAction
import com.droidrig.core.model.StudioRequest
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class StudioState(
    val projects: List<String> = emptyList(),
    val name: String = "Counter",
    val open: Boolean = false,
    val file: String = "MainActivity.java",
    val files: List<String> = emptyList(),
    val source: String = "",
    val original: String = "",
    val buildId: String = "",
    val installed: Boolean = false,
    val busy: Boolean = false,
    val message: String = "",
    val failed: Boolean = false,
    val image: String? = null,
    val click: String = "",
    val expect: String = "",
) {
    val edited: Boolean get() = source != original
}

@HiltViewModel
class StudioViewModel @Inject constructor(private val workspace: AndroidStudioWorkspace) : ViewModel() {
    private val mutable = MutableStateFlow(StudioState())
    val state = mutable.asStateFlow()
    private var job: Job? = null

    fun name(text: String) = mutable.update { it.copy(name = text.takeSafe(40)) }
    fun source(text: String) = mutable.update {
        it.copy(source = text, failed = false, image = null, message = "")
    }
    fun click(text: String) = mutable.update { it.copy(click = text.takeSafe(100)) }
    fun expect(text: String) = mutable.update { it.copy(expect = text.takeSafe(160)) }

    private var returningFromChat = false

    fun leaveForChat() {
        returningFromChat = true
    }

    fun refreshOnEntry() {
        val current = state.value
        if (!current.open) refresh()
        else if (returningFromChat && !current.edited) open(current.name, file = current.file)
        returningFromChat = false
    }

    private fun refresh() = start {
        val projects = workspace.listProjects()
        mutable.update { it.copy(projects = projects) }
    }

    fun closeProject() {
        mutable.value = StudioState(projects = state.value.projects)
        refresh()
    }

    fun open(project: String, create: Boolean = false, file: String = "MainActivity.java") = start {
        val name = project.trim()
        if (create) {
            val created = workspace.run(StudioRequest(StudioAction.CREATE, name))
            check(!created.isError) { created.content }
        }
        val result = workspace.readEditor(StudioRequest(StudioAction.READ, name, file))
        val saved = workspace.latest(name)
        mutable.update {
            it.copy(
                name = name, open = true, file = file,
                files = result.files,
                source = result.source,
                original = result.source,
                buildId = saved?.id.orEmpty(), installed = saved?.installed == true,
                message = saved?.let { "Latest signed APK · SHA-256 ${it.id}" }.orEmpty(),
            )
        }
    }

    private suspend fun saveChanges(current: StudioState) {
        if (!current.edited) return
        workspace.saveEditor(
            StudioRequest(StudioAction.WRITE, current.name, current.file, current.source),
            current.original,
        )
        mutable.update { it.copy(original = current.source, installed = false, buildId = "") }
    }

    fun save() = start { current ->
        saveChanges(current)
        mutable.update { it.copy(message = "Saved ${current.file}.") }
    }

    fun build() = start { current ->
        saveChanges(current)
        val result = workspace.buildEditor(StudioRequest(StudioAction.BUILD, current.name))
        mutable.update {
            it.copy(buildId = result.id, message = result.report, installed = false)
        }
    }

    fun install() = deviceAction(StudioAction.INSTALL)
    fun verify() = deviceAction(StudioAction.VERIFY)

    private fun deviceAction(action: StudioAction) = start { current ->
        val output = workspace.run(StudioRequest(
            action, current.name, buildId = current.buildId, click = current.click, expect = current.expect,
        ))
        val installed = if (output.isError) {
            val latest = workspace.latest(current.name)
            latest?.id == current.buildId && latest.installed
        } else true
        mutable.update {
            it.copy(message = output.content, failed = output.isError, image = output.imageBase64, installed = installed)
        }
    }

    fun export(uri: Uri) = start { current ->
        workspace.export(current.name, current.buildId, uri)
        mutable.update { it.copy(message = "APK exported.") }
    }

    fun cancel() {
        job?.cancel()
    }

    private fun start(action: suspend (StudioState) -> Unit) {
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            val current = mutable.value
            mutable.update { it.copy(busy = true, failed = false, image = null, message = "") }
            try {
                action(current)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                mutable.update { it.copy(failed = true, message = failure.message ?: "Project action failed.") }
            } finally {
                mutable.update { it.copy(busy = false) }
            }
        }
    }
}
