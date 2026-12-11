package com.example.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.VoxaAiRepository
import com.example.data.ChatHistoryRepository
import com.example.data.CustomLlmRepository
import com.example.data.PersonalProfileRepository
import com.example.data.UserPreferences
import com.example.data.UserPreferencesRepository
import com.example.model.AiModelPreset
import com.example.model.AppDestination
import com.example.model.AssistantMode
import com.example.model.ChatConversation
import com.example.model.ChatMessage
import com.example.model.CustomLlmConfig
import com.example.model.CustomLlmDraft
import com.example.model.MemoryCategory
import com.example.model.MessageRole
import com.example.model.PersonalMemory
import com.example.model.UserProfile
import com.example.model.VoiceEnginePhase
import com.example.model.buildPersonalContextBlock
import com.example.voice.VoiceController
import com.example.voice.VoiceControllerState
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.awaitClose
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
import java.util.UUID

private const val TAG = "VoxaViewModel"

sealed interface CloudDataState<out T> {
    data object Loading : CloudDataState<Nothing>
    data class Ready<T>(val data: T) : CloudDataState<T>
    data class Error(val message: String) : CloudDataState<Nothing>
}

data class AuthAccountInfo(
    val uid: String? = null,
    val email: String? = null,
    val displayName: String? = null
) {
    val isSignedIn: Boolean get() = !uid.isNullOrBlank()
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
    val messages: List<ChatMessage> = emptyList(),
    val inputText: String = "",
    val attachedImage: Bitmap? = null,
    val isGenerating: Boolean = false,
    val errorMessage: String? = null,
    val statusNotice: String? = null,
    val isSavingProfile: Boolean = false,
    val lastFailedPrompt: String? = null,
    val lastVoiceTranscript: String = "",
    val lastVoiceReply: String = "",
    // Local in-memory fallback for guest mode before optional Google Sign-In
    val guestConversations: List<ChatConversation> = emptyList(),
    val guestMessagesByConv: Map<String, List<ChatMessage>> = emptyMap(),
    val guestProfile: UserProfile? = null,
    val guestMemories: List<PersonalMemory> = emptyList(),
    val guestCustomLlms: List<CustomLlmConfig> = emptyList()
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
    val isGenerating: Boolean = false,
    val errorMessage: String? = null,
    val statusNotice: String? = null,
    val isSavingProfile: Boolean = false,
    val lastFailedPrompt: String? = null,
    val autoSpeakReplies: Boolean = false,
    val speechRate: Float = 1.0f,
    val lastVoiceTranscript: String = "",
    val lastVoiceReply: String = "",
    val voiceState: VoiceControllerState = VoiceControllerState(),
    val profileState: CloudDataState<UserProfile?> = CloudDataState.Ready(null),
    val memoriesState: CloudDataState<List<PersonalMemory>> = CloudDataState.Ready(emptyList())
) {
    val isSignedIn: Boolean get() = authAccount.isSignedIn

    val activeCustomLlm: CustomLlmConfig?
        get() = customLlms.firstOrNull { it.id == activeCustomLlmId }

    val userProfile: UserProfile?
        get() = (profileState as? CloudDataState.Ready)?.data

    val memories: List<PersonalMemory>
        get() = (memoriesState as? CloudDataState.Ready)?.data ?: emptyList()

    val voicePhase: VoiceEnginePhase
        get() = when {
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

    private val aiRepository = VoxaAiRepository()

    private val voiceController = VoiceController(
        context = appContext.applicationContext,
        onFinalTranscript = { transcript -> handleVoiceTranscript(transcript) },
        onSpeechError = { error -> _localState.update { it.copy(errorMessage = error) } }
    )

    private val _localState = MutableStateFlow(LocalSessionState())
    private var generationJob: Job? = null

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
        val signedIn = cloud.auth.isSignedIn
        val effectiveProfileState = if (signedIn) cloud.profile else CloudDataState.Ready(local.guestProfile)
        val effectiveMemoriesState = if (signedIn) cloud.memories else CloudDataState.Ready(local.guestMemories)
        val effectiveConversations = if (signedIn) cloud.conversations else local.guestConversations
        val effectiveCustomLlms = if (signedIn) cloud.customLlms else local.guestCustomLlms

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
            customLlms = effectiveCustomLlms,
            conversations = effectiveConversations,
            messages = local.messages,
            inputText = local.inputText,
            attachedImage = local.attachedImage,
            isGenerating = local.isGenerating,
            errorMessage = local.errorMessage,
            statusNotice = local.statusNotice,
            isSavingProfile = local.isSavingProfile,
            lastFailedPrompt = local.lastFailedPrompt,
            autoSpeakReplies = prefs.autoSpeakReplies,
            speechRate = prefs.speechRate,
            lastVoiceTranscript = local.lastVoiceTranscript,
            lastVoiceReply = local.lastVoiceReply,
            voiceState = voice,
            profileState = effectiveProfileState,
            memoriesState = effectiveMemoriesState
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
                        errorMessage = e.localizedMessage ?: "Couldn't generate LLM blueprint. Try again."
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
        val uid = authFlow.value.uid
        if (uid.isNullOrBlank()) {
            val id = draft.id?.takeIf { it.isNotBlank() } ?: "local_llm_${UUID.randomUUID()}"
            val config = CustomLlmConfig(
                id = id,
                name = draft.name.trim().take(80),
                tagline = draft.tagline.trim().take(160),
                systemInstructions = draft.systemInstructions.trim().take(4000),
                knowledgeData = draft.knowledgeData.trim().take(12000),
                modelPresetId = draft.modelPreset.id,
                outputStyle = draft.outputStyle.name,
                temperature = draft.temperature.toDouble().coerceIn(0.0, 1.0),
                starterPrompts = draft.starterPrompts.take(6),
                createdAt = Timestamp.now(),
                updatedAt = Timestamp.now()
            )
            _localState.update { state ->
                val updatedList = listOf(config) + state.guestCustomLlms.filterNot { it.id == id }
                state.copy(
                    guestCustomLlms = updatedList,
                    activeCustomLlmId = if (openInChat) id else state.activeCustomLlmId,
                    activeDestination = if (openInChat) AppDestination.CHAT else state.activeDestination,
                    activeConversationId = if (openInChat) null else state.activeConversationId,
                    messages = if (openInChat) emptyList() else state.messages,
                    errorMessage = null,
                    statusNotice = if (openInChat) {
                        "Created \"${config.name}\" — ask it anything!"
                    } else {
                        "Saved \"${config.name}\" for this session."
                    }
                )
            }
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
        if (llmId.isBlank()) return
        val uid = authFlow.value.uid
        if (uid.isNullOrBlank()) {
            _localState.update { state ->
                state.copy(
                    guestCustomLlms = state.guestCustomLlms.filterNot { it.id == llmId },
                    activeCustomLlmId = if (state.activeCustomLlmId == llmId) null else state.activeCustomLlmId,
                    statusNotice = "Deleted custom LLM."
                )
            }
            return
        }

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

    fun clearAttachedImage() {
        _localState.update { it.copy(attachedImage = null) }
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
        _localState.update { it.copy(errorMessage = null) }
    }

    fun dismissStatusNotice() {
        _localState.update { it.copy(statusNotice = null) }
    }

    fun showStatusNotice(message: String) {
        _localState.update { it.copy(statusNotice = message) }
    }

    fun onSignedOutCleanup() {
        generationJob?.cancel()
        voiceController.stopSpeaking()
        voiceController.stopListening()
        _localState.update {
            it.copy(
                activeDestination = AppDestination.CHAT,
                activeConversationId = null,
                messages = emptyList(),
                isGenerating = false,
                errorMessage = null,
                statusNotice = "Signed out. You can keep chatting anytime!"
            )
        }
    }

    fun startNewChat() {
        generationJob?.cancel()
        voiceController.stopSpeaking()
        voiceController.stopListening()
        _localState.update {
            it.copy(
                activeDestination = AppDestination.CHAT,
                activeConversationId = null,
                isLoadingConversation = false,
                messages = emptyList(),
                inputText = "",
                attachedImage = null,
                isGenerating = false,
                errorMessage = null,
                statusNotice = null,
                lastFailedPrompt = null,
                lastVoiceTranscript = "",
                lastVoiceReply = ""
            )
        }
    }

    fun selectConversation(conversation: ChatConversation) {
        if (conversation.id.isBlank()) return
        generationJob?.cancel()
        voiceController.stopSpeaking()

        val uid = authFlow.value.uid
        if (uid.isNullOrBlank()) {
            val localMsgs = _localState.value.guestMessagesByConv[conversation.id].orEmpty()
            _localState.update {
                it.copy(
                    activeDestination = AppDestination.CHAT,
                    activeConversationId = conversation.id,
                    messages = localMsgs,
                    isLoadingConversation = false,
                    isGenerating = false,
                    errorMessage = null,
                    statusNotice = null,
                    attachedImage = null
                )
            }
            viewModelScope.launch { preferencesRepository.setSelectedMode(conversation.modeId) }
            return
        }

        _localState.update {
            it.copy(
                activeDestination = AppDestination.CHAT,
                activeConversationId = conversation.id,
                isLoadingConversation = true,
                isGenerating = false,
                errorMessage = null,
                statusNotice = null,
                lastFailedPrompt = null,
                attachedImage = null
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

    fun deleteConversation(conversationId: String) {
        if (conversationId.isBlank()) return
        val uid = authFlow.value.uid
        if (uid.isNullOrBlank()) {
            val wasActive = _localState.value.activeConversationId == conversationId
            _localState.update { state ->
                state.copy(
                    guestConversations = state.guestConversations.filterNot { it.id == conversationId },
                    guestMessagesByConv = state.guestMessagesByConv - conversationId,
                    statusNotice = "Deleted chat."
                )
            }
            if (wasActive) startNewChat()
            return
        }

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

    fun cancelGeneration() {
        generationJob?.cancel()
        generationJob = null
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
        _localState.update {
            it.copy(
                messages = priorMessages,
                errorMessage = null,
                lastFailedPrompt = null
            )
        }
        sendPrompt(
            prompt = lastUserMessage.content,
            attachedImage = lastUserMessage.attachedImage,
            isVoiceOrigin = lastUserMessage.isVoiceOrigin,
            overrideMode = AssistantMode.fromId(lastUserMessage.modeId)
        )
    }

    fun saveUserProfile(draft: UserProfile) {
        val uid = authFlow.value.uid
        if (uid.isNullOrBlank()) {
            _localState.update {
                it.copy(
                    guestProfile = draft,
                    statusNotice = "Saved for this session! Sign in with Google to sync across devices."
                )
            }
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
        val uid = authFlow.value.uid
        viewModelScope.launch {
            if (uid.isNullOrBlank()) {
                _localState.update { it.copy(guestProfile = draft) }
            } else {
                _localState.update { it.copy(isSavingProfile = true, errorMessage = null) }
                val saveResult = profileRepository.saveProfile(draft)
                _localState.update { it.copy(isSavingProfile = false) }
                saveResult.onFailure { e ->
                    Log.w(TAG, "Profile sync before test failed; continuing with draft context", e)
                }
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
        val uid = authFlow.value.uid
        if (uid.isNullOrBlank()) {
            val item = PersonalMemory(
                id = UUID.randomUUID().toString(),
                title = title.trim().take(120),
                detail = detail.trim().take(800),
                category = category.name,
                pinned = pinned,
                createdAt = Timestamp.now(),
                updatedAt = Timestamp.now()
            )
            _localState.update {
                it.copy(
                    guestMemories = listOf(item) + it.guestMemories,
                    statusNotice = "Saved to personal memory!"
                )
            }
            return
        }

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
        val uid = authFlow.value.uid
        if (uid.isNullOrBlank()) {
            _localState.update { state ->
                state.copy(
                    guestMemories = state.guestMemories.map { mem ->
                        if (mem.id == memoryId) {
                            mem.copy(
                                title = title.trim().take(120),
                                detail = detail.trim().take(800),
                                category = category.name,
                                pinned = pinned,
                                updatedAt = Timestamp.now()
                            )
                        } else mem
                    },
                    statusNotice = "Updated memory."
                )
            }
            return
        }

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
        val uid = authFlow.value.uid
        if (uid.isNullOrBlank()) {
            _localState.update { state ->
                state.copy(
                    guestMemories = state.guestMemories.filterNot { it.id == memoryId },
                    statusNotice = "Removed from personal memory."
                )
            }
            return
        }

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

    fun startVoiceListening() {
        _localState.update { it.copy(errorMessage = null) }
        voiceController.startListening()
    }

    fun stopVoiceListening() {
        voiceController.stopListening()
    }

    fun sendVoicePrompt(prompt: String) {
        val cleaned = prompt.trim()
        if (cleaned.isEmpty() || _localState.value.isGenerating) return
        _localState.update { it.copy(lastVoiceTranscript = cleaned, errorMessage = null) }
        sendPrompt(prompt = cleaned, isVoiceOrigin = true)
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
        voiceController.stopSpeaking()
    }

    fun sendCurrentInput() {
        val state = _localState.value
        val text = state.inputText.trim()
        val image = state.attachedImage
        if ((text.isEmpty() && image == null) || state.isGenerating) return

        val effectivePrompt = text.ifEmpty { "Analyze this photo and explain what you see." }
        _localState.update { it.copy(inputText = "", attachedImage = null) }
        sendPrompt(prompt = effectivePrompt, attachedImage = image, isVoiceOrigin = false)
    }

    fun retryLastFailedPrompt() {
        val failedPrompt = _localState.value.lastFailedPrompt ?: return
        val isVoice = _localState.value.activeDestination == AppDestination.VOICE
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
                lastFailedPrompt = null
            )
        }
        sendPrompt(prompt = failedPrompt, isVoiceOrigin = isVoice)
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

    private fun sendPrompt(
        prompt: String,
        attachedImage: Bitmap? = null,
        isVoiceOrigin: Boolean,
        overrideMode: AssistantMode? = null,
        overrideProfile: UserProfile? = null
    ) {
        generationJob?.cancel()
        voiceController.stopSpeaking()

        val snapshot = uiState.value
        val activeMode = overrideMode ?: snapshot.selectedMode
        val activePreset = snapshot.selectedModelPreset
        val activeProfile = overrideProfile ?: snapshot.userProfile
        val personalContext = buildPersonalContextBlock(activeProfile, snapshot.memories)
        val priorHistory = _localState.value.messages
        val existingConvId = _localState.value.activeConversationId
        val signedInUid = authFlow.value.uid

        val userMessage = ChatMessage(
            role = MessageRole.USER,
            content = prompt,
            isVoiceOrigin = isVoiceOrigin,
            hasImageAttachment = attachedImage != null,
            attachedImage = attachedImage,
            modeId = activeMode.id
        )
        val assistantPlaceholder = ChatMessage(
            role = MessageRole.ASSISTANT,
            content = "",
            isStreaming = true,
            isVoiceOrigin = isVoiceOrigin,
            modeId = activeMode.id
        )

        val localConvId = existingConvId ?: if (signedInUid.isNullOrBlank()) {
            "local_${UUID.randomUUID()}"
        } else {
            null
        }

        _localState.update { state ->
            val updatedMsgs = state.messages + userMessage + assistantPlaceholder
            val updatedGuestConvs = if (signedInUid.isNullOrBlank() && localConvId != null) {
                upsertGuestConversation(
                    existing = state.guestConversations,
                    convId = localConvId,
                    title = deriveConversationTitle(prompt, attachedImage != null),
                    preview = prompt,
                    modeId = activeMode.id,
                    messageCount = priorHistory.size + 1
                )
            } else state.guestConversations
            val updatedGuestMap = if (signedInUid.isNullOrBlank() && localConvId != null) {
                state.guestMessagesByConv + (localConvId to (priorHistory + userMessage))
            } else state.guestMessagesByConv

            state.copy(
                activeConversationId = localConvId ?: state.activeConversationId,
                messages = updatedMsgs,
                guestConversations = updatedGuestConvs,
                guestMessagesByConv = updatedGuestMap,
                isGenerating = true,
                errorMessage = null,
                statusNotice = null,
                lastFailedPrompt = null,
                lastVoiceTranscript = if (isVoiceOrigin) prompt else state.lastVoiceTranscript,
                lastVoiceReply = if (isVoiceOrigin) "" else state.lastVoiceReply
            )
        }

        generationJob = viewModelScope.launch {
            try {
                // CRITICAL: Call Gemini AI immediately without waiting for Firestore network writes!
                val finalReply = aiRepository.streamReply(
                    mode = activeMode,
                    preset = activePreset,
                    customLlm = snapshot.activeCustomLlm,
                    personalContext = personalContext,
                    historyMessages = priorHistory,
                    userPrompt = prompt,
                    attachedImage = attachedImage,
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

                if (finalReply.isBlank()) {
                    removeMessage(assistantPlaceholder.id)
                    _localState.update {
                        it.copy(
                            isGenerating = false,
                            errorMessage = "Voxa returned an empty response. Please try again.",
                            lastFailedPrompt = prompt
                        )
                    }
                    return@launch
                }

                updateAssistantMessage(assistantPlaceholder.id, finalReply, isStreaming = false)
                val completedReply = assistantPlaceholder.copy(content = finalReply, isStreaming = false)

                _localState.update { state ->
                    val updatedGuestConvs = if (signedInUid.isNullOrBlank() && localConvId != null) {
                        upsertGuestConversation(
                            existing = state.guestConversations,
                            convId = localConvId,
                            title = deriveConversationTitle(prompt, attachedImage != null),
                            preview = finalReply,
                            modeId = activeMode.id,
                            messageCount = priorHistory.size + 2
                        )
                    } else state.guestConversations
                    val updatedGuestMap = if (signedInUid.isNullOrBlank() && localConvId != null) {
                        state.guestMessagesByConv + (localConvId to (priorHistory + userMessage + completedReply))
                    } else state.guestMessagesByConv

                    state.copy(
                        isGenerating = false,
                        lastVoiceReply = if (isVoiceOrigin) finalReply else state.lastVoiceReply,
                        guestConversations = updatedGuestConvs,
                        guestMessagesByConv = updatedGuestMap
                    )
                }

                // Persist completed turn asynchronously to Firestore ONLY when signed in with Google
                if (!signedInUid.isNullOrBlank()) {
                    viewModelScope.launch {
                        persistTurnToFirestore(
                            existingConvId = existingConvId,
                            prompt = prompt,
                            reply = finalReply,
                            modeId = activeMode.id,
                            isVoiceOrigin = isVoiceOrigin,
                            hasImageAttachment = attachedImage != null,
                            priorCount = priorHistory.size
                        )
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
                        lastFailedPrompt = prompt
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
                        lastFailedPrompt = prompt
                    )
                }
            }
        }
    }

    private suspend fun persistTurnToFirestore(
        existingConvId: String?,
        prompt: String,
        reply: String,
        modeId: String,
        isVoiceOrigin: Boolean,
        hasImageAttachment: Boolean,
        priorCount: Int
    ) {
        var convId = existingConvId?.takeUnless { it.startsWith("local_") }
        val isFirstTurn = convId == null
        val title = deriveConversationTitle(prompt, hasImageAttachment)
        if (convId == null) {
            chatHistoryRepository.createConversation(
                title = title,
                preview = prompt,
                modeId = modeId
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
        chatHistoryRepository.appendMessage(
            conversationId = targetId,
            role = MessageRole.USER,
            content = prompt,
            modeId = modeId,
            isVoiceOrigin = isVoiceOrigin,
            hasImageAttachment = hasImageAttachment,
            newMessageCount = priorCount + 1,
            updatedTitle = if (isFirstTurn) title else null
        ).onFailure { e ->
            Log.w(TAG, "Could not save user message to Firestore", e)
        }
        chatHistoryRepository.appendMessage(
            conversationId = targetId,
            role = MessageRole.ASSISTANT,
            content = reply,
            modeId = modeId,
            isVoiceOrigin = isVoiceOrigin,
            hasImageAttachment = false,
            newMessageCount = priorCount + 2
        ).onFailure { e ->
            Log.w(TAG, "Could not save assistant reply to Firestore", e)
        }
    }

    private fun upsertGuestConversation(
        existing: List<ChatConversation>,
        convId: String,
        title: String,
        preview: String,
        modeId: String,
        messageCount: Int
    ): List<ChatConversation> {
        val current = existing.firstOrNull { it.id == convId }
        val updated = ChatConversation(
            id = convId,
            title = current?.title?.ifBlank { title } ?: title,
            lastMessagePreview = preview.replace("\n", " ").take(240),
            modeId = modeId,
            messageCount = messageCount,
            createdAt = current?.createdAt ?: Timestamp.now(),
            updatedAt = Timestamp.now()
        )
        return listOf(updated) + existing.filterNot { it.id == convId }
    }

    private fun deriveConversationTitle(prompt: String, hasImage: Boolean): String {
        val cleaned = prompt.replace("\n", " ").trim()
        if (cleaned.isEmpty() && hasImage) return "Photo Analysis"
        val words = cleaned.split(Regex("\\s+")).take(7).joinToString(" ")
        return words.take(64).ifBlank { "New Conversation" }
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

    private fun updateAssistantMessage(messageId: String, text: String, isStreaming: Boolean) {
        _localState.update { state ->
            state.copy(
                messages = state.messages.map { msg ->
                    if (msg.id == messageId) msg.copy(content = text, isStreaming = isStreaming)
                    else msg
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
        voiceController.release()
    }
}
