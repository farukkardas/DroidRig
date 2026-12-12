package com.droidrig.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.droidrig.app.speech.SpeechState
import com.droidrig.app.ui.components.ApkReviewSheet
import com.droidrig.app.ui.components.AssistantTurnTimelineBlock
import com.droidrig.app.ui.components.GroupedModelPickerSheet
import com.droidrig.app.ui.components.LiveAgentActivityBlock
import com.droidrig.app.ui.components.ProviderBrandIcon
import com.droidrig.app.ui.components.TimelineBlock
import com.droidrig.app.ui.components.cleanTierDisplayName
import com.droidrig.app.ui.components.groupMessagesIntoTimeline
import com.droidrig.app.ui.components.resolveModelBrand
import com.droidrig.app.media.AttachmentProblem
import com.droidrig.app.ui.i18n.LocalAppStrings
import com.droidrig.app.ui.state.draftWithDictation
import com.droidrig.app.ui.state.MainIntent
import com.droidrig.app.ui.state.MainUiState
import com.droidrig.app.ui.theme.SemanticColors
import com.droidrig.core.model.AgentMode
import com.droidrig.core.model.ApprovalDecision
import com.droidrig.core.model.ApprovalRequest
import com.droidrig.core.model.ChatAttachment
import com.droidrig.core.model.ChatMessageItem
import com.droidrig.core.model.ConversationSummary
import com.droidrig.core.model.RiskTier
import com.droidrig.core.model.ThinkingLevel
import kotlinx.coroutines.launch
import com.droidrig.app.ui.i18n.rememberTimestampFormat
import com.droidrig.app.ui.i18n.matchesSearch
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    uiState: MainUiState,
    speechState: SpeechState,
    isSpeaking: Boolean,
    onIntent: (MainIntent) -> Unit,
    onStartMic: () -> Unit,
    onStopMic: () -> Unit,
    onSpeakToggle: (String) -> Unit,
    onPickImage: () -> Unit,
    onPickFile: () -> Unit,
    onOpenStudio: () -> Unit,
    onOpenBrowser: (String) -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var showModelSheet by remember { mutableStateOf(false) }
    var showThinkingMenu by remember { mutableStateOf(false) }
    var showApkReview by rememberSaveable { mutableStateOf(false) }
    var showAttachMenu by remember { mutableStateOf(false) }
    var drawerSearch by remember { mutableStateOf("") }
    var renamingConv by remember { mutableStateOf<ConversationSummary?>(null) }
    var editingUserMsg by remember { mutableStateOf<ChatMessageItem?>(null) }
    val listState = rememberLazyListState()

    val timelineBlocks = remember(uiState.messages) { groupMessagesIntoTimeline(uiState.messages) }
    val activeConvTitle = remember(uiState.activeConversationId, uiState.conversations, strings) {
        uiState.conversations.firstOrNull { it.id == uiState.activeConversationId }?.title ?: strings.newSession
    }

    val showScrollDownButton by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 1 ||
                (listState.firstVisibleItemIndex == 1 && listState.firstVisibleItemScrollOffset > 0)
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier.width(310.dp),
                drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(modifier = Modifier.fillMaxHeight()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = strings.sessions,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    onIntent(MainIntent.NewConversation)
                                    scope.launch { drawerState.close() }
                                },
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = strings.newSession, modifier = Modifier.size(16.dp))
                                Text(strings.add, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    // Search sessions
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        TextField(
                            value = drawerSearch,
                            onValueChange = { drawerSearch = it },
                            placeholder = {
                                Text(
                                    strings.searchSessions,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Outlined.Search,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    val filteredConvs = remember(uiState.conversations, drawerSearch) {
                        val q = drawerSearch.trim()
                        if (q.isEmpty()) uiState.conversations
                        else uiState.conversations.filter { it.title.matchesSearch(q) }
                    }
                    val dateFmt = rememberTimestampFormat()

                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (filteredConvs.isEmpty()) {
                            item {
                                Text(
                                    text = if (drawerSearch.isBlank()) strings.noSessionsYet else strings.noMatchingSessions,
                                    modifier = Modifier.padding(16.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            items(filteredConvs, key = { it.id }) { conv ->
                                val selected = conv.id == uiState.activeConversationId
                                var menuOpen by remember(conv.id) { mutableStateOf(false) }

                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            if (selected) listState.requestScrollToItem(0)
                                            onIntent(MainIntent.SelectConversation(conv.id))
                                            scope.launch { drawerState.close() }
                                        },
                                    color = if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (conv.isPinned) {
                                            Icon(
                                                imageVector = Icons.Outlined.PushPin,
                                                contentDescription = null,
                                                modifier = Modifier
                                                    .padding(end = 6.dp)
                                                    .size(14.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = conv.title,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.bodyMedium.copy(
                                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                                ),
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                            Text(
                                                text = dateFmt.format(Date(conv.updatedAtMillis)),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Box {
                                            IconButton(
                                                onClick = { menuOpen = true },
                                                modifier = Modifier.size(28.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.MoreVert,
                                                    contentDescription = "Session options",
                                                    modifier = Modifier.size(16.dp),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            DropdownMenu(
                                                expanded = menuOpen,
                                                onDismissRequest = { menuOpen = false },
                                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            ) {
                                                DropdownMenuItem(
                                                    text = { Text(if (conv.isPinned) strings.unpin else strings.pin) },
                                                    leadingIcon = { Icon(Icons.Outlined.PushPin, null, Modifier.size(16.dp)) },
                                                    onClick = {
                                                        menuOpen = false
                                                        onIntent(MainIntent.TogglePinConversation(conv.id, !conv.isPinned))
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text(strings.rename) },
                                                    leadingIcon = { Icon(Icons.Outlined.Edit, null, Modifier.size(16.dp)) },
                                                    onClick = {
                                                        menuOpen = false
                                                        renamingConv = conv
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text(strings.delete, color = SemanticColors.Tier2) },
                                                    leadingIcon = { Icon(Icons.Outlined.Delete, null, Modifier.size(16.dp), tint = SemanticColors.Tier2) },
                                                    onClick = {
                                                        menuOpen = false
                                                        onIntent(MainIntent.DeleteConversation(conv.id))
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    if (uiState.rootStatus.isGranted) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch { drawerState.close() }
                                    onOpenTerminal()
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(Icons.Outlined.Terminal, contentDescription = null, modifier = Modifier.size(20.dp))
                            Text(strings.terminal, style = MaterialTheme.typography.bodyMedium)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                scope.launch { drawerState.close() }
                                onOpenSettings()
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.Outlined.Settings, contentDescription = null, modifier = Modifier.size(20.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(strings.settings, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = if (uiState.rootStatus.isGranted) {
                                    "Root: ${uiState.rootStatus.provider.label} (uid ${uiState.rootStatus.uid})"
                                } else {
                                    "${strings.defaultAccess} · Android"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Outlined.Menu, contentDescription = strings.sessions)
                        }
                    },
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = activeConvTitle,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            if (uiState.estimatedTokens > 0) {
                                val tokLabel = remember(strings.locale, uiState.estimatedTokens) {
                                    val count = java.text.NumberFormat.getIntegerInstance(strings.locale).format(uiState.estimatedTokens)
                                    "≈$count"
                                }
                                Text(
                                    text = tokLabel,
                                    modifier = Modifier.semantics { contentDescription = "${strings.tokens} $tokLabel" },
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    actions = {
                        if (uiState.rootStatus.isGranted) {
                            IconButton(onClick = onOpenTerminal) {
                                Icon(Icons.Outlined.Terminal, contentDescription = strings.terminal)
                            }
                        }
                        IconButton(onClick = { onIntent(MainIntent.NewConversation) }) {
                            Icon(Icons.Outlined.Add, contentDescription = strings.newSession)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(end = 4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (uiState.rootStatus.isGranted) SemanticColors.RootActive
                                        else SemanticColors.Tier2
                                    )
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (uiState.rootStatus.isGranted) strings.rootedAccess else strings.defaultAccess,
                                modifier = Modifier.widthIn(max = 96.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Outlined.Settings, contentDescription = strings.settings)
                        }
                    },
                )
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .imePadding()
                    .navigationBarsPadding(),
            ) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                val bannerText = when (uiState.attachmentProblem) {
                    AttachmentProblem.UNREADABLE -> strings.attachmentFailed
                    AttachmentProblem.WORKBOOK -> strings.excelFailed
                    AttachmentProblem.TOO_LARGE -> strings.excelTooLarge
                    null -> uiState.errorBanner ?: speechState.errorMessage
                }
                AnimatedVisibility(visible = !bannerText.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = bannerText.orEmpty(),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            IconButton(
                                onClick = { onIntent(MainIntent.DismissError) },
                                modifier = Modifier.size(24.dp),
                            ) {
                                Icon(
                                    Icons.Outlined.Close,
                                    contentDescription = "Dismiss",
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }
                }

                // Conversation Timeline Feed + Floating Scroll-to-Bottom Button
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    val hasActiveStream = uiState.streamingThinking.isNotEmpty() ||
                        uiState.streamingText.isNotEmpty() ||
                        uiState.isRunning

                    if (timelineBlocks.isEmpty() && !hasActiveStream) {
                        EmptyChatLanding(
                            rootGranted = uiState.rootStatus.isGranted,
                            heroTitle = strings.emptyHeroTitle,
                            onPromptClick = { onIntent(MainIntent.SendQuickPrompt(it)) },
                        )
                    } else {
                        val lastUserId = remember(timelineBlocks) {
                            (timelineBlocks.lastOrNull { it is TimelineBlock.UserTurn } as? TimelineBlock.UserTurn)?.message?.id
                        }
                        // Room can deliver the selected conversation after the drawer closes.
                        LaunchedEffect(uiState.activeConversationId, uiState.messages.firstOrNull()?.conversationId, lastUserId) {
                            listState.requestScrollToItem(0)
                        }

                        LazyColumn(
                            state = listState,
                            reverseLayout = true,
                            modifier = Modifier
                                .fillMaxHeight()
                                .widthIn(max = 840.dp)
                                .fillMaxWidth(),
                            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 18.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.Top),
                        ) {
                            // Keep a stable bottom edge as the keyboard or composer changes height.
                            item(key = "timeline_bottom") { Spacer(Modifier.height(0.dp)) }

                            uiState.pendingApproval?.let { req ->
                                item(key = "approval_${req.id}") {
                                    ApprovalGateCard(
                                        request = req,
                                        onDecision = { onIntent(MainIntent.RespondApproval(it)) },
                                    )
                                }
                            }

                            if (hasActiveStream) {
                                item(key = "live_activity") {
                                    LiveAgentActivityBlock(
                                        agentState = uiState.agentState,
                                        streamingThinking = uiState.streamingThinking,
                                        thinkingStartMillis = uiState.streamingThinkingStartMillis,
                                        streamingText = uiState.streamingText,
                                    )
                                }
                            }

                            items(
                                items = timelineBlocks.asReversed(),
                                key = { block ->
                                    when (block) {
                                        is TimelineBlock.UserTurn -> "u_${block.message.id}"
                                        is TimelineBlock.AssistantTurn -> block.id
                                    }
                                },
                            ) { block ->
                                when (block) {
                                    is TimelineBlock.UserTurn -> UserMessageRow(
                                        item = block.message,
                                        onEdit = { editingUserMsg = block.message },
                                    )
                                    is TimelineBlock.AssistantTurn -> AssistantTurnTimelineBlock(
                                        turn = block,
                                        isSpeaking = isSpeaking,
                                        onRetry = { onIntent(MainIntent.RetryAssistantTurn(block.firstTimestampMillis)) },
                                        onSpeakToggle = onSpeakToggle,
                                    )
                                }
                            }
                        }
                    }

                    // Floating Scroll-to-Bottom button when scrolled up
                    androidx.compose.animation.AnimatedVisibility(
                        visible = showScrollDownButton,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 20.dp, bottom = 12.dp),
                    ) {
                        Surface(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .clickable {
                                    scope.launch { listState.animateScrollToItem(0) }
                                },
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            shadowElevation = 2.dp,
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.ArrowDownward,
                                    contentDescription = strings.toBottom,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                // OpenCode-style Bottom Composer
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 840.dp)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (uiState.readingAttachment) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                Text(strings.readingFile, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (uiState.pendingAttachments.isNotEmpty()) {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                items(uiState.pendingAttachments, key = { it.id }) { att ->
                                    AttachmentChip(
                                        attachment = att,
                                        onRemove = { onIntent(MainIntent.RemoveAttachment(att.id)) },
                                    )
                                }
                            }
                        }

                        val recognizing = speechState.isListening || speechState.isFinalizing
                        val dictationBusy = speechState.isFinalizing || uiState.dictation != null

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(
                                width = 1.dp,
                                color = when {
                                    speechState.isListening -> MaterialTheme.colorScheme.primary
                                    uiState.settings.agentMode == AgentMode.PLAN -> SemanticColors.Tier1
                                    else -> MaterialTheme.colorScheme.outlineVariant
                                },
                            ),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 6.dp),
                            ) {
                                TextField(
                                    value = uiState.draftWithDictation(speechState.partialText),
                                    readOnly = recognizing,
                                    onValueChange = { onIntent(MainIntent.UpdateComposer(it)) },
                                    modifier = Modifier.fillMaxWidth(),
                                    placeholder = {
                                        Text(
                                            text = if (uiState.rootStatus.isGranted) {
                                                strings.askPlaceholderRoot
                                            } else {
                                                strings.askPlaceholderLimited
                                            },
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    },
                                    maxLines = 5,
                                    colors = TextFieldDefaults.colors(
                                        focusedContainerColor = Color.Transparent,
                                        unfocusedContainerColor = Color.Transparent,
                                        focusedIndicatorColor = Color.Transparent,
                                        unfocusedIndicatorColor = Color.Transparent,
                                    ),
                                )

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        // '+' Attach button
                                        Box {
                                            IconButton(
                                                enabled = !uiState.readingAttachment,
                                                onClick = { showAttachMenu = true },
                                                modifier = Modifier.size(34.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Add,
                                                    contentDescription = strings.attach,
                                                    modifier = Modifier.size(20.dp),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            DropdownMenu(
                                                expanded = showAttachMenu,
                                                onDismissRequest = { showAttachMenu = false },
                                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            ) {
                                                DropdownMenuItem(
                                                    text = { Text(strings.attachImage) },
                                                    leadingIcon = { Icon(Icons.Outlined.Image, null, Modifier.size(18.dp)) },
                                                    onClick = {
                                                        showAttachMenu = false
                                                        onPickImage()
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text(strings.attachFile) },
                                                    leadingIcon = { Icon(Icons.Outlined.AttachFile, null, Modifier.size(18.dp)) },
                                                    onClick = {
                                                        showAttachMenu = false
                                                        onPickFile()
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("App Studio") },
                                                    leadingIcon = { Icon(Icons.Outlined.Code, null, Modifier.size(18.dp)) },
                                                    onClick = {
                                                        showAttachMenu = false
                                                        onOpenStudio()
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text(strings.apkTitle) },
                                                    leadingIcon = { Icon(Icons.Outlined.Android, null, Modifier.size(18.dp)) },
                                                    onClick = {
                                                        showAttachMenu = false
                                                        showApkReview = true
                                                    },
                                                )
                                            }
                                        }

                                        val activeProf = uiState.activeProfile
                                        val managed = activeProf?.providerType?.capabilities?.managedAgent == true
                                        val isPlanMode = uiState.settings.agentMode == AgentMode.PLAN
                                        if (!managed) Surface(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable {
                                                    val next = if (isPlanMode) AgentMode.ROOT else AgentMode.PLAN
                                                    onIntent(MainIntent.SetAgentMode(next))
                                                },
                                            color = if (isPlanMode) {
                                                SemanticColors.Tier1.copy(alpha = 0.16f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainerHigh
                                            },
                                            border = BorderStroke(
                                                1.dp,
                                                if (isPlanMode) SemanticColors.Tier1 else MaterialTheme.colorScheme.outlineVariant,
                                            ),
                                            shape = RoundedCornerShape(8.dp),
                                        ) {
                                            Text(
                                                text = if (isPlanMode) strings.plan else if (uiState.rootStatus.isGranted) strings.rootedAccess else strings.defaultAccess,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                                color = if (isPlanMode) SemanticColors.Tier1 else MaterialTheme.colorScheme.onSurface,
                                            )
                                        }

                                        // Model picker inline trigger
                                        val providerName = activeProf?.providerType?.displayName ?: "Provider"
                                        val modelLabel = when {
                                            activeProf == null -> strings.selectModel
                                            managed -> {
                                                val options = uiState.agentCatalog?.takeIf { it.selectedId == activeProf.modelId }
                                                val level = options?.reasoning?.firstOrNull { it.value == (uiState.agentLevel ?: options.reasoningId) }
                                                listOfNotNull(activeProf.name, level?.label).joinToString(" · ")
                                            }
                                            activeProf.providerType.capabilities.usesTieredModelIds -> cleanTierDisplayName(activeProf.name)
                                            else -> activeProf.name
                                        }

                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { showModelSheet = true }
                                                .padding(horizontal = 6.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            if (activeProf != null) {
                                                ProviderBrandIcon(
                                                    brand = resolveModelBrand(activeProf.providerType, if (managed) "" else activeProf.modelId),
                                                    size = 18.dp,
                                                    tint = MaterialTheme.colorScheme.onSurface,
                                                )
                                            }
                                            if (!managed) Text(
                                                text = "$providerName /",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                            )
                                            Text(
                                                text = modelLabel,
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Icon(
                                                imageVector = Icons.Outlined.KeyboardArrowDown,
                                                contentDescription = strings.selectModel,
                                                modifier = Modifier.size(15.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }

                                        // Thinking level selector
                                        if (!managed) Box {
                                            Row(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable { showThinkingMenu = true }
                                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                            ) {
                                                Text(
                                                    text = uiState.settings.thinkingLevel.label,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                                Icon(
                                                    imageVector = Icons.Outlined.KeyboardArrowDown,
                                                    contentDescription = "Thinking Level",
                                                    modifier = Modifier.size(14.dp),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            DropdownMenu(
                                                expanded = showThinkingMenu,
                                                onDismissRequest = { showThinkingMenu = false },
                                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            ) {
                                                ThinkingLevel.entries.forEach { level ->
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                text = if (level == uiState.settings.thinkingLevel) {
                                                                    "${level.label}  ✓"
                                                                } else {
                                                                    level.label
                                                                },
                                                                style = MaterialTheme.typography.bodyMedium,
                                                            )
                                                        },
                                                        onClick = {
                                                            showThinkingMenu = false
                                                            onIntent(MainIntent.SetThinkingLevel(level))
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // Right controls: Mic + Send / Stop
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        if (uiState.settings.transcriptionKeyRef != null) {
                                            Text("API", style = MaterialTheme.typography.labelSmall)
                                        }
                                        IconButton(
                                            onClick = if (speechState.isListening) onStopMic else onStartMic,
                                            enabled = !dictationBusy,
                                            modifier = Modifier.size(34.dp),
                                        ) {
                                            if (dictationBusy) {
                                                CircularProgressIndicator(Modifier.size(19.dp), strokeWidth = 2.dp)
                                            } else {
                                                Icon(
                                                    imageVector = if (speechState.isListening) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                                                    contentDescription = if (speechState.isListening) strings.stopDictation else strings.voiceInput,
                                                    modifier = Modifier.size(19.dp),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }

                                        if (uiState.isRunning) {
                                            Surface(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable { onIntent(MainIntent.StopAgent) },
                                                color = SemanticColors.Tier2,
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Stop,
                                                        contentDescription = strings.stop,
                                                        tint = Color.White,
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                }
                                            }
                                        } else {
                                            val canSend = !recognizing && !uiState.readingAttachment && uiState.attachmentProblem == null &&
                                                (uiState.composerText.isNotBlank() || uiState.pendingAttachments.isNotEmpty())
                                            Surface(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable(enabled = canSend) { onIntent(MainIntent.SendMessage) },
                                                color = if (canSend) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                                },
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.ArrowUpward,
                                                        contentDescription = strings.send,
                                                        tint = if (canSend) {
                                                            MaterialTheme.colorScheme.onPrimary
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurfaceVariant
                                                        },
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showApkReview) {
        ApkReviewSheet(
            onDismiss = { showApkReview = false },
            onDraft = { report ->
                val prefix = uiState.composerText.takeIf { it.isNotBlank() }?.plus("\n\n").orEmpty()
                onIntent(MainIntent.UpdateComposer(prefix + report))
            },
        )
    }

    if (showModelSheet) {
        GroupedModelPickerSheet(
            uiState = uiState,
            onOpenBrowser = onOpenBrowser,
            onIntent = onIntent,
            onOpenSettings = onOpenSettings,
            onDismiss = { showModelSheet = false },
        )
    }

    // Rename session dialog
    renamingConv?.let { conv ->
        var newTitle by remember(conv.id) { mutableStateOf(conv.title) }
        AlertDialog(
            onDismissRequest = { renamingConv = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(strings.rename) },
            text = {
                OutlinedTextField(
                    value = newTitle,
                    onValueChange = { newTitle = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onIntent(MainIntent.RenameConversation(conv.id, newTitle))
                        renamingConv = null
                    }
                ) { Text(strings.save) }
            },
            dismissButton = {
                TextButton(onClick = { renamingConv = null }) { Text(strings.cancel) }
            },
        )
    }

    // Edit & Resend user message dialog
    editingUserMsg?.let { msg ->
        var editedText by remember(msg.id) { mutableStateOf(msg.content) }
        AlertDialog(
            onDismissRequest = { editingUserMsg = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("${strings.edit} & ${strings.send}") },
            text = {
                OutlinedTextField(
                    value = editedText,
                    onValueChange = { editedText = it },
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onIntent(MainIntent.EditUserMessageAndResend(msg, editedText))
                        editingUserMsg = null
                    }
                ) { Text(strings.send) }
            },
            dismissButton = {
                TextButton(onClick = { editingUserMsg = null }) { Text(strings.cancel) }
            },
        )
    }
}

@Composable
private fun UserMessageRow(
    item: ChatMessageItem,
    onEdit: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (item.attachments.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item.attachments.forEach { att ->
                    AttachmentChip(attachment = att, onRemove = null)
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(
                onClick = onEdit,
                modifier = Modifier.size(26.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Edit,
                    contentDescription = "Edit message",
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Surface(
                modifier = Modifier.widthIn(max = 560.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                SelectionContainer {
                    Text(
                        text = item.content,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun AttachmentChip(
    attachment: ChatAttachment,
    onRemove: (() -> Unit)?,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = if (attachment.isImage) Icons.Outlined.Image else Icons.Outlined.Description,
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = attachment.name,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 160.dp),
            )
            if (attachment.partial) {
                Text(LocalAppStrings.current.partialFile, style = MaterialTheme.typography.labelSmall)
            }
            if (onRemove != null) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Remove attachment",
                    modifier = Modifier
                        .size(15.dp)
                        .clickable { onRemove() },
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun EmptyChatLanding(
    rootGranted: Boolean,
    heroTitle: String,
    onPromptClick: (String) -> Unit,
) {
    val suggestions = if (rootGranted) {
        listOf(
            "Inspect device info, uptime, and RAM usage",
            "List installed Magisk / KernelSU modules",
            "Capture the current screen and tell me what's open",
            "Build a native counter app, install it with my approval and verify that tapping + increments the number.",
        )
    } else {
        listOf(
            "Build a native counter app, install it with my approval and verify that tapping + increments the number.",
            "Check available storage, memory, battery and Android version",
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 640.dp)
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "#_",
            style = MaterialTheme.typography.headlineSmall.copy(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
            ),
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = heroTitle,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(20.dp))

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            suggestions.forEach { prompt ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onPromptClick(prompt) },
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(
                        text = prompt,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun ApprovalGateCard(
    request: ApprovalRequest,
    onDecision: (ApprovalDecision) -> Unit,
) {
    val strings = LocalAppStrings.current
    val isDestructive = request.risk.tier == RiskTier.TIER_2_DESTRUCTIVE
    val borderColor = if (isDestructive) SemanticColors.Tier2 else SemanticColors.Tier1

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.5.dp, borderColor),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Shield,
                    contentDescription = null,
                    tint = borderColor,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "${strings.approvalRequired} · ${strings.riskLabel(request.risk.tier)}",
                    style = MaterialTheme.typography.titleSmall,
                    color = borderColor,
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                SelectionContainer {
                    Text(
                        text = request.displayCommand,
                        modifier = Modifier.padding(10.dp),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            request.imagePrompt?.let { prompt ->
                Spacer(Modifier.height(8.dp))
                Text(strings.imageConsent, style = MaterialTheme.typography.bodyMedium)
                Text(
                    prompt,
                    modifier = Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (request.risk.reasons.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = request.risk.reasons.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { onDecision(ApprovalDecision.DENIED) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(strings.deny)
                }
                if (request.risk.tier == RiskTier.TIER_1_MUTATING && !request.risk.alwaysAsk) {
                    OutlinedButton(
                        onClick = { onDecision(ApprovalDecision.APPROVED_SESSION_TIER1) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(strings.allowSession)
                    }
                }
                Button(
                    onClick = { onDecision(ApprovalDecision.APPROVED_ONCE) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    colors = if (isDestructive) {
                        ButtonDefaults.buttonColors(
                            containerColor = SemanticColors.Tier2,
                            contentColor = Color.White,
                        )
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                ) {
                    Text(strings.allowOnce)
                }
            }
        }
    }
}
