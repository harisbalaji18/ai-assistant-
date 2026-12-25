package com.example

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.ai.configureAppCheck
import com.example.ai.ensureFirebaseInitialized
import com.example.auth.signOutFromVoxa
import com.example.data.ChatHistoryRepository
import com.example.data.CustomLlmRepository
import com.example.data.PersonalProfileRepository
import com.example.data.UserPreferences
import com.example.data.UserPreferencesRepository
import com.example.model.AppDestination
import com.example.ui.components.AppCheckSetupDialog
import com.example.ui.components.ChatHistoryDrawerSheet
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.LlmStudioScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.VoiceModeScreen
import com.example.ui.theme.ThemeMode
import com.example.ui.theme.VoxaTheme
import com.example.viewmodel.VoiceInputMode
import com.example.viewmodel.VoxaViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import java.io.File
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before any UI, ViewModels, or Firebase calls
        configureAppCheck(this, intent)

        // Light system bar icons matching our bright light theme
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        )

        setContent {
            val firebaseReady = remember { ensureFirebaseInitialized(this) }
            val prefsRepo = remember { UserPreferencesRepository(applicationContext) }
            val rootPrefs by prefsRepo.preferencesFlow.collectAsStateWithLifecycle(
                initialValue = UserPreferences()
            )
            val isDark = when (rootPrefs.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            DisposableEffect(isDark) {
                val style = if (isDark) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            VoxaTheme(themeMode = rootPrefs.themeMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    if (firebaseReady) {
                        VoxaRootApp()
                    } else {
                        FirebaseMissingConfigScreen()
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!intent.getStringExtra("FIREBASE_APPCHECK_DEBUG_TOKEN").isNullOrEmpty()) {
            configureAppCheck(this, intent)
        }
    }
}

@Composable
private fun FirebaseMissingConfigScreen() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.errorContainer,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .testTag("firebase_missing_config_card")
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.CloudOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(40.dp)
                )
                Text(
                    text = stringResource(R.string.firebase_not_configured_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = stringResource(R.string.firebase_not_configured_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun VoxaRootApp() {
    val context = LocalContext.current
    val credentialManager = remember(context) { CredentialManager.create(context) }
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose {
            Firebase.auth.removeAuthStateListener(listener)
        }
    }

    val signedInUser = currentUser
    if (signedInUser == null) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background
        ) { innerPadding ->
            AuthScreen(
                credentialManager = credentialManager,
                onAuthSuccess = { currentUser = Firebase.auth.currentUser },
                modifier = Modifier.padding(innerPadding)
            )
        }
    } else {
        val uid = signedInUser.uid
        // Key authenticated workspace and ViewModel by uid so multi-account state & Firestore listeners isolate cleanly
        key(uid) {
            VoxaAuthenticatedApp(
                currentUserId = uid,
                credentialManager = credentialManager
            )
        }
    }
}

@Composable
private fun VoxaAuthenticatedApp(
    currentUserId: String,
    credentialManager: CredentialManager
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    val viewModel: VoxaViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val firestore = FirebaseFirestore.getInstance(
                    appContext.getString(R.string.firestore_database_id)
                )
                VoxaViewModel(
                    appContext = appContext,
                    currentUserId = currentUserId,
                    profileRepository = PersonalProfileRepository(firestore),
                    chatHistoryRepository = ChatHistoryRepository(firestore),
                    customLlmRepository = CustomLlmRepository(firestore),
                    preferencesRepository = UserPreferencesRepository(appContext)
                )
            }
        }
    )

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    // Zero-permission Android Photo Picker (Play Policy compliant)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.attachImageFromUri(uri)
        }
    }

    // Zero-permission full-resolution Camera capture via FileProvider cache
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    val cameraCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { saved ->
        val captured = pendingCameraUri
        pendingCameraUri = null
        if (saved && captured != null) {
            viewModel.attachImageFromUri(captured)
        }
    }

    // Zero-permission PDF / text document picker
    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.attachDocumentFromUri(uri)
        }
    }

    val cameraErrorText = stringResource(R.string.chat_camera_error)
    val exportEmptyText = stringResource(R.string.chat_export_empty)

    // System voice recognition sheet fallback (RecognizerIntent)
    val systemVoiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull { it.isNotBlank() }
                ?.trim()
            if (!spoken.isNullOrEmpty()) {
                viewModel.handleSystemVoiceTranscript(spoken)
            }
        }
    }

    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    var audioPermissionDenied by remember { mutableStateOf(false) }
    var startListeningAfterPermission by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val grantedNow = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                hasAudioPermission = grantedNow
                if (grantedNow) audioPermissionDenied = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAudioPermission = granted
        audioPermissionDenied = !granted
        if (granted && startListeningAfterPermission) {
            startListeningAfterPermission = false
            viewModel.startVoiceListening()
        } else {
            startListeningAfterPermission = false
        }
    }

    fun openAppSettings() {
        val settingsIntent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(settingsIntent)
    }

    fun requestMicAndListen() {
        if (hasAudioPermission) {
            viewModel.startVoiceListening()
        } else {
            startListeningAfterPermission = true
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun launchSystemVoiceSheet() {
        try {
            systemVoiceLauncher.launch(viewModel.buildSystemVoiceIntent())
        } catch (_: Exception) {
            viewModel.selectVoiceInputMode(VoiceInputMode.RECORD_AUDIO)
            requestMicAndListen()
        }
    }

    fun launchPhotoPicker() {
        photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    fun launchCameraCapture() {
        try {
            val captureDir = File(context.cacheDir, "camera_captures").apply { mkdirs() }
            val imageFile = File(captureDir, "voxa_cam_${System.currentTimeMillis()}.jpg")
            val authority = "${context.packageName}.fileprovider"
            val contentUri = FileProvider.getUriForFile(context, authority, imageFile)
            pendingCameraUri = contentUri
            cameraCaptureLauncher.launch(contentUri)
        } catch (_: Exception) {
            pendingCameraUri = null
            viewModel.showStatusNotice(cameraErrorText)
        }
    }

    fun launchDocumentPicker() {
        documentPickerLauncher.launch(
            arrayOf(
                "application/pdf",
                "text/plain",
                "text/markdown",
                "text/csv",
                "application/json"
            )
        )
    }

    fun exportConversationMarkdown() {
        val markdown = viewModel.buildMarkdownExportText()
        if (markdown.isNullOrBlank()) {
            viewModel.showStatusNotice(exportEmptyText)
            return
        }
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Voxa Conversation Export")
            putExtra(Intent.EXTRA_TEXT, markdown)
        }
        context.startActivity(Intent.createChooser(shareIntent, "Export Voxa Chat (Markdown)"))
    }

    BackHandler(enabled = drawerState.isOpen) {
        scope.launch { drawerState.close() }
    }
    if (!drawerState.isOpen && uiState.activeDestination != AppDestination.CHAT) {
        BackHandler {
            viewModel.selectDestination(AppDestination.CHAT)
        }
    }

    val drawerDisplayName = uiState.userProfile?.preferredDisplayName(
        fallback = uiState.authAccount.displayName.orEmpty()
            .ifBlank { uiState.authAccount.email ?: "Personal Assistant" }
    ) ?: uiState.authAccount.displayName.orEmpty()
        .ifBlank { uiState.authAccount.email ?: "Personal Assistant" }

    val copiedMessage = stringResource(R.string.chat_copied)

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = uiState.activeDestination == AppDestination.CHAT || drawerState.isOpen,
        drawerContent = {
            ChatHistoryDrawerSheet(
                conversations = uiState.conversations,
                activeConversationId = uiState.activeConversationId,
                customLlms = uiState.customLlms,
                activeCustomLlmId = uiState.activeCustomLlmId,
                memoryCount = uiState.memories.size,
                userDisplayName = drawerDisplayName,
                userEmail = uiState.authAccount.email,
                onNewChat = {
                    viewModel.startNewChat()
                    scope.launch { drawerState.close() }
                },
                onSelectConversation = { conv ->
                    viewModel.selectConversation(conv)
                    scope.launch { drawerState.close() }
                },
                onTogglePinConversation = { conv ->
                    viewModel.setConversationPinned(conv.id, !conv.pinned)
                },
                onRenameConversation = viewModel::renameConversation,
                onDeleteConversation = viewModel::deleteConversation,
                onSelectCustomLlm = { llm ->
                    viewModel.selectCustomLlm(llm)
                    scope.launch { drawerState.close() }
                },
                onOpenLlmStudio = {
                    viewModel.selectDestination(AppDestination.LLM_STUDIO)
                    scope.launch { drawerState.close() }
                },
                onOpenVoiceLive = {
                    viewModel.selectDestination(AppDestination.VOICE)
                    scope.launch { drawerState.close() }
                },
                onOpenProfile = {
                    viewModel.selectDestination(AppDestination.PROFILE)
                    scope.launch { drawerState.close() }
                },
                onSignOut = {
                    scope.launch { drawerState.close() }
                    viewModel.onSignedOutCleanup()
                    signOutFromVoxa(credentialManager, scope)
                }
            )
        }
    ) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.TopCenter
            ) {
                when (uiState.activeDestination) {
                    AppDestination.CHAT -> ChatScreen(
                        uiState = uiState,
                        fallbackUserName = uiState.authAccount.displayName,
                        onOpenHistoryDrawer = { scope.launch { drawerState.open() } },
                        onSelectModelPreset = viewModel::selectModelPreset,
                        onSelectMode = viewModel::selectMode,
                        onInputChanged = viewModel::updateInputText,
                        onPickPhotoClick = ::launchPhotoPicker,
                        onTakeCameraPhotoClick = ::launchCameraCapture,
                        onPickFileClick = ::launchDocumentPicker,
                        onRemovePhotoClick = viewModel::clearAttachedImage,
                        onRemoveDocumentClick = viewModel::clearAttachedDocument,
                        onSendClick = viewModel::sendCurrentInput,
                        onCancelGeneration = viewModel::cancelGeneration,
                        onMicClick = ::requestMicAndListen,
                        onStopMicClick = viewModel::stopVoiceListening,
                        onUseRecordAudioFallback = {
                            viewModel.selectVoiceInputMode(VoiceInputMode.RECORD_AUDIO)
                            requestMicAndListen()
                        },
                        onStarterClick = viewModel::sendStarterPrompt,
                        onToggleAutoSpeak = viewModel::toggleAutoSpeak,
                        onToggleWebGrounding = viewModel::toggleWebGrounding,
                        onExportMarkdown = ::exportConversationMarkdown,
                        onEditAndResendMessage = viewModel::editAndResendUserMessage,
                        onNewChatClick = viewModel::startNewChat,
                        onSpeakMessage = viewModel::toggleSpeakMessage,
                        onRegenerateLast = viewModel::regenerateLastResponse,
                        onRememberMessage = viewModel::quickRememberFromChat,
                        onNotifyCopied = { viewModel.showStatusNotice(copiedMessage) },
                        onRetryClick = viewModel::retryLastFailedPrompt,
                        onFixAppCheckClick = viewModel::openAppCheckDialog,
                        onDismissError = viewModel::dismissError,
                        onDismissNotice = viewModel::dismissStatusNotice,
                        onOpenVoiceStudio = { viewModel.selectDestination(AppDestination.VOICE) },
                        onOpenProfileTab = { viewModel.selectDestination(AppDestination.PROFILE) },
                        onOpenLlmStudio = { viewModel.selectDestination(AppDestination.LLM_STUDIO) },
                        onSelectCustomLlm = viewModel::selectCustomLlm,
                        onClearCustomLlm = viewModel::clearActiveCustomLlm
                    )

                    AppDestination.VOICE -> VoiceModeScreen(
                        uiState = uiState,
                        hasAudioPermission = hasAudioPermission,
                        audioPermissionDenied = audioPermissionDenied,
                        onRequestAudioPermission = {
                            startListeningAfterPermission = false
                            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        onOpenAppSettings = ::openAppSettings,
                        onStartListening = ::requestMicAndListen,
                        onStopListening = viewModel::stopVoiceListening,
                        onCancelRecording = viewModel::cancelAudioRecording,
                        onCancelGeneration = viewModel::cancelGeneration,
                        onStopSpeaking = viewModel::stopSpeaking,
                        onSelectVoiceInputMode = viewModel::selectVoiceInputMode,
                        onLaunchSystemVoice = ::launchSystemVoiceSheet,
                        onSendVoicePrompt = viewModel::sendVoicePrompt,
                        onReplayLastReply = viewModel::replayLastVoiceReply,
                        onRetryFailedPrompt = viewModel::retryLastFailedPrompt,
                        onUpdateSpeechRate = viewModel::updateSpeechRate,
                        onToggleContinuousVoice = viewModel::toggleContinuousVoice,
                        onOpenChatTab = { viewModel.selectDestination(AppDestination.CHAT) },
                        onFixAppCheckClick = viewModel::openAppCheckDialog,
                        onDismissError = viewModel::dismissError
                    )

                    AppDestination.PROFILE -> ProfileScreen(
                        uiState = uiState,
                        userEmail = uiState.authAccount.email,
                        defaultDisplayName = uiState.authAccount.displayName,
                        onBackToChat = { viewModel.selectDestination(AppDestination.CHAT) },
                        onSaveProfile = viewModel::saveUserProfile,
                        onAddMemory = viewModel::addMemory,
                        onUpdateMemory = viewModel::updateMemory,
                        onTogglePinMemory = viewModel::toggleMemoryPinned,
                        onDeleteMemory = viewModel::deleteMemory,
                        onTestPersonalKnowledge = viewModel::saveProfileAndTestInChat,
                        onSelectThemeMode = viewModel::setThemeMode,
                        onToggleAutoExtractMemories = viewModel::toggleAutoExtractMemories,
                        onToggleWebGrounding = viewModel::toggleWebGrounding,
                        onToggleContinuousVoice = viewModel::toggleContinuousVoice,
                        onOpenAppCheckSetup = viewModel::openAppCheckDialog,
                        onSignOut = {
                            viewModel.onSignedOutCleanup()
                            signOutFromVoxa(credentialManager, scope)
                        },
                        onDismissNotice = viewModel::dismissStatusNotice,
                        onDismissError = viewModel::dismissError
                    )

                    AppDestination.LLM_STUDIO -> LlmStudioScreen(
                        uiState = uiState,
                        onBackToChat = { viewModel.selectDestination(AppDestination.CHAT) },
                        onAutoBuildBlueprint = viewModel::autoBuildLlmBlueprint,
                        onSaveLlm = viewModel::saveCustomLlm,
                        onSelectLlmForChat = viewModel::selectCustomLlm,
                        onUseDefaultVoxa = {
                            viewModel.clearActiveCustomLlm()
                            viewModel.selectDestination(AppDestination.CHAT)
                        },
                        onDeleteLlm = viewModel::deleteCustomLlm,
                        onConsumeGeneratedDraft = viewModel::consumeGeneratedLlmDraft,
                        onDismissError = viewModel::dismissError,
                        onDismissNotice = viewModel::dismissStatusNotice
                    )
                }

                if (uiState.showAppCheckDialog) {
                    uiState.appCheckStatus?.let { status ->
                        AppCheckSetupDialog(
                            status = status,
                            isVerifying = uiState.isVerifyingAppCheck,
                            dialogError = uiState.appCheckDialogError,
                            onApplyDebugToken = viewModel::applyAppCheckDebugToken,
                            onSwitchToRecaptcha = viewModel::switchToRecaptchaAndVerify,
                            onCopiedToken = { viewModel.showStatusNotice(copiedMessage) },
                            onDismiss = viewModel::dismissAppCheckDialog
                        )
                    }
                }
            }
        }
    }
}
