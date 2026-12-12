package com.droidrig.app.ui.state

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioStateTest {
    @Test
    fun editsRemainUnsavedUntilSavedOrReverted() {
        val loaded = StudioState(source = "v1", original = "v1")
        assertFalse(loaded.edited)
        val edited = loaded.copy(source = "v2")
        assertTrue(edited.edited)
        assertTrue(edited.copy(busy = true).edited)
        assertFalse(edited.copy(source = "v1").edited)
        assertFalse(edited.copy(original = "v2").edited)
    }
}
