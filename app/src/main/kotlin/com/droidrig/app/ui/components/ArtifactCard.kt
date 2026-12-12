package com.droidrig.app.ui.components

import android.graphics.Bitmap
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.droidrig.app.ui.i18n.LocalAppStrings
import com.droidrig.app.ui.state.ArtifactViewModel
import com.droidrig.app.ui.state.SaveState
import com.droidrig.core.model.ArtifactFormat
import com.droidrig.core.model.ChatArtifact

@Composable
internal fun ArtifactCard(file: ChatArtifact, vm: ArtifactViewModel = hiltViewModel()) {
    val strings = LocalAppStrings.current
    val states by vm.states.collectAsStateWithLifecycle()
    val state = states[file.id]
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(file.format.mime)) {
        if (it != null) vm.save(file, it)
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(14.dp),
    ) {
        Column {
            if (file.format == ArtifactFormat.PNG) {
                val preview by produceState<Bitmap?>(null, file.id) { value = vm.preview(file) }
                preview?.let {
                    Image(
                        bitmap = it.asImageBitmap(), contentDescription = file.name,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp)
                            .aspectRatio(it.width.toFloat() / it.height),
                    )
                }
            }
            Row(
                modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(file.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val status = when (state) {
                        SaveState.DONE -> strings.fileSaved
                        SaveState.FAILED -> strings.fileFailed
                        else -> Formatter.formatShortFileSize(LocalContext.current, file.sizeBytes)
                    }
                    Text(status, style = MaterialTheme.typography.bodySmall,
                        color = if (state == SaveState.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { save.launch(file.name) }, enabled = state != SaveState.WRITING) {
                    Text(strings.save)
                }
            }
        }
    }
}
