package com.droidrig.app.ui.state

import com.droidrig.core.model.takeSafe
import android.content.Context
import com.droidrig.app.artifacts.ImageGeneration
import com.droidrig.app.artifacts.ArtifactFiles
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.droidrig.app.media.AttachmentFailure
import com.droidrig.app.media.AttachmentProblem
import com.droidrig.app.media.AttachmentReader
import com.droidrig.app.service.AgentForegroundService
import com.droidrig.app.service.AgentKillSwitchBus
import com.droidrig.app.ui.components.cleanTierDisplayName
import com.droidrig.app.ui.components.stripTierSuffix
import com.droidrig.core.agent.AgentEngine
import com.droidrig.core.agent.ContextCompactor
import com.droidrig.core.agent.DictationCorrector
import com.droidrig.core.agent.DictationResult
import com.droidrig.core.agent.ToolExecutionPipeline
import com.droidrig.core.auth.OAuthAccountManager
import com.droidrig.app.auth.GoogleAuthorizationError
import com.droidrig.app.ui.i18n.messageResource
import com.droidrig.app.antigravity.AntigravityAgent
import com.droidrig.app.antigravity.AgentSignIn
import com.droidrig.core.agent.acp.AcpCatalog
import com.droidrig.core.agent.acp.AcpFailure
import com.droidrig.core.agent.acp.AcpIssue
import com.droidrig.core.data.ConversationRepository
import com.droidrig.core.data.ModelProfileRepository
import com.droidrig.core.data.SettingsRepository
import com.droidrig.core.model.AgentEvent
import com.droidrig.core.model.AgentMode
import com.droidrig.core.model.AgentState
import com.droidrig.core.model.AppClock
import com.droidrig.core.model.AppDispatchers
import com.droidrig.core.model.AppLanguage
import com.droidrig.core.model.AppSettings
import com.droidrig.core.model.ApprovalDecision
import com.droidrig.core.model.ApprovalGate
import com.droidrig.core.model.ApprovalPolicy
import com.droidrig.core.model.ApprovalRequest
import com.droidrig.core.model.AuditEntry
import com.droidrig.core.model.AuditRepository
import com.droidrig.core.model.AuthMode
import com.droidrig.core.model.BackupSnapshot
import com.droidrig.core.model.CatalogModel
import com.droidrig.core.model.ChatAttachment
import com.droidrig.core.model.ChatMessageItem
import com.droidrig.core.model.ChatToolRecord
import com.droidrig.core.model.ConversationSummary
import com.droidrig.core.model.LlmMessage
import com.droidrig.core.model.LlmRole
import com.droidrig.core.model.ManualOAuthChallenge
import com.droidrig.core.model.ModelCatalogService
import com.droidrig.core.model.ModelProfile
import com.droidrig.core.model.OAuthTokenBundle
import com.droidrig.core.model.ProviderType
import com.droidrig.core.model.RootProviderKind
import com.droidrig.core.model.RootStatus
import com.droidrig.core.model.DeviceMode
import com.droidrig.core.model.RootAccess
import com.droidrig.core.model.SecretStore
import com.droidrig.core.model.ShellExecutor
import com.droidrig.core.model.SnapshotManager
import com.droidrig.core.model.ThemeMode
import com.droidrig.core.model.ThinkingLevel
import com.droidrig.core.root.InteractiveRootTerminal
import com.droidrig.core.root.TerminalSessionState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import javax.inject.Inject

enum class RootCheckPhase {
    CHOOSE,
    CHECKING,
    GRANTED,
    DENIED_PROMPT,
    LIMITED_MODE,
}

data class MainUiState(
    val rootCheckPhase: RootCheckPhase = RootCheckPhase.CHECKING,
    val rootStatus: RootStatus = RootStatus(isGranted = false, provider = RootProviderKind.NONE),
    val settings: AppSettings = AppSettings(),
    val profiles: List<ModelProfile> = emptyList(),
    val configuredKeyIds: Set<String> = emptySet(),
    val conversations: List<ConversationSummary> = emptyList(),
    val activeConversationId: String? = null,
    val messages: List<ChatMessageItem> = emptyList(),
    val streamingThinking: String = "",
    val streamingThinkingStartMillis: Long = 0L,
    val streamingText: String = "",
    val agentState: AgentState = AgentState.Idle,
    val pendingApproval: ApprovalRequest? = null,
    val composerText: String = "",
    val dictation: PendingDictation? = null,
    val pendingAttachments: List<ChatAttachment> = emptyList(),
    val readingAttachment: Boolean = false,
    val attachmentProblem: AttachmentProblem? = null,
    val errorBanner: String? = null,
    val auditLogs: List<AuditEntry> = emptyList(),
    val catalogModels: Map<ProviderType, List<CatalogModel>> = emptyMap(),
    val isRefreshingCatalog: Boolean = false,
    val catalogFeedback: String? = null,
    val subscriptionModels: Map<ProviderType, List<CatalogModel>> = emptyMap(),
    val agentCatalog: AcpCatalog? = null,
    val agentConnected: Boolean = false,
    val agentLoading: Boolean = false,
    val agentIssue: AcpIssue? = null,
    val agentSignIn: AgentSignIn? = null,
    val agentLevel: String? = null,
    val oauthAccounts: Map<ProviderType, OAuthTokenBundle> = emptyMap(),
    val signingInProvider: ProviderType? = null,
    val pendingManualChallenge: ManualOAuthChallenge? = null,
    val authFeedback: String? = null,
    val googleAuthError: GoogleAuthorizationError? = null,
    val estimatedTokens: Int = 0,
    val snapshots: List<BackupSnapshot> = emptyList(),
    val snapshotFeedback: String? = null,
) {
    val modelAccounts: Map<ProviderType, OAuthTokenBundle>
        get() = oauthAccounts.filterValues { !it.identityOnly }

    fun connected(type: ProviderType): Boolean =
        if (type.capabilities.managedAgent) agentConnected else type in modelAccounts

    fun modelsFor(type: ProviderType, mode: AuthMode): List<CatalogModel> {
        if (type.capabilities.managedAgent) return agentCatalog?.models.orEmpty()
        if (mode == AuthMode.OAUTH_SUBSCRIPTION && type in modelAccounts) {
            subscriptionModels[type]?.takeIf { it.isNotEmpty() }?.let { available ->
                val names = catalogModels[type].orEmpty().associate { it.id to it.name }
                return available.map { model ->
                    if (model.name != model.id) model else model.copy(name = names[model.id] ?: model.id)
                }
            }
        }
        return catalogModels[type].orEmpty()
    }

    val activeProfile: ModelProfile?
        get() = profiles.firstOrNull { it.id == settings.activeProfileId } ?: profiles.firstOrNull()

    fun preferredProfile(type: ProviderType): ModelProfile? {
        val matching = profiles.filter { it.providerType == type }
        return matching.firstOrNull {
            it.id == activeProfile?.id && (it.id in configuredKeyIds ||
                (it.authMode == AuthMode.OAUTH_SUBSCRIPTION && type in modelAccounts))
        }
            ?: matching.firstOrNull { it.id in configuredKeyIds }
            ?: matching.firstOrNull { it.id == activeProfile?.id }
            ?: matching.firstOrNull()
    }

    fun modelAuthMode(type: ProviderType, existing: ModelProfile? = preferredProfile(type)): AuthMode =
        if (type in modelAccounts && (existing?.authMode == AuthMode.OAUTH_SUBSCRIPTION || existing?.id !in configuredKeyIds)) {
            AuthMode.OAUTH_SUBSCRIPTION
        } else AuthMode.API_KEY

    fun modelProfile(type: ProviderType, modelId: String, displayName: String): ModelProfile {
        val existing = preferredProfile(type)
        val mode = modelAuthMode(type, existing)
        return existing?.copy(name = displayName, modelId = modelId, authMode = mode)
            ?: ModelProfile(UUID.randomUUID().toString(), displayName, type, modelId, type.defaultBaseUrl, mode)
    }

    val isRunning: Boolean
        get() = agentState !is AgentState.Idle && agentState !is AgentState.Failed
}

sealed interface MainIntent {
    data object RecheckRoot : MainIntent
    data object FinishOnboarding : MainIntent
    data class SelectDeviceMode(val mode: DeviceMode) : MainIntent
    data class UpdateComposer(val text: String) : MainIntent
    data class AppendVoiceTranscript(
        val transcript: String,
        val target: ModelProfile?,
    ) : MainIntent
    data class SetAutoCorrectDictation(val enabled: Boolean) : MainIntent
    data class AddAttachmentUri(val uri: Uri) : MainIntent
    data class RemoveAttachment(val id: String) : MainIntent
    data object SendMessage : MainIntent
    data class SendQuickPrompt(val prompt: String) : MainIntent
    data object StopAgent : MainIntent
    data class RespondApproval(val decision: ApprovalDecision) : MainIntent
    data object NewConversation : MainIntent
    data class SelectConversation(val id: String) : MainIntent
    data class RenameConversation(val id: String, val title: String) : MainIntent
    data class TogglePinConversation(val id: String, val pinned: Boolean) : MainIntent
    data class DeleteConversation(val id: String) : MainIntent
    data class RetryAssistantTurn(val firstTurnTimestampMillis: Long) : MainIntent
    data class EditUserMessageAndResend(val message: ChatMessageItem, val newText: String) : MainIntent
    data class SelectProfile(val profileId: String) : MainIntent
    data class SelectAccountModel(val providerType: ProviderType, val model: CatalogModel) : MainIntent
    data class SelectGroupedModel(val providerType: ProviderType, val modelId: String, val displayName: String) : MainIntent
    data class SetThinkingLevel(val level: ThinkingLevel) : MainIntent
    data class SetAgentLevel(val value: String?) : MainIntent
    data class SetAgentMode(val mode: AgentMode) : MainIntent
    data class SetCustomInstructions(val text: String) : MainIntent
    data class SetAppLanguage(val language: AppLanguage) : MainIntent
    data class SetTtsEnabled(val enabled: Boolean) : MainIntent
    data object RefreshSnapshots : MainIntent
    data class RestoreSnapshot(val snapshot: BackupSnapshot) : MainIntent
    data class DeleteSnapshot(val snapshot: BackupSnapshot) : MainIntent
    data object ClearSnapshotFeedback : MainIntent
    data object EnsureTerminalStarted : MainIntent
    data class SendTerminalCommand(val command: String) : MainIntent
    data object InterruptTerminal : MainIntent
    data object ClearTerminal : MainIntent
    data class ToggleTerminalTermux(val useTermux: Boolean) : MainIntent
    data class SaveProfile(val profile: ModelProfile, val newApiKey: String?, val activate: Boolean = false) : MainIntent
    data class DeleteProfile(val profileId: String) : MainIntent
    data class ClearProfileKey(val profileId: String) : MainIntent
    data class SetThemeMode(val mode: ThemeMode) : MainIntent
    data class SetApprovalPolicy(val policy: ApprovalPolicy) : MainIntent
    data class SetReplyLocale(val localeTag: String) : MainIntent
    data class SetSpeechLocale(val localeTag: String) : MainIntent
    data object ClearAuditLogs : MainIntent
    data object DismissError : MainIntent
    data class RefreshModelCatalog(val providerType: ProviderType) : MainIntent
    class SignInSubscription(
        val providerType: ProviderType,
        val openBrowser: (String) -> Unit,
    ) : MainIntent
    data class SubmitManualOAuthCode(val codeInput: String) : MainIntent
    data object CancelOAuthSignIn : MainIntent
    data class AgentBrowserResult(val page: AgentSignIn, val opened: Boolean) : MainIntent
    data class SignOutSubscription(val providerType: ProviderType) : MainIntent
    data object ClearAuthFeedback : MainIntent
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class MainViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val agentEngine: AgentEngine,
    private val antigravity: AntigravityAgent,
    private val dictationCorrector: DictationCorrector,
    private val pipeline: ToolExecutionPipeline,
    private val shellExecutor: ShellExecutor,
    private val conversationRepository: ConversationRepository,
    private val profileRepository: ModelProfileRepository,
    private val settingsRepository: SettingsRepository,
    private val auditRepository: AuditRepository,
    private val secretStore: SecretStore,
    private val modelCatalogService: ModelCatalogService,
    private val oauthAccountManager: OAuthAccountManager,
    private val attachmentReader: AttachmentReader,
    private val snapshotManager: SnapshotManager,
    private val contextCompactor: ContextCompactor,
    private val access: RootAccess,
    private val interactiveTerminal: InteractiveRootTerminal,
    private val clock: AppClock,
    private val dispatchers: AppDispatchers,
    private val artifactFiles: ArtifactFiles,
    private val imageGeneration: ImageGeneration,
) : ViewModel() {

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    val terminalState: StateFlow<TerminalSessionState> = interactiveTerminal.state

    private val _ttsSpeakEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val ttsSpeakEvents: SharedFlow<String> = _ttsSpeakEvents.asSharedFlow()

    private val activeConvIdFlow = MutableStateFlow<String?>(null)
    private var accessJob: Job? = null
    private var activeRunJob: Job? = null
    private var dictationJob: Job? = null
    private var attachmentJob: Job? = null
    private var activeOAuthJob: Job? = null
    private var catalogJob: Job? = null
    private var approvalDeferred: CompletableDeferred<ApprovalDecision>? = null

    init {
        initializeDefaultsAndObservers()
    }

    private fun initializeDefaultsAndObservers() {
        val initialCatalog = ProviderType.entries.associateWith { modelCatalogService.fallbackModels(it) }
        _uiState.update { it.copy(catalogModels = initialCatalog) }

        viewModelScope.launch {
            profileRepository.ensureDefaultProfiles()
            if (antigravity.hasAccount()) {
                _uiState.update { it.copy(agentConnected = true) }
                refreshAgent()
            }
        }

        // Auto-resume last active conversation on startup
        viewModelScope.launch {
            val recent = conversationRepository.getMostRecentConversation()
            if (recent != null && activeConvIdFlow.value == null) {
                activeConvIdFlow.value = recent.id
                _uiState.update { it.copy(activeConversationId = recent.id) }
            }
        }

        viewModelScope.launch {
            oauthAccountManager.loadSavedAccounts()
            launch { refreshCatalog() }
            oauthAccountManager.accounts.value.keys.forEach { type ->
                launch { syncSubscriptionModels(type) }
            }
            oauthAccountManager.accounts.collect { accounts ->
                _uiState.update {
                    it.copy(
                        oauthAccounts = accounts,
                        subscriptionModels = it.subscriptionModels.filterKeys { type -> accounts[type]?.identityOnly == false },
                    )
                }
            }
        }

        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                val previous = _uiState.value
                _uiState.update { it.copy(settings = settings) }
                if (previous.settings.deviceMode != settings.deviceMode ||
                    (settings.deviceMode == null && previous.rootCheckPhase == RootCheckPhase.CHECKING)
                ) applyDeviceMode(settings.deviceMode)
            }
        }

        viewModelScope.launch {
            profileRepository.observeProfiles().collect { profiles ->
                val keyIds = buildSet {
                    for (p in profiles) {
                        if (!secretStore.getSecret(secretKeyFor(p.id)).isNullOrBlank()) {
                            add(p.id)
                        }
                    }
                }
                _uiState.update { it.copy(profiles = profiles, configuredKeyIds = keyIds) }
            }
        }

        viewModelScope.launch {
            conversationRepository.observeConversations().collect { convs ->
                _uiState.update { it.copy(conversations = convs) }
            }
        }

        viewModelScope.launch {
            activeConvIdFlow.flatMapLatest { convId ->
                if (convId == null) flowOf(emptyList())
                else conversationRepository.observeMessages(convId)
            }.collect { msgs ->
                val estTokens = contextCompactor.estimateTokens(
                    msgs.map { LlmMessage(it.role, it.content, it.attachments) }
                )
                _uiState.update { it.copy(messages = msgs, estimatedTokens = estTokens) }
            }
        }

        viewModelScope.launch {
            agentEngine.state.collect { state ->
                _uiState.update { it.copy(agentState = state) }
            }
        }

        viewModelScope.launch {
            auditRepository.observeRecent(100).collect { logs ->
                _uiState.update { it.copy(auditLogs = logs) }
            }
        }

        viewModelScope.launch {
            AgentKillSwitchBus.killSignals.collect {
                stopActiveRun()
            }
        }
    }

    fun onIntent(intent: MainIntent) {
        when (intent) {
            MainIntent.RecheckRoot -> {
                if (_uiState.value.settings.deviceMode == DeviceMode.ROOTED) applyDeviceMode(DeviceMode.ROOTED)
            }
            MainIntent.FinishOnboarding -> {
                viewModelScope.launch { settingsRepository.finishOnboarding() }
            }
            is MainIntent.SelectDeviceMode -> {
                if (intent.mode == _uiState.value.settings.deviceMode) return
                stopActiveRun()
                access.update(null)
                interactiveTerminal.disconnect()
                accessJob?.cancel()
                _uiState.update { it.copy(rootCheckPhase = RootCheckPhase.CHECKING) }
                viewModelScope.launch { settingsRepository.setDeviceMode(intent.mode) }
            }
            is MainIntent.UpdateComposer -> {
                _uiState.update { it.editDraft(intent.text) }
                if (_uiState.value.dictation == null) dictationJob?.cancel()
            }
            is MainIntent.AppendVoiceTranscript -> {
                if (_uiState.value.dictation != null) return
                _uiState.update { it.receiveDictation(intent.transcript, intent.target) }
                _uiState.value.dictation?.let(::correctDictation)
            }
            is MainIntent.SetAutoCorrectDictation -> {
                if (!intent.enabled) cancelDictation()
                viewModelScope.launch { settingsRepository.setAutoCorrectDictation(intent.enabled) }
            }
            is MainIntent.AddAttachmentUri -> {
                if (_uiState.value.readingAttachment) return
                _uiState.update { it.copy(readingAttachment = true, attachmentProblem = null) }
                attachmentJob = viewModelScope.launch {
                    val result = attachmentReader.readFromUri(intent.uri)
                    _uiState.update { state ->
                        result.fold(
                            onSuccess = { att -> state.copy(
                                readingAttachment = false,
                                pendingAttachments = state.pendingAttachments + att,
                            ) },
                            onFailure = { err -> state.copy(
                                readingAttachment = false,
                                attachmentProblem = (err as? AttachmentFailure)?.problem ?: AttachmentProblem.UNREADABLE,
                            ) },
                        )
                    }
                }
            }
            is MainIntent.RemoveAttachment -> {
                _uiState.update { cur ->
                    cur.copy(pendingAttachments = cur.pendingAttachments.filterNot { it.id == intent.id })
                }
            }
            MainIntent.SendMessage -> sendDraft(_uiState.value.composerText)
            is MainIntent.SendQuickPrompt -> sendDraft(intent.prompt, keepDraft = true)
            MainIntent.StopAgent -> stopActiveRun()
            is MainIntent.RespondApproval -> {
                AgentForegroundService.clearApprovalNotification(appContext)
                approvalDeferred?.complete(intent.decision)
                approvalDeferred = null
                _uiState.update { it.copy(pendingApproval = null) }
            }
            MainIntent.NewConversation -> {
                resetAttachments()
                stopActiveRun()
                pipeline.resetSessionApprovals()
                activeConvIdFlow.value = null
                viewModelScope.launch { settingsRepository.setLastConversationId(null) }
                _uiState.update {
                    it.copy(
                        activeConversationId = null,
                        messages = emptyList(),
                        streamingThinking = "",
                        streamingThinkingStartMillis = 0L,
                        streamingText = "",
                        errorBanner = null,
                    )
                }
            }
            is MainIntent.SelectConversation -> {
                if (intent.id != _uiState.value.activeConversationId) resetAttachments()
                stopActiveRun()
                activeConvIdFlow.value = intent.id
                viewModelScope.launch { settingsRepository.setLastConversationId(intent.id) }
                _uiState.update {
                    it.copy(
                        activeConversationId = intent.id,
                        streamingThinking = "",
                        streamingThinkingStartMillis = 0L,
                        streamingText = "",
                        errorBanner = null,
                    )
                }
            }
            is MainIntent.RenameConversation -> {
                val trimmed = intent.title.trim()
                if (trimmed.isNotEmpty()) {
                    viewModelScope.launch {
                        conversationRepository.upsertConversation(
                            ConversationSummary(intent.id, trimmed, clock.nowEpochMillis())
                        )
                    }
                }
            }
            is MainIntent.TogglePinConversation -> {
                viewModelScope.launch {
                    conversationRepository.setPinned(intent.id, intent.pinned)
                }
            }
            is MainIntent.DeleteConversation -> {
                viewModelScope.launch {
                    if (_uiState.value.activeConversationId == intent.id) {
                        resetAttachments()
                        stopActiveRun()
                        activeConvIdFlow.value = null
                        settingsRepository.setLastConversationId(null)
                        _uiState.update { it.copy(activeConversationId = null, messages = emptyList()) }
                    }
                    deleteHistory(intent.id)
                }
            }
            is MainIntent.RetryAssistantTurn -> {
                val convId = _uiState.value.activeConversationId ?: return
                stopActiveRun()
                viewModelScope.launch {
                    deleteHistory(convId, intent.firstTurnTimestampMillis)
                    val remaining = conversationRepository.getMessagesSnapshot(convId)
                    val lastUser = remaining.lastOrNull { it.role == LlmRole.USER } ?: return@launch
                    deleteHistory(convId, lastUser.createdAtMillis)
                    startAgentTurn(lastUser.content, lastUser.attachments)
                }
            }
            is MainIntent.EditUserMessageAndResend -> {
                val convId = _uiState.value.activeConversationId ?: return
                val trimmed = intent.newText.trim()
                if (trimmed.isEmpty()) return
                stopActiveRun()
                viewModelScope.launch {
                    deleteHistory(convId, intent.message.createdAtMillis)
                    startAgentTurn(trimmed, intent.message.attachments)
                }
            }
            is MainIntent.SelectProfile -> {
                viewModelScope.launch {
                    settingsRepository.setActiveProfileId(intent.profileId)
                }
            }
            is MainIntent.SelectAccountModel -> {
                onIntent(MainIntent.SelectGroupedModel(intent.providerType, intent.model.id, intent.model.name))
            }
            is MainIntent.SelectGroupedModel -> {
                if (intent.providerType.capabilities.managedAgent) {
                    val model = _uiState.value.agentCatalog?.models?.firstOrNull { it.id == intent.modelId } ?: return
                    viewModelScope.launch {
                        activateAgent(model)
                        if (_uiState.value.agentCatalog?.selectedId != model.id) refreshAgent(model.id)
                    }
                    return
                }
                viewModelScope.launch {
                    val state = _uiState.value
                    val profile = state.modelProfile(intent.providerType, intent.modelId, intent.displayName)
                    val updated = if (profile.authMode == AuthMode.OAUTH_SUBSCRIPTION &&
                        profile.providerType.capabilities.usesTieredModelIds
                    ) profile.copy(
                        modelId = resolveTieredModelId(profile.providerType, profile.modelId, state.settings.thinkingLevel),
                        name = cleanTierDisplayName(profile.name),
                    ) else profile
                    profileRepository.save(updated)
                    settingsRepository.setActiveProfileId(updated.id)
                }
            }
            is MainIntent.SetAgentLevel -> _uiState.update { state ->
                if (intent.value == null || state.agentCatalog?.reasoning?.any { it.value == intent.value } == true)
                    state.copy(agentLevel = intent.value) else state
            }
            is MainIntent.SetThinkingLevel -> {
                viewModelScope.launch {
                    settingsRepository.setThinkingLevel(intent.level)
                    val active = _uiState.value.activeProfile
                    if (active != null && active.authMode == AuthMode.OAUTH_SUBSCRIPTION &&
                        active.providerType.capabilities.usesTieredModelIds &&
                        active.providerType in _uiState.value.modelAccounts
                    ) {
                        val resolvedId = resolveTieredModelId(active.providerType, active.modelId, intent.level)
                        if (resolvedId != active.modelId) {
                            profileRepository.save(active.copy(modelId = resolvedId))
                        }
                    }
                }
            }
            is MainIntent.SaveProfile -> {
                viewModelScope.launch {
                    val previous = _uiState.value.profiles.firstOrNull { it.id == intent.profile.id }
                    if (previous != null && (previous.providerType != intent.profile.providerType ||
                            previous.baseUrl.trimEnd('/') != intent.profile.baseUrl.trimEnd('/'))) {
                        secretStore.deleteSecret(secretKeyFor(previous.id))
                    }
                    profileRepository.save(intent.profile)
                    if (!intent.newApiKey.isNullOrBlank()) {
                        secretStore.saveSecret(secretKeyFor(intent.profile.id), intent.newApiKey.trim())
                    }
                    refreshConfiguredKeys()
                    if (intent.activate || _uiState.value.settings.activeProfileId == null) {
                        settingsRepository.setActiveProfileId(intent.profile.id)
                    }
                }
            }
            is MainIntent.DeleteProfile -> {
                viewModelScope.launch {
                    profileRepository.delete(intent.profileId)
                    secretStore.deleteSecret(secretKeyFor(intent.profileId))
                    refreshConfiguredKeys()
                }
            }
            is MainIntent.ClearProfileKey -> {
                viewModelScope.launch {
                    secretStore.deleteSecret(secretKeyFor(intent.profileId))
                    refreshConfiguredKeys()
                }
            }
            is MainIntent.SetThemeMode -> {
                viewModelScope.launch { settingsRepository.setThemeMode(intent.mode) }
            }
            is MainIntent.SetApprovalPolicy -> {
                viewModelScope.launch { settingsRepository.setApprovalPolicy(intent.policy) }
            }
            is MainIntent.SetReplyLocale -> {
                viewModelScope.launch { settingsRepository.setReplyLocale(intent.localeTag) }
            }
            is MainIntent.SetSpeechLocale -> {
                viewModelScope.launch { settingsRepository.setSpeechLocale(intent.localeTag) }
            }
            MainIntent.ClearAuditLogs -> {
                viewModelScope.launch { auditRepository.clearAll() }
            }
            MainIntent.DismissError -> {
                _uiState.update { it.copy(errorBanner = null, attachmentProblem = null) }
            }
            is MainIntent.RefreshModelCatalog -> {
                if (intent.providerType.capabilities.managedAgent) {
                    refreshAgent()
                    return
                }
                viewModelScope.launch {
                    refreshCatalog(intent.providerType)
                }
            }
            is MainIntent.SignInSubscription -> {
                startOAuthSignIn(intent.providerType, intent.openBrowser)
            }
            is MainIntent.SubmitManualOAuthCode -> {
                completeManualOAuth(intent.codeInput)
            }
            is MainIntent.AgentBrowserResult -> {
                if (_uiState.value.agentSignIn !== intent.page) return
                if (intent.opened) {
                    _uiState.update { it.copy(agentSignIn = intent.page.browserOpened()) }
                } else {
                    catalogJob?.cancel()
                    _uiState.update { it.copy(agentSignIn = null, agentIssue = AcpIssue.BROWSER,
                        signingInProvider = null, agentLoading = false) }
                }
            }
            MainIntent.CancelOAuthSignIn -> {
                if (_uiState.value.signingInProvider?.capabilities?.managedAgent == true) catalogJob?.cancel()
                activeOAuthJob?.cancel()
                activeOAuthJob = null
                _uiState.update { it.copy(signingInProvider = null, pendingManualChallenge = null, agentLoading = false, agentSignIn = null) }
            }
            is MainIntent.SignOutSubscription -> {
                if (intent.providerType.capabilities.managedAgent) {
                    catalogJob?.cancel()
                    if (_uiState.value.activeProfile?.providerType?.capabilities?.managedAgent == true) stopActiveRun()
                    _uiState.update { it.copy(agentCatalog = null, agentIssue = null, agentConnected = false,
                        agentLoading = false, agentLevel = null, authFeedback = null, agentSignIn = null) }
                    viewModelScope.launch {
                        antigravity.disconnect()
                        profileRepository.delete(AGENT_PROFILE)
                    }
                    return
                }
                viewModelScope.launch {
                    oauthAccountManager.signOut(intent.providerType)
                    _uiState.update {
                        it.copy(authFeedback = "Disconnected ${intent.providerType.displayName} account.")
                    }
                }
            }
            MainIntent.ClearAuthFeedback -> {
                _uiState.update { it.copy(authFeedback = null, googleAuthError = null, agentIssue = null) }
            }
            is MainIntent.SetAgentMode -> {
                viewModelScope.launch { settingsRepository.setAgentMode(intent.mode) }
            }
            is MainIntent.SetCustomInstructions -> {
                viewModelScope.launch { settingsRepository.setCustomInstructions(intent.text) }
            }
            is MainIntent.SetAppLanguage -> {
                viewModelScope.launch { settingsRepository.setAppLanguage(intent.language) }
            }
            is MainIntent.SetTtsEnabled -> {
                viewModelScope.launch { settingsRepository.setTtsEnabled(intent.enabled) }
            }
            MainIntent.RefreshSnapshots -> {
                if (!access.granted) return
                viewModelScope.launch {
                    val list = snapshotManager.listSnapshots()
                    _uiState.update { it.copy(snapshots = list) }
                }
            }
            is MainIntent.RestoreSnapshot -> {
                if (!access.granted) return
                viewModelScope.launch {
                    val res = snapshotManager.restoreSnapshot(intent.snapshot)
                    val msg = res.fold(
                        onSuccess = { it },
                        onFailure = { "Restore failed: ${it.message}" },
                    )
                    _uiState.update { it.copy(snapshotFeedback = msg) }
                }
            }
            is MainIntent.DeleteSnapshot -> {
                if (!access.granted) return
                viewModelScope.launch {
                    snapshotManager.deleteSnapshot(intent.snapshot)
                    val list = snapshotManager.listSnapshots()
                    _uiState.update { it.copy(snapshots = list) }
                }
            }
            MainIntent.ClearSnapshotFeedback -> {
                _uiState.update { it.copy(snapshotFeedback = null) }
            }
            MainIntent.EnsureTerminalStarted -> {
                if (!access.granted) return
                interactiveTerminal.ensureStarted(_uiState.value.rootStatus.termuxDetected)
            }
            is MainIntent.SendTerminalCommand -> {
                if (!access.granted) return
                interactiveTerminal.sendCommand(intent.command)
            }
            MainIntent.InterruptTerminal -> {
                if (!access.granted) return
                interactiveTerminal.interruptAndRestart()
            }
            MainIntent.ClearTerminal -> {
                interactiveTerminal.clearOutput()
            }
            is MainIntent.ToggleTerminalTermux -> {
                if (!access.granted) return
                interactiveTerminal.restart(intent.useTermux)
            }
        }
    }

    private suspend fun activateAgent(model: CatalogModel) {
        profileRepository.save(ModelProfile(AGENT_PROFILE, model.name, model.providerType, model.id, "", AuthMode.OAUTH_SUBSCRIPTION))
        settingsRepository.setActiveProfileId(AGENT_PROFILE)
    }

    private fun refreshAgent(requested: String? = null, signIn: Boolean = false) {
        catalogJob?.cancel()
        val browser: ((AgentSignIn) -> Unit)? = if (signIn) { page ->
            _uiState.update { it.copy(agentSignIn = page) }
        } else null
        val type = ProviderType.ANTIGRAVITY
        val old = _uiState.value.profiles.firstOrNull { it.id == AGENT_PROFILE }
        val selected = if (browser != null) null else requested ?: old?.modelId
        _uiState.update { state ->
            state.copy(
                agentLoading = true, agentIssue = null, agentSignIn = null,
                signingInProvider = if (browser != null) type else state.signingInProvider,
                agentLevel = state.agentLevel.takeIf { selected != null && state.agentCatalog?.selectedId == selected },
            )
        }
        catalogJob = viewModelScope.launch {
            if (browser != null) AgentForegroundService.start(appContext, type.displayName)
            try {
                val catalog = antigravity.catalog(selected, browser)
                val current = catalog.models.firstOrNull { it.id == catalog.selectedId } ?: catalog.models.first()
                if (browser != null || (old == null && _uiState.value.settings.activeProfileId == AGENT_PROFILE)) {
                    activateAgent(current)
                }
                val changed = selected != null && catalog.models.none { it.id == selected }
                _uiState.update { state ->
                    state.copy(agentCatalog = catalog, agentConnected = true, agentLoading = false, agentSignIn = null,
                        agentIssue = if (changed) AcpIssue.MODEL_CHANGED else null,
                        agentLevel = state.agentLevel?.takeIf { value -> catalog.reasoning.any { it.value == value } },
                        signingInProvider = state.signingInProvider?.takeUnless { it == type })
                }
            } catch (error: AcpFailure) {
                _uiState.update { state ->
                    state.copy(agentIssue = error.issue, agentLoading = false, agentSignIn = null,
                        agentConnected = state.agentConnected && error.issue != AcpIssue.SIGN_IN,
                        agentCatalog = null, signingInProvider = state.signingInProvider?.takeUnless { it == type })
                }
            } finally {
                if (browser != null) AgentForegroundService.stop(appContext)
            }
        }
    }

    private fun startOAuthSignIn(providerType: ProviderType, openBrowser: (String) -> Unit) {
        activeOAuthJob?.cancel()
        _uiState.update { it.copy(authFeedback = null, googleAuthError = null, pendingManualChallenge = null) }
        if (providerType.capabilities.managedAgent) {
            refreshAgent(signIn = true)
            return
        }

        if (providerType == ProviderType.CLAUDE) {
            val challenge = oauthAccountManager.beginManualSignIn(ProviderType.CLAUDE)
            _uiState.update {
                it.copy(
                    signingInProvider = ProviderType.CLAUDE,
                    pendingManualChallenge = challenge,
                )
            }
            openBrowser(challenge.authorizeUrl)
            return
        }

        activeOAuthJob = viewModelScope.launch {
            _uiState.update { it.copy(signingInProvider = providerType) }
            // Keep foreground network/DNS active while browser is in front (required on Android 15+ / ColorOS)
            AgentForegroundService.start(appContext, "Signing in to ${providerType.displayName}...")
            try {
                val result = oauthAccountManager.signInWithLoopback(providerType) { url ->
                    openBrowser(url)
                }
                result.fold(
                    onSuccess = { bundle ->
                        if (!bundle.identityOnly) switchDefaultProfileToOAuth(bundle.providerType)
                        val label = bundle.accountEmail?.takeIf { it.isNotBlank() } ?: bundle.providerType.displayName
                        _uiState.update {
                            it.copy(
                                signingInProvider = null,
                                authFeedback = "Signed in: $label",
                            )
                        }
                    },
                    onFailure = { err ->
                        _uiState.update {
                            it.copy(
                                signingInProvider = null,
                                authFeedback = if (err is GoogleAuthorizationError) null else err.message ?: "Sign-in failed.",
                                googleAuthError = err as? GoogleAuthorizationError,
                            )
                        }
                    },
                )
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                AgentForegroundService.stop(appContext)
            }
        }
    }

    private fun completeManualOAuth(codeInput: String) {
        val challenge = _uiState.value.pendingManualChallenge ?: return
        activeOAuthJob = viewModelScope.launch {
            val result = oauthAccountManager.completeManualSignIn(challenge, codeInput)
            result.fold(
                onSuccess = { bundle ->
                    switchDefaultProfileToOAuth(bundle.providerType)
                    _uiState.update {
                        it.copy(
                            signingInProvider = null,
                            pendingManualChallenge = null,
                            authFeedback = "Signed in: ${bundle.accountEmail ?: bundle.providerType.displayName}",
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            authFeedback = err.message ?: "Failed to exchange Claude authorization code.",
                        )
                    }
                },
            )
        }
    }

    private suspend fun switchDefaultProfileToOAuth(providerType: ProviderType) {
        val matching = _uiState.value.profiles.firstOrNull { it.providerType == providerType }
            ?: ModelProfile(
                UUID.randomUUID().toString(), providerType.displayName, providerType,
                providerType.defaultModelId, providerType.defaultBaseUrl,
            )
        val updated = matching.copy(authMode = AuthMode.OAUTH_SUBSCRIPTION)
        profileRepository.save(updated)
        settingsRepository.setActiveProfileId(updated.id)

        _uiState.update { it.copy(subscriptionModels = it.subscriptionModels - providerType) }
        viewModelScope.launch { syncSubscriptionModels(providerType) }
    }

    private suspend fun syncSubscriptionModels(type: ProviderType) {
        val account = oauthAccountManager.accounts.value[type] ?: return
        if (account.identityOnly) return
        val result = withTimeoutOrNull(20_000L) { oauthAccountManager.fetchAccountModels(type) } ?: return
        result.onSuccess { accountModels ->
            val current = oauthAccountManager.accounts.value[type] ?: return
            if (current.identityOnly || account.accountEmail != current.accountEmail || account.clientId != current.clientId) return
            _uiState.update { cur ->
                cur.copy(subscriptionModels = cur.subscriptionModels + (type to accountModels))
            }
        }
    }

    private suspend fun refreshCatalog(type: ProviderType? = null) {
        if (_uiState.value.isRefreshingCatalog) return
        _uiState.update { it.copy(isRefreshingCatalog = true, catalogFeedback = null) }
        try {
            if (type != null && type in _uiState.value.modelAccounts) {
                syncSubscriptionModels(type)
            }
            val catalog = withContext(dispatchers.default) { modelCatalogService.fetchCatalog() }.getOrNull()
            _uiState.update { state ->
                state.copy(
                    catalogModels = state.catalogModels + catalog.orEmpty(),
                    catalogFeedback = when {
                        catalog == null || (type != null && type !in catalog) -> "Sync unavailable. Showing saved models."
                        type != null -> "Updated ${catalog.getValue(type).size} models for ${type.displayName}."
                        else -> null
                    },
                )
            }
        } finally {
            _uiState.update { it.copy(isRefreshingCatalog = false) }
        }
    }

    private fun applyDeviceMode(mode: DeviceMode?) {
        accessJob?.cancel()
        access.update(null)
        interactiveTerminal.disconnect()
        pipeline.resetSessionApprovals()
        val phase = when (mode) {
            null -> RootCheckPhase.CHOOSE
            DeviceMode.DEFAULT -> RootCheckPhase.LIMITED_MODE
            DeviceMode.ROOTED -> RootCheckPhase.CHECKING
        }
        _uiState.update {
            it.copy(
                rootStatus = RootStatus(false, RootProviderKind.NONE),
                rootCheckPhase = phase,
                snapshots = emptyList(),
                snapshotFeedback = null,
            )
        }
        if (mode != DeviceMode.ROOTED) return
        accessJob = viewModelScope.launch {
            val status = shellExecutor.checkRootStatus(forceRefresh = true)
            if (_uiState.value.settings.deviceMode != mode) return@launch
            access.update(mode, status)
            _uiState.update {
                it.copy(
                    rootStatus = status.copy(isGranted = access.granted),
                    rootCheckPhase = if (access.granted) RootCheckPhase.GRANTED else RootCheckPhase.DENIED_PROMPT,
                )
            }
        }
    }

    private fun resolveTieredModelId(
        providerType: ProviderType,
        baseOrModelId: String,
        thinkingLevel: ThinkingLevel,
    ): String {
        if (!providerType.capabilities.usesTieredModelIds || providerType !in _uiState.value.modelAccounts) {
            return baseOrModelId
        }
        val catalog = _uiState.value.subscriptionModels[providerType].orEmpty()
        if (catalog.isEmpty()) return baseOrModelId
        val base = stripTierSuffix(baseOrModelId)
        val suffix = when (thinkingLevel) {
            ThinkingLevel.OFF, ThinkingLevel.LOW -> "low"
            ThinkingLevel.MEDIUM -> "medium"
            ThinkingLevel.HIGH -> "high"
        }
        val preferred = catalog.firstOrNull { it.id.equals("$base-$suffix", ignoreCase = true) }
        if (preferred != null) return preferred.id
        val exact = catalog.firstOrNull { it.id.equals(baseOrModelId, ignoreCase = true) }
        if (exact != null) return exact.id
        return catalog.firstOrNull { stripTierSuffix(it.id) == base }?.id ?: baseOrModelId
    }

    private fun cancelDictation() {
        dictationJob?.cancel()
        _uiState.update { it.copy(dictation = null) }
    }

    private fun correctDictation(pending: PendingDictation) {
        dictationJob = viewModelScope.launch {
            val result = try {
                withTimeoutOrNull(18_000L) {
                    val access = modelAccess(pending.profile, allowFallback = false)
                        ?: return@withTimeoutOrNull DictationResult.Unavailable
                    if (_uiState.value.dictationTarget() != pending.profile) {
                        return@withTimeoutOrNull DictationResult.Unavailable
                    }
                    dictationCorrector.correct(pending.original, pending.profile, access.key, access.token)
                } ?: DictationResult.Unavailable
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                DictationResult.Unavailable
            }
            _uiState.update { it.finishDictation(pending, result) }
        }
    }

    private class ModelAccess(val key: String = "", val token: OAuthTokenBundle? = null)

    private suspend fun modelAccess(profile: ModelProfile, allowFallback: Boolean): ModelAccess? {
        if (profile.authMode == AuthMode.API_KEY) {
            val key = secretStore.getSecret(secretKeyFor(profile.id)).orEmpty()
            if (key.isNotBlank() || profile.providerType.capabilities.apiKeyOptional) return ModelAccess(key)
            if (!allowFallback || !profile.providerType.capabilities.supportsOAuth) return null
        }
        val token = oauthAccountManager.getValidToken(profile.providerType).getOrNull() ?: return null
        return ModelAccess(token = token)
    }

    private fun resetAttachments() {
        attachmentJob?.cancel()
        attachmentJob = null
        _uiState.update { it.copy(readingAttachment = false, pendingAttachments = emptyList(), attachmentProblem = null) }
    }

    private fun sendDraft(text: String, keepDraft: Boolean = false) {
        val state = _uiState.value
        val active = state.activeProfile
        if (active?.providerType?.capabilities?.managedAgent == true &&
            (state.agentLoading || state.agentCatalog?.models?.none { it.id == active.modelId } != false)) {
            _uiState.update { it.copy(errorBanner = agentMessage(state.agentIssue ?: AcpIssue.UNAVAILABLE)) }
            return
        }
        if (state.readingAttachment || state.attachmentProblem != null) return
        if (text.isBlank() && state.pendingAttachments.isEmpty()) return
        if (!keepDraft) cancelDictation()
        _uiState.update { it.copy(
            composerText = if (keepDraft) it.composerText else "",
            pendingAttachments = emptyList(),
        ) }
        startAgentTurn(text.trim().ifBlank { "Analyze the attached file(s)." }, state.pendingAttachments)
    }

    private fun startAgentTurn(userText: String, attachments: List<ChatAttachment>) {
        val state = _uiState.value
        val profile = state.activeProfile
        if (profile == null) {
            _uiState.update { it.copy(errorBanner = "No model profile configured. Open Settings > Providers.") }
            return
        }

        activeRunJob?.cancel()
        activeRunJob = viewModelScope.launch {
            val managed = profile.providerType.capabilities.managedAgent
            val access = if (managed && state.agentConnected) ModelAccess() else modelAccess(profile, allowFallback = true)
            if (access == null) {
                _uiState.update {
                    it.copy(errorBanner = "Configure ${profile.providerType.displayName} in Settings > Providers.")
                }
                return@launch
            }
            val effectiveProfile = if (access.token != null) {
                profile.forSubscription().copy(
                    modelId = resolveTieredModelId(profile.providerType, profile.modelId, state.settings.thinkingLevel)
                )
            } else profile

            val now = clock.nowEpochMillis()
            val currentConvId = _uiState.value.activeConversationId
            val convId = currentConvId ?: UUID.randomUUID().toString()
            if (currentConvId == null) {
                val title = userText.replace('\n', ' ').takeSafe(48)
                conversationRepository.upsertConversation(ConversationSummary(convId, title, now))
                settingsRepository.setLastConversationId(convId)
                activeConvIdFlow.value = convId
                _uiState.update { it.copy(activeConversationId = convId) }
            } else {
                conversationRepository.touchConversation(convId, now)
            }

            val userItem = ChatMessageItem(
                id = UUID.randomUUID().toString(),
                conversationId = convId,
                role = LlmRole.USER,
                content = userText,
                attachments = attachments,
                createdAtMillis = now,
            )
            conversationRepository.saveMessage(userItem)

            // Read authoritative full conversation history directly from Room so no turn is ever lost
            val persistedMessages = conversationRepository.getMessagesSnapshot(convId)
            val history = persistedMessages.mapNotNull { item ->
                when (item.role) {
                    LlmRole.USER -> LlmMessage(
                        role = LlmRole.USER,
                        content = item.content,
                        attachments = if (item.id == userItem.id) attachments else item.attachments,
                    )
                    LlmRole.ASSISTANT -> if (item.content.isNotBlank()) {
                        LlmMessage(LlmRole.ASSISTANT, item.content)
                    } else null
                    LlmRole.TOOL -> item.toolRecord?.let { rec ->
                        LlmMessage(
                            role = LlmRole.USER,
                            toolName = rec.toolName,
                            content = "[Tool ${rec.toolName} (${rec.summary}) exit=${rec.exitCode}]:\n${rec.output.takeSafe(1500)}",
                        )
                    }
                    LlmRole.SYSTEM -> null
                }
            }

            val gate = object : ApprovalGate {
                override suspend fun requestApproval(request: ApprovalRequest): ApprovalDecision {
                    val deferred = CompletableDeferred<ApprovalDecision>()
                    approvalDeferred = deferred
                    _uiState.update { it.copy(pendingApproval = request) }
                    return try {
                        deferred.await()
                    } finally {
                        approvalDeferred = null
                        _uiState.update { it.copy(pendingApproval = null) }
                    }
                }
            }

            var currentThoughtStart = 0L
            _uiState.update {
                it.copy(
                    streamingThinking = "",
                    streamingThinkingStartMillis = 0L,
                    streamingText = "",
                    errorBanner = null,
                )
            }
            AgentForegroundService.start(appContext, "Running ${profile.name}...")

            try {
                var lastAssistantFinalText = ""
                val events = if (managed) {
                    _uiState.update { it.copy(agentState = AgentState.Streaming) }
                    antigravity.chat(profile.modelId, state.agentLevel, history, ::agentMessage)
                } else agentEngine.runTurn(
                    profile = effectiveProfile,
                    apiKey = access.key,
                    oauthToken = access.token,
                    thinkingLevel = _uiState.value.settings.thinkingLevel,
                    agentMode = _uiState.value.settings.agentMode,
                    customInstructions = _uiState.value.settings.replyInstructions(appContext.resources.configuration.locales[0]),
                    history = history,
                    rootStatus = _uiState.value.rootStatus,
                    policy = _uiState.value.settings.approvalPolicy,
                    approvalGate = gate,
                    sessionTools = imageGeneration.tools(_uiState.value.settings.imageService),
                )
                events.collect { event ->
                    when (event) {
                        is AgentEvent.ThinkingDelta -> {
                            if (currentThoughtStart == 0L) {
                                currentThoughtStart = clock.nowEpochMillis()
                            }
                            _uiState.update {
                                it.copy(
                                    streamingThinking = it.streamingThinking + event.delta,
                                    streamingThinkingStartMillis = currentThoughtStart,
                                )
                            }
                        }
                        is AgentEvent.TextDelta -> {
                            _uiState.update { it.copy(streamingText = it.streamingText + event.delta) }
                        }
                        is AgentEvent.AssistantMessageFinished -> {
                            val thoughtDuration = if (currentThoughtStart > 0L) {
                                (clock.nowEpochMillis() - currentThoughtStart).coerceAtLeast(1000L)
                            } else 0L
                            currentThoughtStart = 0L
                            if (event.fullText.isNotBlank()) {
                                lastAssistantFinalText = event.fullText
                            }
                            _uiState.update {
                                it.copy(
                                    streamingThinking = "",
                                    streamingThinkingStartMillis = 0L,
                                    streamingText = "",
                                )
                            }
                            val finishedAt = clock.nowEpochMillis()
                            conversationRepository.saveMessage(
                                ChatMessageItem(
                                    id = UUID.randomUUID().toString(),
                                    conversationId = convId,
                                    role = LlmRole.ASSISTANT,
                                    content = event.fullText,
                                    thinkingText = event.thinkingText,
                                    thinkingDurationMillis = thoughtDuration,
                                    createdAtMillis = finishedAt,
                                )
                            )
                            conversationRepository.touchConversation(convId, finishedAt)
                        }
                        is AgentEvent.ToolProposed -> {
                            AgentForegroundService.start(appContext, "Tool: ${event.toolName}")
                        }
                        is AgentEvent.ApprovalRequired -> {
                            AgentForegroundService.start(appContext, "Awaiting approval: ${event.request.risk.tier.label}")
                            AgentForegroundService.notifyApprovalNeeded(
                                context = appContext,
                                title = "Approval Needed (${event.request.risk.tier.label})",
                                command = event.request.displayCommand,
                            )
                        }
                        is AgentEvent.ToolFinished -> {
                            AgentForegroundService.clearApprovalNotification(appContext)
                            val finishedAt = clock.nowEpochMillis()
                            conversationRepository.saveMessage(
                                ChatMessageItem(
                                    id = UUID.randomUUID().toString(),
                                    conversationId = convId,
                                    role = LlmRole.TOOL,
                                    content = event.output.content,
                                    toolRecord = ChatToolRecord(
                                        callId = event.callId,
                                        toolName = event.toolName,
                                        summary = event.summary,
                                        riskTier = event.riskTier,
                                        output = event.output.content,
                                        exitCode = event.output.exitCode,
                                        isError = event.output.isError,
                                        denied = event.denied,
                                        durationMillis = event.output.durationMillis,
                                        artifact = event.output.artifact,
                                    ),
                                    createdAtMillis = finishedAt,
                                )
                            )
                            conversationRepository.touchConversation(convId, finishedAt)
                        }
                        is AgentEvent.Error -> {
                            currentThoughtStart = 0L
                            _uiState.update {
                                it.copy(
                                    streamingThinking = "",
                                    streamingThinkingStartMillis = 0L,
                                    streamingText = "",
                                    errorBanner = event.message,
                                )
                            }
                        }
                        AgentEvent.Cancelled -> {
                            currentThoughtStart = 0L
                            _uiState.update {
                                it.copy(
                                    streamingThinking = "",
                                    streamingThinkingStartMillis = 0L,
                                    streamingText = "",
                                    pendingApproval = null,
                                )
                            }
                        }
                        is AgentEvent.Completed -> {
                            currentThoughtStart = 0L
                            _uiState.update {
                                it.copy(
                                    streamingThinking = "",
                                    streamingThinkingStartMillis = 0L,
                                    streamingText = "",
                                )
                            }
                            if (_uiState.value.settings.ttsEnabled && lastAssistantFinalText.isNotBlank()) {
                                _ttsSpeakEvents.tryEmit(lastAssistantFinalText)
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                if (managed) _uiState.update { it.copy(agentState = AgentState.Idle) }
                AgentForegroundService.clearApprovalNotification(appContext)
                AgentForegroundService.stop(appContext)
            }
        }
    }

    private fun agentMessage(issue: AcpIssue): String {
        val language = _uiState.value.settings.appLanguage
        val config = android.content.res.Configuration(appContext.resources.configuration)
        if (language != AppLanguage.SYSTEM) config.setLocale(java.util.Locale.forLanguageTag(language.tag))
        return appContext.createConfigurationContext(config).getString(issue.messageResource())
    }

    private suspend fun deleteHistory(id: String, from: Long? = null) {
        val files = conversationRepository.getMessagesSnapshot(id)
            .filter { from == null || it.createdAtMillis >= from }
            .mapNotNull { it.toolRecord?.artifact }
        if (from == null) conversationRepository.deleteConversation(id)
        else conversationRepository.deleteMessagesFrom(id, from)
        artifactFiles.remove(files)
    }

    private fun stopActiveRun() {
        cancelDictation()
        approvalDeferred?.complete(ApprovalDecision.DENIED)
        approvalDeferred = null
        activeRunJob?.cancel()
        activeRunJob = null
        viewModelScope.launch {
            shellExecutor.killActiveCommand()
        }
        AgentForegroundService.stop(appContext)
        _uiState.update { it.copy(streamingThinking = "", streamingText = "", pendingApproval = null) }
    }

    private suspend fun refreshConfiguredKeys() {
        val profiles = _uiState.value.profiles
        val keyIds = buildSet {
            for (p in profiles) {
                if (!secretStore.getSecret(secretKeyFor(p.id)).isNullOrBlank()) {
                    add(p.id)
                }
            }
        }
        _uiState.update { it.copy(configuredKeyIds = keyIds) }
    }

    override fun onCleared() {
        stopActiveRun()
        interactiveTerminal.release()
        super.onCleared()
    }

    companion object {
        private const val AGENT_PROFILE = "managed_antigravity"
        fun secretKeyFor(profileId: String): String = "api_key_$profileId"
    }
}
