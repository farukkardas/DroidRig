package com.droidrig.app.ui.state

import com.droidrig.core.model.AppSettings
import java.util.Locale

internal fun AppSettings.replyInstructions(systemLocale: Locale): String {
    val locale = when (replyLocaleTag) {
        "auto" -> return customInstructions
        "system" -> systemLocale
        else -> Locale.forLanguageTag(replyLocaleTag)
    }
    if (locale.language.isBlank()) return customInstructions
    return listOf(
        customInstructions,
        "Reply in ${locale.getDisplayName(Locale.ENGLISH)} (${locale.toLanguageTag()}) unless explicitly asked otherwise. Preserve code, identifiers and command output.",
    ).filter { it.isNotBlank() }.joinToString("\n")
}
