package com.droidrig.core.agent

import com.droidrig.core.model.takeSafe
import org.junit.Assert.assertEquals
import org.junit.Test

class UnicodeTruncationTest {
    @Test
    fun preservesCompleteSupplementaryCharactersWithinTheLimit() {
        val text = "x🚀字"
        assertEquals("", text.takeSafe(0))
        assertEquals("x", text.takeSafe(2))
        assertEquals("x🚀", text.takeSafe(3))
        assertEquals(text, text.takeSafe(4))
    }

    @Test
    fun truncatesBothEndsWithoutLoneSurrogates() {
        val result = OutputTruncator(maxChars = 8).truncate("12345🚀middle🚀x")
        assertEquals("12345\n... [10 chars truncated] ...\nx", result.text)
    }
}
