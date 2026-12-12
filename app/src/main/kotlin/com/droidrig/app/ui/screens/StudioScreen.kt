package com.droidrig.app.ui.screens

import com.droidrig.core.model.takeSafe
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.droidrig.app.ui.state.StudioViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioScreen(
    onBack: () -> Unit,
    onDraft: (String) -> Unit,
    vm: StudioViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")) {
        if (it != null) vm.export(it)
    }
    LaunchedEffect(vm) { vm.refreshOnEntry() }
    var discard by remember { mutableStateOf(false) }
    val back: () -> Unit = {
        when {
            state.busy -> vm.cancel()
            state.edited -> discard = true
            state.open -> vm.closeProject()
            else -> onBack()
        }
    }
    BackHandler { back() }
    if (discard) {
        AlertDialog(
            onDismissRequest = { discard = false },
            title = { Text("Discard changes to ${state.file}?") },
            confirmButton = {
                TextButton(onClick = {
                    discard = false
                    vm.closeProject()
                }) { Text("Discard") }
            },
            dismissButton = { TextButton(onClick = { discard = false }) { Text("Keep editing") } },
        )
    }
    Scaffold { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().padding(horizontal = 20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
                Text(if (state.open) state.name else "App Studio", style = MaterialTheme.typography.titleLarge)
            }
            HorizontalDivider()
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!state.open) {
                    Text("Build an Android app", style = MaterialTheme.typography.headlineSmall)
                    Text("Describe an app in chat, or start with an editable counter. Java builds run on this device and use a separate local signing key for each project.")
                    Button(enabled = !state.busy, onClick = {
                        onDraft("Use App Studio to create, build and test an Android app. My idea: ")
                    }) { Text("Describe in chat") }
                    OutlinedTextField(
                        value = state.name, onValueChange = vm::name,
                        label = { Text("Project name") }, singleLine = true, enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(enabled = !state.busy && state.name.isNotBlank(), onClick = {
                        vm.open(state.name, create = true)
                    }) { Text("Create project") }
                    if (state.projects.isNotEmpty()) Text("Projects", style = MaterialTheme.typography.titleMedium)
                    state.projects.forEach { name ->
                        OutlinedButton(enabled = !state.busy, onClick = { vm.open(name) }) { Text(name) }
                    }
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !state.busy, onClick = vm::build) { Text("Save & build APK") }
                        if (state.edited) {
                            OutlinedButton(enabled = !state.busy, onClick = vm::save) { Text("Save") }
                        }
                        if (!state.edited && state.buildId.isNotEmpty()) {
                            OutlinedButton(enabled = !state.busy, onClick = vm::install) { Text("Install APK") }
                            OutlinedButton(enabled = !state.busy, onClick = { save.launch("${state.name}.apk") }) {
                                Text("Export APK")
                            }
                        }
                        TextButton(enabled = !state.busy && !state.edited, onClick = {
                            vm.leaveForChat()
                            val request = if (state.failed) "Fix the reported issue" else "Update the app"
                            val evidence = if (state.failed) "\nTest or build output:\n" + state.message.takeSafe(3000) else ""
                            onDraft("Use app_studio to read project '${state.name}'. $request, rebuild and verify it on this device.$evidence")
                        }) { Text(if (state.failed) "Fix in chat" else "Edit in chat") }
                    }
                    if (state.edited) Text("Save to share changes with chat or switch files.")
                    if (!state.edited && state.installed) {
                        Text("Test the installed build", style = MaterialTheme.typography.titleMedium)
                        Text("The app will open briefly. Its window and test results return here. Optional example for the counter: tap + and expect 1.")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(state.click, vm::click, label = { Text("Tap label") },
                                singleLine = true, modifier = Modifier.weight(1f), enabled = !state.busy)
                            OutlinedTextField(state.expect, vm::expect, label = { Text("Expect text") },
                                singleLine = true, modifier = Modifier.weight(1f), enabled = !state.busy)
                        }
                        Button(enabled = !state.busy, onClick = vm::verify) { Text("Launch & verify") }
                    }
                }
                if (state.busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    TextButton(onClick = vm::cancel) { Text("Cancel") }
                }
                if (state.message.isNotBlank()) {
                    SelectionContainer {
                        Text(
                            state.message,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = if (state.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                state.image?.let { encoded ->
                    val image = remember(encoded) {
                        val bytes = Base64.decode(encoded, Base64.DEFAULT)
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                    }
                    if (image != null) Image(image, "Captured application", Modifier.fillMaxWidth().heightIn(max = 380.dp))
                }
                if (state.open) {
                    HorizontalDivider()
                    FlowRow {
                        state.files.forEach { file ->
                            TextButton(onClick = { vm.open(state.name, file = file) }, enabled = !state.busy && !state.edited && file != state.file) {
                                Text(file)
                            }
                        }
                    }
                    OutlinedTextField(
                        value = state.source, onValueChange = vm::source, enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 8, maxLines = 24,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    )
                }
            }
        }
    }
}
