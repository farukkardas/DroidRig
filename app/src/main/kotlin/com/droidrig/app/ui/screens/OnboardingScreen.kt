package com.droidrig.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.droidrig.app.R
import com.droidrig.app.ui.components.ScreenMotion
import com.droidrig.app.ui.i18n.LocalAppStrings
import com.droidrig.app.ui.state.MainIntent
import com.droidrig.app.ui.state.MainUiState
import com.droidrig.app.ui.state.newCustomProfile
import com.droidrig.app.ui.state.RootCheckPhase
import com.droidrig.core.model.DeviceMode

private enum class Step { ACCESS, ROOT_CHECK, PROVIDERS, CUSTOM }

@Composable
internal fun OnboardingScreen(
    state: MainUiState,
    onIntent: (MainIntent) -> Unit,
    onOpenBrowser: (String) -> Unit,
) {
    val strings = LocalAppStrings.current
    var step by rememberSaveable { mutableStateOf(Step.ACCESS) }
    val visible = when (state.rootCheckPhase) {
        RootCheckPhase.CHECKING, RootCheckPhase.DENIED_PROMPT -> Step.ROOT_CHECK
        RootCheckPhase.CHOOSE -> Step.ACCESS
        else -> step
    }
    val back = {
        if (state.signingInProvider != null) onIntent(MainIntent.CancelOAuthSignIn)
        step = if (step == Step.CUSTOM) Step.PROVIDERS else Step.ACCESS
    }
    BackHandler(visible == Step.PROVIDERS || visible == Step.CUSTOM, onBack = back)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        ScreenMotion(visible) { page ->
            when (page) {
                Step.ROOT_CHECK -> RootGateScreen(
                    phase = state.rootCheckPhase,
                    rootStatus = state.rootStatus,
                    onRetryRoot = { onIntent(MainIntent.RecheckRoot) },
                    onContinueLimited = {
                        step = Step.PROVIDERS
                        onIntent(MainIntent.SelectDeviceMode(DeviceMode.DEFAULT))
                    },
                )
                Step.ACCESS -> SetupPage(strings.chooseAccess, first = true) {
                    AccessOptions(state.settings.deviceMode) { mode ->
                        step = Step.PROVIDERS
                        onIntent(MainIntent.SelectDeviceMode(mode))
                    }
                }
                Step.PROVIDERS -> SetupPage(strings.connectProvider) {
                    SubscriptionAccounts(state, onIntent, onOpenBrowser)
                    val idle = state.signingInProvider == null
                    OutlinedButton(
                        onClick = { step = Step.CUSTOM },
                        enabled = idle,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) { Text(strings.customProvider) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = back) { Text(strings.backToChat) }
                        val connected = state.agentConnected || state.modelAccounts.isNotEmpty() || state.configuredKeyIds.isNotEmpty()
                        Button(onClick = { onIntent(MainIntent.FinishOnboarding) }, enabled = idle) {
                            Text(if (connected) strings.nextStep else strings.skipSetup)
                        }
                    }
                }
                Step.CUSTOM -> SetupPage(strings.customProvider) {
                    CustomSetup(state, onIntent, back)
                }
            }
        }
    }
}

@Composable
private fun SetupPage(title: String, first: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Box(
        Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.droidrig_helmet), null, Modifier.size(58.dp))
                Spacer(Modifier.width(10.dp))
                Text("DroidRig", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text(if (first) "1 / 2" else "2 / 2", style = MaterialTheme.typography.labelLarge)
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    LocalAppStrings.current.changeLater,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            content()
        }
    }
}

@Composable
private fun AccessOptions(current: DeviceMode?, onContinue: (DeviceMode) -> Unit) {
    val strings = LocalAppStrings.current
    var selected by rememberSaveable { mutableStateOf(current ?: DeviceMode.DEFAULT) }
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DeviceMode.entries.forEach { mode ->
            val active = selected == mode
            val standard = mode == DeviceMode.DEFAULT
            Surface(
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant),
                color = if (active) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.background,
            ) {
                Row(
                    Modifier.fillMaxWidth().selectable(active, role = Role.RadioButton) { selected = mode }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    RadioButton(selected = active, onClick = null)
                    Column {
                        Text(if (standard) strings.defaultAccess else strings.rootedAccess, style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (standard) strings.defaultHint else strings.rootedHint,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
    Button(
        onClick = { onContinue(selected) },
        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
        shape = RoundedCornerShape(12.dp),
    ) { Text(strings.nextStep) }
}

@Composable
private fun CustomSetup(state: MainUiState, onIntent: (MainIntent) -> Unit, onBack: () -> Unit) {
    val profile = remember { newCustomProfile() }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(saving, state.settings.activeProfileId) {
        if (saving && state.settings.activeProfileId == profile.id) onIntent(MainIntent.FinishOnboarding)
    }
    if (saving) {
        CircularProgressIndicator()
        return
    }
    ProfileEditorCard(
        profile = profile,
        hasSavedKey = false,
        apiKeyOnly = true,
        modelsFor = state::modelsFor,
        catalogFeedback = state.catalogFeedback,
        isRefreshingCatalog = state.isRefreshingCatalog,
        onRefreshCatalog = { onIntent(MainIntent.RefreshModelCatalog(it)) },
        onSave = { updated, key ->
            saving = true
            onIntent(MainIntent.SaveProfile(updated, key, activate = true))
        },
        onClearKey = {},
        onDelete = null,
        onDismiss = onBack,
    )
}
