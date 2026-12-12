package com.droidrig.app.speech

import com.droidrig.core.model.SecretStore
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal const val VOICE_KEY = "openai_transcription_key"

internal class TranscriptionFailure(val reason: String) : IOException(reason)

class OpenAiTranscriber(
    private val client: HttpClient,
    private val secrets: SecretStore,
    private val json: Json,
) {
    internal suspend fun apiKey(ref: String): String {
        require(ref == VOICE_KEY || ref.startsWith("api_key_"))
        return secrets.getSecret(ref)?.takeIf { it.isNotBlank() }
            ?: throw TranscriptionFailure("Set an OpenAI API key in Voice settings.")
    }

    internal suspend fun transcribe(key: String, clips: List<ShortArray>): String {
        if (clips.isEmpty()) return ""
        val text = StringBuilder()
        var first = 0
        while (first < clips.size) {
            var end = first
            var samples = 0
            // Split long recordings at utterance boundaries, under the 25 MB file limit.
            while (end < clips.size && samples + clips[end].size <= VoiceChunks.RATE * 300) {
                samples += clips[end++].size
            }
            require(end > first)
            val audio = wav(clips.subList(first, end), samples)
            val part = withTimeoutOrNull(120_000) { upload(key, audio) }
                ?: throw TranscriptionFailure("Transcription timed out. No automatic retry.")
            if (part.isNotEmpty()) {
                if (text.isNotEmpty()) text.append(' ')
                text.append(part)
            }
            first = end
        }
        return text.toString()
    }

    private suspend fun upload(key: String, audio: ByteArray): String {
        val response = client.post("https://api.openai.com/v1/audio/transcriptions") {
            bearerAuth(key)
            setBody(MultiPartFormDataContent(formData {
                append("model", "gpt-transcribe")
                append("prompt", "Multilingual dictation about software development. Preserve language switches and technical names.")
                append("file", audio, Headers.build {
                    append(HttpHeaders.ContentType, "audio/wav")
                    append(HttpHeaders.ContentDisposition, "filename=\"dictation.wav\"")
                })
            }))
        }
        val body = response.bodyAsText()
        when (response.status.value) {
            200 -> return json.parseToJsonElement(body).jsonObject.getValue("text").jsonPrimitive.content.trim()
            401, 403 -> throw TranscriptionFailure("Check your OpenAI API key and transcription access in Voice settings.")
            429 -> throw TranscriptionFailure("OpenAI limit reached. Check API credits and rate limits.")
            else -> throw TranscriptionFailure("OpenAI transcription failed (HTTP ${response.status.value}).")
        }
    }

    private fun wav(clips: List<ShortArray>, samples: Int): ByteArray {
        val bytes = samples * 2
        val rate = VoiceChunks.RATE
        return ByteBuffer.allocate(44 + bytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + bytes)
            put("WAVEfmt ".toByteArray())
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(rate)
            putInt(rate * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray())
            putInt(bytes)
            val out = asShortBuffer()
            clips.forEach { out.put(it) }
        }.array()
    }
}
