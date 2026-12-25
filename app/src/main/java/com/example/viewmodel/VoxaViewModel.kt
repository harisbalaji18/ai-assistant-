package com.example.viewmodel

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AppCheckStatusInfo
import com.example.ai.VoxaAiRepository
import com.example.ai.applyCustomAppCheckDebugToken
import com.example.ai.getAppCheckStatusInfo
import com.example.ai.isAppCheckError
import com.example.ai.switchToRecaptchaAppCheck
import com.example.data.ChatHistoryRepository
import com.example.data.CustomLlmRepository
import com.example.data.PersonalProfileRepository
import com.example.data.UserPreferences
import com.example.data.UserPreferencesRepository
import com.example.model.AiModelPreset
import com.example.model.AppDestination
import com.example.model.AssistantMode
import com.example.model.AttachedDocument
import com.example.model.ChatConversation
import com.example.model.ChatMessage
import com.example.model.CitationSource
import com.example.model.CustomLlmConfig
import com.example.model.CustomLlmDraft
import com.example.model.MemoryCategory
import com.example.model.MessageRole
import com.example.model.PersonalMemory
import com.example.model.UserProfile
import com.example.model.VoiceEnginePhase
import com.example.model.buildPersonalContextBlock
import com.example.model.formatConversationAsMarkdown
import com.example.ui.theme.ThemeMode
import com.example.voice.VoiceController
import com.example.voice.VoiceControllerState
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "VoxaViewModel"
private const val MAX_DOCUMENT_BYTES = 15 * 1024 * 1024

sealed interface CloudDataState<out T> {
    data object Loading : CloudDataState<Nothing>
    data class Ready<T>(val data: T) : CloudDataState<T>
    data class Error(val message: String) : CloudDataState<Nothing>
}

data class AuthAccountInfo(
    val uid: String? = null,
    val email: String? = null,
    val displayName: String? = null
)

enum class VoiceInputMode {
    LIVE_SPEECH,
    RECORD_AUDIO
}

private data class LocalSessionState(
    val activeDestination: AppDestination = AppDestination.CHAT,
    val activeConversationId: String? = null,
    val activeCustomLlmId: String? = null,
    val isLoadingConversation: Boolean = false,
    val isBuildingLlmBlueprint: Boolean = false,
    val isSavingLlm: Boolean = false,
    val generatedLlmDraft: CustomLlmDraft? = null,
    val selectedModelPreset: AiModelPreset = AiModelPreset.BALANCED,
    val voiceInputModeOverride: VoiceInputMode? = null,
    val messages: List<ChatMessage> = emptyList(),
    val inputText: String = "",
    val attachedImage: Bitmap? = null,
    val attachedDocument: AttachedDocument? = null,
    val isGenerating: Boolean = false,
    val errorMessage: String? = null,
    val isAppCheckError: Boolean = false,
    val statusNotice: String? = null,
    val isSavingProfile: Boolean = false,
    val lastFailedPrompt: String? = null,
    val lastFailedAudio: Pair<ByteArray, String>? = null,
    val lastFailedDocument: AttachedDocument? = null,
    val lastVoiceTranscript: String = "",
    val lastVoiceReply: String = "",
    val showAppCheckDialog: Boolean = false,
    val isVerifyingAppCheck: Boolean = false,
    val appCheckDialogError: String? = null,
    val appCheckStatus: AppCheckStatusInfo? = null
)

data class VoxaUiState(
    val authAccount: AuthAccountInfo = AuthAccountInfo(),
    val activeDestination: AppDestination = AppDestination.CHAT,
    val activeConversationId: String? = null,
    val activeCustomLlmId: String? = null,
    val isLoadingConversation: Boolean = false,
    val isBuildingLlmBlueprint: Boolean = false,
    val isSavingLlm: Boolean = false,
    val generatedLlmDraft: CustomLlmDraft? = null,
    val selectedMode: AssistantMode = AssistantMode.PERSONAL,
    val selectedModelPreset: AiModelPreset = AiModelPreset.BALANCED,
    val customLlms: List<CustomLlmConfig> = emptyList(),
    val conversations: List<ChatConversation> = emptyList(),
    val messages: List<ChatMessage> = emptyList(),
    val inputText: String = "",
    val attachedImage: Bitmap? = null,
    val attachedDocument: AttachedDocument? = null,
    val isGenerating: Boolean = false,
    val errorMessage: String? = null,
    val isAppCheckError: Boolean = false,
    val statusNotice: String? = null,
    val isSavingProfile: Boolean = false,
    val lastFailedPrompt: String? = null,
    val autoSpeakReplies: Boolean = false,
    val speechRate: Float = 1.0f,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val continuousVoiceEnabled: Boolean = false,
    val webGroundingEnabled: Boolean = false,
    val autoExtractMemories: Boolean = true,
    val voiceInputMode: VoiceInputMode = VoiceInputMode.LIVE_SPEECH,
    val lastVoiceTranscript: String = "",
    val lastVoiceReply: String = "",
    val showAppCheckDialog: Boolean = false,
    val isVerifyingAppCheck: Boolean = false,
    val appCheckDialogError: String? = null,
    val appCheckStatus: AppCheckStatusInfo? = null,
    val voiceState: VoiceControllerState = VoiceControllerState(),
    val profileState: CloudDataState<UserProfile?> = CloudDataState.Loading,
    val memoriesState: CloudDataState<List<PersonalMemory>> = CloudDataState.Loading
) {
    val activeCustomLlm: CustomLlmConfig?
        get() = customLlms.firstOrNull { it.id == activeCustomLlmId }

    val userProfile: UserProfile?
        get() = (profileState as? CloudDataState.Ready)?.data

    val memories: List<PersonalMemory>
        get() = (memoriesState as? CloudDataState.Ready)?.data ?: emptyList()

    val voicePhase: VoiceEnginePhase
        get() = when {
            voiceState.isRecordingAudio -> VoiceEnginePhase.RECORDING
            voiceState.isListening -> VoiceEnginePhase.LISTENING
            isGenerating -> VoiceEnginePhase.THINKING
            voiceState.isSpeaking -> VoiceEnginePhase.SPEAKING
            else -> VoiceEnginePhase.IDLE
        }
}

private data class CloudUserBundle(
    val auth: AuthAccountInfo,
    val profile: CloudDataState<UserProfile?>,
    val memories: CloudDataState<List<PersonalMemory>>,
    val conversations: List<ChatConversation>,
    val customLlms: List<CustomLlmConfig>
)

@OptIn(ExperimentalCoroutinesApi::class)
class VoxaViewModel(
    private val appContext: Context,
    private val currentUserId: String,
    private val profileRepository: PersonalProfileRepository,
    private val chatHistoryRepository: ChatHistoryRepository,
    private val customLlmRepository: CustomLlmRepository,
    private val preferencesRepository: UserPreferencesRepository
) : ViewModel() {

    private val aiRepository = VoxaAiRepository(appContext.applicationContext)

    private val voiceController = VoiceController(
        context = appContext.applicationContext,
        onFinalTranscript = { transcript -> handleVoiceTranscript(transcript) },
        onAudioCaptured = { bytes, mimeType -> handleCapturedAudio(bytes, mimeType) },
        onSpeechError = { error -> _localState.update { it.copy(errorMessage = error) } },
        onSpeechFinished = { scheduleContinuousVoiceResume() }
    )

    private val _localState = MutableStateFlow(LocalSessionState())
    private var generationJob: Job? = null
    private var continuousVoiceLoopJob: Job? = null

    private val authFlow: StateFlow<AuthAccountInfo> = callbackFlow {
        val emitCurrent = { auth: FirebaseAuth ->
            val u = auth.currentUser
            trySend(AuthAccountInfo(uid = u?.uid, email = u?.email, displayName = u?.displayName))
        }
        val listener = FirebaseAuth.AuthStateListener { auth -> emitCurrent(auth) }
        emitCurrent(Firebase.auth)
        Firebase.auth.addAuthStateListener(listener)
        awaitClose { Firebase.auth.removeAuthStateListener(listener) }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = Firebase.auth.currentUser.let {
            AuthAccountInfo(
                uid = it?.uid ?: currentUserId.takeIf { id -> id.isNotBlank() },
                email = it?.email,
                displayName = it?.displayName
            )
        }
    )

    // Strictly gate Firestore reads behind Google Sign-In (uid != null)
    private val cloudProfileFlow: Flow<CloudDataState<UserProfile?>> = authFlow.flatMapLatest { acc ->
        val uid = acc.uid
        if (uid.isNullOrBlank()) {
            flowOf(CloudDataState.Ready(null))
        } else {
            profileRepository.observeProfile(uid)
                .map<UserProfile?, CloudDataState<UserProfile?>> { CloudDataState.Ready(it) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val root = firestoreError ?: error
                    emit(CloudDataState.Error(root.message ?: "Could not load your profile."))
                }
        }
    }

    private val cloudMemoriesFlow: Flow<CloudDataState<List<PersonalMemory>>> = authFlow.flatMapLatest { acc ->
        val uid = acc.uid
        if (uid.isNullOrBlank()) {
            flowOf(CloudDataState.Ready(emptyList()))
        } else {
            profileRepository.observeMemories(uid)
                .map<List<PersonalMemory>, CloudDataState<List<PersonalMemory>>> { CloudDataState.Ready(it) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val root = firestoreError ?: error
                    emit(CloudDataState.Error(root.message ?: "Could not load your memories."))
                }
        }
    }

    private val cloudConversationsFlow: Flow<List<ChatConversation>> = authFlow.flatMapLatest { acc ->
        val uid = acc.uid
        if (uid.isNullOrBlank()) {
            flowOf(emptyList())
        } else {
            chatHistoryRepository.observeConversations(uid)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val root = firestoreError ?: error
                    Log.w(TAG, "Could not observe conversations", root)
                    _localState.update { state ->
                        if (state.errorMessage == null && Firebase.auth.currentUser?.uid == uid) {
                            state.copy(errorMessage = "Cloud chat sync issue: ${root.message ?: "Unable to load chat history."}")
                        } else state
                    }
                    emit(emptyList())
                }
        }
    }

    private val cloudCustomLlmsFlow: Flow<List<CustomLlmConfig>> = authFlow.flatMapLatest { acc ->
        val uid = acc.uid
        if (uid.isNullOrBlank()) {
            flowOf(emptyList())
        } else {
            customLlmRepository.observeCustomLlms(uid)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val root = firestoreError ?: error
                    Log.w(TAG, "Could not observe custom LLMs", root)
                    _localState.update { state ->
                        if (state.errorMessage == null && Firebase.auth.currentUser?.uid == uid) {
                            state.copy(errorMessage = "Cloud LLM sync issue: ${root.message ?: "Unable to load custom LLMs."}")
                        } else state
                    }
                    emit(emptyList())
                }
        }
    }

    private val cloudBundleFlow = combine(
        authFlow,
        cloudProfileFlow,
        cloudMemoriesFlow,
        cloudConversationsFlow,
        cloudCustomLlmsFlow
    ) { auth, profile, memories, conversations, customLlms ->
        CloudUserBundle(auth, profile, memories, conversations, customLlms)
    }

    private val prefsFlow: StateFlow<UserPreferences> = preferencesRepository.preferencesFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = UserPreferences()
        )

    val uiState: StateFlow<VoxaUiState> = combine(
        _localState,
        voiceController.state,
        prefsFlow,
        cloudBundleFlow
    ) { local, voice, prefs, cloud ->
        voiceController.setSpeechRate(prefs.speechRate)
        val effectiveVoiceMode = local.voiceInputModeOverride ?: if (voice.isSpeechAvailable) {
            VoiceInputMode.LIVE_SPEECH
        } else {
            VoiceInputMode.RECORD_AUDIO
        }
        VoxaUiState(
            authAccount = cloud.auth,
            activeDestination = local.activeDestination,
            activeConversationId = local.activeConversationId,
            activeCustomLlmId = local.activeCustomLlmId,
            isLoadingConversation = local.isLoadingConversation,
            isBuildingLlmBlueprint = local.isBuildingLlmBlueprint,
            isSavingLlm = local.isSavingLlm,
            generatedLlmDraft = local.generatedLlmDraft,
            selectedMode = AssistantMode.fromId(prefs.selectedModeId),
            selectedModelPreset = local.selectedModelPreset,
            customLlms = cloud.customLlms,
            conversations = cloud.conversations,
            messages = local.messages,
            inputText = local.inputText,
            attachedImage = local.attachedImage,
            attachedDocument = local.attachedDocument,
            isGenerating = local.isGenerating,
            errorMessage = local.errorMessage,
            isAppCheckError = local.isAppCheckError,
            statusNotice = local.statusNotice,
            isSavingProfile = local.isSavingProfile,
            lastFailedPrompt = local.lastFailedPrompt,
            autoSpeakReplies = prefs.autoSpeakReplies,
            speechRate = prefs.speechRate,
            themeMode = prefs.themeMode,
            continuousVoiceEnabled = prefs.continuousVoiceEnabled,
            webGroundingEnabled = prefs.webGroundingEnabled,
            autoExtractMemories = prefs.autoExtractMemories,
            voiceInputMode = effectiveVoiceMode,
            lastVoiceTranscript = local.lastVoiceTranscript,
            lastVoiceReply = local.lastVoiceReply,
            showAppCheckDialog = local.showAppCheckDialog,
            isVerifyingAppCheck = local.isVerifyingAppCheck,
            appCheckDialogError = local.appCheckDialogError,
            appCheckStatus = local.appCheckStatus,
            voiceState = voice,
            profileState = cloud.profile,
            memoriesState = cloud.memories
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = VoxaUiState()
    )

    fun selectDestination(destination: AppDestination) {
        if (destination != AppDestination.VOICE) {
            continuousVoiceLoopJob?.cancel()
            if (voiceController.state.value.isListening) {
                voiceController.stopListening()
            }
            if (voiceController.state.value.isRecordingAudio) {
                voiceController.stopAudioRecording(submit = false)
            }
            if (voiceController.state.value.isSpeaking) {
                voiceController.stopSpeaking()
            }
        }
        _localState.update {
            it.copy(activeDestination = destination, errorMessage = null, statusNotice = null)
        }
    }

    fun selectMode(mode: AssistantMode) {
        viewModelScope.launch {
            preferencesRepository.setSelectedMode(mode.id)
        }
    }

    fun selectModelPreset(preset: AiModelPreset) {
        _localState.update {
            it.copy(
                activeCustomLlmId = null,
                selectedModelPreset = preset,
                statusNotice = "Switched to ${preset.label}"
            )
        }
    }

    fun selectCustomLlm(llm: CustomLlmConfig) {
        generationJob?.cancel()
        voiceController.stopSpeaking()
        _localState.update {
            it.copy(
                activeDestination = AppDestination.CHAT,
                activeCustomLlmId = llm.id,
                activeConversationId = null,
                messages = emptyList(),
                isGenerating = false,
                errorMessage = null,
                statusNotice = "Now chatting with ${llm.name}"
            )
        }
    }

    fun clearActiveCustomLlm() {
        _localState.update {
            it.copy(
                activeCustomLlmId = null,
                statusNotice = "Switched back to standard Voxa"
            )
        }
    }

    fun consumeGeneratedLlmDraft() {
        _localState.update { it.copy(generatedLlmDraft = null) }
    }

    fun autoBuildLlmBlueprint(ideaPrompt: String) {
        val cleaned = ideaPrompt.trim()
        if (cleaned.isEmpty() || _localState.value.isBuildingLlmBlueprint) return
        _localState.update {
            it.copy(isBuildingLlmBlueprint = true, errorMessage = null, statusNotice = null)
        }
        viewModelScope.launch {
            try {
                val draft = aiRepository.generateCustomLlmBlueprint(cleaned)
                _localState.update {
                    it.copy(
                        isBuildingLlmBlueprint = false,
                        generatedLlmDraft = draft,
                        statusNotice = "Blueprint ready for \"${draft.name}\"! Review or tap Save & Chat."
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Auto-build LLM timed out", e)
                _localState.update {
                    it.copy(
                        isBuildingLlmBlueprint = false,
                        errorMessage = "Auto-build timed out. Please try again."
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Auto-build LLM failed", e)
                _localState.update {
                    it.copy(
                        isBuildingLlmBlueprint = false,
                        errorMessage = e.localizedMessage ?: "Couldn't generate LLM blueprint. Try again.",
                        isAppCheckError = isAppCheckError(e)
                    )
                }
            }
        }
    }

    fun saveCustomLlm(draft: CustomLlmDraft, openInChat: Boolean) {
        if (draft.name.isBlank() || draft.systemInstructions.isBlank()) {
            _localState.update {
                it.copy(errorMessage = "Please give your LLM a name and system instructions.")
            }
            return
        }
        if (authFlow.value.uid.isNullOrBlank()) {
            _localState.update { it.copy(errorMessage = "Sign in with Google to save custom LLMs.") }
            return
        }

        _localState.update { it.copy(isSavingLlm = true, errorMessage = null, statusNotice = null) }
        viewModelScope.launch {
            val result = customLlmRepository.saveCustomLlm(draft)
            result.fold(
                onSuccess = { savedId ->
                    _localState.update { state ->
                        state.copy(
                            isSavingLlm = false,
                            activeCustomLlmId = if (openInChat) savedId else state.activeCustomLlmId,
                            activeDestination = if (openInChat) AppDestination.CHAT else state.activeDestination,
                            activeConversationId = if (openInChat) null else state.activeConversationId,
                            messages = if (openInChat) emptyList() else state.messages,
                            statusNotice = if (openInChat) {
                                "Created \"${draft.name}\" & synced to cloud!"
                            } else {
                                "Saved \"${draft.name}\" to your cloud LLMs."
                            }
                        )
                    }
                },
                onFailure = { e ->
                    _localState.update {
                        it.copy(
                            isSavingLlm = false,
                            errorMessage = e.localizedMessage ?: "Couldn't save custom LLM."
                        )
                    }
                }
            )
        }
    }

    fun deleteCustomLlm(llmId: String) {
        if (llmId.isBlank() || authFlow.value.uid.isNullOrBlank()) return

        viewModelScope.launch {
            val result = customLlmRepository.deleteCustomLlm(llmId)
            result.fold(
                onSuccess = {
                    _localState.update { state ->
                        state.copy(
                            activeCustomLlmId = if (state.activeCustomLlmId == llmId) null else state.activeCustomLlmId,
                            statusNotice = "Deleted custom LLM."
                        )
                    }
                },
                onFailure = { e ->
                    _localState.update {
                        it.copy(errorMessage = e.localizedMessage ?: "Couldn't delete custom LLM.")
                    }
                }
            )
        }
    }

    fun updateInputText(newText: String) {
        _localState.update { it.copy(inputText = newText, errorMessage = null) }
    }

    fun attachImageFromUri(uri: Uri) {
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                decodeDownscaledBitmap(appContext, uri, maxDimension = 1024)
            }
            if (bitmap != null) {
                _localState.update { it.copy(attachedImage = bitmap, errorMessage = null) }
            } else {
                _localState.update { it.copy(errorMessage = "Couldn't read that photo. Please try another image.") }
            }
        }
    }

    fun attachDocumentFromUri(uri: Uri) {
        viewModelScope.launch {
            val docResult = withContext(Dispatchers.IO) {
                readAttachedDocument(appContext, uri)
            }
            docResult.fold(
                onSuccess = { doc ->
                    _localState.update {
                        it.copy(
                            attachedDocument = doc,
                            errorMessage = null,
                            statusNotice = "Attached \"${doc.displayName}\""
                        )
                    }
                },
                onFailure = { e ->
                    _localState.update {
                        it.copy(errorMessage = e.message ?: "Couldn't read the selected file.")
                    }
                }
            )
        }
    }

    fun clearAttachedImage() {
        _localState.update { it.copy(attachedImage = null) }
    }

    fun clearAttachedDocument() {
        _localState.update { it.copy(attachedDocument = null) }
    }

    fun setThemeMode(themeMode: ThemeMode) {
        viewModelScope.launch {
            preferencesRepository.setThemeMode(themeMode)
        }
    }

    fun toggleContinuousVoice() {
        val target = !uiState.value.continuousVoiceEnabled
        if (!target) continuousVoiceLoopJob?.cancel()
        viewModelScope.launch {
            preferencesRepository.setContinuousVoiceEnabled(target)
        }
    }

    fun toggleWebGrounding() {
        val target = !uiState.value.webGroundingEnabled
        viewModelScope.launch {
            preferencesRepository.setWebGroundingEnabled(target)
        }
        _localState.update {
            it.copy(
                statusNotice = if (target) {
                    "Live web grounding enabled for answers"
                } else {
                    "Live web grounding turned off"
                }
            )
        }
    }

    fun toggleAutoExtractMemories() {
        val target = !uiState.value.autoExtractMemories
        viewModelScope.launch {
            preferencesRepository.setAutoExtractMemories(target)
        }
    }

    fun toggleAutoSpeak() {
        val target = !uiState.value.autoSpeakReplies
        if (!target) voiceController.stopSpeaking()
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
        _localState.update { it.copy(errorMessage = null, isAppCheckError = false) }
    }

    fun openAppCheckDialog() {
        val status = getAppCheckStatusInfo(appContext)
        _localState.update {
            it.copy(
                showAppCheckDialog = true,
                appCheckStatus = status,
                appCheckDialogError = null,
                isVerifyingAppCheck = false
            )
        }
    }

    fun dismissAppCheckDialog() {
        _localState.update {
            it.copy(
                showAppCheckDialog = false,
                appCheckDialogError = null,
                isVerifyingAppCheck = false
            )
        }
    }

    fun applyAppCheckDebugToken(rawToken: String) {
        if (_localState.value.isVerifyingAppCheck) return
        _localState.update { it.copy(isVerifyingAppCheck = true, appCheckDialogError = null) }
        viewModelScope.launch {
            val result = applyCustomAppCheckDebugToken(appContext, rawToken)
            val refreshedStatus = getAppCheckStatusInfo(appContext)
            result.fold(
                onSuccess = {
                    aiRepository.invalidateAppCheckSessionCache()
                    val hasPendingRetry = _localState.value.lastFailedPrompt != null
                    _localState.update {
                        it.copy(
                            isVerifyingAppCheck = false,
                            showAppCheckDialog = false,
                            appCheckDialogError = null,
                            appCheckStatus = refreshedStatus,
                            errorMessage = null,
                            isAppCheckError = false,
                            statusNotice = if (hasPendingRetry) {
                                "App Check verified! Retrying your question…"
                            } else {
                                "App Check Debug Token activated and verified!"
                            }
                        )
                    }
                    if (hasPendingRetry) {
                        retryLastFailedPrompt()
                    }
                },
                onFailure = { err ->
                    _localState.update {
                        it.copy(
                            isVerifyingAppCheck = false,
                            appCheckStatus = refreshedStatus,
                            appCheckDialogError = err.localizedMessage ?: "Debug token verification failed."
                        )
                    }
                }
            )
        }
    }

    fun switchToRecaptchaAndVerify() {
        if (_localState.value.isVerifyingAppCheck) return
        _localState.update { it.copy(isVerifyingAppCheck = true, appCheckDialogError = null) }
        viewModelScope.launch {
            val result = switchToRecaptchaAppCheck(appContext)
            val refreshedStatus = getAppCheckStatusInfo(appContext)
            result.fold(
                onSuccess = {
                    aiRepository.invalidateAppCheckSessionCache()
                    val hasPendingRetry = _localState.value.lastFailedPrompt != null
                    _localState.update {
                        it.copy(
                            isVerifyingAppCheck = false,
                            showAppCheckDialog = false,
                            appCheckDialogError = null,
                            appCheckStatus = refreshedStatus,
                            errorMessage = null,
                            isAppCheckError = false,
                            statusNotice = "reCAPTCHA App Check verified!"
                        )
                    }
                    if (hasPendingRetry) {
                        retryLastFailedPrompt()
                    }
                },
                onFailure = { err ->
                    _localState.update {
                        it.copy(
                            isVerifyingAppCheck = false,
                            appCheckStatus = refreshedStatus,
                            appCheckDialogError = err.localizedMessage ?: "reCAPTCHA verification failed."
                        )
                    }
                }
            )
        }
    }

    fun dismissStatusNotice() {
        _localState.update { it.copy(statusNotice = null) }
    }

    fun showStatusNotice(message: String) {
        _localState.update { it.copy(statusNotice = message) }
    }

    fun onSignedOutCleanup() {
        generationJob?.cancel()
        continuousVoiceLoopJob?.cancel()
        voiceController.stopSpeaking()
        voiceController.stopListening()
        voiceController.stopAudioRecording(submit = false)
        _localState.update {
            it.copy(
                activeDestination = AppDestination.CHAT,
                activeConversationId = null,
                activeCustomLlmId = null,
                messages = emptyList(),
                attachedImage = null,
                attachedDocument = null,
                isGenerating = false,
                errorMessage = null,
                statusNotice = null,
                lastFailedAudio = null,
                lastFailedDocument = null
            )
        }
    }

    fun startNewChat() {
        generationJob?.cancel()
        continuousVoiceLoopJob?.cancel()
        voiceController.stopSpeaking()
        voiceController.stopListening()
        voiceController.stopAudioRecording(submit = false)
        _localState.update {
            it.copy(
                activeDestination = AppDestination.CHAT,
                activeConversationId = null,
                isLoadingConversation = false,
                messages = emptyList(),
                inputText = "",
                attachedImage = null,
                attachedDocument = null,
                isGenerating = false,
                errorMessage = null,
                statusNotice = null,
                lastFailedPrompt = null,
                lastFailedAudio = null,
                lastFailedDocument = null,
                lastVoiceTranscript = "",
                lastVoiceReply = ""
            )
        }
    }

    fun selectConversation(conversation: ChatConversation) {
        if (conversation.id.isBlank()) return
        val uid = authFlow.value.uid ?: return
        generationJob?.cancel()
        continuousVoiceLoopJob?.cancel()
        voiceController.stopSpeaking()

        // Restore linked Custom LLM if this conversation was created with one
        val linkedLlmId = conversation.customLlmId
            ?.takeIf { id -> uiState.value.customLlms.any { it.id == id } }

        _localState.update {
            it.copy(
                activeDestination = AppDestination.CHAT,
                activeConversationId = conversation.id,
                activeCustomLlmId = linkedLlmId,
                isLoadingConversation = true,
                isGenerating = false,
                errorMessage = null,
                statusNotice = null,
                lastFailedPrompt = null,
                lastFailedDocument = null,
                attachedImage = null,
                attachedDocument = null
            )
        }
        viewModelScope.launch {
            preferencesRepository.setSelectedMode(conversation.modeId)
            val result = chatHistoryRepository.loadMessages(uid, conversation.id)
            result.fold(
                onSuccess = { loaded ->
                    _localState.update {
                        it.copy(
                            messages = loaded,
                            isLoadingConversation = false
                        )
                    }
                },
                onFailure = { e ->
                    _localState.update {
                        it.copy(
                            isLoadingConversation = false,
                            errorMessage = e.localizedMessage ?: "Couldn't load conversation history."
                        )
                    }
                }
            )
        }
    }

    fun setConversationPinned(conversationId: String, pinned: Boolean) {
        if (conversationId.isBlank() || authFlow.value.uid.isNullOrBlank()) return
        viewModelScope.launch {
            chatHistoryRepository.setConversationPinned(conversationId, pinned)
                .onSuccess {
                    _localState.update {
                        it.copy(statusNotice = if (pinned) "Pinned chat to top" else "Unpinned chat")
                    }
                }
                .onFailure { e ->
                    _localState.update {
                        it.copy(errorMessage = e.localizedMessage ?: "Couldn't update pin state.")
                    }
                }
        }
    }

    fun renameConversation(conversationId: String, newTitle: String) {
        val cleanTitle = newTitle.trim().take(120)
        if (conversationId.isBlank() || cleanTitle.isEmpty() || authFlow.value.uid.isNullOrBlank()) return
        viewModelScope.launch {
            chatHistoryRepository.renameConversation(conversationId, cleanTitle)
                .onSuccess {
                    _localState.update { it.copy(statusNotice = "Renamed chat to \"$cleanTitle\"") }
                }
                .onFailure { e ->
                    _localState.update {
                        it.copy(errorMessage = e.localizedMessage ?: "Couldn't rename chat.")
                    }
                }
        }
    }

    fun deleteConversation(conversationId: String) {
        if (conversationId.isBlank() || authFlow.value.uid.isNullOrBlank()) return

        viewModelScope.launch {
            val result = chatHistoryRepository.deleteConversation(conversationId)
            result.fold(
                onSuccess = {
                    val wasActive = _localState.value.activeConversationId == conversationId
                    if (wasActive) startNewChat()
                    _localState.update { it.copy(statusNotice = "Deleted chat from history.") }
                },
                onFailure = { e ->
                    _localState.update {
                        it.copy(errorMessage = e.localizedMessage ?: "Couldn't delete chat.")
                    }
                }
            )
        }
    }

    fun buildMarkdownExportText(): String? {
        val msgs = _localState.value.messages.filter { !it.isStreaming && it.content.isNotBlank() }
        if (msgs.isEmpty()) return null
        val convTitle = uiState.value.conversations
            .firstOrNull { it.id == _localState.value.activeConversationId }
            ?.title
            ?.ifBlank { null }
            ?: deriveConversationTitle(msgs.firstOrNull { it.role == MessageRole.USER }?.content.orEmpty(), false)
        return formatConversationAsMarkdown(title = convTitle, messages = msgs)
    }

    fun editAndResendUserMessage(messageId: String, newContent: String) {
        val cleaned = newContent.trim()
        if (cleaned.isEmpty() || _localState.value.isGenerating) return
        val currentMessages = _localState.value.messages
        val targetIndex = currentMessages.indexOfFirst { it.id == messageId && it.role == MessageRole.USER }
        if (targetIndex == -1) return

        val targetMsg = currentMessages[targetIndex]
        val priorMessages = currentMessages.take(targetIndex)
        val trailingMessages = currentMessages.drop(targetIndex)
        val activeConvId = _localState.value.activeConversationId

        _localState.update {
            it.copy(
                messages = priorMessages,
                errorMessage = null,
                lastFailedPrompt = null,
                lastFailedDocument = null
            )
        }

        if (!activeConvId.isNullOrBlank() && trailingMessages.isNotEmpty()) {
            val idsToDelete = trailingMessages.map { it.id }
            viewModelScope.launch {
                chatHistoryRepository.deleteMessages(
                    conversationId = activeConvId,
                    messageIds = idsToDelete,
                    remainingMessageCount = priorMessages.size,
                    fallbackPreview = cleaned
                ).onFailure { e ->
                    Log.w(TAG, "Could not remove old messages during edit & resend", e)
                }
            }
        }

        sendPrompt(
            prompt = cleaned,
            attachedImage = targetMsg.attachedImage,
            isVoiceOrigin = targetMsg.isVoiceOrigin,
            overrideMode = AssistantMode.fromId(targetMsg.modeId),
            overridePriorHistory = priorMessages
        )
    }

    fun cancelGeneration() {
        generationJob?.cancel()
        generationJob = null
        continuousVoiceLoopJob?.cancel()
        _localState.update { state ->
            val cleaned = state.messages.filterNot { it.isStreaming && it.content.isBlank() }
                .map { if (it.isStreaming) it.copy(isStreaming = false) else it }
            state.copy(
                messages = cleaned,
                isGenerating = false
            )
        }
    }

    fun regenerateLastResponse() {
        if (_localState.value.isGenerating) return
        val currentMessages = _localState.value.messages
        val lastUserIndex = currentMessages.indexOfLast { it.role == MessageRole.USER }
        if (lastUserIndex == -1) return

        val lastUserMessage = currentMessages[lastUserIndex]
        val priorMessages = currentMessages.take(lastUserIndex)
        val trailingAssistantMessages = currentMessages.drop(lastUserIndex + 1)
            .filter { it.role == MessageRole.ASSISTANT }
        val activeConvId = _localState.value.activeConversationId

        // Keep the existing user message intact and remove only the trailing assistant turn(s)
        _localState.update {
            it.copy(
                messages = currentMessages.take(lastUserIndex + 1),
                errorMessage = null,
                lastFailedPrompt = null
            )
        }

        // Delete the replaced assistant message(s) in Firestore so regenerating never leaves duplicates
        if (!activeConvId.isNullOrBlank() && trailingAssistantMessages.isNotEmpty()) {
            val idsToDelete = trailingAssistantMessages.map { it.id }
            viewModelScope.launch {
                chatHistoryRepository.deleteMessages(
                    conversationId = activeConvId,
                    messageIds = idsToDelete,
                    remainingMessageCount = lastUserIndex + 1,
                    fallbackPreview = lastUserMessage.content
                ).onFailure { e ->
                    Log.w(TAG, "Could not remove old assistant reply during regenerate", e)
                }
            }
        }

        sendPrompt(
            prompt = lastUserMessage.content,
            attachedImage = lastUserMessage.attachedImage,
            isVoiceOrigin = lastUserMessage.isVoiceOrigin,
            overrideMode = AssistantMode.fromId(lastUserMessage.modeId),
            reuseExistingUserMessage = lastUserMessage,
            overridePriorHistory = priorMessages
        )
    }

    fun saveUserProfile(draft: UserProfile) {
        if (authFlow.value.uid.isNullOrBlank()) {
            _localState.update { it.copy(errorMessage = "Sign in with Google to save your profile.") }
            return
        }

        _localState.update { it.copy(isSavingProfile = true, errorMessage = null, statusNotice = null) }
        viewModelScope.launch {
            val result = profileRepository.saveProfile(draft)
            result.fold(
                onSuccess = {
                    _localState.update {
                        it.copy(
                            isSavingProfile = false,
                            statusNotice = "Personal details synced to cloud. Voxa now remembers them!"
                        )
                    }
                },
                onFailure = { e ->
                    _localState.update {
                        it.copy(
                            isSavingProfile = false,
                            errorMessage = e.localizedMessage ?: "Failed to save personal details."
                        )
                    }
                }
            )
        }
    }

    fun saveProfileAndTestInChat(draft: UserProfile) {
        if (authFlow.value.uid.isNullOrBlank()) return
        viewModelScope.launch {
            _localState.update { it.copy(isSavingProfile = true, errorMessage = null) }
            val saveResult = profileRepository.saveProfile(draft)
            _localState.update { it.copy(isSavingProfile = false) }
            saveResult.onFailure { e ->
                Log.w(TAG, "Profile sync before test failed; continuing with draft context", e)
            }
            preferencesRepository.setSelectedMode(AssistantMode.PERSONAL.id)
            _localState.update {
                it.copy(activeDestination = AppDestination.CHAT, errorMessage = null)
            }
            sendPrompt(
                prompt = "Greet me personally and summarize what you know about my profile, routine, goals, and saved memories—then suggest 3 practical ways you can help me today.",
                isVoiceOrigin = false,
                overrideMode = AssistantMode.PERSONAL,
                overrideProfile = draft
            )
        }
    }

    fun quickRememberFromChat(text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        val firstLine = cleaned.lineSequence()
            .map { it.trim().removePrefix("#").removePrefix("*").removePrefix("-").trim() }
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
        val title = firstLine.take(64).ifBlank { "Saved from Chat" }
        val detail = cleaned.take(780)
        addMemory(title, detail, MemoryCategory.PERSONAL, pinned = true)
    }

    fun addMemory(title: String, detail: String, category: MemoryCategory, pinned: Boolean) {
        if (authFlow.value.uid.isNullOrBlank()) return

        viewModelScope.launch {
            val result = profileRepository.addMemory(title, detail, category, pinned)
            result.fold(
                onSuccess = {
                    _localState.update { it.copy(statusNotice = "Saved to your Personal Memory Vault!") }
                },
                onFailure = { e ->
                    _localState.update {
                        it.copy(errorMessage = e.localizedMessage ?: "Couldn't save memory.")
                    }
                }
            )
        }
    }

    fun updateMemory(
        memoryId: String,
        title: String,
        detail: String,
        category: MemoryCategory,
        pinned: Boolean
    ) {
        if (authFlow.value.uid.isNullOrBlank()) return

        viewModelScope.launch {
            val result = profileRepository.updateMemory(memoryId, title, detail, category, pinned)
            result.fold(
                onSuccess = {
                    _localState.update { it.copy(statusNotice = "Updated memory.") }
                },
                onFailure = { e ->
                    _localState.update {
                        it.copy(errorMessage = e.localizedMessage ?: "Couldn't update memory.")
                    }
                }
            )
        }
    }

    fun toggleMemoryPinned(memory: PersonalMemory) {
        if (memory.id.isBlank()) return
        updateMemory(
            memoryId = memory.id,
            title = memory.title,
            detail = memory.detail,
            category = MemoryCategory.fromWireName(memory.category),
            pinned = !memory.pinned
        )
    }

    fun deleteMemory(memoryId: String) {
        if (authFlow.value.uid.isNullOrBlank()) return

        viewModelScope.launch {
            val result = profileRepository.deleteMemory(memoryId)
            result.fold(
                onSuccess = {
                    _localState.update { it.copy(statusNotice = "Removed from personal memory.") }
                },
                onFailure = { e ->
                    _localState.update {
                        it.copy(errorMessage = e.localizedMessage ?: "Couldn't delete memory.")
                    }
                }
            )
        }
    }

    fun selectVoiceInputMode(mode: VoiceInputMode) {
        if (voiceController.state.value.isListening) {
            voiceController.stopListening()
        }
        if (voiceController.state.value.isRecordingAudio) {
            voiceController.stopAudioRecording(submit = false)
        }
        _localState.update { it.copy(voiceInputModeOverride = mode, errorMessage = null) }
    }

    fun buildSystemVoiceIntent(): Intent = voiceController.buildSystemSpeechIntent()

    fun startVoiceListening() {
        _localState.update { it.copy(errorMessage = null) }
        val voice = voiceController.state.value
        val activeMode = _localState.value.voiceInputModeOverride ?: if (voice.isSpeechAvailable) {
            VoiceInputMode.LIVE_SPEECH
        } else {
            VoiceInputMode.RECORD_AUDIO
        }
        if (activeMode == VoiceInputMode.RECORD_AUDIO || !voice.isSpeechAvailable) {
            _localState.update { it.copy(voiceInputModeOverride = VoiceInputMode.RECORD_AUDIO) }
            voiceController.startAudioRecording()
        } else {
            voiceController.startListening()
        }
    }

    fun stopVoiceListening() {
        if (voiceController.state.value.isRecordingAudio) {
            voiceController.stopAudioRecording(submit = true)
        } else {
            voiceController.stopListening()
        }
    }

    fun cancelAudioRecording() {
        voiceController.stopAudioRecording(submit = false)
    }

    fun sendVoicePrompt(prompt: String) {
        val cleaned = prompt.trim()
        if (cleaned.isEmpty() || _localState.value.isGenerating) return
        _localState.update { it.copy(lastVoiceTranscript = cleaned, errorMessage = null) }
        sendPrompt(prompt = cleaned, isVoiceOrigin = true)
    }

    fun handleSystemVoiceTranscript(transcript: String) {
        handleVoiceTranscript(transcript)
    }

    fun replayLastVoiceReply() {
        val reply = _localState.value.lastVoiceReply.trim()
        if (reply.isEmpty()) return
        if (voiceController.state.value.isSpeaking) {
            voiceController.stopSpeaking()
        } else {
            voiceController.speak(reply, "voice_replay")
        }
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
        continuousVoiceLoopJob?.cancel()
        voiceController.stopSpeaking()
    }

    private fun scheduleContinuousVoiceResume() {
        continuousVoiceLoopJob?.cancel()
        val snapshot = uiState.value
        if (!snapshot.continuousVoiceEnabled ||
            _localState.value.activeDestination != AppDestination.VOICE ||
            _localState.value.isGenerating ||
            _localState.value.errorMessage != null ||
            _localState.value.isAppCheckError
        ) {
            return
        }
        continuousVoiceLoopJob = viewModelScope.launch {
            delay(550L)
            val current = _localState.value
            if (uiState.value.continuousVoiceEnabled &&
                current.activeDestination == AppDestination.VOICE &&
                !current.isGenerating &&
                !voiceController.state.value.isSpeaking &&
                !voiceController.state.value.isListening &&
                !voiceController.state.value.isRecordingAudio
            ) {
                startVoiceListening()
            }
        }
    }

    fun sendCurrentInput() {
        val state = _localState.value
        val text = state.inputText.trim()
        val image = state.attachedImage
        val doc = state.attachedDocument
        if ((text.isEmpty() && image == null && doc == null) || state.isGenerating) return

        val effectivePrompt = when {
            text.isNotEmpty() -> text
            doc != null -> "Summarize and analyze the attached file \"${doc.displayName}\"."
            else -> "Analyze this photo and explain what you see."
        }
        _localState.update { it.copy(inputText = "", attachedImage = null, attachedDocument = null) }
        sendPrompt(
            prompt = effectivePrompt,
            attachedImage = image,
            attachedDocument = doc,
            isVoiceOrigin = false
        )
    }

    fun retryLastFailedPrompt() {
        val failedPrompt = _localState.value.lastFailedPrompt ?: return
        val failedAudio = _localState.value.lastFailedAudio
        val failedDoc = _localState.value.lastFailedDocument
        val isVoice = _localState.value.activeDestination == AppDestination.VOICE || failedAudio != null
        _localState.update { state ->
            val trimmedMessages = if (
                state.messages.lastOrNull()?.role == MessageRole.USER &&
                state.messages.lastOrNull()?.content == failedPrompt
            ) {
                state.messages.dropLast(1)
            } else {
                state.messages
            }
            state.copy(
                messages = trimmedMessages,
                errorMessage = null,
                lastFailedPrompt = null,
                lastFailedAudio = null,
                lastFailedDocument = null
            )
        }
        sendPrompt(
            prompt = failedPrompt,
            attachedAudio = failedAudio,
            attachedDocument = failedDoc,
            isVoiceOrigin = isVoice
        )
    }

    fun sendStarterPrompt(prompt: String) {
        if (_localState.value.isGenerating) return
        sendPrompt(prompt = prompt, isVoiceOrigin = false)
    }

    private fun handleVoiceTranscript(transcript: String) {
        val cleaned = transcript.trim()
        if (cleaned.isEmpty()) return
        val inVoiceTab = _localState.value.activeDestination == AppDestination.VOICE
        _localState.update {
            it.copy(lastVoiceTranscript = cleaned, errorMessage = null)
        }
        sendPrompt(prompt = cleaned, isVoiceOrigin = inVoiceTab)
    }

    private fun handleCapturedAudio(audioBytes: ByteArray, mimeType: String) {
        if (audioBytes.isEmpty() || _localState.value.isGenerating) return
        val inVoiceTab = _localState.value.activeDestination == AppDestination.VOICE
        val label = "Voice audio message"
        _localState.update {
            it.copy(lastVoiceTranscript = label, errorMessage = null)
        }
        sendPrompt(
            prompt = label,
            attachedAudio = audioBytes to mimeType,
            isVoiceOrigin = inVoiceTab
        )
    }

    private fun sendPrompt(
        prompt: String,
        attachedImage: Bitmap? = null,
        attachedAudio: Pair<ByteArray, String>? = null,
        attachedDocument: AttachedDocument? = null,
        isVoiceOrigin: Boolean,
        overrideMode: AssistantMode? = null,
        overrideProfile: UserProfile? = null,
        reuseExistingUserMessage: ChatMessage? = null,
        overridePriorHistory: List<ChatMessage>? = null
    ) {
        generationJob?.cancel()
        continuousVoiceLoopJob?.cancel()
        voiceController.stopSpeaking()

        val snapshot = uiState.value
        val activeMode = overrideMode ?: snapshot.selectedMode
        val activePreset = snapshot.selectedModelPreset
        val activeCustomLlm = snapshot.activeCustomLlm
        val activeProfile = overrideProfile ?: snapshot.userProfile
        val webGrounding = snapshot.webGroundingEnabled
        val autoExtract = snapshot.autoExtractMemories
        val existingMemories = snapshot.memories
        val personalContext = buildPersonalContextBlock(activeProfile, existingMemories)
        val priorHistory = overridePriorHistory ?: _localState.value.messages
        val existingConvId = _localState.value.activeConversationId
        val signedInUid = authFlow.value.uid

        val isRegenerating = reuseExistingUserMessage != null
        val userMessage = reuseExistingUserMessage ?: ChatMessage(
            role = MessageRole.USER,
            content = prompt,
            isVoiceOrigin = isVoiceOrigin,
            hasImageAttachment = attachedImage != null,
            hasAudioAttachment = attachedAudio != null,
            attachedImage = attachedImage,
            hasFileAttachment = attachedDocument != null,
            attachmentName = attachedDocument?.displayName,
            modeId = activeMode.id
        )
        val assistantPlaceholder = ChatMessage(
            role = MessageRole.ASSISTANT,
            content = "",
            isStreaming = true,
            isVoiceOrigin = isVoiceOrigin,
            modeId = activeMode.id
        )

        _localState.update { state ->
            val updatedMsgs = if (isRegenerating) {
                state.messages + assistantPlaceholder
            } else {
                state.messages + userMessage + assistantPlaceholder
            }
            state.copy(
                messages = updatedMsgs,
                isGenerating = true,
                errorMessage = null,
                isAppCheckError = false,
                statusNotice = null,
                lastFailedPrompt = null,
                lastFailedAudio = null,
                lastFailedDocument = null,
                lastVoiceTranscript = if (isVoiceOrigin) prompt else state.lastVoiceTranscript,
                lastVoiceReply = if (isVoiceOrigin) "" else state.lastVoiceReply
            )
        }

        generationJob = viewModelScope.launch {
            try {
                // Stream Gemini reply immediately without blocking on Firestore network writes
                val streamResult = aiRepository.streamReply(
                    mode = activeMode,
                    preset = activePreset,
                    customLlm = activeCustomLlm,
                    personalContext = personalContext,
                    historyMessages = priorHistory,
                    userPrompt = prompt,
                    attachedImage = attachedImage,
                    attachedAudio = attachedAudio,
                    attachedDocument = attachedDocument,
                    webGroundingEnabled = webGrounding,
                    isVoiceConversation = isVoiceOrigin,
                    onResetStream = {
                        updateAssistantMessage(assistantPlaceholder.id, "", isStreaming = true)
                    },
                    onTokenAccumulated = { partial ->
                        updateAssistantMessage(assistantPlaceholder.id, partial, isStreaming = true)
                        if (isVoiceOrigin) {
                            _localState.update { it.copy(lastVoiceReply = partial) }
                        }
                    }
                )
                val finalReply = streamResult.text
                val finalCitations = streamResult.citations

                if (finalReply.isBlank()) {
                    removeMessage(assistantPlaceholder.id)
                    _localState.update {
                        it.copy(
                            isGenerating = false,
                            errorMessage = "Voxa returned an empty response. Please try again.",
                            lastFailedPrompt = prompt,
                            lastFailedAudio = attachedAudio,
                            lastFailedDocument = attachedDocument
                        )
                    }
                    return@launch
                }

                updateAssistantMessage(
                    messageId = assistantPlaceholder.id,
                    text = finalReply,
                    isStreaming = false,
                    citations = finalCitations
                )

                _localState.update { state ->
                    state.copy(
                        isGenerating = false,
                        lastVoiceReply = if (isVoiceOrigin) finalReply else state.lastVoiceReply
                    )
                }

                // Persist completed turn asynchronously to Firestore
                if (!signedInUid.isNullOrBlank()) {
                    viewModelScope.launch {
                        persistTurnToFirestore(
                            existingConvId = existingConvId,
                            localUserMsgId = userMessage.id,
                            localAssistantMsgId = assistantPlaceholder.id,
                            skipUserMessageInsert = isRegenerating && !existingConvId.isNullOrBlank(),
                            prompt = prompt,
                            reply = finalReply,
                            citations = finalCitations,
                            modeId = activeMode.id,
                            customLlmId = activeCustomLlm?.id,
                            isVoiceOrigin = isVoiceOrigin,
                            attachedImage = attachedImage,
                            attachmentName = attachedDocument?.displayName,
                            priorCount = priorHistory.size
                        )
                    }

                    // Silently extract durable personal memories in the background
                    if (autoExtract && !isRegenerating && attachedAudio == null) {
                        viewModelScope.launch {
                            val extracted = aiRepository.extractMemoriesFromMessage(
                                userMessage = prompt,
                                existingMemories = existingMemories
                            )
                            if (extracted.isNotEmpty()) {
                                var savedCount = 0
                                extracted.forEach { draft ->
                                    profileRepository.addMemory(
                                        title = draft.title,
                                        detail = draft.detail,
                                        category = draft.category,
                                        pinned = false
                                    ).onSuccess { savedCount++ }
                                }
                                if (savedCount > 0) {
                                    val firstTitle = extracted.first().title
                                    _localState.update { state ->
                                        state.copy(
                                            statusNotice = if (savedCount == 1) {
                                                "Auto-saved memory: $firstTitle"
                                            } else {
                                                "Auto-saved $savedCount memories to vault"
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (isVoiceOrigin || uiState.value.autoSpeakReplies) {
                    voiceController.speak(finalReply, assistantPlaceholder.id)
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI generation timed out after fallback attempt", e)
                removeMessage(assistantPlaceholder.id)
                _localState.update {
                    it.copy(
                        isGenerating = false,
                        errorMessage = "Response timed out. Check your connection and tap Retry.",
                        lastFailedPrompt = prompt,
                        lastFailedAudio = attachedAudio,
                        lastFailedDocument = attachedDocument
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Firebase AI generation failed", e)
                removeMessage(assistantPlaceholder.id)
                _localState.update {
                    it.copy(
                        isGenerating = false,
                        errorMessage = e.localizedMessage ?: "Couldn't reach Gemini AI. Please try again.",
                        isAppCheckError = isAppCheckError(e),
                        lastFailedPrompt = prompt,
                        lastFailedAudio = attachedAudio,
                        lastFailedDocument = attachedDocument
                    )
                }
            }
        }
    }

    private suspend fun persistTurnToFirestore(
        existingConvId: String?,
        localUserMsgId: String,
        localAssistantMsgId: String,
        skipUserMessageInsert: Boolean,
        prompt: String,
        reply: String,
        citations: List<CitationSource>,
        modeId: String,
        customLlmId: String?,
        isVoiceOrigin: Boolean,
        attachedImage: Bitmap?,
        attachmentName: String?,
        priorCount: Int
    ) {
        var convId = existingConvId
        val isFirstTurn = convId == null
        val title = deriveConversationTitle(prompt, attachedImage != null, attachmentName)
        if (convId == null) {
            chatHistoryRepository.createConversation(
                title = title,
                preview = prompt,
                modeId = modeId,
                customLlmId = customLlmId
            ).onSuccess { newId ->
                convId = newId
                _localState.update { it.copy(activeConversationId = newId) }
            }.onFailure { e ->
                Log.w(TAG, "Could not create Firestore conversation", e)
                _localState.update {
                    it.copy(errorMessage = "Couldn't save chat to cloud: ${e.localizedMessage ?: "Firestore error."}")
                }
                return
            }
        }
        val targetId = convId ?: return

        if (!skipUserMessageInsert) {
            chatHistoryRepository.appendMessage(
                conversationId = targetId,
                role = MessageRole.USER,
                content = prompt,
                modeId = modeId,
                isVoiceOrigin = isVoiceOrigin,
                hasImageAttachment = attachedImage != null,
                attachedImage = attachedImage,
                attachmentName = attachmentName,
                customLlmId = customLlmId,
                newMessageCount = priorCount + 1,
                updatedTitle = if (isFirstTurn) title else null
            ).onSuccess { savedUserDocId ->
                replaceLocalMessageId(localUserMsgId, savedUserDocId)
            }.onFailure { e ->
                Log.w(TAG, "Could not save user message to Firestore", e)
                _localState.update {
                    it.copy(errorMessage = "Your message wasn't saved to cloud history: ${e.localizedMessage ?: "Network error."}")
                }
            }
        }

        chatHistoryRepository.appendMessage(
            conversationId = targetId,
            role = MessageRole.ASSISTANT,
            content = reply,
            modeId = modeId,
            isVoiceOrigin = isVoiceOrigin,
            hasImageAttachment = false,
            citations = citations,
            customLlmId = customLlmId,
            newMessageCount = priorCount + 2
        ).onSuccess { savedAssistantDocId ->
            replaceLocalMessageId(localAssistantMsgId, savedAssistantDocId)
        }.onFailure { e ->
            Log.w(TAG, "Could not save assistant reply to Firestore", e)
            _localState.update {
                it.copy(errorMessage = "Voxa's reply wasn't saved to cloud history: ${e.localizedMessage ?: "Network error."}")
            }
        }
    }

    private fun replaceLocalMessageId(oldId: String, newFirestoreId: String) {
        if (oldId == newFirestoreId || newFirestoreId.isBlank()) return
        _localState.update { state ->
            state.copy(
                messages = state.messages.map { msg ->
                    if (msg.id == oldId) msg.copy(id = newFirestoreId) else msg
                }
            )
        }
    }

    private fun deriveConversationTitle(
        prompt: String,
        hasImage: Boolean,
        attachmentName: String? = null
    ): String {
        val cleaned = prompt.replace("\n", " ").trim()
        if (cleaned.isEmpty() && !attachmentName.isNullOrBlank()) return attachmentName.take(64)
        if (cleaned.isEmpty() && hasImage) return "Photo Analysis"
        val words = cleaned.split(Regex("\\s+")).take(7).joinToString(" ")
        return words.take(64).ifBlank { "New Conversation" }
    }

    private fun readAttachedDocument(
        context: Context,
        uri: Uri
    ): Result<AttachedDocument> {
        return try {
            val resolver = context.contentResolver
            var displayName = "attachment"
            var reportedSize = -1L
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIdx >= 0) {
                            displayName = cursor.getString(nameIdx)?.trim().orEmpty().ifBlank { "attachment" }
                        }
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            reportedSize = cursor.getLong(sizeIdx)
                        }
                    }
                }
            if (reportedSize > MAX_DOCUMENT_BYTES) {
                return Result.failure(IllegalArgumentException("File exceeds the 15 MB limit. Choose a smaller PDF or text file."))
            }
            val mimeType = resolver.getType(uri)?.takeIf { it.isNotBlank() }
                ?: when {
                    displayName.endsWith(".pdf", ignoreCase = true) -> "application/pdf"
                    displayName.endsWith(".md", ignoreCase = true) -> "text/markdown"
                    displayName.endsWith(".csv", ignoreCase = true) -> "text/csv"
                    displayName.endsWith(".json", ignoreCase = true) -> "application/json"
                    else -> "text/plain"
                }
            val bytes = resolver.openInputStream(uri)?.use { stream ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_DOCUMENT_BYTES) {
                        return Result.failure(IllegalArgumentException("File exceeds the 15 MB limit. Choose a smaller PDF or text file."))
                    }
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            } ?: return Result.failure(IllegalStateException("Couldn't open the selected file."))

            if (bytes.isEmpty()) {
                return Result.failure(IllegalArgumentException("The selected file is empty."))
            }
            Result.success(
                AttachedDocument(
                    bytes = bytes,
                    mimeType = mimeType,
                    displayName = displayName.take(120)
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read attached document", e)
            Result.failure(e)
        }
    }

    private fun decodeDownscaledBitmap(
        context: Context,
        uri: Uri,
        maxDimension: Int
    ): Bitmap? {
        return try {
            val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOptions)
            }
            val origW = boundsOptions.outWidth
            val origH = boundsOptions.outHeight
            if (origW <= 0 || origH <= 0) return null

            var sampleSize = 1
            while ((origW / sampleSize) > maxDimension || (origH / sampleSize) > maxDimension) {
                sampleSize *= 2
            }

            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decode attached image", e)
            null
        }
    }

    private fun updateAssistantMessage(
        messageId: String,
        text: String,
        isStreaming: Boolean,
        citations: List<CitationSource>? = null
    ) {
        _localState.update { state ->
            state.copy(
                messages = state.messages.map { msg ->
                    if (msg.id == messageId) {
                        msg.copy(
                            content = text,
                            isStreaming = isStreaming,
                            citations = citations ?: msg.citations
                        )
                    } else {
                        msg
                    }
                }
            )
        }
    }

    private fun removeMessage(messageId: String) {
        _localState.update { state ->
            state.copy(messages = state.messages.filterNot { it.id == messageId })
        }
    }

    override fun onCleared() {
        super.onCleared()
        generationJob?.cancel()
        continuousVoiceLoopJob?.cancel()
        voiceController.release()
    }
}
