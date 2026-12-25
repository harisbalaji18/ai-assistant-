package com.example.voice

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.Locale
import java.util.UUID

private const val TAG = "VoiceController"
private const val MAX_RECORDING_MS = 60_000
private const val MAX_AUDIO_BYTES = 10 * 1024 * 1024

data class VoiceControllerState(
    val isSpeechAvailable: Boolean = true,
    val isSystemVoiceAvailable: Boolean = false,
    val isListening: Boolean = false,
    val isRecordingAudio: Boolean = false,
    val recordingDurationSec: Int = 0,
    val voiceFallbackSuggested: Boolean = false,
    val partialTranscript: String = "",
    val rmsNormalized: Float = 0f,
    val isTtsReady: Boolean = false,
    val ttsUnavailable: Boolean = false,
    val isSpeaking: Boolean = false,
    val speakingMessageId: String? = null
)

class VoiceController(
    private val context: Context,
    private val onFinalTranscript: (String) -> Unit,
    private val onAudioCaptured: (ByteArray, String) -> Unit,
    private val onSpeechError: (String) -> Unit,
    private val onSpeechFinished: () -> Unit = {}
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var isUserStoppingRecognizer: Boolean = false
    private var speechCancelledByUser: Boolean = false
    private var textToSpeech: TextToSpeech? = null
    private var currentSpeechRate: Float = 1.0f
    private var activeFinalUtteranceId: String? = null
    private var pendingSpeech: Pair<String, String?>? = null
    private var stopFallbackRunnable: Runnable? = null

    private var mediaRecorder: MediaRecorder? = null
    private var recordingFile: File? = null
    private var recordingStartedElapsedMs: Long = 0L
    private var amplitudePollRunnable: Runnable? = null

    private val _state = MutableStateFlow(
        VoiceControllerState(
            isSpeechAvailable = checkInlineSpeechAvailable(context),
            isSystemVoiceAvailable = checkSystemVoiceIntentAvailable(context)
        )
    )
    val state: StateFlow<VoiceControllerState> = _state.asStateFlow()

    init {
        initTts()
    }

    private fun checkInlineSpeechAvailable(ctx: Context): Boolean {
        val standard = try {
            SpeechRecognizer.isRecognitionAvailable(ctx)
        } catch (_: Exception) {
            false
        }
        if (standard) return true
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)
            } catch (_: Exception) {
                false
            }
        } else {
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun checkSystemVoiceIntentAvailable(ctx: Context): Boolean {
        return try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            val activities = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ctx.packageManager.queryIntentActivities(
                    intent,
                    PackageManager.ResolveInfoFlags.of(0)
                )
            } else {
                ctx.packageManager.queryIntentActivities(intent, 0)
            }
            activities.isNotEmpty()
        } catch (_: Exception) {
            false
        }
    }

    fun buildSystemSpeechIntent(): Intent {
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Ask Voxa anything…")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
    }

    private fun initTts() {
        try {
            textToSpeech = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val tts = textToSpeech ?: return@TextToSpeech
                    tts.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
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
                            val expectedId = activeFinalUtteranceId
                            if (utteranceId == expectedId || expectedId == null) {
                                val wasNaturalFinish = expectedId != null && !speechCancelledByUser
                                activeFinalUtteranceId = null
                                _state.value = _state.value.copy(
                                    isSpeaking = false,
                                    speakingMessageId = null
                                )
                                if (wasNaturalFinish) {
                                    mainHandler.post { onSpeechFinished() }
                                }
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
                    _state.value = _state.value.copy(isTtsReady = true, ttsUnavailable = false)
                    val queued = pendingSpeech
                    if (queued != null) {
                        pendingSpeech = null
                        mainHandler.post { speak(queued.first, queued.second) }
                    }
                } else {
                    Log.w(TAG, "TextToSpeech init failed with status=$status")
                    pendingSpeech = null
                    _state.value = _state.value.copy(isTtsReady = false, ttsUnavailable = true)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create TextToSpeech engine", e)
            pendingSpeech = null
            _state.value = _state.value.copy(isTtsReady = false, ttsUnavailable = true)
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
            stopAudioRecording(submit = false)

            val standardAvailable = try {
                SpeechRecognizer.isRecognitionAvailable(context)
            } catch (_: Exception) {
                false
            }
            val onDeviceAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && try {
                SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
            } catch (_: Exception) {
                false
            }
            val available = standardAvailable || onDeviceAvailable
            val systemVoiceAvailable = checkSystemVoiceIntentAvailable(context)

            _state.value = _state.value.copy(
                isSpeechAvailable = available,
                isSystemVoiceAvailable = systemVoiceAvailable
            )

            if (!available) {
                _state.value = _state.value.copy(voiceFallbackSuggested = true)
                onSpeechError("Live speech recognition is unavailable on this phone. Use Record Audio (sends directly to Gemini) or System Voice below.")
                return@post
            }

            try {
                destroyRecognizer()
                isUserStoppingRecognizer = false
                val recognizer = if (standardAvailable) {
                    SpeechRecognizer.createSpeechRecognizer(context)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                } else {
                    SpeechRecognizer.createSpeechRecognizer(context)
                }
                speechRecognizer = recognizer
                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        _state.value = _state.value.copy(
                            isListening = true,
                            voiceFallbackSuggested = false,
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
                        val userInitiatedStop = isUserStoppingRecognizer
                        isUserStoppingRecognizer = false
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
                        if (error == SpeechRecognizer.ERROR_CLIENT && userInitiatedStop) {
                            return
                        }
                        val suggestFallback = error == SpeechRecognizer.ERROR_CLIENT ||
                            error == SpeechRecognizer.ERROR_SERVER ||
                            error == SpeechRecognizer.ERROR_AUDIO ||
                            error >= 10
                        if (suggestFallback) {
                            _state.value = _state.value.copy(voiceFallbackSuggested = true)
                        }
                        onSpeechError(mapSpeechError(error))
                    }

                    override fun onResults(results: Bundle?) {
                        clearStopFallback()
                        isUserStoppingRecognizer = false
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
                            onSpeechError("Didn't catch that. Try speaking closer to the mic or switch to Record Audio.")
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
                    // Android RecognizerIntent.EXTRA_LANGUAGE requires a BCP-47 String tag, not a Locale object.
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                    putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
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
                isUserStoppingRecognizer = false
                _state.value = _state.value.copy(
                    isListening = false,
                    rmsNormalized = 0f,
                    voiceFallbackSuggested = true
                )
                onSpeechError("Live speech recognition couldn't start on this phone. Switch to Record Audio or System Voice.")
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

            isUserStoppingRecognizer = true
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

    fun startAudioRecording() {
        mainHandler.post {
            clearStopFallback()
            stopSpeaking()
            destroyRecognizer()
            cleanupActiveRecorder(deleteFile = true)

            try {
                val outputFile = File(
                    context.cacheDir,
                    "voxa_voice_${System.currentTimeMillis()}.m4a"
                )
                val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    MediaRecorder(context)
                } else {
                    @Suppress("DEPRECATION")
                    MediaRecorder()
                }
                recorder.apply {
                    setAudioSource(MediaRecorder.AudioSource.MIC)
                    setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                    setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    setAudioSamplingRate(16_000)
                    setAudioEncodingBitRate(32_000)
                    setMaxDuration(MAX_RECORDING_MS)
                    setOutputFile(outputFile.absolutePath)
                    setOnInfoListener { _, what, _ ->
                        if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) {
                            stopAudioRecording(submit = true)
                        }
                    }
                    prepare()
                    start()
                }

                mediaRecorder = recorder
                recordingFile = outputFile
                recordingStartedElapsedMs = SystemClock.elapsedRealtime()
                _state.value = _state.value.copy(
                    isListening = false,
                    isRecordingAudio = true,
                    recordingDurationSec = 0,
                    partialTranscript = "",
                    rmsNormalized = 0.08f
                )
                startAmplitudePolling()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start MediaRecorder", e)
                cleanupActiveRecorder(deleteFile = true)
                _state.value = _state.value.copy(
                    isRecordingAudio = false,
                    recordingDurationSec = 0,
                    rmsNormalized = 0f
                )
                onSpeechError(e.localizedMessage ?: "Couldn't access the microphone to record audio.")
            }
        }
    }

    fun stopAudioRecording(submit: Boolean = true) {
        mainHandler.post {
            stopAmplitudePolling()
            val recorder = mediaRecorder
            val file = recordingFile
            mediaRecorder = null
            recordingFile = null

            val wasRecording = _state.value.isRecordingAudio
            _state.value = _state.value.copy(
                isRecordingAudio = false,
                recordingDurationSec = 0,
                rmsNormalized = 0f
            )

            if (recorder == null && file == null) {
                return@post
            }

            try {
                recorder?.stop()
            } catch (e: RuntimeException) {
                Log.w(TAG, "MediaRecorder stop failed (likely very short recording)", e)
            } finally {
                try {
                    recorder?.reset()
                } catch (_: Exception) {
                }
                try {
                    recorder?.release()
                } catch (_: Exception) {
                }
            }

            if (file == null) return@post

            try {
                if (submit && wasRecording && file.exists()) {
                    val length = file.length()
                    when {
                        length < 1024L -> {
                            onSpeechError("Recording was too short. Tap Record, speak for at least 1 second, then tap Stop.")
                        }
                        length > MAX_AUDIO_BYTES -> {
                            onSpeechError("Voice clip exceeded size limit. Please keep voice recordings under 60 seconds.")
                        }
                        else -> {
                            val audioBytes = file.readBytes()
                            onAudioCaptured(audioBytes, "audio/mp4")
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to read recorded voice clip", e)
                onSpeechError("Couldn't process recorded audio. Please try again.")
            } finally {
                file.delete()
            }
        }
    }

    private fun startAmplitudePolling() {
        stopAmplitudePolling()
        val ticker = object : Runnable {
            override fun run() {
                val recorder = mediaRecorder ?: return
                if (!_state.value.isRecordingAudio) return
                val amplitude = try {
                    recorder.maxAmplitude
                } catch (_: Exception) {
                    0
                }
                val normalized = (amplitude / 18_000f).coerceIn(0.06f, 1f)
                val elapsedSec = ((SystemClock.elapsedRealtime() - recordingStartedElapsedMs) / 1000L)
                    .toInt()
                    .coerceAtLeast(0)
                _state.value = _state.value.copy(
                    rmsNormalized = normalized,
                    recordingDurationSec = elapsedSec
                )
                mainHandler.postDelayed(this, 100L)
            }
        }
        amplitudePollRunnable = ticker
        mainHandler.postDelayed(ticker, 100L)
    }

    private fun stopAmplitudePolling() {
        amplitudePollRunnable?.let { mainHandler.removeCallbacks(it) }
        amplitudePollRunnable = null
    }

    private fun cleanupActiveRecorder(deleteFile: Boolean) {
        stopAmplitudePolling()
        val recorder = mediaRecorder
        val file = recordingFile
        mediaRecorder = null
        recordingFile = null
        try {
            recorder?.reset()
        } catch (_: Exception) {
        }
        try {
            recorder?.release()
        } catch (_: Exception) {
        }
        if (deleteFile) {
            try {
                file?.delete()
            } catch (_: Exception) {
            }
        }
    }

    private fun clearStopFallback() {
        stopFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
        stopFallbackRunnable = null
    }

    fun speak(text: String, messageId: String? = null) {
        val cleanText = sanitizeForSpeech(text)
        if (cleanText.isBlank()) return
        if (_state.value.ttsUnavailable) return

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
        speechCancelledByUser = false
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
        speechCancelledByUser = true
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
        val recognizer = speechRecognizer ?: return
        speechRecognizer = null
        isUserStoppingRecognizer = true
        try {
            recognizer.cancel()
            recognizer.destroy()
        } catch (e: Exception) {
            Log.w(TAG, "Recognizer destroy error", e)
        }
    }

    fun release() {
        mainHandler.post {
            destroyRecognizer()
            cleanupActiveRecorder(deleteFile = true)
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
        SpeechRecognizer.ERROR_AUDIO -> "Microphone audio error. Try Record Audio or check if another app is using the mic."
        SpeechRecognizer.ERROR_CLIENT -> "Live speech service couldn't connect on this phone. Switch to Record Audio or System Voice below."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required for voice input."
        SpeechRecognizer.ERROR_NETWORK,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network error during speech recognition. Check your connection or use Record Audio."
        SpeechRecognizer.ERROR_NO_MATCH -> "Couldn't recognize speech. Tap the mic and speak clearly, or switch to Record Audio."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer is busy. Wait a moment and try again."
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected. Tap the mic and speak clearly."
        SpeechRecognizer.ERROR_SERVER -> "Speech recognition service is unavailable. Switch to Record Audio or System Voice below."
        10 -> "Speech service rate limit reached. Try Record Audio instead."
        11 -> "Speech service disconnected. Switch to Record Audio or System Voice below."
        12, 13 -> "Device speech language pack isn't ready. Switch to Record Audio (works in any language) below."
        14 -> "Speech recognition capability check failed. Switch to Record Audio below."
        else -> "Live speech stopped (code $errorCode). Switch to Record Audio or try again."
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
