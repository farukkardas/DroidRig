package com.droidrig.app.ui.state

import com.droidrig.core.agent.DictationResult
import com.droidrig.core.model.AppSettings
import com.droidrig.core.model.AuthMode
import com.droidrig.core.model.CatalogModel
import com.droidrig.core.model.ModelProfile
import com.droidrig.core.model.OAuthTokenBundle
import com.droidrig.core.model.ProviderType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DictationDraftTest {
    private val profile = ModelProfile("id", "Name", ProviderType.DEEPSEEK, "selected-id", "https://example.org")
    private val state = MainUiState(
        settings = AppSettings(autoCorrectDictation = true),
        profiles = listOf(profile),
        configuredKeyIds = setOf(profile.id),
        composerText = "Earlier draft",
    )

    @Test
    fun `live preview and final transcript appear immediately and only speech is corrected`() {
        assertEquals("Earlier draft hello", state.draftWithDictation(" hello "))
        val first = state.receiveDictation("hello")
        val pending = requireNotNull(first.dictation)
        assertEquals(profile, pending.profile)
        assertEquals("hello", pending.original)
        assertEquals("Earlier draft hello", first.composerText)
        val typing = first.editDraft(first.composerText + " extra text")
        val completed = typing.finishDictation(pending, DictationResult.Suggestion("Hello."))
        assertEquals("Earlier draft Hello. extra text", completed.composerText)
        assertEquals(state.messages, completed.messages)
        assertNull(completed.dictation)
    }

    @Test
    fun `manual edits and subsequent dictations supersede late results`() {
        val first = state.receiveDictation("hello")
        val pending = requireNotNull(first.dictation)
        val suggestion = DictationResult.Suggestion("Hello.")
        for (text in listOf("Earlier draft hi", "")) {
            val edited = first.editDraft(text)
            assertNull(edited.dictation)
            assertSame(edited, edited.finishDictation(pending, suggestion))
        }
        val next = state.receiveDictation("hello")
        assertSame(next, next.finishDictation(pending, suggestion))
    }

    @Test
    fun `unavailable or skipped correction leaves one copy of the transcript`() {
        val first = state.receiveDictation("hello")
        for (result in listOf(DictationResult.Unavailable, DictationResult.Sensitive, DictationResult.Unchanged)) {
            val finished = first.finishDictation(requireNotNull(first.dictation), result)
            assertEquals("Earlier draft hello", finished.composerText)
            assertNull(finished.dictation)
        }
    }

    @Test
    fun `disabled correction or missing credentials keep ordinary Android dictation`() {
        for (initial in listOf(
            state.copy(settings = AppSettings()),
            state.copy(configuredKeyIds = emptySet()),
        )) {
            val result = initial.receiveDictation("hello")
            assertNull(result.dictation)
            assertEquals("Earlier draft hello", result.composerText)
        }
    }

    private fun subscription(type: ProviderType, vararg models: CatalogModel) = state.copy(
        profiles = listOf(profile.copy(providerType = type, authMode = AuthMode.OAUTH_SUBSCRIPTION)),
        oauthAccounts = mapOf(type to OAuthTokenBundle(type, "fixture")),
        subscriptionModels = mapOf(type to models.toList()),
    )

    @Test
    fun `each subscription selects an available economy model without changing chat`() {
        for ((type, id) in mapOf(
            ProviderType.GEMINI to "gemini-4-hydrogen-low",
            ProviderType.OPENAI to "gpt-6-luna",
            ProviderType.CLAUDE to "claude-haiku-5-5",
        )) {
            val signedIn = subscription(type, CatalogModel(id, "Economy", type))
            val draft = signedIn.receiveDictation("hello")
            val target = requireNotNull(draft.dictation).profile
            assertEquals(type, target.providerType)
            assertEquals(type.defaultBaseUrl, target.baseUrl)
            assertEquals(id, target.modelId)
            assertEquals(AuthMode.OAUTH_SUBSCRIPTION, target.authMode)
            assertTrue(draft.dictationModelSummary.contains("Economy"))
            assertEquals(profile.modelId, draft.activeProfile?.modelId)
        }
    }

    @Test
    fun `API credits preserve the exact model even when a subscription is connected`() {
        val type = ProviderType.OPENAI
        val paid = profile.copy(providerType = type)
        val both = subscription(type, CatalogModel("gpt-6-luna", "Luna", type)).copy(profiles = listOf(paid))
        assertEquals(paid, both.receiveDictation("hello").dictation?.profile)
        assertTrue(both.dictationModelSummary.contains(paid.modelId))
        assertNull(both.copy(configuredKeyIds = emptySet()).dictationTarget())
    }

    @Test
    fun `a missing economy model keeps the original and never switches to paid credentials`() {
        val type = ProviderType.CLAUDE
        val session = subscription(type, CatalogModel("claude-opus-5-5", "Opus", type))
        val result = session.receiveDictation("hello")
        assertNull(result.dictation)
        assertEquals("Earlier draft hello", result.composerText)
    }

    @Test
    fun `Gemini uses account IDs and prefers flash lite over higher tiers`() {
        val type = ProviderType.GEMINI
        val signedIn = subscription(
            type,
            CatalogModel("gemini-4-neon", "Gemini 4 Neon", type),
            CatalogModel("gemini-4-hydrogen", "Gemini 4 Hydrogen", type),
            CatalogModel("tier-medium", "Gemini 3.5 Flash-Lite (Medium)", type),
            CatalogModel("tier-low", "Gemini 3.5 Flash-Lite (Low)", type),
        )
        assertEquals("tier-low", signedIn.dictationTarget()?.modelId)
    }

    @Test
    fun `a changed model or recognition timeout keeps the raw draft`() {
        val changed = state.copy(profiles = listOf(profile.copy(modelId = "different")))
        val kept = changed.receiveDictation("hello", state.dictationTarget())
        assertNull(kept.dictation)
        assertEquals("Earlier draft hello", kept.composerText)
        val first = state.receiveDictation("hello")
        val switched = first.copy(profiles = changed.profiles)
        val finished = switched.finishDictation(requireNotNull(first.dictation), DictationResult.Suggestion("Hi."))
        assertEquals("Earlier draft hello", finished.composerText)
        assertNull(finished.dictation)
        val original = state.receiveDictation("hello", target = null)
        assertEquals("Earlier draft hello", original.composerText)
        assertNull(original.dictation)
    }

    @Test
    fun `higher account tiers cannot silently replace a low effort model`() {
        val type = ProviderType.GEMINI
        val session = subscription(
            type,
            CatalogModel("gemini-4-hydrogen-medium", "Gemini 4 Hydrogen (Medium)", type),
            CatalogModel("gemini-4-hydrogen-high", "Gemini 4 Hydrogen", type),
        )
        assertNull(session.dictationTarget())
    }
}
