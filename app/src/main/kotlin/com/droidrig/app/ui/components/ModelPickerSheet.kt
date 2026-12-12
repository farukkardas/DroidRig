package com.droidrig.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.droidrig.app.ui.i18n.LocalAppStrings
import com.droidrig.app.ui.i18n.matchesSearch
import com.droidrig.app.ui.screens.ProfileEditorCard
import com.droidrig.app.ui.state.MainIntent
import com.droidrig.app.ui.state.MainUiState
import com.droidrig.core.model.AuthMode
import com.droidrig.core.model.CatalogModel
import com.droidrig.core.model.ModelProfile
import com.droidrig.core.model.ProviderType
import com.droidrig.core.model.ThinkingLevel

private data class ModelRow(
    val id: String,
    val name: String,
    val profile: ModelProfile? = null,
    val setup: Boolean = false,
)

private fun MainUiState.ready(type: ProviderType) =
    connected(type) || profiles.any { it.providerType == type &&
        (it.id in configuredKeyIds || type.capabilities.apiKeyOptional) }

private fun MainUiState.rows(type: ProviderType, search: String): List<ModelRow> {
    val mode = modelAuthMode(type)
    val tiered = type.capabilities.usesTieredModelIds && mode == AuthMode.OAUTH_SUBSCRIPTION
    val catalog = modelsFor(type, mode)
    val fromAccount = connected(type) && (type.capabilities.managedAgent ||
        (mode == AuthMode.OAUTH_SUBSCRIPTION && !subscriptionModels[type].isNullOrEmpty()))
    val saved = if (fromAccount) emptyList() else profiles.filter { it.providerType == type }
        .map { profile ->
            val name = if (profile.name != type.displayName) profile.name
                else catalog.firstOrNull { it.id == profile.modelId }?.name ?: profile.modelId
            ModelRow(profile.modelId, name, profile, !connected(type) &&
                profile.id !in configuredKeyIds && !type.capabilities.apiKeyOptional)
        }
    val options = if (tiered) deduplicateTieredModels(catalog) else catalog
    val setup = !ready(type)
    val all = saved + options.filterNot { item -> saved.any { it.id == item.id } }.map {
        ModelRow(it.id, if (tiered) cleanTierDisplayName(it.name) else it.name, setup = setup)
    }
    val query = search.trim()
    return if (query.isEmpty() || type.displayName.matchesSearch(query)) all
        else all.filter { it.id.matchesSearch(query) || it.name.matchesSearch(query) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupedModelPickerSheet(
    uiState: MainUiState,
    onIntent: (MainIntent) -> Unit,
    onOpenBrowser: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val colors = MaterialTheme.colorScheme
    val providers = remember(uiState.profiles, uiState.modelAccounts.keys, uiState.agentConnected, uiState.configuredKeyIds) {
        ProviderType.entries.sortedBy { type -> when {
            uiState.connected(type) -> 0
            uiState.profiles.any { it.providerType == type && it.id in uiState.configuredKeyIds } -> 1
            type.capabilities.managedAgent || type.capabilities.supportsModelSignIn -> 2
            else -> 3
        } }
    }
    val active = uiState.activeProfile
    var provider by remember {
        val configured = active?.takeIf { uiState.connected(it.providerType) || it.id in uiState.configuredKeyIds ||
            (it.providerType.capabilities.apiKeyOptional && it.id == uiState.settings.activeProfileId) }
        mutableStateOf(configured?.providerType ?: providers.first())
    }
    var setup by remember { mutableStateOf<ModelProfile?>(null) }
    var search by remember(provider) { mutableStateOf("") }
    val managed = provider.capabilities.managedAgent
    val connected = uiState.connected(provider)
    val signingIn = uiState.signingInProvider == provider
    val rows = remember(provider, search, uiState.catalogModels, uiState.profiles, uiState.agentCatalog,
        uiState.configuredKeyIds, uiState.subscriptionModels, active, connected) { uiState.rows(provider, search) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetMaxWidth = 760.dp,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surfaceContainerLow,
    ) {
        setup?.let { target ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding()) {
                ProfileEditorCard(
                    profile = target,
                    hasSavedKey = target.id in uiState.configuredKeyIds,
                    modelsFor = uiState::modelsFor,
                    modelAccountTypes = uiState.modelAccounts.keys,
                    catalogFeedback = uiState.catalogFeedback,
                    isRefreshingCatalog = uiState.isRefreshingCatalog,
                    onRefreshCatalog = { onIntent(MainIntent.RefreshModelCatalog(it)) },
                    onSave = { profile, key ->
                        onIntent(MainIntent.SaveProfile(profile, key, activate = true))
                        onDismiss()
                    },
                    onClearKey = { onIntent(MainIntent.ClearProfileKey(target.id)) },
                    onDelete = null,
                    onDismiss = { setup = null },
                )
            }
            return@ModalBottomSheet
        }
        BoxWithConstraints(Modifier.fillMaxWidth().fillMaxHeight(.78f).navigationBarsPadding()) {
            val wide = maxWidth >= 580.dp
            Row(Modifier.fillMaxSize()) {
                LazyColumn(Modifier.width(54.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                    items(providers, key = { it.name }) { type ->
                        val selected = type == provider
                        Box(
                            Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))
                                .background(if (selected) colors.surfaceContainerHighest else Color.Transparent)
                                .selectable(selected, role = Role.Tab) { provider = type }
                                .semantics { contentDescription = type.displayName },
                            contentAlignment = Alignment.Center,
                        ) {
                            ProviderBrandIcon(resolveModelBrand(type), size = 21.dp,
                                tint = if (uiState.ready(type) || selected) colors.onSurface else colors.onSurfaceVariant)
                            if (selected) Box(Modifier.align(Alignment.CenterEnd).size(3.dp, 22.dp)
                                .background(colors.onSurface, RoundedCornerShape(3.dp)))
                        }
                    }
                }
                VerticalDivider(color = colors.outlineVariant)
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(provider.displayName, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (!managed || connected) IconButton(
                            onClick = { onIntent(MainIntent.RefreshModelCatalog(provider)) },
                            enabled = if (managed) !uiState.agentLoading else !uiState.isRefreshingCatalog,
                        ) { Icon(Icons.Outlined.Refresh, strings.refreshModels, Modifier.size(19.dp)) }
                        IconButton(onClick = { onDismiss(); onOpenSettings() }) {
                            Icon(Icons.Outlined.Settings, strings.settings, Modifier.size(19.dp))
                        }
                    }
                    if (rows.isNotEmpty() || search.isNotEmpty()) {
                        TextField(
                            value = search, onValueChange = { search = it }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text(strings.modelSearch, style = MaterialTheme.typography.bodyMedium) },
                            leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(18.dp)) },
                            colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent, unfocusedIndicatorColor = colors.outlineVariant),
                        )
                    }
                    if (managed && uiState.agentLoading || !managed && uiState.isRefreshingCatalog)
                        LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
                    if (!wide && active?.providerType == provider && uiState.ready(provider))
                        ReasoningOptions(uiState, managed, false, onIntent)
                    key(provider, search) {
                        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
                            if (managed) item {
                                Text(uiState.agentIssue?.let(strings::agentMessage) ?: strings.chatOnly,
                                    Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (uiState.agentIssue != null) colors.error else colors.onSurfaceVariant)
                            }
                            if (!connected && (managed || provider.capabilities.supportsModelSignIn)) item {
                                Button(
                                    onClick = {
                                        if (signingIn) onIntent(MainIntent.CancelOAuthSignIn)
                                        else onIntent(MainIntent.SignInSubscription(provider, onOpenBrowser))
                                    },
                                    enabled = signingIn || uiState.signingInProvider == null,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth(),
                                ) { Text(if (signingIn) strings.cancel else strings.oauthSignIn) }
                            }
                            if (managed && connected && !uiState.agentLoading && uiState.agentIssue != null) item {
                                TextButton(onClick = { onIntent(MainIntent.RefreshModelCatalog(provider)) }) { Text(strings.retry) }
                            }
                            if (!managed && connected && uiState.modelAuthMode(provider) == AuthMode.OAUTH_SUBSCRIPTION &&
                                uiState.subscriptionModels[provider].isNullOrEmpty()) item {
                                Text(strings.publicCatalog, Modifier.padding(12.dp), color = colors.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            if (rows.isEmpty() && search.isNotEmpty()) item {
                                Text(strings.noMatch, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                            }
                            if (provider.capabilities.customEndpoint && rows.isEmpty() && search.isBlank()) item {
                                TextButton(onClick = {
                                    setup = uiState.modelProfile(provider, provider.defaultModelId, provider.displayName)
                                }) { Text(strings.configure) }
                            }
                            items(rows, key = { it.profile?.let { p -> "profile_${p.id}" } ?: "model_${it.id}" }) { model ->
                                val selected = active?.providerType == provider && when {
                                    model.profile != null -> active.id == model.profile.id
                                    provider.capabilities.usesTieredModelIds -> stripTierSuffix(active.modelId) == stripTierSuffix(model.id)
                                    else -> active.modelId == model.id
                                }
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                        .background(if (selected) colors.surfaceContainerHigh else Color.Transparent)
                                        .clickable {
                                            if (model.setup) {
                                                setup = model.profile ?: uiState.modelProfile(provider, model.id, model.name)
                                            } else {
                                                onIntent(if (model.profile != null) MainIntent.SelectProfile(model.profile.id)
                                                    else MainIntent.SelectGroupedModel(provider, model.id, model.name))
                                                onDismiss()
                                            }
                                        }.padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    ProviderBrandIcon(resolveModelBrand(provider, if (managed) "" else model.id))
                                    Text(model.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (model.setup) Text(strings.configure, style = MaterialTheme.typography.labelSmall,
                                        color = colors.onSurfaceVariant)
                                    else if (selected) Icon(Icons.Outlined.Check, null, Modifier.size(17.dp))
                                }
                            }
                        }
                    }
                }
                if (wide && active?.providerType == provider && uiState.ready(provider)) {
                    ReasoningOptions(uiState, managed, true, onIntent)
                }
            }
        }
    }
}

@Composable
private fun ReasoningOptions(state: MainUiState, managed: Boolean, wide: Boolean, onIntent: (MainIntent) -> Unit) {
    val strings = LocalAppStrings.current
    val colors = MaterialTheme.colorScheme
    val levels = if (managed) {
        val config = state.agentCatalog?.takeIf { it.selectedId == state.activeProfile?.modelId } ?: return
        if (config.reasoning.isEmpty()) return
        config.reasoning.map { Triple(it.label, it.value == (state.agentLevel ?: config.reasoningId), MainIntent.SetAgentLevel(it.value)) }
    } else ThinkingLevel.entries.map { Triple(it.label, it == state.settings.thinkingLevel, MainIntent.SetThinkingLevel(it)) }
    val choices: @Composable () -> Unit = {
        levels.forEach { (label, selected, intent) ->
            Row(
                (if (wide) Modifier.fillMaxWidth() else Modifier).heightIn(min = 46.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (selected) colors.surfaceContainerHighest else Color.Transparent)
                    .selectable(selected, role = Role.RadioButton) { onIntent(intent) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (selected) Icon(Icons.Outlined.Check, null, Modifier.size(14.dp))
                Text(label, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    if (wide) {
        VerticalDivider(color = colors.outlineVariant)
        Column(Modifier.width(164.dp).verticalScroll(rememberScrollState()).padding(10.dp)) {
            Text(strings.reasoning, Modifier.padding(8.dp), style = MaterialTheme.typography.titleSmall)
            choices()
        }
    } else {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(6.dp)
            .semantics { contentDescription = strings.reasoning }) { choices() }
    }
}

private val TIER_SUFFIX_REGEX = Regex("-(minimal|low|medium|high)$", RegexOption.IGNORE_CASE)
private val DISPLAY_TIER_REGEX = Regex("\\s*\\((Minimal|Low|Medium|High)\\)$", RegexOption.IGNORE_CASE)

internal fun stripTierSuffix(modelId: String): String =
    modelId.replace(TIER_SUFFIX_REGEX, "").lowercase()

internal fun cleanTierDisplayName(name: String): String =
    name.replace(DISPLAY_TIER_REGEX, "").trim()

private fun deduplicateTieredModels(models: List<CatalogModel>): List<CatalogModel> {
    val seen = linkedMapOf<String, CatalogModel>()
    for (m in models) {
        val base = stripTierSuffix(m.id)
        if (base !in seen) {
            seen[base] = m
        }
    }
    return seen.values.toList()
}
