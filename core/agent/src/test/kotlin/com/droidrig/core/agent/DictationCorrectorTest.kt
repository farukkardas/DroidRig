package com.droidrig.core.agent

import com.droidrig.core.model.LlmError
import com.droidrig.core.model.LlmMessage
import com.droidrig.core.model.LlmProvider
import com.droidrig.core.model.LlmRequest
import com.droidrig.core.model.LlmRole
import com.droidrig.core.model.LlmStreamEvent
import com.droidrig.core.model.ModelProfile
import com.droidrig.core.model.ProviderType
import com.droidrig.core.model.SecretStore
import com.droidrig.core.model.ThinkingLevel
import com.droidrig.core.model.ToolCallRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DictationCorrectorTest {
    private val profile = ModelProfile("test", "Example", ProviderType.CLAUDE, "selected-id", "https://example.org")
    private val requests = mutableListOf<LlmRequest>()
    private val secrets = object : SecretStore {
        override suspend fun allSecretValues() = listOf("fixture-secret")
        override suspend fun getSecret(key: String): String? = null
        override suspend fun saveSecret(key: String, value: String) = Unit
        override suspend fun deleteSecret(key: String) = Unit
    }

    private fun corrector(events: Flow<LlmStreamEvent>): DictationCorrector {
        val provider = object : LlmProvider {
            override val supportedTypes = setOf(profile.providerType)
            override fun stream(request: LlmRequest): Flow<LlmStreamEvent> {
                requests.add(request)
                return events
            }
        }
        val resolver = object : ProviderResolver {
            override fun resolve(type: ProviderType): LlmProvider {
                assertEquals(profile.providerType, type)
                return provider
            }
        }
        return DictationCorrector(resolver, SecretRedactor(), secrets)
    }

    @Test
    fun `sends only the approved transcript and returns the complete visible suggestion`() = runTest {
        val result = corrector(flowOf(
            LlmStreamEvent.ThinkingDelta("hidden"),
            LlmStreamEvent.TextDelta("Check "),
            LlmStreamEvent.TextDelta("Magisk."),
            LlmStreamEvent.Completed("end_turn"),
        )).correct("check magisk", profile, "test-key", null)
        assertEquals(DictationResult.Suggestion("Check Magisk."), result)
        val request = requests.single()
        assertEquals(profile, request.profile)
        assertEquals(listOf(LlmMessage(LlmRole.USER, "check magisk")), request.messages)
        assertTrue(request.tools.isEmpty())
        assertEquals(ThinkingLevel.LOW, request.thinkingLevel)
        assertTrue(request.isDictation)
    }

    @Test
    fun `ambiguous words do not change the instructions or trigger extra requests`() = runTest {
        val samples = listOf("Adjacent", "Bu adjacent kodu yazsın", "Keep adjacent rows", "Pide al adjacent que compile")
        for (speech in samples) {
            val provider = corrector(flowOf(
                LlmStreamEvent.TextDelta(speech), LlmStreamEvent.Completed("stop"),
            ))
            assertEquals(DictationResult.Unchanged, provider.correct(speech, profile, "", null))
            val request = requests.last()
            assertEquals(listOf(LlmMessage(LlmRole.USER, speech)), request.messages)
            assertEquals(requests.first().systemPrompt, request.systemPrompt)
        }
        assertEquals(samples.size, requests.size)
    }

    @Test
    fun `mixed transcripts in different scripts use the same correction rules`() = runTest {
        for (speech in listOf("haz el build con el agent", "ey cınt kullan", "この agent でビルドして", "شغّل الـ agent")) {
            corrector(flowOf(LlmStreamEvent.TextDelta(speech), LlmStreamEvent.Completed("stop")))
                .correct(speech, profile, "", null)
            assertEquals(speech, requests.last().messages.single().content)
        }
        assertEquals(1, requests.map { it.systemPrompt }.distinct().size)
    }

    @Test
    fun `terms shared by natural language and brand names stay outside the system instructions`() = runTest {
        val speech = "Cloud ile ilgili iki sorum var"
        val provider = corrector(flowOf(LlmStreamEvent.TextDelta(speech), LlmStreamEvent.Completed("stop")))
        provider.correct(speech, profile, "", null)
        provider.correct("open Android settings", profile, "", null)
        val prompt = requests.first().systemPrompt
        assertEquals(prompt, requests.last().systemPrompt)
        assertTrue(!prompt.contains(speech))
        assertTrue(!requests.last().systemPrompt.contains("cloud storage"))
        assertTrue(DictationVocabulary.terms.all { requests.last().systemPrompt.contains(it) })
    }

    @Test
    fun `known secrets never reach the provider`() = runTest {
        val result = corrector(flowOf()).correct("use fixture-secret please", profile, "", null)
        assertEquals(DictationResult.Sensitive, result)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun `failed partial and tool responses are discarded`() = runTest {
        for (event in listOf(
            LlmStreamEvent.Failed(LlmError.Network("offline")),
            LlmStreamEvent.ToolCallCompleted(ToolCallRequest("id", "shell_exec", "{}")),
            LlmStreamEvent.Completed("length"),
            LlmStreamEvent.ThinkingDelta("unfinished"),
        )) {
            val result = corrector(flowOf(LlmStreamEvent.TextDelta("partial"), event))
                .correct("example", profile, "", null)
            assertEquals(DictationResult.Unavailable, result)
        }
    }

    @Test
    fun `timeout releases a stalled request`() = runTest {
        val result = corrector(flow { awaitCancellation() }).correct("example", profile, "", null)
        assertEquals(DictationResult.Unavailable, result)
    }

    @Test(expected = CancellationException::class)
    fun `external cancellation is propagated`() = runTest {
        corrector(flow { throw CancellationException("cancel") }).correct("example", profile, "", null)
        Unit
    }
}
