package com.droidrig.app.speech

import com.droidrig.core.model.AppSettings
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DictationLanguagesTest {
    @Test
    fun `all primary languages allow automatic switching regardless of paid correction`() {
        for (tag in listOf("es-ES", "es-MX", "en-GB", "tr-TR", "ar-SA", "zh-Hant-TW", "fr-FR", "ja-JP")) {
            val settings = AppSettings(speechLocaleTag = tag)
            val plan = settings.dictationLanguages(34, Locale.US)
            assertEquals(tag, plan.primary.toLanguageTag())
            assertTrue(plan.automaticSwitching)
            assertTrue(plan.hints.containsAll(listOf("agent", "prompt", "GitHub", "build")))
            assertEquals(plan, settings.copy(autoCorrectDictation = true).dictationLanguages(34, Locale.US))
        }
    }

    @Test
    fun `system locale is the starting language when no explicit language is selected`() {
        val system = Locale.forLanguageTag("pt-BR")
        val automatic = AppSettings().dictationLanguages(35, system)
        assertEquals(system, automatic.primary)
        assertTrue(automatic.automaticSwitching)
        assertEquals(automatic, AppSettings(speechLocaleTag = "").dictationLanguages(35, system))
    }

    @Test
    fun `Android 13 gets word hints and older engines keep their starting language`() {
        val settings = AppSettings(speechLocaleTag = "es-MX")
        val hintsOnly = settings.dictationLanguages(33)
        assertFalse(hintsOnly.automaticSwitching)
        assertTrue("agent" in hintsOnly.hints)
        val legacy = settings.dictationLanguages(32)
        assertFalse(legacy.automaticSwitching)
        assertTrue(legacy.hints.isEmpty())
        assertEquals("es-MX", legacy.primary.toLanguageTag())
    }
}
