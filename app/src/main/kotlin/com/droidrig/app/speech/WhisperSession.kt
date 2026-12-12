package com.droidrig.app.speech

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.droidrig.core.model.AppDispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal object WhisperNative {
    init { System.loadLibrary("dictation") }
    external fun available(): Boolean
    external fun open(path: String): Long
    external fun decode(handle: Long, pcm: ShortArray, language: String, draft: Boolean): ByteArray?
    external fun cancel(handle: Long)
    external fun close(handle: Long)
}

/** One owner for recording and native inference. Audio stays in memory. */
internal class WhisperSession(
    private val models: WhisperModelStore,
    private val dispatchers: AppDispatchers,
) {
    @Volatile private var stopping = false
    private var handle = 0L

    fun stop() { stopping = true }

    @Synchronized fun abort() {
        stopping = true
        if (handle != 0L) WhisperNative.cancel(handle)
    }

    suspend fun transcribe(
        language: String,
        paid: OpenAiTranscriber?,
        keyRef: String?,
        preview: (String) -> Unit,
    ) = coroutineScope {
        val key = if (paid != null) paid.apiKey(requireNotNull(keyRef)) else null
        val recorded = if (key != null) mutableListOf<ShortArray>() else null
        val queue = if (models.status() == ModelStatus.Ready) WhisperStream() else null
        check(queue != null || recorded != null)
        val local = if (queue != null) launch(dispatchers.default) {
            try {
                decode(queue, language, preview)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (paid == null) throw failure
            } catch (failure: LinkageError) {
                if (paid == null) throw failure
            }
        } else null
        withContext(dispatchers.io) {
            try {
                capture(queue, recorded)
            } finally {
                queue?.close()
            }
        }
        if (paid != null && key != null && recorded != null) {
            currentCoroutineContext().ensureActive()
            check(stopping)
            local?.cancel()
            abort()
            val result = withContext(dispatchers.io) { paid.transcribe(key, recorded) }
            if (result.isBlank()) throw TranscriptionFailure("OpenAI detected no speech.")
            preview(result)
        } else local?.join()
        Unit
    }

    private suspend fun decode(queue: WhisperStream, language: String, preview: (String) -> Unit) {
        val transcript = WhisperTranscript()
        val decoder = WhisperNative.open(models.model.absolutePath)
        check(decoder != 0L)
        try {
            synchronized(this@WhisperSession) { handle = decoder }
            currentCoroutineContext().ensureActive()
            queue.consume { clip ->
                currentCoroutineContext().ensureActive()
                if (clip.draft && stopping) return@consume
                val result = WhisperNative.decode(decoder, clip.samples, language, clip.draft)
                currentCoroutineContext().ensureActive()
                if (result == null && clip.draft) return@consume
                val segment = checkNotNull(result).decodeToString().trim()
                if (!clip.draft || segment.isNotEmpty()) {
                    val text = transcript.update(segment, clip.draft)
                    withContext(dispatchers.main) { preview(text) }
                }
            }
        } finally {
            synchronized(this@WhisperSession) { handle = 0L }
            WhisperNative.close(decoder)
        }
    }

    // The activity requests RECORD_AUDIO before starting either dictation engine.
    @SuppressLint("MissingPermission")
    private suspend fun capture(queue: WhisperStream?, recorded: MutableList<ShortArray>?) {
        fun submit(samples: ShortArray) {
            recorded?.add(samples)
            queue?.offer(WhisperClip(samples, draft = false), optional = recorded != null)
        }
        val rate = VoiceChunks.RATE
        val channels = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val buffer = AudioRecord.getMinBufferSize(rate, channels, encoding)
        check(buffer > 0)
        val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, channels, encoding, maxOf(buffer, rate))
        try {
            check(mic.state == AudioRecord.STATE_INITIALIZED)
            val chunks = VoiceChunks()
            val frame = ShortArray(VoiceChunks.FRAME)
            mic.startRecording()
            check(mic.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            while (!stopping && currentCoroutineContext().isActive) {
                val count = mic.read(frame, 0, frame.size, AudioRecord.READ_BLOCKING)
                check(count > 0)
                val finished = chunks.push(frame, count)
                if (finished != null) submit(finished)
                else if (queue != null) chunks.preview()?.let { queue.offer(WhisperClip(it, draft = true)) }
            }
            currentCoroutineContext().ensureActive()
            chunks.flush()?.let(::submit)
        } finally {
            mic.release()
        }
    }
}
