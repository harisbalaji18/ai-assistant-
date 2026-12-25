package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.VoiceEnginePhase
import com.example.ui.components.VoiceOrbVisualizer
import com.example.viewmodel.VoiceInputMode
import com.example.viewmodel.VoxaUiState

private val QUICK_VOICE_PROMPTS = listOf(
    "What do you know about me?",
    "Brief my day based on my routine",
    "Give me a 1-minute AI tech tip",
    "Motivate me for my current goals"
)

@Composable
fun VoiceModeScreen(
    uiState: VoxaUiState,
    hasAudioPermission: Boolean,
    audioPermissionDenied: Boolean,
    onRequestAudioPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onStartListening: () -> Unit,
    onStopListening: () -> Unit,
    onCancelRecording: () -> Unit,
    onCancelGeneration: () -> Unit,
    onStopSpeaking: () -> Unit,
    onSelectVoiceInputMode: (VoiceInputMode) -> Unit,
    onLaunchSystemVoice: () -> Unit,
    onSendVoicePrompt: (String) -> Unit,
    onReplayLastReply: () -> Unit,
    onRetryFailedPrompt: () -> Unit,
    onUpdateSpeechRate: (Float) -> Unit,
    onToggleContinuousVoice: () -> Unit = {},
    onOpenChatTab: () -> Unit,
    onFixAppCheckClick: () -> Unit = {},
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val phase = uiState.voicePhase
    var typedVoicePrompt by rememberSaveable { mutableStateOf("") }

    val statusText = when (phase) {
        VoiceEnginePhase.IDLE -> {
            if (uiState.voiceInputMode == VoiceInputMode.RECORD_AUDIO) {
                stringResource(R.string.voice_tap_to_record)
            } else {
                stringResource(R.string.voice_state_idle)
            }
        }
        VoiceEnginePhase.LISTENING -> stringResource(R.string.voice_state_listening)
        VoiceEnginePhase.RECORDING -> stringResource(R.string.voice_state_recording)
        VoiceEnginePhase.THINKING -> stringResource(R.string.voice_state_thinking)
        VoiceEnginePhase.SPEAKING -> stringResource(R.string.voice_state_speaking)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.surfaceContainerLowest,
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
                    )
                )
            ),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top back bar & Header
            Box(modifier = Modifier.fillMaxWidth()) {
                IconButton(
                    onClick = onOpenChatTab,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .minimumInteractiveComponentSize()
                        .testTag("voice_back_to_chat_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.voice_go_to_chat),
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Text(
                        text = "${uiState.selectedMode.label.uppercase()} VOICE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.voice_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            // Visualizer orb
            VoiceOrbVisualizer(
                phase = phase,
                rmsNormalized = uiState.voiceState.rmsNormalized,
                modifier = Modifier
                    .padding(vertical = 4.dp)
                    .size(210.dp)
            )

            // Primary voice action button
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LargeFloatingActionButton(
                    onClick = {
                        when (phase) {
                            VoiceEnginePhase.LISTENING,
                            VoiceEnginePhase.RECORDING -> onStopListening()
                            VoiceEnginePhase.THINKING -> onCancelGeneration()
                            VoiceEnginePhase.SPEAKING -> onStopSpeaking()
                            VoiceEnginePhase.IDLE -> {
                                if (hasAudioPermission) onStartListening() else onRequestAudioPermission()
                            }
                        }
                    },
                    shape = CircleShape,
                    containerColor = when (phase) {
                        VoiceEnginePhase.LISTENING,
                        VoiceEnginePhase.RECORDING -> MaterialTheme.colorScheme.error
                        VoiceEnginePhase.THINKING -> MaterialTheme.colorScheme.tertiary
                        VoiceEnginePhase.SPEAKING -> MaterialTheme.colorScheme.secondary
                        VoiceEnginePhase.IDLE -> MaterialTheme.colorScheme.primary
                    },
                    contentColor = when (phase) {
                        VoiceEnginePhase.LISTENING,
                        VoiceEnginePhase.RECORDING -> MaterialTheme.colorScheme.onError
                        VoiceEnginePhase.THINKING -> MaterialTheme.colorScheme.onTertiary
                        VoiceEnginePhase.SPEAKING -> MaterialTheme.colorScheme.onSecondary
                        VoiceEnginePhase.IDLE -> MaterialTheme.colorScheme.onPrimary
                    },
                    modifier = Modifier
                        .size(82.dp)
                        .testTag("voice_primary_action_button")
                ) {
                    Icon(
                        imageVector = when (phase) {
                            VoiceEnginePhase.LISTENING,
                            VoiceEnginePhase.RECORDING,
                            VoiceEnginePhase.THINKING,
                            VoiceEnginePhase.SPEAKING -> Icons.Filled.Stop
                            VoiceEnginePhase.IDLE -> Icons.Filled.Mic
                        },
                        contentDescription = when (phase) {
                            VoiceEnginePhase.LISTENING -> stringResource(R.string.voice_tap_to_stop)
                            VoiceEnginePhase.RECORDING -> stringResource(
                                R.string.voice_tap_to_send_recording,
                                uiState.voiceState.recordingDurationSec
                            )
                            VoiceEnginePhase.THINKING -> stringResource(R.string.voice_tap_to_cancel)
                            VoiceEnginePhase.SPEAKING -> stringResource(R.string.voice_tap_to_interrupt)
                            VoiceEnginePhase.IDLE -> if (uiState.voiceInputMode == VoiceInputMode.RECORD_AUDIO) {
                                stringResource(R.string.voice_tap_to_record)
                            } else {
                                stringResource(R.string.voice_tap_to_speak)
                            }
                        },
                        modifier = Modifier.size(34.dp)
                    )
                }

                Text(
                    text = when (phase) {
                        VoiceEnginePhase.LISTENING -> stringResource(R.string.voice_tap_to_stop)
                        VoiceEnginePhase.RECORDING -> stringResource(
                            R.string.voice_tap_to_send_recording,
                            uiState.voiceState.recordingDurationSec
                        )
                        VoiceEnginePhase.THINKING -> stringResource(R.string.voice_tap_to_cancel)
                        VoiceEnginePhase.SPEAKING -> stringResource(R.string.voice_tap_to_interrupt)
                        VoiceEnginePhase.IDLE -> if (uiState.voiceInputMode == VoiceInputMode.RECORD_AUDIO) {
                            stringResource(R.string.voice_tap_to_record)
                        } else {
                            stringResource(R.string.voice_tap_to_speak)
                        }
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (phase == VoiceEnginePhase.RECORDING) {
                    TextButton(
                        onClick = onCancelRecording,
                        modifier = Modifier.testTag("voice_cancel_recording_button")
                    ) {
                        Text(stringResource(R.string.voice_tap_to_cancel))
                    }
                }
            }

            // Voice input mode selector & fallback options
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
                contentPadding = PaddingValues(horizontal = 4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("voice_input_mode_row")
            ) {
                item {
                    FilterChip(
                        selected = uiState.voiceInputMode == VoiceInputMode.LIVE_SPEECH,
                        enabled = uiState.voiceState.isSpeechAvailable && phase == VoiceEnginePhase.IDLE,
                        onClick = { onSelectVoiceInputMode(VoiceInputMode.LIVE_SPEECH) },
                        label = {
                            Text(
                                text = stringResource(R.string.voice_mode_live_mic),
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        modifier = Modifier.testTag("voice_mode_live_chip")
                    )
                }
                item {
                    FilterChip(
                        selected = uiState.voiceInputMode == VoiceInputMode.RECORD_AUDIO,
                        enabled = phase == VoiceEnginePhase.IDLE,
                        onClick = { onSelectVoiceInputMode(VoiceInputMode.RECORD_AUDIO) },
                        label = {
                            Text(
                                text = stringResource(R.string.voice_mode_record_audio),
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        modifier = Modifier.testTag("voice_mode_record_chip")
                    )
                }
                item {
                    FilterChip(
                        selected = uiState.continuousVoiceEnabled,
                        onClick = onToggleContinuousVoice,
                        label = {
                            Text(
                                text = stringResource(R.string.voice_hands_free_label),
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        modifier = Modifier.testTag("voice_hands_free_chip")
                    )
                }
                if (uiState.voiceState.isSystemVoiceAvailable) {
                    item {
                        AssistChip(
                            onClick = onLaunchSystemVoice,
                            enabled = phase == VoiceEnginePhase.IDLE,
                            label = {
                                Text(
                                    text = stringResource(R.string.voice_mode_system_sheet),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            modifier = Modifier.testTag("voice_mode_system_chip")
                        )
                    }
                }
            }
            if (uiState.continuousVoiceEnabled) {
                Text(
                    text = stringResource(R.string.voice_hands_free_active),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    textAlign = TextAlign.Center
                )
            }

            // Permission / Availability / Error cards
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!hasAudioPermission) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    if (audioPermissionDenied) R.string.voice_permission_denied_settings
                                    else R.string.voice_permission_needed
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                textAlign = TextAlign.Center
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Button(
                                    onClick = onRequestAudioPermission,
                                    modifier = Modifier.testTag("grant_mic_permission_button")
                                ) {
                                    Icon(Icons.Filled.Mic, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.voice_grant_permission))
                                }
                                if (audioPermissionDenied) {
                                    FilledTonalButton(
                                        onClick = onOpenAppSettings,
                                        modifier = Modifier.testTag("open_app_settings_button")
                                    ) {
                                        Icon(Icons.Filled.Settings, contentDescription = null)
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(R.string.voice_open_settings))
                                    }
                                }
                            }
                        }
                    }
                } else if (!uiState.voiceState.isSpeechAvailable || uiState.voiceState.voiceFallbackSuggested) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.voice_recognizer_unavailable),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (uiState.voiceInputMode != VoiceInputMode.RECORD_AUDIO) {
                                    Button(
                                        onClick = { onSelectVoiceInputMode(VoiceInputMode.RECORD_AUDIO) },
                                        modifier = Modifier.testTag("voice_fallback_record_audio_button")
                                    ) {
                                        Icon(Icons.Filled.Mic, contentDescription = null)
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(R.string.voice_mode_record_audio))
                                    }
                                }
                                if (uiState.voiceState.isSystemVoiceAvailable) {
                                    FilledTonalButton(
                                        onClick = onLaunchSystemVoice,
                                        modifier = Modifier.testTag("voice_fallback_system_sheet_button")
                                    ) {
                                        Text(stringResource(R.string.voice_mode_system_sheet))
                                    }
                                } else {
                                    FilledTonalButton(
                                        onClick = onOpenChatTab,
                                        modifier = Modifier.testTag("voice_fallback_open_chat_button")
                                    ) {
                                        Icon(Icons.Filled.Forum, contentDescription = null)
                                        Spacer(Modifier.width(8.dp))
                                        Text(stringResource(R.string.voice_go_to_chat))
                                    }
                                }
                            }
                        }
                    }
                }

                uiState.errorMessage?.let { error ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = error,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            if (uiState.isAppCheckError) {
                                TextButton(
                                    onClick = onFixAppCheckClick,
                                    modifier = Modifier.testTag("voice_fix_app_check_button")
                                ) {
                                    Text(stringResource(R.string.fix_app_check_action))
                                }
                            }
                            if (uiState.lastFailedPrompt != null) {
                                TextButton(onClick = onRetryFailedPrompt) {
                                    Icon(
                                        imageVector = Icons.Filled.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.chat_retry))
                                }
                            } else if (!uiState.isAppCheckError) {
                                TextButton(onClick = onDismissError) {
                                    Text("OK")
                                }
                            }
                        }
                    }
                }

                // Live transcript & spoken answer card
                val activeUserText = uiState.voiceState.partialTranscript.ifBlank {
                    uiState.lastVoiceTranscript
                }
                if (activeUserText.isNotBlank() || uiState.lastVoiceReply.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (activeUserText.isNotBlank()) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = stringResource(R.string.voice_you_said).uppercase(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                    Text(
                                        text = activeUserText,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                            if (uiState.lastVoiceReply.isNotBlank()) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = stringResource(R.string.voice_voxa_said).uppercase(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        if (!uiState.isGenerating) {
                                            IconButton(
                                                onClick = onReplayLastReply,
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .testTag("voice_replay_button")
                                            ) {
                                                Icon(
                                                    imageVector = if (phase == VoiceEnginePhase.SPEAKING) {
                                                        Icons.Filled.Stop
                                                    } else {
                                                        Icons.Outlined.RecordVoiceOver
                                                    },
                                                    contentDescription = stringResource(R.string.voice_replay),
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = uiState.lastVoiceReply,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }

                // Quick tap-to-ask voice prompts (works even when device mic is unavailable)
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.voice_quick_prompts),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(QUICK_VOICE_PROMPTS) { prompt ->
                            AssistChip(
                                onClick = { onSendVoicePrompt(prompt) },
                                enabled = !uiState.isGenerating,
                                label = {
                                    Text(
                                        text = prompt,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.AutoAwesome,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                                ),
                                modifier = Modifier.testTag("voice_quick_prompt_chip")
                            )
                        }
                    }
                }

                // Inline Type-to-Voice bar so spoken Gemini replies always work on any device
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = typedVoicePrompt,
                        onValueChange = { typedVoicePrompt = it },
                        placeholder = {
                            Text(
                                text = stringResource(R.string.voice_type_placeholder),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(22.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                val text = typedVoicePrompt.trim()
                                if (text.isNotEmpty() && !uiState.isGenerating) {
                                    typedVoicePrompt = ""
                                    onSendVoicePrompt(text)
                                }
                            }
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("voice_text_input")
                    )
                    FilledIconButton(
                        onClick = {
                            val text = typedVoicePrompt.trim()
                            if (text.isNotEmpty() && !uiState.isGenerating) {
                                typedVoicePrompt = ""
                                onSendVoicePrompt(text)
                            }
                        },
                        enabled = typedVoicePrompt.isNotBlank() && !uiState.isGenerating,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("voice_text_send_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = stringResource(R.string.chat_send_cd)
                        )
                    }
                }

                // Speech speed controls
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Speed,
                        contentDescription = stringResource(R.string.voice_speed_label),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    listOf(0.85f to "0.85x", 1.0f to "1.0x", 1.25f to "1.25x").forEach { (rate, label) ->
                        FilterChip(
                            selected = kotlin.math.abs(uiState.speechRate - rate) < 0.05f,
                            onClick = { onUpdateSpeechRate(rate) },
                            label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .testTag("speech_rate_${label.replace(".", "_")}")
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}
