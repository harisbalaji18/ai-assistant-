package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ai.configureAppCheck
import com.example.model.AppDestination
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.TechGuideScreen
import com.example.ui.screens.VoiceModeScreen
import com.example.ui.theme.VoxaTheme
import com.example.viewmodel.VoxaViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before any UI or Firebase calls
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        setContent {
            VoxaTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    VoxaApp()
                }
            }
        }
    }
}

private data class NavTab(
    val destination: AppDestination,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val NAV_TABS = listOf(
    NavTab(
        destination = AppDestination.CHAT,
        labelRes = R.string.nav_chat,
        selectedIcon = Icons.Filled.Forum,
        unselectedIcon = Icons.Outlined.Forum
    ),
    NavTab(
        destination = AppDestination.VOICE,
        labelRes = R.string.nav_voice,
        selectedIcon = Icons.Filled.GraphicEq,
        unselectedIcon = Icons.Outlined.GraphicEq
    ),
    NavTab(
        destination = AppDestination.GUIDE,
        labelRes = R.string.nav_guide,
        selectedIcon = Icons.Filled.AutoAwesome,
        unselectedIcon = Icons.Outlined.AutoAwesome
    )
)

@Composable
private fun VoxaApp(viewModel: VoxaViewModel = viewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    var startListeningAfterPermission by remember { mutableStateOf(false) }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAudioPermission = granted
        if (granted && startListeningAfterPermission) {
            startListeningAfterPermission = false
            viewModel.startVoiceListening()
        } else {
            startListeningAfterPermission = false
        }
    }

    fun requestMicAndListen() {
        if (hasAudioPermission) {
            viewModel.startVoiceListening()
        } else {
            startListeningAfterPermission = true
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    if (uiState.activeDestination != AppDestination.CHAT) {
        BackHandler {
            viewModel.selectDestination(AppDestination.CHAT)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        if (useNavigationRail) {
            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        NAV_TABS.forEach { tab ->
                            val selected = uiState.activeDestination == tab.destination
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectDestination(tab.destination) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag("nav_item_${tab.destination.route}")
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        DestinationContent(
                            uiState = uiState,
                            hasAudioPermission = hasAudioPermission,
                            viewModel = viewModel,
                            onRequestMicAndListen = ::requestMicAndListen,
                            onRequestPermissionOnly = {
                                startListeningAfterPermission = false
                                audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        )
                    }
                }
            }
        } else {
            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        NAV_TABS.forEach { tab ->
                            val selected = uiState.activeDestination == tab.destination
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectDestination(tab.destination) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag("nav_item_${tab.destination.route}")
                            )
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.TopCenter
                ) {
                    DestinationContent(
                        uiState = uiState,
                        hasAudioPermission = hasAudioPermission,
                        viewModel = viewModel,
                        onRequestMicAndListen = ::requestMicAndListen,
                        onRequestPermissionOnly = {
                            startListeningAfterPermission = false
                            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun DestinationContent(
    uiState: com.example.viewmodel.VoxaUiState,
    hasAudioPermission: Boolean,
    viewModel: VoxaViewModel,
    onRequestMicAndListen: () -> Unit,
    onRequestPermissionOnly: () -> Unit
) {
    when (uiState.activeDestination) {
        AppDestination.CHAT -> ChatScreen(
            uiState = uiState,
            onSelectMode = viewModel::selectMode,
            onInputChanged = viewModel::updateInputText,
            onSendClick = viewModel::sendCurrentInput,
            onMicClick = onRequestMicAndListen,
            onStopMicClick = viewModel::stopVoiceListening,
            onStarterClick = viewModel::sendStarterPrompt,
            onToggleAutoSpeak = viewModel::toggleAutoSpeak,
            onNewChatClick = viewModel::startNewChat,
            onSpeakMessage = viewModel::toggleSpeakMessage,
            onRetryClick = viewModel::retryLastFailedPrompt,
            onDismissError = viewModel::dismissError,
            onOpenVoiceStudio = { viewModel.selectDestination(AppDestination.VOICE) }
        )

        AppDestination.VOICE -> VoiceModeScreen(
            uiState = uiState,
            hasAudioPermission = hasAudioPermission,
            onRequestAudioPermission = onRequestPermissionOnly,
            onStartListening = onRequestMicAndListen,
            onStopListening = viewModel::stopVoiceListening,
            onStopSpeaking = viewModel::stopSpeaking,
            onUpdateSpeechRate = viewModel::updateSpeechRate,
            onOpenChatTab = { viewModel.selectDestination(AppDestination.CHAT) },
            onDismissError = viewModel::dismissError
        )

        AppDestination.GUIDE -> TechGuideScreen(
            selectedCategory = uiState.selectedGuideCategory,
            onSelectCategory = viewModel::selectGuideCategory,
            onAskVoxa = viewModel::askFromGuide
        )
    }
}
