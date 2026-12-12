package com.droidrig.app.speech

import com.droidrig.core.model.SecretStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.io.readByteArray
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAiTranscriberTest {
    private val secrets = object : SecretStore {
        override suspend fun getSecret(key: String) = if (key == VOICE_KEY) "example-key" else null
        override suspend fun saveSecret(key: String, value: String) = Unit
        override suspend fun deleteSecret(key: String) = Unit
        override suspend fun allSecretValues() = emptyList<String>()
    }

    @Test
    fun `one stopped dictation yields one authenticated multilingual audio upload`() = runBlocking {
        var calls = 0
        val client = HttpClient(MockEngine { request ->
            calls++
            assertEquals("https://api.openai.com/v1/audio/transcriptions", request.url.toString())
            assertEquals("Bearer example-key", request.headers["Authorization"])
            val channel = ByteChannel()
            launch {
                (request.body as OutgoingContent.WriteChannelContent).writeTo(channel)
                channel.flushAndClose()
            }
            val bytes = channel.readRemaining().readByteArray()
            val payload = String(bytes, Charsets.ISO_8859_1)
            assertTrue(payload.contains("gpt-transcribe"))
            assertTrue(payload.contains("dictation.wav"))
            val start = payload.indexOf("RIFF")
            assertTrue(start > 0)
            assertEquals("WAVE", payload.substring(start + 8, start + 12))
            assertEquals(16000, java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(start + 24))
            assertEquals(8, bytes[start + 40].toInt())
            assertEquals(4, bytes[start + 50].toInt())
            respond("""{"text":"Hola, agent."}""")
        })
        try {
            val api = OpenAiTranscriber(client, secrets, Json)
            val key = api.apiKey(VOICE_KEY)
            assertEquals("", api.transcribe(key, emptyList()))
            assertEquals("Hola, agent.", api.transcribe(key, listOf(shortArrayOf(1, 2), shortArrayOf(3, 4))))
            assertEquals(1, calls)
        } finally {
            client.close()
        }
    }

    @Test
    fun `missing keys do not send audio and rate limits do not trigger paid retries`() = runBlocking {
        var calls = 0
        val client = HttpClient(MockEngine {
            calls++
            respond("sensitive error", HttpStatusCode.TooManyRequests)
        })
        try {
            val api = OpenAiTranscriber(client, secrets, Json)
            try {
                api.apiKey("api_key_missing")
                throw AssertionError("Expected missing key")
            } catch (_: TranscriptionFailure) {
                assertEquals(0, calls)
            }
            try {
                api.transcribe(api.apiKey(VOICE_KEY), listOf(shortArrayOf(1)))
                throw AssertionError("Expected failure")
            } catch (failure: TranscriptionFailure) {
                assertTrue(failure.reason.contains("credits"))
                assertEquals(1, calls)
            }
        } finally {
            client.close()
        }
    }
}
