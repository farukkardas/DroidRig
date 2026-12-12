package com.droidrig.app.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.droidrig.app.ui.i18n.AppStrings
import com.droidrig.app.ui.i18n.LocalAppStrings
import com.droidrig.app.ui.state.ApkError
import com.droidrig.app.ui.state.ApkReviewViewModel
import com.droidrig.core.model.ApkReview
import com.droidrig.core.model.SignerMatch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApkReviewSheet(
    onDismiss: () -> Unit,
    onDraft: (String) -> Unit,
    viewModel: ApkReviewViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val strings = LocalAppStrings.current
    val select = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) viewModel.inspect(it, compare = false)
    }
    val compare = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) viewModel.inspect(it, compare = true)
    }
    val types = arrayOf("application/vnd.android.package-archive", "application/octet-stream")
    val close = {
        viewModel.clear()
        onDismiss()
    }
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        LazyColumn(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(strings.apkTitle, style = MaterialTheme.typography.titleLarge)
                Text(strings.apkLocal, style = MaterialTheme.typography.bodyMedium)
            }
            item {
                Button(
                    onClick = { select.launch(types) },
                    enabled = !state.loading,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(strings.apkPick) }
                if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            state.error?.let { issue ->
                item {
                    Text(
                        when (issue) {
                            ApkError.DIFFERENT_PACKAGE -> strings.apkBadPackage
                            ApkError.TOO_LARGE -> strings.apkLimit
                            ApkError.UNREADABLE -> strings.apkBadFile
                        },
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            state.report?.let { report ->
                val summary = report.summary(strings)
                item {
                    SelectionContainer { Text(summary) }
                    Text(strings.apkNote, style = MaterialTheme.typography.bodySmall)
                }
                item {
                    OutlinedButton(
                        onClick = { compare.launch(types) },
                        enabled = !state.loading,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(strings.apkCompare) }
                    OutlinedButton(
                        onClick = {
                            onDraft(report.toDraft(summary))
                            close()
                        },
                        enabled = !state.loading,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(strings.apkDraft) }
                }
                if (report.candidate.signers.isNotEmpty()) {
                    item {
                        Text("SHA-256 · ${strings.apkSigner}", style = MaterialTheme.typography.labelLarge)
                        SelectionContainer {
                            Text(report.candidate.signers.joinToString("\n"), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                items(report.addedPermissions.toList()) { Text("+ $it") }
                items(report.removedPermissions.toList()) { Text("− $it") }
            }
        }
    }
}

private fun ApkReview.summary(s: AppStrings): String = buildString {
    appendLine(candidate.packageName)
    appendLine(when {
        previous != null -> s.apkPrevious
        installed != null -> s.apkInstalled
        else -> s.apkNoBase
    })
    val old = baseline?.let { "${it.versionCode} → " }.orEmpty()
    appendLine("${s.apkVersion}  $old${candidate.versionCode}")
    appendLine("minSdk ${candidate.minSdk} · targetSdk ${candidate.targetSdk}")
    appendLine("${s.apkDevice}  API $deviceSdk · ${deviceAbis.joinToString()}")
    if (candidate.abis.isNotEmpty()) appendLine("APK  ${candidate.abis.joinToString()}")
    if (needsNewerAndroid) appendLine("! ${s.apkNeedsSdk}")
    if (abiMismatch) appendLine("! ${s.apkWrongAbi}")
    if (isDowngrade) appendLine("! ${s.apkOlder}")
    if (baseline != null) {
        val signer = when (signerMatch) {
            SignerMatch.SAME -> s.apkSame
            SignerMatch.ROTATED -> s.apkRotated
            SignerMatch.DIFFERENT -> s.apkDifferent
            SignerMatch.UNKNOWN -> s.apkUnknown
        }
        appendLine("${s.apkSigner}  $signer")
        append("${s.apkAdded}  ${addedPermissions.size} · ${s.apkRemoved}  ${removedPermissions.size}")
    } else append("${s.apkRequested}  ${addedPermissions.size}")
}

private fun ApkReview.toDraft(summary: String): String = buildString {
    appendLine(summary)
    // Include only a bounded list of permission identifiers. Never attach archive contents.
    val identifier = Regex("[A-Za-z0-9_.]{1,160}")
    for ((marker, names) in listOf("+" to addedPermissions, "-" to removedPermissions)) {
        names.asSequence().filter(identifier::matches).take(30).forEach { appendLine("$marker $it") }
        if (names.size > 30) appendLine("…")
    }
}
