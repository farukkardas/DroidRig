package com.droidrig.app.ui.i18n

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocaleTextTest {
    @Test
    fun searchesCanonicalEquivalentsInEitherDirection() {
        assertTrue("Cafe\u0301".matchesSearch(" CAFÉ "))
        assertTrue("CAFÉ".matchesSearch("e\u0301"))
        assertFalse("Cafe".matchesSearch("é"))
    }

    @Test
    fun handlesCaseAndNonLatinTextWithoutChangingIdentifiers() {
        assertTrue("İstanbul".matchesSearch("istanbul"))
        assertTrue("Κόσμος".matchesSearch("ΚΌΣΜΟΣ"))
        assertTrue("東京 – مرحبا".matchesSearch("مرحبا"))
        assertTrue("東京".matchesSearch("  "))
        assertFalse("東京".matchesSearch("京都"))
    }
}
