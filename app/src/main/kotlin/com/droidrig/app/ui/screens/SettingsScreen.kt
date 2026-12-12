package com.droidrig.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.droidrig.app.speech.VOICE_KEY
import com.droidrig.app.ui.state.PaidDictationViewModel
import com.droidrig.app.ui.state.openAiVoiceProfile
import com.droidrig.app.speech.MODEL_BYTES
import com.droidrig.app.speech.ModelStatus
import com.droidrig.app.ui.state.WhisperViewModel
import com.droidrig.app.ui.components.ScreenMotion
import com.droidrig.app.ui.components.LanguagePicker
import com.droidrig.app.ui.components.LanguageUse
import com.droidrig.app.ui.components.ProviderBrandIcon
import com.droidrig.app.ui.components.resolveModelBrand
import com.droidrig.app.ui.state.ImageSettingsViewModel
import com.droidrig.core.model.ImageService
import com.droidrig.app.ui.i18n.LocalAppStrings
import com.droidrig.app.auth.GoogleConsentCancelled
import com.droidrig.app.auth.GoogleConsentIncomplete
import com.droidrig.app.auth.GoogleRegistrationCheck
import com.droidrig.app.auth.GoogleConsentRequired
import com.droidrig.app.ui.state.MainIntent
import com.droidrig.app.ui.state.MainUiState
import com.droidrig.app.ui.state.newCustomProfile
import com.droidrig.app.ui.state.userProfiles
import com.droidrig.app.ui.state.dictationModelSummary
import com.droidrig.app.ui.theme.SemanticColors
import com.droidrig.core.model.AgentMode
import com.droidrig.core.model.DeviceMode
import com.droidrig.core.model.AppLanguage
import com.droidrig.core.model.AuthMode
import com.droidrig.core.model.CatalogModel
import com.droidrig.core.model.ModelProfile
import com.droidrig.core.model.ProviderType
import com.droidrig.core.model.RiskTier
import com.droidrig.core.model.ThemeMode
import com.droidrig.app.ui.i18n.rememberTimestampFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: MainUiState,
    onIntent: (MainIntent) -> Unit,
    onOpenBrowser: (String) -> Unit,
    onBack: () -> Unit,
) {
    val strings = LocalAppStrings.current
    var selectedTab by rememberSaveable { mutableStateOf(SettingsTab.PROVIDERS) }
    var editingProfile by remember { mutableStateOf<ModelProfile?>(null) }
    val tabState = rememberSaveableStateHolder()
    val back: () -> Unit = { if (editingProfile != null) editingProfile = null else onBack() }
    BackHandler(enabled = editingProfile != null, onBack = back)

    fun select(tab: SettingsTab) {
        if (selectedTab == tab) return
        editingProfile = null
        selectedTab = tab
        if (tab == SettingsTab.ROOT_SAFETY) onIntent(MainIntent.RefreshSnapshots)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                navigationIcon = {
                    IconButton(onClick = back) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = if (editingProfile == null) strings.backToChat else strings.providersTab,
                        )
                    }
                },
                title = {
                    Text(strings.settings, style = MaterialTheme.typography.titleMedium)
                },
            )
        },
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding(),
        ) {
            val compact = maxWidth < 600.dp
            Column(Modifier.fillMaxSize()) {
                if (compact) SettingsTabs(selectedTab, ::select)
                else HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(Modifier.fillMaxSize()) {
                    if (!compact) {
                        SettingsRail(selectedTab, ::select)
                        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        ScreenMotion(selectedTab) { tab ->
                            tabState.SaveableStateProvider(tab.name) {
                                when (tab) {
                                    SettingsTab.PROVIDERS -> ProvidersSettingsPane(
                                        uiState, onIntent, onOpenBrowser, editingProfile,
                                        onEdit = { editingProfile = it }, compact = compact,
                                    )
                                    SettingsTab.AGENT -> AgentSettingsPane(uiState, onIntent)
                                    SettingsTab.ROOT_SAFETY -> RootSafetySettingsPane(uiState, onIntent)
                                    SettingsTab.APPEARANCE -> AppearanceSettingsPane(uiState, onIntent)
                                    SettingsTab.VOICE -> VoiceSettingsPane(uiState, onIntent)
                                    SettingsTab.AUDIT -> AuditSettingsPane(uiState, onIntent)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactGroupBox(
    modifier: Modifier = Modifier,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun SectionHeader(
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            trailing?.invoke()
        }
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun <T> CompactSegmentedBar(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            options.forEach { (value, label) ->
                val active = value == selected
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .selectable(active, role = Role.RadioButton) { onSelect(value) },
                    color = if (active) MaterialTheme.colorScheme.primary else Color.Transparent,
                    shape = RoundedCornerShape(7.dp),
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactActionButton(
    label: String,
    filled: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val padding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
    if (filled) {
        Button(
            onClick = onClick,
            enabled = enabled,
            contentPadding = padding,
            shape = RoundedCornerShape(8.dp),
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            contentPadding = padding,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SubscriptionAccounts(
    uiState: MainUiState,
    onIntent: (MainIntent) -> Unit,
    onOpenBrowser: (String) -> Unit,
) {
    val strings = LocalAppStrings.current
    var manualCodeText by remember { mutableStateOf("") }
    val message = uiState.googleAuthError?.let { error ->
        val reason = when (error) {
            is GoogleConsentRequired -> strings.retryGoogle
            is GoogleRegistrationCheck -> strings.googleRegistration
            is GoogleConsentCancelled, is GoogleConsentIncomplete -> strings.googleIncomplete
        }
        error.status?.let { "$reason (Google $it)" } ?: reason
    } ?: uiState.agentIssue?.let(strings::agentMessage) ?: uiState.authFeedback
    message?.let { feedback ->
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = feedback,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(
                    onClick = { onIntent(MainIntent.ClearAuthFeedback) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) { Text("OK", style = MaterialTheme.typography.labelMedium) }
            }
        }
    }

    val accountProviders = listOfNotNull(
        ProviderType.OPENAI to null,
        ProviderType.CLAUDE to null,
        ProviderType.ANTIGRAVITY to "Gemini · ${strings.googleAccount}",
        (ProviderType.GEMINI to strings.googleAccount).takeIf { ProviderType.GEMINI in uiState.oauthAccounts },
    )

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        accountProviders.forEach { (type, hint) ->
            val account = uiState.oauthAccounts[type]
            val connected = account != null || uiState.connected(type)
            val isSigningIn = uiState.signingInProvider == type
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    1.dp,
                    if (connected) SemanticColors.RootActive.copy(alpha = 0.6f)
                    else MaterialTheme.colorScheme.outlineVariant,
                ),
            ) {
                BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    val stack = maxWidth < 272.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
                    val action: @Composable () -> Unit = {
                        when {
                            connected -> CompactActionButton(strings.signOut, filled = false) {
                                onIntent(MainIntent.SignOutSubscription(type))
                            }
                            isSigningIn -> CompactActionButton(strings.cancel, filled = false) {
                                onIntent(MainIntent.CancelOAuthSignIn)
                            }
                            else -> CompactActionButton(strings.oauthSignIn, filled = true, enabled = uiState.signingInProvider == null) {
                                onIntent(MainIntent.SignInSubscription(type, onOpenBrowser))
                            }
                        }
                    }
                    Column(Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (isSigningIn) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                ProviderBrandIcon(
                                    brand = resolveModelBrand(type),
                                    size = 20.dp,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(if (account?.identityOnly == true) strings.googleAccount else type.displayName,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
                                val detail = when {
                                    connected -> account?.accountEmail?.takeIf { it.isNotBlank() } ?: strings.connected
                                    isSigningIn -> strings.signingIn
                                    else -> hint
                                }
                                if (detail != null) Text(
                                    text = detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    color = if (connected) SemanticColors.RootActive else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (!stack) action()
                        }
                        if (stack) Box(Modifier.align(Alignment.End).padding(top = 4.dp)) { action() }
                    }
                }
            }
        }
    }

    uiState.pendingManualChallenge?.let { challenge ->
        CompactGroupBox(borderColor = MaterialTheme.colorScheme.outline) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Finish Claude Sign-In", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "Approve in browser, copy code#state, and paste below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = manualCodeText,
                    onValueChange = { manualCodeText = it },
                    label = { Text("Authorization Code") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    TextButton(onClick = { onOpenBrowser(challenge.authorizeUrl) }) { Text("Browser") }
                    TextButton(
                        onClick = {
                            manualCodeText = ""
                            onIntent(MainIntent.CancelOAuthSignIn)
                        }
                    ) { Text(strings.cancel) }
                    CompactActionButton("Connect", filled = true) {
                        val code = manualCodeText
                        manualCodeText = ""
                        onIntent(MainIntent.SubmitManualOAuthCode(code))
                    }
                }
            }
        }
    }
}

@Composable
private fun ProvidersSettingsPane(
    uiState: MainUiState,
    onIntent: (MainIntent) -> Unit,
    onOpenBrowser: (String) -> Unit,
    editingProfile: ModelProfile?,
    onEdit: (ModelProfile?) -> Unit,
    compact: Boolean,
) {
    val strings = LocalAppStrings.current
    val listScroll = rememberScrollState()
    val scroll = if (editingProfile == null) listScroll else key(editingProfile.id) { rememberScrollState() }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(scroll).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 12.dp),
    ) {
        editingProfile?.let { target ->
            ProfileEditorCard(
                profile = target,
                hasSavedKey = target.id in uiState.configuredKeyIds,
                apiKeyOnly = uiState.profiles.none { it.id == target.id },
                modelsFor = uiState::modelsFor,
                modelAccountTypes = uiState.modelAccounts.keys,
                catalogFeedback = uiState.catalogFeedback,
                isRefreshingCatalog = uiState.isRefreshingCatalog,
                onRefreshCatalog = { type -> onIntent(MainIntent.RefreshModelCatalog(type)) },
                onSave = { updated, newKey ->
                    onIntent(MainIntent.SaveProfile(updated, newKey))
                    onEdit(null)
                },
                onClearKey = { onIntent(MainIntent.ClearProfileKey(target.id)) },
                onDelete = if (!target.id.startsWith("default_")) {
                    {
                        onIntent(MainIntent.DeleteProfile(target.id))
                        onEdit(null)
                    }
                } else null,
                onDismiss = { onEdit(null) },
            )
            return@Column
        }
        SectionHeader(
            title = strings.accounts,
            subtitle = if (compact) null else "ChatGPT · Claude · Google Antigravity",
        )

        SubscriptionAccounts(uiState, onIntent, onOpenBrowser)

        SectionHeader(
            title = strings.profiles,
            trailing = {
                CompactActionButton("+ ${strings.add}", filled = false) {
                    onEdit(newCustomProfile())
                }
            },
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            uiState.userProfiles.forEach { profile ->
                val hasKey = profile.id in uiState.configuredKeyIds
                val oauthBundle = uiState.modelAccounts[profile.providerType]
                val isActive = profile.id == uiState.activeProfile?.id
                val statusTag = when {
                    profile.authMode == AuthMode.OAUTH_SUBSCRIPTION && oauthBundle != null -> "OAuth"
                    hasKey -> strings.apiKey
                    oauthBundle != null -> "OAuth"
                    profile.providerType.capabilities.apiKeyOptional -> strings.optionalKey
                    else -> strings.configure
                }
                val isReady = hasKey || oauthBundle != null || profile.providerType.capabilities.apiKeyOptional

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClickLabel = strings.edit) { onEdit(profile) },
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(
                        1.dp,
                        if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ProviderBrandIcon(
                            brand = resolveModelBrand(profile.providerType),
                            size = 20.dp,
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = profile.name,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                maxLines = if (compact) 2 else 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val detail = when {
                                !compact -> "${profile.providerType.displayName} · ${profile.modelId}"
                                profile.name == profile.modelId -> "${profile.providerType.displayName} · $statusTag"
                                else -> "${profile.modelId} · $statusTag"
                            }
                            Text(
                                text = detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = if (compact) 2 else 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (isActive) Icon(
                            Icons.Outlined.Check,
                            contentDescription = strings.active,
                            tint = SemanticColors.RootActive,
                            modifier = Modifier.size(18.dp),
                        )
                        if (compact) {
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null,
                                modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            Text(
                                text = statusTag,
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                color = if (isReady) SemanticColors.RootActive else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(strings.edit, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(8.dp))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileProviderPicker(
    current: ProviderType,
    compact: Boolean,
    onSelect: (ProviderType) -> Unit,
) {
    val providers = remember { ProviderType.entries.filterNot { it.capabilities.managedAgent } }
    if (compact) {
        var expanded by remember { mutableStateOf(false) }
        Box(Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                shape = RoundedCornerShape(10.dp),
            ) {
                ProviderBrandIcon(resolveModelBrand(current))
                Text(current.displayName, Modifier.weight(1f).padding(horizontal = 10.dp))
                Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(20.dp))
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.heightIn(max = 360.dp),
            ) {
                providers.forEach { type ->
                    DropdownMenuItem(
                        text = { Text(type.displayName) },
                        leadingIcon = { ProviderBrandIcon(resolveModelBrand(type)) },
                        trailingIcon = { if (current == type) Icon(Icons.Outlined.Check, null, Modifier.size(18.dp)) },
                        onClick = { expanded = false; onSelect(type) },
                    )
                }
            }
        }
    } else {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            providers.forEach { type ->
                FilterChip(
                    selected = current == type,
                    onClick = { onSelect(type) },
                    leadingIcon = { ProviderBrandIcon(resolveModelBrand(type)) },
                    label = { Text(type.displayName, style = MaterialTheme.typography.labelMedium) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileEditorCard(
    profile: ModelProfile,
    hasSavedKey: Boolean,
    modelsFor: (ProviderType, AuthMode) -> List<CatalogModel>,
    catalogFeedback: String?,
    isRefreshingCatalog: Boolean,
    onRefreshCatalog: (ProviderType) -> Unit,
    onSave: (ModelProfile, String?) -> Unit,
    onClearKey: () -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
    apiKeyOnly: Boolean = false,
    modelAccountTypes: Set<ProviderType> = emptySet(),
) {
    var name by remember(profile.id) { mutableStateOf(profile.name) }
    var providerType by remember(profile.id) { mutableStateOf(profile.providerType) }
    val canUseModelAccount = !apiKeyOnly &&
        (providerType.capabilities.supportsModelSignIn || providerType in modelAccountTypes)
    var selectedMode by remember(profile.id) { mutableStateOf(profile.authMode) }
    val authMode = if (canUseModelAccount) selectedMode else AuthMode.API_KEY
    var modelId by remember(profile.id) { mutableStateOf(profile.modelId) }
    var baseUrl by remember(profile.id) { mutableStateOf(profile.baseUrl) }
    var apiKey by remember(profile.id) { mutableStateOf("") }
    val suggestedModels = modelsFor(providerType, authMode)
    val changedEndpoint = providerType != profile.providerType ||
        baseUrl.trim().trimEnd('/') != profile.baseUrl.trimEnd('/')
    val needsNewKey = hasSavedKey && changedEndpoint
    val validEndpoint = baseUrl.trim().let {
        it.startsWith("https://") || it.startsWith("http://localhost:") || it.startsWith("http://127.0.0.1:")
    }

    val strings = LocalAppStrings.current
    CompactGroupBox(borderColor = MaterialTheme.colorScheme.outline) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(12.dp)) {
            val compact = maxWidth < 400.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(strings.editProfile, style = MaterialTheme.typography.titleSmall)
                ProfileProviderPicker(providerType, compact) { type ->
                    if (providerType != type) {
                        apiKey = ""
                        selectedMode = AuthMode.API_KEY
                        name = type.displayName
                        providerType = type
                        baseUrl = type.defaultBaseUrl
                        modelId = type.defaultModelId
                    }
                }

                if (canUseModelAccount) {
                    CompactSegmentedBar(
                        options = listOf(
                            AuthMode.OAUTH_SUBSCRIPTION to "OAuth",
                            AuthMode.API_KEY to strings.apiKey,
                        ),
                        selected = authMode,
                        onSelect = { selectedMode = it },
                    )
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    maxItemsInEachRow = if (compact) 1 else 2,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(strings.profileName) },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = modelId,
                        onValueChange = { modelId = it },
                        label = { Text(strings.modelId) },
                        modifier = Modifier.weight(1.2f),
                        singleLine = true,
                    )
                }

                if (suggestedModels.isNotEmpty() || providerType.modelsDevKey != null) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = strings.selectModel, modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (providerType.modelsDevKey != null) {
                            IconButton(onClick = { onRefreshCatalog(providerType) }, enabled = !isRefreshingCatalog) {
                                if (isRefreshingCatalog) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                else Icon(Icons.Outlined.Refresh, strings.refreshModels, Modifier.size(18.dp))
                            }
                        }
                    }
                }
                if (catalogFeedback != null && providerType.modelsDevKey != null) {
                    Text(catalogFeedback, style = MaterialTheme.typography.labelSmall)
                }
                if (suggestedModels.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        items(suggestedModels, key = { it.id }) { m ->
                            FilterChip(
                                selected = modelId == m.id,
                                onClick = {
                                    modelId = m.id
                                    name = m.name
                                },
                                leadingIcon = { ProviderBrandIcon(resolveModelBrand(providerType, m.id), size = 16.dp) },
                                label = { Text(m.name, maxLines = 1, style = MaterialTheme.typography.labelMedium) },
                            )
                        }
                    }
                }

                if (authMode == AuthMode.API_KEY) {
                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it; apiKey = "" },
                        isError = !validEndpoint,
                        label = { Text("Base URL") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        label = { Text(if (providerType.capabilities.apiKeyOptional) strings.optionalKey else strings.apiKey) },
                        supportingText = if (hasSavedKey) {
                            { Text(if (needsNewKey) strings.replaceKey else strings.keepKey) }
                        } else null,
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                ) {
                    if (hasSavedKey) TextButton(onClick = onClearKey) { Text(strings.clearKey) }
                    if (onDelete != null) {
                        IconButton(onClick = onDelete) {
                            Icon(Icons.Outlined.Delete, strings.delete, Modifier.size(18.dp))
                        }
                    }
                    TextButton(onClick = onDismiss) { Text(strings.cancel) }
                    CompactActionButton(
                        strings.save,
                        filled = true,
                        enabled = modelId.isNotBlank() && validEndpoint && (!needsNewKey || apiKey.isNotBlank()) &&
                            (!apiKeyOnly || providerType.capabilities.apiKeyOptional || apiKey.isNotBlank()),
                    ) {
                        onSave(
                            profile.copy(
                                name = name.trim().ifBlank { modelId },
                                providerType = providerType,
                                authMode = authMode,
                                modelId = modelId.trim(),
                                baseUrl = if (authMode == AuthMode.OAUTH_SUBSCRIPTION) providerType.defaultBaseUrl else baseUrl.trim(),
                            ),
                            apiKey.takeIf { it.isNotBlank() },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ImageSettings(active: ImageService?, vm: ImageSettingsViewModel = hiltViewModel()) {
    val strings = LocalAppStrings.current
    val failed by vm.failed.collectAsStateWithLifecycle()
    var editing by remember(active) { mutableStateOf<ImageService?>(null) }
    var input by remember(editing) { mutableStateOf("") }
    SectionHeader(title = strings.imageTools, subtitle = strings.imageHelp)
    CompactGroupBox {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(active?.label ?: strings.localDrawing, style = MaterialTheme.typography.titleSmall)
            if (editing == null) {
                ImageService.entries.forEach { service ->
                    OutlinedButton(onClick = { editing = service }, modifier = Modifier.fillMaxWidth()) {
                        Text(service.label)
                    }
                }
                if (active != null) TextButton(onClick = { vm.select(null) }) { Text(strings.forgetImageKey) }
            } else {
                val service = checkNotNull(editing)
                OutlinedTextField(
                    value = input, onValueChange = { input = it }, singleLine = true,
                    label = { Text("${service.label} · API") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(strings.imageConsent, style = MaterialTheme.typography.bodySmall)
                FlowRow {
                    Button(onClick = {
                        vm.select(service, input)
                        input = ""
                        editing = null
                    }, enabled = input.isNotBlank()) { Text(strings.save) }
                    TextButton(onClick = { editing = null }) { Text(strings.cancel) }
                }
            }
            if (failed) Text(strings.fileFailed, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun AgentSettingsPane(
    uiState: MainUiState,
    onIntent: (MainIntent) -> Unit,
) {
    val strings = LocalAppStrings.current
    var instructions by remember(uiState.settings.customInstructions) {
        mutableStateOf(uiState.settings.customInstructions)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionHeader(
            title = strings.agentMode,
            subtitle = strings.readOnlyHint,
        )
        CompactSegmentedBar(
            options = listOf(
                AgentMode.ROOT to if (uiState.rootStatus.isGranted) strings.rootModeHint else strings.defaultAccess,
                AgentMode.PLAN to strings.planModeHint,
            ),
            selected = uiState.settings.agentMode,
            onSelect = { onIntent(MainIntent.SetAgentMode(it)) },
        )

        ImageSettings(uiState.settings.imageService)

        SectionHeader(
            title = strings.customInstructionsTitle,
            subtitle = strings.customInstructionsSubtitle,
            trailing = {
                if (instructions != uiState.settings.customInstructions) {
                    CompactActionButton(strings.save, filled = true) {
                        onIntent(MainIntent.SetCustomInstructions(instructions))
                    }
                } else {
                    Text(
                        text = strings.saved,
                        style = MaterialTheme.typography.labelSmall,
                        color = SemanticColors.RootActive,
                    )
                }
            },
        )

        OutlinedTextField(
            value = instructions,
            onValueChange = { instructions = it },
            placeholder = { Text(strings.customInstructionsPlaceholder, style = MaterialTheme.typography.bodySmall) },
            minLines = 3,
            maxLines = 7,
            textStyle = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun RootSafetySettingsPane(
    uiState: MainUiState,
    onIntent: (MainIntent) -> Unit,
) {
    val root = uiState.rootStatus
    val policy = uiState.settings.approvalPolicy
    val strings = LocalAppStrings.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionHeader(
            title = strings.accessTitle,
            subtitle = strings.accessHint,
        )
        CompactSegmentedBar(
            options = listOf(DeviceMode.DEFAULT to strings.defaultAccess, DeviceMode.ROOTED to strings.rootedAccess),
            selected = uiState.settings.deviceMode ?: DeviceMode.DEFAULT,
            onSelect = { onIntent(MainIntent.SelectDeviceMode(it)) },
        )
        if (uiState.settings.deviceMode == DeviceMode.ROOTED) {
            SectionHeader(title = strings.rootStatus)

            CompactGroupBox {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (root.isGranted) SemanticColors.RootActive else SemanticColors.Tier2)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (root.isGranted) {
                                "${root.provider.label} · uid ${root.uid} · Termux: ${if (root.termuxDetected) strings.yes else strings.no}"
                            } else {
                                strings.rootUnavailable
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        )
                        if (root.deviceSummary.isNotBlank()) {
                            Text(
                                text = root.deviceSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    CompactActionButton(strings.retry) { onIntent(MainIntent.RecheckRoot) }
                }
            }
        }

        SectionHeader(title = strings.policy)

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CompactGroupBox {
                CompactSwitchRow(
                    title = "Auto-approve Tier 0 (Read-Only)",
                    subtitle = "ls, getprop, logcat -d, dumpsys, web_search, screencap",
                    checked = policy.autoApproveTier0,
                    onCheckedChange = { onIntent(MainIntent.SetApprovalPolicy(policy.copy(autoApproveTier0 = it))) },
                )
            }
            CompactGroupBox {
                CompactSwitchRow(
                    title = "Auto-approve Tier 1 (Mutating)",
                    subtitle = "File writes, settings put, pm disable",
                    checked = policy.autoApproveTier1,
                    onCheckedChange = { onIntent(MainIntent.SetApprovalPolicy(policy.copy(autoApproveTier1 = it))) },
                )
            }
            CompactGroupBox(borderColor = SemanticColors.Tier2.copy(alpha = 0.6f)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Tier 2 (Destructive) — Locked Always Ask",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            color = SemanticColors.Tier2,
                        )
                        Text(
                            text = "/dev/block, dd, mkfs, rm -rf, rw system mounts, pm uninstall, reboot",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (!root.isGranted) return@Column
        SectionHeader(
            title = strings.snapshotsTitle,
            trailing = {
                IconButton(onClick = { onIntent(MainIntent.RefreshSnapshots) }) {
                    Icon(Icons.Outlined.Refresh, contentDescription = strings.snapshotsTitle, modifier = Modifier.size(18.dp))
                }
            },
        )

        uiState.snapshotFeedback?.let { fb ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(fb, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(
                        onClick = { onIntent(MainIntent.ClearSnapshotFeedback) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) { Text("OK", style = MaterialTheme.typography.labelMedium) }
                }
            }
        }

        if (uiState.snapshots.isEmpty()) {
            Text(
                text = strings.snapshotsEmpty,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val fmt = rememberTimestampFormat()
            CompactGroupBox {
                uiState.snapshots.forEachIndexed { idx, snap ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = snap.originalPath,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${snap.sizeBytes} B · ${if (snap.createdAtMillis > 0) fmt.format(Date(snap.createdAtMillis)) else ""}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { onIntent(MainIntent.RestoreSnapshot(snap)) }) {
                            Icon(Icons.Outlined.Restore, contentDescription = strings.restore, modifier = Modifier.size(17.dp))
                        }
                        IconButton(onClick = { onIntent(MainIntent.DeleteSnapshot(snap)) }) {
                            Icon(Icons.Outlined.Delete, contentDescription = strings.delete, modifier = Modifier.size(17.dp))
                        }
                    }
                    if (idx < uiState.snapshots.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Switch(checked = checked, onCheckedChange = null)
        }
        Text(
            text = subtitle,
            modifier = Modifier.padding(top = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AppearanceSettingsPane(
    uiState: MainUiState,
    onIntent: (MainIntent) -> Unit,
) {
    val strings = LocalAppStrings.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SectionHeader(
            title = strings.themeTitle,
        )
        CompactSegmentedBar(
            options = listOf(
                ThemeMode.SYSTEM to strings.systemLanguage,
                ThemeMode.DARK to strings.dark,
                ThemeMode.LIGHT to strings.light,
            ),
            selected = uiState.settings.themeMode,
            onSelect = { onIntent(MainIntent.SetThemeMode(it)) },
        )

        SectionHeader(title = strings.appLanguageTitle)
        LanguagePicker(LanguageUse.INTERFACE, uiState.settings.appLanguage.tag) { tag ->
            onIntent(MainIntent.SetAppLanguage(AppLanguage.entries.first { it.tag == tag }))
        }
        SectionHeader(title = strings.replyLanguage, subtitle = strings.replyHint)
        LanguagePicker(LanguageUse.REPLY, uiState.settings.replyLocaleTag) { tag ->
            onIntent(MainIntent.SetReplyLocale(tag))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WhisperSettings(enabled: Boolean, paid: Boolean, vm: WhisperViewModel = hiltViewModel()) {
    val status by vm.state.collectAsStateWithLifecycle()
    val failure by vm.error.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    CompactGroupBox {
        if (status == ModelStatus.Ready) {
            CompactSwitchRow(
                title = "Use Whisper Small",
                subtitle = when {
                    paid -> "Local preview only. Turn on to switch from OpenAI to offline dictation."
                    enabled -> "On-device dictation. Turn off to use Android."
                    else -> "Android dictation is active."
                },
                checked = enabled,
                onCheckedChange = vm::select,
            )
        }
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (status != ModelStatus.Ready) Text("Whisper Small", style = MaterialTheme.typography.titleSmall)
            Text(
                "Multilingual · 488 MB · Offline when selected. Optional AI correction sends the transcript to your provider.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when (val current = status) {
                ModelStatus.Unsupported -> Text("Whisper is unavailable on this device.")
                ModelStatus.Checking -> LinearProgressIndicator(Modifier.fillMaxWidth())
                is ModelStatus.Missing -> {
                    if (current.bytes > 0) Text("${current.bytes / 1_000_000} MB saved", style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = vm::download) {
                            Text(if (current.bytes == 0L) "Download" else "Resume")
                        }
                        if (current.bytes > 0) TextButton(onClick = { confirm = true }) { Text("Remove") }
                    }
                }
                is ModelStatus.Downloading -> {
                    LinearProgressIndicator(
                        progress = { current.bytes.toFloat() / MODEL_BYTES },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${current.bytes / 1_000_000} / 488 MB", modifier = Modifier.weight(1f))
                        TextButton(onClick = vm::cancel) { Text("Pause") }
                    }
                }
                ModelStatus.Verifying -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Verifying model…")
                }
                ModelStatus.Ready -> TextButton(onClick = { confirm = true }) { Text("Remove model") }
            }
            failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Remove Whisper Small?") },
            text = { Text(if (paid) "OpenAI will continue without a local preview." else "Android dictation will be used. You can download the model again.") },
            confirmButton = { TextButton(onClick = { confirm = false; vm.remove() }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PaidDictationSettings(uiState: MainUiState, vm: PaidDictationViewModel = hiltViewModel()) {
    val strings = LocalAppStrings.current
    val hasKey by vm.hasKey.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val ref = uiState.settings.transcriptionKeyRef
    val profile = uiState.openAiVoiceProfile
    var editing by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    CompactGroupBox {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(if (ref == null) "OpenAI GPT-Transcribe" else "OpenAI GPT-Transcribe · ${strings.active}",
                style = MaterialTheme.typography.titleSmall)
            Text(
                strings.paidVoiceHint,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (ref != null) {
                Text(if (ref == VOICE_KEY) strings.usingVoiceKey else strings.usingProviderKey,
                    style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = vm::disable) { Text(strings.switchToAndroid) }
            } else {
                if (profile != null) {
                    OutlinedButton(onClick = { vm.useProfile(profile.id) }) { Text("${strings.useProviderKey} · ${profile.name}") }
                }
                if (editing) {
                    OutlinedTextField(
                        value = input, onValueChange = { input = it }, singleLine = true,
                        label = { Text(strings.openaiKey) },
                        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                    )
                    FlowRow {
                        Button(enabled = input.isNotBlank(), onClick = {
                            vm.enable(input)
                            input = ""
                            editing = false
                        }) { Text(strings.enablePaidVoice) }
                        TextButton(onClick = { editing = false; input = "" }) { Text(strings.cancel) }
                    }
                } else if (hasKey) {
                    OutlinedButton(onClick = { vm.enable("") }) { Text(strings.useSavedKey) }
                } else {
                    TextButton(onClick = { editing = true }) { Text(strings.addVoiceKey) }
                }
            }
            if (hasKey) TextButton(onClick = { vm.remove(ref == VOICE_KEY) }) { Text(strings.removeVoiceKey) }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun VoiceSettingsPane(
    uiState: MainUiState,
    onIntent: (MainIntent) -> Unit,
) {
    val strings = LocalAppStrings.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionHeader(title = strings.dictation)
        val paid = uiState.settings.transcriptionKeyRef != null
        PaidDictationSettings(uiState)
        WhisperSettings(uiState.settings.useWhisper, paid)
        CompactGroupBox {
            CompactSwitchRow(
                title = strings.autoCorrect,
                subtitle = "${strings.costHint}\n\n${uiState.dictationModelSummary}",
                checked = uiState.settings.autoCorrectDictation,
                onCheckedChange = { onIntent(MainIntent.SetAutoCorrectDictation(it)) },
            )
        }

        SectionHeader(title = "TTS")
        CompactGroupBox {
            CompactSwitchRow(
                title = strings.autoSpeakTitle,
                subtitle = strings.autoSpeakSubtitle,
                checked = uiState.settings.ttsEnabled,
                onCheckedChange = { onIntent(MainIntent.SetTtsEnabled(it)) },
            )
        }

        SectionHeader(title = strings.speechLanguage, subtitle = strings.speechHint)
        LanguagePicker(LanguageUse.SPEECH, uiState.settings.speechLocaleTag) { tag ->
            onIntent(MainIntent.SetSpeechLocale(tag))
        }
    }
}

@Composable
private fun AuditSettingsPane(
    uiState: MainUiState,
    onIntent: (MainIntent) -> Unit,
) {
    val formatter = rememberTimestampFormat(seconds = true)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SectionHeader(
            title = LocalAppStrings.current.auditTab,
            subtitle = "Recorded root tool executions with risk tier and exit code.",
            trailing = if (uiState.auditLogs.isNotEmpty()) {
                {
                    TextButton(
                        onClick = { onIntent(MainIntent.ClearAuditLogs) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) { Text("Clear", style = MaterialTheme.typography.labelMedium) }
                }
            } else null,
        )

        if (uiState.auditLogs.isEmpty()) {
            Text(
                text = "No root commands executed yet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                items(uiState.auditLogs, key = { it.id }) { entry ->
                    val tierColor = when (entry.riskTier) {
                        RiskTier.TIER_0_READ_ONLY -> SemanticColors.Tier0
                        RiskTier.TIER_1_MUTATING -> SemanticColors.Tier1
                        RiskTier.TIER_2_DESTRUCTIVE -> SemanticColors.Tier2
                    }
                    CompactGroupBox {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(tierColor)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.commandSummary,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${entry.toolName} · ${if (!entry.approved) "DENIED" else "exit ${entry.exitCode ?: "?"} · ${entry.durationMillis}ms"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = formatter.format(Date(entry.timestampMillis)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
