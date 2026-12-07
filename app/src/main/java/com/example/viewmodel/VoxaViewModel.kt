package com.example.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.VoxaAiRepository
import com.example.data.UserPreferencesRepository
import com.example.model.AppDestination
import com.example.model.AssistantMode
import com.example.model.ChatMessage
import com.example.model.GuideCategory
import com.example.model.MessageRole
import com.example.model.VoiceEnginePhase
import com.example.voice.VoiceController
import com.example.voice.VoiceControllerState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "VoxaViewModel"

data class VoxaUiState(
    val activeDestination: AppDestination = AppDestination.CHAT,
    val selectedMode: AssistantMode = AssistantMode.PERSONAL,
    val messages: List<ChatMessage> = emptyList(),
    val inputText: String = "",
    val isGenerating: Boolean = false,
    val errorMessage: String? = null,
    val lastFailedPrompt: String? = null,
    val autoSpeakReplies: Boolean = false,
    val speechRate: Float = 1.0f,
    val selectedGuideCategory: GuideCategory = GuideCategory.ALL,
    val lastVoiceTranscript: String = "",
    val lastVoiceReply: String = "",
    val voiceState: VoiceControllerState = VoiceControllerState()
) {
    val voicePhase: VoiceEnginePhase
        get() = when {
            voiceState.isListening -> VoiceEnginePhase.LISTENING
            isGenerating -> VoiceEnginePhase.THINKING
            voiceState.isSpeaking -> VoiceEnginePhase.SPEAKING
            else -> VoiceEnginePhase.IDLE
        }
}

class VoxaViewModel(application: Application) : AndroidViewModel(application) {

    private val aiRepository = VoxaAiRepository()
    private val preferencesRepository = UserPreferencesRepository(application.applicationContext)

    private val voiceController = VoiceController(
        context = application.applicationContext,
        onFinalTranscript = { transcript ->
            handleVoiceTranscript(transcript)
        },
        onSpeechError = { error ->
            _internalState.update { it.copy(errorMessage = error) }
        }
    )

    private val _internalState = MutableStateFlow(VoxaUiState())
    private var generationJob: Job? = null

    val uiState: StateFlow<VoxaUiState> = combine(
        _internalState,
        voiceController.state,
        preferencesRepository.preferencesFlow
    ) { internal, voice, prefs ->
        voiceController.setSpeechRate(prefs.speechRate)
        internal.copy(
            selectedMode = AssistantMode.fromId(prefs.selectedModeId),
            autoSpeakReplies = prefs.autoSpeakReplies,
            speechRate = prefs.speechRate,
            voiceState = voice
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = VoxaUiState()
    )

    fun selectDestination(destination: AppDestination) {
        if (destination != AppDestination.VOICE && voiceController.state.value.isListening) {
            voiceController.stopListening()
        }
        _internalState.update {
            it.copy(
                activeDestination = destination,
                errorMessage = null
            )
        }
    }

    fun selectMode(mode: AssistantMode) {
        viewModelScope.launch {
            preferencesRepository.setSelectedMode(mode.id)
        }
    }

    fun updateInputText(newText: String) {
        _internalState.update { it.copy(inputText = newText, errorMessage = null) }
    }

    fun selectGuideCategory(category: GuideCategory) {
        _internalState.update { it.copy(selectedGuideCategory = category) }
    }

    fun toggleAutoSpeak() {
        val target = !uiState.value.autoSpeakReplies
        if (!target) {
            voiceController.stopSpeaking()
        }
        viewModelScope.launch {
            preferencesRepository.setAutoSpeak(target)
        }
    }

    fun updateSpeechRate(rate: Float) {
        voiceController.setSpeechRate(rate)
        viewModelScope.launch {
            preferencesRepository.setSpeechRate(rate)
        }
    }

    fun dismissError() {
        _internalState.update { it.copy(errorMessage = null) }
    }

    fun startNewChat() {
        generationJob?.cancel()
        voiceController.stopSpeaking()
        voiceController.stopListening()
        _internalState.update {
            it.copy(
                messages = emptyList(),
                inputText = "",
                isGenerating = false,
                errorMessage = null,
                lastFailedPrompt = null,
                lastVoiceTranscript = "",
                lastVoiceReply = ""
            )
        }
    }

    fun askFromGuide(prompt: String) {
        viewModelScope.launch {
            preferencesRepository.setSelectedMode(AssistantMode.TECH_MENTOR.id)
            _internalState.update {
                it.copy(
                    activeDestination = AppDestination.CHAT,
                    errorMessage = null
                )
            }
            sendPrompt(
                prompt = prompt,
                isVoiceOrigin = false,
                overrideMode = AssistantMode.TECH_MENTOR
            )
        }
    }

    fun startVoiceListening() {
        _internalState.update { it.copy(errorMessage = null) }
        voiceController.startListening()
    }

    fun stopVoiceListening() {
        voiceController.stopListening()
    }

    fun toggleSpeakMessage(message: ChatMessage) {
        val voice = voiceController.state.value
        if (voice.isSpeaking && voice.speakingMessageId == message.id) {
            voiceController.stopSpeaking()
        } else {
            voiceController.speak(message.content, message.id)
        }
    }

    fun stopSpeaking() {
        voiceController.stopSpeaking()
    }

    fun sendCurrentInput() {
        val text = _internalState.value.inputText.trim()
        if (text.isEmpty() || _internalState.value.isGenerating) return
        _internalState.update { it.copy(inputText = "") }
        sendPrompt(prompt = text, isVoiceOrigin = false)
    }

    fun retryLastFailedPrompt() {
        val failedPrompt = _internalState.value.lastFailedPrompt ?: return
        val isVoice = _internalState.value.activeDestination == AppDestination.VOICE
        _internalState.update { it.copy(errorMessage = null, lastFailedPrompt = null) }
        sendPrompt(prompt = failedPrompt, isVoiceOrigin = isVoice)
    }

    fun sendStarterPrompt(prompt: String) {
        if (_internalState.value.isGenerating) return
        sendPrompt(prompt = prompt, isVoiceOrigin = false)
    }

    private fun handleVoiceTranscript(transcript: String) {
        val cleaned = transcript.trim()
        if (cleaned.isEmpty()) return
        val inVoiceTab = _internalState.value.activeDestination == AppDestination.VOICE
        _internalState.update {
            it.copy(
                lastVoiceTranscript = cleaned,
                errorMessage = null
            )
        }
        sendPrompt(prompt = cleaned, isVoiceOrigin = inVoiceTab)
    }

    private fun sendPrompt(
        prompt: String,
        isVoiceOrigin: Boolean,
        overrideMode: AssistantMode? = null
    ) {
        generationJob?.cancel()
        voiceController.stopSpeaking()

        val activeMode = overrideMode ?: uiState.value.selectedMode
        val priorHistory = _internalState.value.messages
        val userMessage = ChatMessage(
            role = MessageRole.USER,
            content = prompt,
            isVoiceOrigin = isVoiceOrigin,
            modeId = activeMode.id
        )
        val assistantPlaceholder = ChatMessage(
            role = MessageRole.ASSISTANT,
            content = "",
            isStreaming = true,
            isVoiceOrigin = isVoiceOrigin,
            modeId = activeMode.id
        )

        _internalState.update {
            it.copy(
                messages = it.messages + userMessage + assistantPlaceholder,
                isGenerating = true,
                errorMessage = null,
                lastFailedPrompt = null,
                lastVoiceTranscript = if (isVoiceOrigin) prompt else it.lastVoiceTranscript,
                lastVoiceReply = if (isVoiceOrigin) "" else it.lastVoiceReply
            )
        }

        generationJob = viewModelScope.launch {
            try {
                val finalReply = aiRepository.streamReply(
                    mode = activeMode,
                    historyMessages = priorHistory,
                    userPrompt = prompt,
                    isVoiceConversation = isVoiceOrigin,
                    onResetStream = {
                        updateAssistantMessage(assistantPlaceholder.id, "", isStreaming = true)
                    },
                    onTokenAccumulated = { partial ->
                        updateAssistantMessage(assistantPlaceholder.id, partial, isStreaming = true)
                        if (isVoiceOrigin) {
                            _internalState.update { it.copy(lastVoiceReply = partial) }
                        }
                    }
                )

                if (finalReply.isBlank()) {
                    removeMessage(assistantPlaceholder.id)
                    _internalState.update {
                        it.copy(
                            isGenerating = false,
                            errorMessage = "Voxa returned an empty response. Please try again.",
                            lastFailedPrompt = prompt
                        )
                    }
                    return@launch
                }

                updateAssistantMessage(assistantPlaceholder.id, finalReply, isStreaming = false)
                _internalState.update {
                    it.copy(
                        isGenerating = false,
                        lastVoiceReply = if (isVoiceOrigin) finalReply else it.lastVoiceReply
                    )
                }

                if (isVoiceOrigin || uiState.value.autoSpeakReplies) {
                    voiceController.speak(finalReply, assistantPlaceholder.id)
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI generation timed out after fallback attempt", e)
                removeMessage(assistantPlaceholder.id)
                _internalState.update {
                    it.copy(
                        isGenerating = false,
                        errorMessage = "Response timed out. Check your connection and tap Retry.",
                        lastFailedPrompt = prompt
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Firebase AI generation failed", e)
                removeMessage(assistantPlaceholder.id)
                _internalState.update {
                    it.copy(
                        isGenerating = false,
                        errorMessage = e.localizedMessage ?: "Couldn't reach Gemini AI. Please try again.",
                        lastFailedPrompt = prompt
                    )
                }
            }
        }
    }

    private fun updateAssistantMessage(messageId: String, text: String, isStreaming: Boolean) {
        _internalState.update { state ->
            state.copy(
                messages = state.messages.map { msg ->
                    if (msg.id == messageId) {
                        msg.copy(content = text, isStreaming = isStreaming)
                    } else {
                        msg
                    }
                }
            )
        }
    }

    private fun removeMessage(messageId: String) {
        _internalState.update { state ->
            state.copy(messages = state.messages.filterNot { it.id == messageId })
        }
    }

    override fun onCleared() {
        super.onCleared()
        generationJob?.cancel()
        voiceController.release()
    }
}
