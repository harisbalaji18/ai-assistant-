package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.VoiceEnginePhase
import com.example.ui.components.VoiceOrbVisualizer
import com.example.viewmodel.VoxaUiState

@Composable
fun VoiceModeScreen(
    uiState: VoxaUiState,
    hasAudioPermission: Boolean,
    onRequestAudioPermission: () -> Unit,
    onStartListening: () -> Unit,
    onStopListening: () -> Unit,
    onStopSpeaking: () -> Unit,
    onUpdateSpeechRate: (Float) -> Unit,
    onOpenChatTab: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val phase = uiState.voicePhase
    val statusText = when (phase) {
        VoiceEnginePhase.IDLE -> stringResource(R.string.voice_state_idle)
        VoiceEnginePhase.LISTENING -> stringResource(R.string.voice_state_listening)
        VoiceEnginePhase.THINKING -> stringResource(R.string.voice_state_thinking)
        VoiceEnginePhase.SPEAKING -> stringResource(R.string.voice_state_speaking)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.surfaceContainerLow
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
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Header
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = "${uiState.selectedMode.label.uppercase()} VOICE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.voice_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            // Visualizer orb
            VoiceOrbVisualizer(
                phase = phase,
                rmsNormalized = uiState.voiceState.rmsNormalized,
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .size(230.dp)
            )

            // Live captions card
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!hasAudioPermission) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.voice_permission_needed),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = onRequestAudioPermission,
                                modifier = Modifier.testTag("grant_mic_permission_button")
                            ) {
                                Icon(Icons.Filled.Mic, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.voice_grant_permission))
                            }
                        }
                    }
                } else if (!uiState.voiceState.isSpeechAvailable) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.voice_recognizer_unavailable),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center
                            )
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

                uiState.errorMessage?.let { error ->
                    Surface(
                        onClick = onDismissError,
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                val activeUserText = uiState.voiceState.partialTranscript.ifBlank {
                    uiState.lastVoiceTranscript
                }
                if (activeUserText.isNotBlank() || uiState.lastVoiceReply.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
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
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = stringResource(R.string.voice_voxa_said).uppercase(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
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

                // Speech speed controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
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

            Spacer(Modifier.height(14.dp))

            // Primary voice action button
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                LargeFloatingActionButton(
                    onClick = {
                        when (phase) {
                            VoiceEnginePhase.LISTENING -> onStopListening()
                            VoiceEnginePhase.SPEAKING -> onStopSpeaking()
                            VoiceEnginePhase.THINKING -> Unit
                            VoiceEnginePhase.IDLE -> {
                                if (hasAudioPermission) onStartListening() else onRequestAudioPermission()
                            }
                        }
                    },
                    shape = CircleShape,
                    containerColor = when (phase) {
                        VoiceEnginePhase.LISTENING -> MaterialTheme.colorScheme.error
                        VoiceEnginePhase.SPEAKING -> MaterialTheme.colorScheme.secondary
                        else -> MaterialTheme.colorScheme.primary
                    },
                    contentColor = when (phase) {
                        VoiceEnginePhase.LISTENING -> MaterialTheme.colorScheme.onError
                        VoiceEnginePhase.SPEAKING -> MaterialTheme.colorScheme.onSecondary
                        else -> MaterialTheme.colorScheme.onPrimary
                    },
                    modifier = Modifier
                        .size(84.dp)
                        .testTag("voice_primary_action_button")
                ) {
                    Icon(
                        imageVector = when (phase) {
                            VoiceEnginePhase.LISTENING,
                            VoiceEnginePhase.SPEAKING -> Icons.Filled.Stop
                            else -> Icons.Filled.Mic
                        },
                        contentDescription = when (phase) {
                            VoiceEnginePhase.LISTENING -> stringResource(R.string.voice_tap_to_stop)
                            VoiceEnginePhase.SPEAKING -> stringResource(R.string.voice_tap_to_interrupt)
                            else -> stringResource(R.string.voice_tap_to_speak)
                        },
                        modifier = Modifier.size(36.dp)
                    )
                }

                Text(
                    text = when (phase) {
                        VoiceEnginePhase.LISTENING -> stringResource(R.string.voice_tap_to_stop)
                        VoiceEnginePhase.SPEAKING -> stringResource(R.string.voice_tap_to_interrupt)
                        VoiceEnginePhase.THINKING -> stringResource(R.string.chat_thinking)
                        VoiceEnginePhase.IDLE -> stringResource(R.string.voice_tap_to_speak)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
