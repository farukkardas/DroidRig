package com.droidrig.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Screenshot
import androidx.compose.material.icons.outlined.SettingsApplications
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.outlined.Image
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.droidrig.app.ui.theme.SemanticColors
import com.droidrig.core.model.AgentState
import com.droidrig.core.model.ChatMessageItem
import com.droidrig.core.model.ChatToolRecord
import com.droidrig.core.model.LlmRole
import com.droidrig.core.model.RiskTier
import kotlinx.coroutines.delay

sealed interface TimelineBlock {
    data class UserTurn(val message: ChatMessageItem) : TimelineBlock
    data class AssistantTurn(
        val id: String,
        val firstTimestampMillis: Long,
        val steps: List<AssistantStep>,
        val finalAnswer: ChatMessageItem?,
    ) : TimelineBlock
}

sealed interface AssistantStep {
    val key: String

    data class Thought(
        override val key: String,
        val text: String,
        val durationMillis: Long,
    ) : AssistantStep

    data class Tool(
        override val key: String,
        val record: ChatToolRecord,
    ) : AssistantStep

    data class IntermediateText(
        override val key: String,
        val text: String,
    ) : AssistantStep
}

/**
 * Groups flat Room message rows into clean OpenCode-style UserTurn + AssistantTurn blocks
 * so all thoughts and tool calls in one agent response render inside a single vertical timeline.
 */
fun groupMessagesIntoTimeline(messages: List<ChatMessageItem>): List<TimelineBlock> {
    val blocks = mutableListOf<TimelineBlock>()
    var i = 0
    while (i < messages.size) {
        val msg = messages[i]
        if (msg.role == LlmRole.USER) {
            blocks.add(TimelineBlock.UserTurn(msg))
            i++
            continue
        }

        val group = mutableListOf<ChatMessageItem>()
        while (i < messages.size && messages[i].role != LlmRole.USER) {
            if (messages[i].role != LlmRole.SYSTEM) {
                group.add(messages[i])
            }
            i++
        }
        if (group.isEmpty()) continue

        val lastIsFinalAnswer = group.last().role == LlmRole.ASSISTANT && group.last().content.isNotBlank()
        val finalMsg = if (lastIsFinalAnswer) group.last() else null
        val stepItems = if (finalMsg != null) group.dropLast(1) else group

        val steps = mutableListOf<AssistantStep>()
        for (item in stepItems) {
            when (item.role) {
                LlmRole.TOOL -> item.toolRecord?.let { rec ->
                    steps.add(AssistantStep.Tool("tool_${item.id}", rec))
                }
                LlmRole.ASSISTANT -> {
                    if (!item.thinkingText.isNullOrBlank()) {
                        steps.add(
                            AssistantStep.Thought(
                                key = "thought_${item.id}",
                                text = item.thinkingText!!,
                                durationMillis = item.thinkingDurationMillis,
                            )
                        )
                    }
                    if (item.content.isNotBlank()) {
                        steps.add(AssistantStep.IntermediateText("inter_${item.id}", item.content))
                    }
                }
                else -> Unit
            }
        }
        if (finalMsg != null && !finalMsg.thinkingText.isNullOrBlank()) {
            steps.add(
                AssistantStep.Thought(
                    key = "thought_final_${finalMsg.id}",
                    text = finalMsg.thinkingText!!,
                    durationMillis = finalMsg.thinkingDurationMillis,
                )
            )
        }

        blocks.add(
            TimelineBlock.AssistantTurn(
                id = "turn_${group.first().id}",
                firstTimestampMillis = group.first().createdAtMillis,
                steps = steps,
                finalAnswer = finalMsg,
            )
        )
    }
    return blocks
}

@Composable
fun AssistantTurnTimelineBlock(
    turn: TimelineBlock.AssistantTurn,
    isSpeaking: Boolean,
    onRetry: () -> Unit,
    onSpeakToggle: (String) -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val toolSteps = remember(turn.steps) { turn.steps.filterIsInstance<AssistantStep.Tool>() }
    val hasSteps = turn.steps.isNotEmpty()
    var timelineExpanded by remember(turn.id) { mutableStateOf(toolSteps.size <= 4) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (hasSteps) {
            val summaryTitle = buildStepSummaryTitle(toolSteps, turn.steps)
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { timelineExpanded = !timelineExpanded }
                    .padding(vertical = 2.dp, horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = summaryTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Icon(
                    imageVector = if (timelineExpanded) Icons.Outlined.KeyboardArrowDown else Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = "Toggle steps",
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            AnimatedVisibility(visible = timelineExpanded) {
                VerticalRailContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        turn.steps.forEach { step ->
                            when (step) {
                                is AssistantStep.Thought -> {
                                    CompactThoughtRow(
                                        text = step.text,
                                        durationMillis = step.durationMillis,
                                        isLive = false,
                                    )
                                }
                                is AssistantStep.Tool -> {
                                    CompactToolRow(record = step.record)
                                }
                                is AssistantStep.IntermediateText -> {
                                    Text(
                                        text = step.text,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        toolSteps.mapNotNull { it.record.artifact }.forEach { artifact ->
            androidx.compose.runtime.key(artifact.id) { ArtifactCard(artifact) }
        }

        turn.finalAnswer?.let { answer ->
            if (answer.content.isNotBlank()) {
                MarkdownText(markdown = answer.content)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { clipboard.setText(AnnotatedString(answer.content)) },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = "Copy",
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = onRetry,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Retry",
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = { onSpeakToggle(answer.content) },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = if (isSpeaking) Icons.Outlined.StopCircle else Icons.AutoMirrored.Outlined.VolumeUp,
                            contentDescription = "Speak",
                            modifier = Modifier.size(15.dp),
                            tint = if (isSpeaking) SemanticColors.Tier2 else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun LiveAgentActivityBlock(
    agentState: AgentState,
    streamingThinking: String,
    thinkingStartMillis: Long,
    streamingText: String,
) {
    var elapsedSec by remember(thinkingStartMillis) { mutableLongStateOf(0L) }
    LaunchedEffect(thinkingStartMillis, streamingThinking.isNotEmpty()) {
        if (thinkingStartMillis > 0L) {
            while (true) {
                elapsedSec = ((System.currentTimeMillis() - thinkingStartMillis) / 1000L).coerceAtLeast(1L)
                delay(1000L)
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (streamingThinking.isNotEmpty() || agentState is AgentState.ExecutingTool) {
            VerticalRailContainer {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (streamingThinking.isNotEmpty()) {
                        CompactThoughtRow(
                            text = streamingThinking,
                            durationMillis = elapsedSec * 1000L,
                            isLive = true,
                        )
                    }
                    if (agentState is AgentState.ExecutingTool) {
                        LiveToolRow(
                            toolName = agentState.toolName,
                            summary = agentState.summary,
                            riskTier = agentState.riskTier,
                        )
                    }
                }
            }
        }

        if (streamingText.isNotEmpty()) {
            MarkdownText(markdown = streamingText)
        }

        if (agentState is AgentState.Streaming || agentState is AgentState.ExecutingTool) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 2.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(13.dp),
                    strokeWidth = 1.6.dp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = when (agentState) {
                        is AgentState.ExecutingTool -> "Working · ${prettyToolLabel(agentState.toolName)}"
                        else -> if (streamingThinking.isNotEmpty() && streamingText.isEmpty()) "Thinking..." else "Working"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun VerticalRailContainer(
    content: @Composable () -> Unit,
) {
    val railColor = MaterialTheme.colorScheme.outlineVariant
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 6.dp)
            .drawBehind {
                drawLine(
                    color = railColor,
                    start = Offset(0f, 0f),
                    end = Offset(0f, size.height),
                    strokeWidth = 1.5.dp.toPx(),
                )
            }
            .padding(start = 14.dp, top = 2.dp, bottom = 2.dp),
    ) {
        content()
    }
}

@Composable
private fun CompactThoughtRow(
    text: String,
    durationMillis: Long,
    isLive: Boolean,
) {
    var expanded by remember(isLive) { mutableStateOf(isLive) }
    val secText = if (durationMillis >= 1000L) "${durationMillis / 1000L}s" else if (isLive) "..." else ""

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable { expanded = !expanded }
                .padding(vertical = 3.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = if (isLive) "Thinking" else "Thought",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (secText.isNotEmpty()) {
                Text(
                    text = secText,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Outlined.KeyboardArrowDown else Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = "Toggle thought",
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AnimatedVisibility(visible = expanded) {
            SelectionContainer {
                Text(
                    text = text.trim(),
                    modifier = Modifier.padding(top = 4.dp, bottom = 6.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CompactToolRow(record: ChatToolRecord) {
    var expanded by remember(record.callId) { mutableStateOf(record.isError || record.denied) }
    val riskColor = when (record.riskTier) {
        RiskTier.TIER_0_READ_ONLY -> SemanticColors.Tier0
        RiskTier.TIER_1_MUTATING -> SemanticColors.Tier1
        RiskTier.TIER_2_DESTRUCTIVE -> SemanticColors.Tier2
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(riskColor)
                )
                Icon(
                    imageVector = toolIconFor(record.toolName),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = prettyToolLabel(record.toolName),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = record.summary.ifBlank { record.toolName },
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val statusText = when {
                    record.denied -> "DENIED"
                    record.exitCode != null -> "exit ${record.exitCode}"
                    else -> "${record.durationMillis}ms"
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                    color = if (record.isError || record.denied) SemanticColors.Tier2 else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = "Toggle output",
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SelectionContainer {
                        Text(
                            text = record.output.ifBlank { "(no output)" },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveToolRow(
    toolName: String,
    summary: String,
    riskTier: RiskTier,
) {
    val riskColor = when (riskTier) {
        RiskTier.TIER_0_READ_ONLY -> SemanticColors.Tier0
        RiskTier.TIER_1_MUTATING -> SemanticColors.Tier1
        RiskTier.TIER_2_DESTRUCTIVE -> SemanticColors.Tier2
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(riskColor)
        )
        Text(
            text = prettyToolLabel(toolName),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = summary,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun prettyToolLabel(toolName: String): String = when (toolName) {
    "shell_exec" -> "Shell"
    "file_ops" -> "File"
    "android_system" -> "System"
    "device_screen" -> "Screen"
    "web_search" -> "Web Search"
    "web_fetch" -> "Web Fetch"
    else -> toolName
}

private fun toolIconFor(toolName: String): ImageVector = when (toolName) {
    "shell_exec" -> Icons.Outlined.Terminal
    "draw_illustration", "generate_image" -> Icons.Outlined.Image
    "file_ops", "create_document" -> Icons.Outlined.Description
    "android_system" -> Icons.Outlined.SettingsApplications
    "device_screen" -> Icons.Outlined.Screenshot
    "web_search", "web_fetch" -> Icons.Outlined.Language
    else -> Icons.Outlined.Terminal
}

private fun buildStepSummaryTitle(
    toolSteps: List<AssistantStep.Tool>,
    allSteps: List<AssistantStep>,
): String {
    if (toolSteps.isEmpty()) {
        val totalMs = allSteps.filterIsInstance<AssistantStep.Thought>().sumOf { it.durationMillis }
        return if (totalMs >= 1000L) "Thought ${totalMs / 1000L}s" else "Thought"
    }
    val labels = toolSteps.map { prettyToolLabel(it.record.toolName) }.distinct().joinToString(", ")
    return "Used ${toolSteps.size} $labels"
}
