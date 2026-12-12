package com.droidrig.app.ui.state

import com.droidrig.core.model.AppSettings
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyLanguageTest {
    @Test
    fun keepsExistingDefaultsAndUserInstructions() {
        val settings = AppSettings(customInstructions = "Use concise prose.")
        assertEquals("system", settings.speechLocaleTag)
        assertEquals(settings.customInstructions, settings.replyInstructions(Locale.FRENCH))
        val selected = settings.copy(replyLocaleTag = "system").replyInstructions(Locale.FRANCE)
        assertTrue(selected.startsWith(settings.customInstructions))
        assertTrue(selected.contains("fr-FR"))
    }

    @Test
    fun respondsInSelectedLanguageIndependentlyOfVoiceAndSystem() {
        val settings = AppSettings(speechLocaleTag = "es-ES", replyLocaleTag = "tr-TR")
        assertTrue(settings.replyInstructions(Locale.JAPAN).contains("tr-TR"))
    }
}
