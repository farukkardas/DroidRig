package com.droidrig.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.droidrig.app.ui.i18n.LocalAppStrings
import com.droidrig.core.model.AppLanguage
import com.droidrig.app.ui.i18n.matchesSearch
import java.text.Collator
import java.util.Locale

enum class LanguageUse { INTERFACE, REPLY, SPEECH }

private data class LanguageOption(val tag: String, val label: String, val search: String = label)

@Composable
fun LanguagePicker(use: LanguageUse, selected: String, onSelect: (String) -> Unit) {
    val strings = LocalAppStrings.current
    val system = LocalConfiguration.current.locales[0]
    var expanded by remember { mutableStateOf(false) }
    val title = when (use) {
        LanguageUse.INTERFACE -> strings.appLanguageTitle
        LanguageUse.REPLY -> strings.replyLanguage
        LanguageUse.SPEECH -> strings.speechLanguage
    }
    val systemLabel = "${strings.systemLanguage} · ${system.getDisplayName(system)}"
    val label = when (selected) {
        "system" -> systemLabel
        "auto" -> strings.automatic
        else -> Locale.forLanguageTag(selected).let { it.getDisplayName(it) }
    }
    OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) { Text(label) }
    if (!expanded) return

    var query by remember { mutableStateOf("") }
    val options = remember(use, strings, system) {
        val locales = if (use == LanguageUse.INTERFACE) {
            AppLanguage.entries.filterNot { it == AppLanguage.SYSTEM }.map { Locale.forLanguageTag(it.tag) }
        } else {
            Locale.getAvailableLocales().filter { it.language.isNotBlank() &&
                it.variant.isEmpty() && !it.hasExtensions() && it.toLanguageTag() !in setOf("ar-XB", "en-XA")
            }
        }
        val order = Collator.getInstance(strings.locale)
        buildList {
            if (use == LanguageUse.REPLY) add(LanguageOption("auto", strings.automatic))
            add(LanguageOption("system", systemLabel))
            addAll(locales.distinctBy { it.toLanguageTag() }.map { locale ->
                val name = locale.getDisplayName(locale)
                LanguageOption(locale.toLanguageTag(), name, "$name ${locale.getDisplayName(strings.locale)} ${locale.getDisplayName(system)} ${locale.getDisplayName(Locale.ENGLISH)}")
            }.sortedWith { a, b -> order.compare(a.label, b.label) })
        }
    }
    val matches = remember(options, query) {
        options.filter { it.search.matchesSearch(query) || it.tag.matchesSearch(query) }
    }
    AlertDialog(
        onDismissRequest = { expanded = false },
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(strings.searchLanguage) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(matches, key = { it.tag }) { option ->
                        Text(
                            text = if (selected == option.tag) "✓  ${option.label}" else option.label,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.fillMaxWidth().clickable {
                                expanded = false
                                onSelect(option.tag)
                            }.padding(vertical = 14.dp),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { expanded = false }) { Text(strings.cancel) } },
    )
}
