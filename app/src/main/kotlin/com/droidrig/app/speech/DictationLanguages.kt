package com.droidrig.app.speech

import android.os.Build
import com.droidrig.core.agent.DictationVocabulary
import com.droidrig.core.model.AppSettings
import java.util.Locale

internal data class DictationLanguages(
    val primary: Locale,
    val automaticSwitching: Boolean,
    val hints: List<String>,
)

internal fun AppSettings.dictationLanguages(
    sdk: Int = Build.VERSION.SDK_INT,
    system: Locale = Locale.getDefault(),
): DictationLanguages {
    val primary = speechLocaleTag.takeUnless { it.isBlank() || it == "system" }
        ?.let(Locale::forLanguageTag) ?: system
    val hints = if (sdk >= 33) DictationVocabulary.terms + listOf(
        "coding agent", "prompt", "build", "debug", "GitHub", "commit", "provider", "API key", "Jetpack Compose",
    ) else emptyList()
    return DictationLanguages(primary, automaticSwitching = sdk >= 34, hints = hints)
}
