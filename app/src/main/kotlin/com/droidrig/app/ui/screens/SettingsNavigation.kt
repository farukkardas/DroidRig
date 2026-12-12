package com.droidrig.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.droidrig.app.ui.i18n.AppStrings
import com.droidrig.app.ui.i18n.LocalAppStrings

internal enum class SettingsTab(val icon: ImageVector, val label: (AppStrings) -> String) {
    PROVIDERS(Icons.Outlined.Key, { it.providersTab }),
    AGENT(Icons.Outlined.Tune, { it.agentTab }),
    ROOT_SAFETY(Icons.Outlined.Security, { it.rootSafetyTab }),
    APPEARANCE(Icons.Outlined.Contrast, { it.appearanceTab }),
    VOICE(Icons.Outlined.Mic, { it.voiceTab }),
    AUDIT(Icons.Outlined.History, { it.auditTab }),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsTabs(selected: SettingsTab, onSelect: (SettingsTab) -> Unit) {
    val strings = LocalAppStrings.current
    val colors = MaterialTheme.colorScheme
    PrimaryScrollableTabRow(
        selectedTabIndex = selected.ordinal,
        containerColor = colors.background,
        contentColor = colors.onSurface,
        edgePadding = 4.dp,
    ) {
        SettingsTab.entries.forEach { tab ->
            val active = selected == tab
            Tab(
                selected = active,
                onClick = { onSelect(tab) },
                selectedContentColor = colors.onSurface,
                unselectedContentColor = colors.onSurfaceVariant,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    text = tab.label(strings),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
internal fun SettingsRail(selected: SettingsTab, onSelect: (SettingsTab) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val strings = LocalAppStrings.current
    Column(
        modifier = Modifier
            .width(128.dp)
            .fillMaxHeight()
            .background(colors.surfaceContainerLow)
            .verticalScroll(rememberScrollState())
            .selectableGroup()
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        SettingsTab.entries.forEach { tab ->
            val active = selected == tab
            val shape = RoundedCornerShape(8.dp)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .selectable(active, role = Role.Tab, onClick = { onSelect(tab) }),
                color = if (active) colors.surfaceContainerHigh else Color.Transparent,
                contentColor = if (active) colors.onSurface else colors.onSurfaceVariant,
                border = if (active) BorderStroke(1.dp, colors.outlineVariant) else null,
                shape = shape,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(tab.icon, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(tab.label(strings), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
