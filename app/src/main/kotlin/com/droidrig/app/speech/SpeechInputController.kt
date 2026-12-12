package com.droidrig.app.speech

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.droidrig.core.model.AppDispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SpeechState(
    val isAvailable: Boolean = true,
    val isListening: Boolean = false,
    val isFinalizing: Boolean = false,
    val partialText: String = "",
    val errorMessage: String? = null,
)

class SpeechInputController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val cloud: OpenAiTranscriber,
    private val models: WhisperModelStore,
    private val dispatchers: AppDispatchers,
) {
    private val _state = MutableStateFlow(
        SpeechState(isAvailable = SpeechRecognizer.isRecognitionAvailable(context))
    )
    val state: StateFlow<SpeechState> = _state.asStateFlow()

    private var local: WhisperSession? = null
    private var localJob: Job? = null
    private var recognizer: SpeechRecognizer? = null
    private var restartJob: Job? = null
    private var onTranscript: ((String, Boolean) -> Unit)? = null
    private var committed = ""
    private var busyRetries = 0

    internal fun startListening(
        languages: DictationLanguages,
        useWhisper: Boolean,
        keyRef: String?,
        onTranscript: (text: String, stoppedByUser: Boolean) -> Unit,
    ) {
        if (_state.value.isListening || _state.value.isFinalizing) return
        if (useWhisper || keyRef != null) {
            this.onTranscript = onTranscript
            startRecording(languages.primary.language, keyRef)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            _state.value = SpeechState(
                isAvailable = false,
                errorMessage = "Speech recognition service is not available on this device.",
            )
            return
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languages.primary.toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            if (Build.VERSION.SDK_INT >= 33) {
                if (languages.hints.isNotEmpty()) {
                    putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(languages.hints))
                }
                if (Build.VERSION.SDK_INT >= 34 && languages.automaticSwitching) {
                    // Leave detection and switching unrestricted across the recognizer’s installed languages.
                    putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH, RecognizerIntent.LANGUAGE_SWITCH_QUICK_RESPONSE)
                }
                val silence = RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS
                putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, silence)
                putExtra(silence, 5_000)
            }
        }
        this.onTranscript = onTranscript
        _state.value = SpeechState(isListening = true)
        listen(intent)
    }

    private fun startRecording(language: String, keyRef: String?) {
        val session = WhisperSession(models, dispatchers)
        local = session
        _state.value = SpeechState(isListening = true)
        localJob = scope.launch {
            val error = try {
                session.transcribe(language, if (keyRef != null) cloud else null, keyRef) { transcript ->
                    if (local === session) {
                        _state.update { it.copy(partialText = transcript) }
                    }
                }
                if (_state.value.partialText.isBlank()) "No speech detected." else null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: TranscriptionFailure) {
                failure.reason
            } catch (_: SecurityException) {
                "Microphone permission is required."
            } catch (_: LinkageError) {
                "Whisper is unavailable on this device. Choose Android in Voice settings."
            } catch (_: Exception) {
                if (keyRef != null) "OpenAI dictation failed. Check the connection and microphone."
                else "Local dictation failed. Check the microphone and model in Voice settings."
            }
            ensureActive()
            if (local === session) finish(error)
        }
    }

    private fun listen(intent: Intent) {
        val sr = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (recognizer === sr) busyRetries = 0
            }

            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit

            override fun onPartialResults(partialResults: Bundle?) {
                if (recognizer === sr) updatePreview(partialResults)
            }

            override fun onSegmentResults(segmentResults: Bundle) {
                if (recognizer !== sr) return
                updatePreview(segmentResults)
                committed = _state.value.partialText
            }

            override fun onEndOfSegmentedSession() {
                if (recognizer === sr) endSegment(intent)
            }

            override fun onResults(results: Bundle?) {
                if (recognizer !== sr) return
                updatePreview(results)
                endSegment(intent)
            }

            override fun onError(error: Int) {
                if (recognizer !== sr) return
                if (Build.VERSION.SDK_INT >= 34 && intent.hasExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH) &&
                    (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                        error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE || error == SpeechRecognizer.ERROR_CLIENT ||
                        error == SpeechRecognizer.ERROR_SERVER)
                ) {
                    // Retry once in the primary language while preserving the draft and term hints.
                    endSegment(Intent(intent).apply { removeExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH) })
                    return
                }
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> endSegment(intent)
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                        if (++busyRetries <= 3) endSegment(intent, 400L * busyRetries)
                        else finish("Speech recognition is busy. Try again.")
                    }
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> finish("Microphone permission is required.")
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                        finish("Network error during speech recognition.")
                    else -> finish("Speech recognition error ($error).")
                }
            }
        })
        sr.startListening(intent)
    }

    private fun updatePreview(results: Bundle?) {
        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()?.trim().orEmpty()
        if (text.isNotEmpty()) {
            _state.update { it.copy(partialText = if (committed.isEmpty()) text else "$committed $text") }
        }
    }

    // Some services end each request at a pause, even in segmented mode.
    private fun endSegment(intent: Intent, delayMillis: Long = 100L) {
        if (_state.value.isFinalizing) {
            finish()
            return
        }
        committed = _state.value.partialText
        destroyRecognizer()
        restartJob = scope.launch {
            delay(delayMillis)
            if (_state.value.isListening) listen(intent)
        }
    }

    fun stopListening() {
        if (!_state.value.isListening) return
        _state.update { it.copy(isListening = false, isFinalizing = true) }
        local?.let { it.stop(); return }
        // A stop tap between two requests must also finish the accumulated draft.
        recognizer?.stopListening() ?: finish()
    }

    fun finishOnTimeout() {
        if (local == null && _state.value.isFinalizing) finish()
    }

    fun interrupt() {
        if (_state.value.isListening || _state.value.isFinalizing) finish()
    }

    private fun finish(error: String? = null) {
        val snapshot = _state.value
        val deliver = onTranscript
        release()
        _state.update { it.copy(errorMessage = error) }
        if (snapshot.partialText.isNotBlank()) {
            deliver?.invoke(snapshot.partialText, snapshot.isFinalizing && error == null)
        }
    }

    private fun destroyRecognizer() {
        val current = recognizer
        recognizer = null
        current?.destroy()
    }

    fun release() {
        local?.abort()
        localJob?.cancel()
        localJob = null
        local = null
        restartJob?.cancel()
        restartJob = null
        onTranscript = null
        committed = ""
        busyRetries = 0
        destroyRecognizer()
        _state.update { it.copy(isListening = false, isFinalizing = false, partialText = "") }
    }
}
