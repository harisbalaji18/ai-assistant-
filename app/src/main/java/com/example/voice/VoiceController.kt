package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

private const val TAG = "VoiceController"

data class VoiceControllerState(
    val isSpeechAvailable: Boolean = true,
    val isListening: Boolean = false,
    val partialTranscript: String = "",
    val rmsNormalized: Float = 0f,
    val isTtsReady: Boolean = false,
    val isSpeaking: Boolean = false,
    val speakingMessageId: String? = null
)

class VoiceController(
    private val context: Context,
    private val onFinalTranscript: (String) -> Unit,
    private val onSpeechError: (String) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var currentSpeechRate: Float = 1.0f
    private var activeFinalUtteranceId: String? = null
    private var pendingSpeech: Pair<String, String?>? = null
    private var stopFallbackRunnable: Runnable? = null

    private val _state = MutableStateFlow(
        VoiceControllerState(
            isSpeechAvailable = SpeechRecognizer.isRecognitionAvailable(context)
        )
    )
    val state: StateFlow<VoiceControllerState> = _state.asStateFlow()

    init {
        initTts()
    }

    private fun initTts() {
        try {
            textToSpeech = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val tts = textToSpeech ?: return@TextToSpeech
                    val langResult = tts.setLanguage(Locale.getDefault())
                    if (langResult == TextToSpeech.LANG_MISSING_DATA ||
                        langResult == TextToSpeech.LANG_NOT_SUPPORTED
                    ) {
                        tts.setLanguage(Locale.US)
                    }
                    tts.setSpeechRate(currentSpeechRate)
                    tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            _state.value = _state.value.copy(isSpeaking = true)
                        }

                        override fun onDone(utteranceId: String?) {
                            if (utteranceId == activeFinalUtteranceId || activeFinalUtteranceId == null) {
                                activeFinalUtteranceId = null
                                _state.value = _state.value.copy(
                                    isSpeaking = false,
                                    speakingMessageId = null
                                )
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            activeFinalUtteranceId = null
                            _state.value = _state.value.copy(
                                isSpeaking = false,
                                speakingMessageId = null
                            )
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            activeFinalUtteranceId = null
                            _state.value = _state.value.copy(
                                isSpeaking = false,
                                speakingMessageId = null
                            )
                        }
                    })
                    _state.value = _state.value.copy(isTtsReady = true)
                    val queued = pendingSpeech
                    if (queued != null) {
                        pendingSpeech = null
                        mainHandler.post { speak(queued.first, queued.second) }
                    }
                } else {
                    Log.w(TAG, "TextToSpeech init failed with status=$status")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create TextToSpeech engine", e)
        }
    }

    fun setSpeechRate(rate: Float) {
        val clamped = rate.coerceIn(0.75f, 1.5f)
        if (clamped == currentSpeechRate) return
        currentSpeechRate = clamped
        try {
            textToSpeech?.setSpeechRate(currentSpeechRate)
        } catch (e: Exception) {
            Log.w(TAG, "setSpeechRate error", e)
        }
    }

    fun startListening() {
        mainHandler.post {
            clearStopFallback()
            stopSpeaking()
            val available = SpeechRecognizer.isRecognitionAvailable(context)
            _state.value = _state.value.copy(isSpeechAvailable = available)
            if (!available) {
                onSpeechError("On-device speech recognition is not available on this device. You can type or tap a quick voice prompt below.")
                return@post
            }

            try {
                destroyRecognizer()
                val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
                speechRecognizer = recognizer
                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        _state.value = _state.value.copy(
                            isListening = true,
                            partialTranscript = "",
                            rmsNormalized = 0.08f
                        )
                    }

                    override fun onBeginningOfSpeech() {
                        _state.value = _state.value.copy(isListening = true)
                    }

                    override fun onRmsChanged(rmsdB: Float) {
                        val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                        _state.value = _state.value.copy(rmsNormalized = normalized)
                    }

                    override fun onBufferReceived(buffer: ByteArray?) = Unit

                    override fun onEndOfSpeech() {
                        _state.value = _state.value.copy(
                            isListening = false,
                            rmsNormalized = 0f
                        )
                    }

                    override fun onError(error: Int) {
                        clearStopFallback()
                        val wasPartial = _state.value.partialTranscript.trim()
                        _state.value = _state.value.copy(
                            isListening = false,
                            rmsNormalized = 0f,
                            partialTranscript = ""
                        )
                        if ((error == SpeechRecognizer.ERROR_NO_MATCH ||
                                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) &&
                            wasPartial.isNotEmpty()
                        ) {
                            onFinalTranscript(wasPartial)
                            return
                        }
                        if (error == SpeechRecognizer.ERROR_CLIENT) {
                            return
                        }
                        onSpeechError(mapSpeechError(error))
                    }

                    override fun onResults(results: Bundle?) {
                        clearStopFallback()
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val transcript = matches?.firstOrNull()?.trim()
                            ?.ifBlank { _state.value.partialTranscript.trim() }
                            .orEmpty()
                        _state.value = _state.value.copy(
                            isListening = false,
                            rmsNormalized = 0f,
                            partialTranscript = ""
                        )
                        if (transcript.isNotEmpty()) {
                            onFinalTranscript(transcript)
                        } else {
                            onSpeechError("Didn't catch that. Try speaking closer to the mic or tap a quick prompt.")
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            .orEmpty()
                        if (partial.isNotBlank()) {
                            _state.value = _state.value.copy(partialTranscript = partial)
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                    )
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                }

                _state.value = _state.value.copy(
                    isListening = true,
                    partialTranscript = "",
                    rmsNormalized = 0.05f
                )
                recognizer.startListening(intent)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start SpeechRecognizer", e)
                _state.value = _state.value.copy(isListening = false, rmsNormalized = 0f)
                onSpeechError(e.localizedMessage ?: "Unable to start microphone listening.")
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            clearStopFallback()
            val capturedPartial = _state.value.partialTranscript.trim()
            if (capturedPartial.isEmpty()) {
                destroyRecognizer()
                _state.value = _state.value.copy(
                    isListening = false,
                    rmsNormalized = 0f,
                    partialTranscript = ""
                )
                return@post
            }

            try {
                speechRecognizer?.stopListening()
            } catch (e: Exception) {
                Log.w(TAG, "stopListening error", e)
            }
            _state.value = _state.value.copy(isListening = false, rmsNormalized = 0f)

            // If RecognitionListener doesn't deliver onResults promptly, submit the partial transcript.
            val fallback = Runnable {
                val pending = _state.value.partialTranscript.trim()
                if (pending.isNotEmpty()) {
                    _state.value = _state.value.copy(partialTranscript = "")
                    destroyRecognizer()
                    onFinalTranscript(pending)
                }
            }
            stopFallbackRunnable = fallback
            mainHandler.postDelayed(fallback, 1_500L)
        }
    }

    private fun clearStopFallback() {
        stopFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
        stopFallbackRunnable = null
    }

    fun speak(text: String, messageId: String? = null) {
        val cleanText = sanitizeForSpeech(text)
        if (cleanText.isBlank()) return

        val tts = textToSpeech
        if (tts == null || !_state.value.isTtsReady) {
            Log.w(TAG, "TTS not ready yet; queueing speech")
            pendingSpeech = text to messageId
            if (tts == null) initTts()
            return
        }

        tts.stop()
        tts.setSpeechRate(currentSpeechRate)

        val maxLen = TextToSpeech.getMaxSpeechInputLength().coerceAtMost(3200)
        val chunks = chunkSpeechText(cleanText, maxLen)
        if (chunks.isEmpty()) return

        val finalId = "${messageId ?: "voice"}_${UUID.randomUUID()}"
        activeFinalUtteranceId = finalId
        _state.value = _state.value.copy(
            isSpeaking = true,
            speakingMessageId = messageId
        )

        chunks.forEachIndexed { index, chunk ->
            val queueMode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val utteranceId = if (index == chunks.lastIndex) {
                finalId
            } else {
                "chunk_${index}_${UUID.randomUUID()}"
            }
            val result = tts.speak(chunk, queueMode, null, utteranceId)
            if (result == TextToSpeech.ERROR) {
                activeFinalUtteranceId = null
                _state.value = _state.value.copy(isSpeaking = false, speakingMessageId = null)
                return
            }
        }
    }

    fun stopSpeaking() {
        pendingSpeech = null
        activeFinalUtteranceId = null
        try {
            textToSpeech?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "stopSpeaking error", e)
        }
        _state.value = _state.value.copy(
            isSpeaking = false,
            speakingMessageId = null
        )
    }

    private fun destroyRecognizer() {
        clearStopFallback()
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (e: Exception) {
            Log.w(TAG, "Recognizer destroy error", e)
        } finally {
            speechRecognizer = null
        }
    }

    fun release() {
        mainHandler.post {
            destroyRecognizer()
        }
        try {
            textToSpeech?.stop()
            textToSpeech?.shutdown()
        } catch (e: Exception) {
            Log.w(TAG, "TTS shutdown error", e)
        } finally {
            textToSpeech = null
        }
    }

    private fun mapSpeechError(errorCode: Int): String = when (errorCode) {
        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error. Check microphone access."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required for voice input."
        SpeechRecognizer.ERROR_NETWORK,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network error during speech recognition. Check your connection."
        SpeechRecognizer.ERROR_NO_MATCH -> "Couldn't recognize speech. Tap the mic and try again."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer is busy. Wait a moment and try again."
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected. Tap the mic and speak clearly."
        SpeechRecognizer.ERROR_SERVER -> "Speech recognition service is temporarily unavailable."
        else -> "Voice input stopped (code $errorCode). Please try again."
    }

    private fun sanitizeForSpeech(raw: String): String {
        return raw
            .replace(Regex("```[\\s\\S]*?```"), " Code snippet provided on screen. ")
            .replace(Regex("`([^`]+)`"), "$1")
            .replace(Regex("\\*\\*([^*]+)\\*\\*"), "$1")
            .replace(Regex("\\*([^*]+)\\*"), "$1")
            .replace(Regex("^#{1,6}\\s*", RegexOption.MULTILINE), "")
            .replace(Regex("^[-*•]\\s+", RegexOption.MULTILINE), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun chunkSpeechText(text: String, maxLen: Int): List<String> {
        if (text.length <= maxLen) return listOf(text)
        val result = mutableListOf<String>()
        var start = 0
        while (start < text.length) {
            var end = (start + maxLen).coerceAtMost(text.length)
            if (end < text.length) {
                val sentenceBreak = text.lastIndexOf('.', end)
                if (sentenceBreak > start + maxLen / 2) {
                    end = sentenceBreak + 1
                }
            }
            result.add(text.substring(start, end).trim())
            start = end
        }
        return result.filter { it.isNotBlank() }
    }
}
