package com.example.ui.screens

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AiModelPreset
import com.example.model.AssistantMode
import com.example.model.ChatMessage
import com.example.model.CustomLlmConfig
import com.example.model.MessageRole
import com.example.model.isSafeHttpUrl
import com.example.ui.components.GeminiChatComposer
import com.example.ui.components.MarkdownMessageText
import com.example.viewmodel.VoiceInputMode
import com.example.viewmodel.VoxaUiState

private val FOLLOW_UP_REFINEMENTS = listOf(
    "Show as a data table",
    "Key facts & numbers",
    "Give step-by-step details",
    "Explain simpler"
)

@Composable
fun ChatScreen(
    uiState: VoxaUiState,
    fallbackUserName: String?,
    onOpenHistoryDrawer: () -> Unit,
    onSelectModelPreset: (AiModelPreset) -> Unit,
    onSelectMode: (AssistantMode) -> Unit,
    onInputChanged: (String) -> Unit,
    onPickPhotoClick: () -> Unit,
    onTakeCameraPhotoClick: () -> Unit = {},
    onPickFileClick: () -> Unit = {},
    onRemovePhotoClick: () -> Unit,
    onRemoveDocumentClick: () -> Unit = {},
    onSendClick: () -> Unit,
    onCancelGeneration: () -> Unit,
    onMicClick: () -> Unit,
    onStopMicClick: () -> Unit,
    onUseRecordAudioFallback: () -> Unit = {},
    onStarterClick: (String) -> Unit,
    onToggleAutoSpeak: () -> Unit,
    onToggleWebGrounding: () -> Unit = {},
    onExportMarkdown: () -> Unit = {},
    onEditAndResendMessage: (String, String) -> Unit = { _, _ -> },
    onNewChatClick: () -> Unit,
    onSpeakMessage: (ChatMessage) -> Unit,
    onRegenerateLast: () -> Unit,
    onRememberMessage: (String) -> Unit,
    onNotifyCopied: () -> Unit,
    onRetryClick: () -> Unit,
    onFixAppCheckClick: () -> Unit = {},
    onDismissError: () -> Unit,
    onDismissNotice: () -> Unit,
    onOpenVoiceStudio: () -> Unit,
    onOpenProfileTab: () -> Unit,
    onOpenLlmStudio: () -> Unit,
    onSelectCustomLlm: (CustomLlmConfig) -> Unit,
    onClearCustomLlm: () -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    var editingUserMessage by remember { mutableStateOf<ChatMessage?>(null) }

    val preferredName = uiState.userProfile?.preferredDisplayName(
        fallback = fallbackUserName?.split(" ")?.firstOrNull().orEmpty().ifBlank { "there" }
    ) ?: fallbackUserName?.split(" ")?.firstOrNull().orEmpty().ifBlank { "there" }

    val profileCompletion = uiState.userProfile?.completionPercent() ?: 0
    val activeCustomLlm = uiState.activeCustomLlm

    LaunchedEffect(uiState.messages.size, uiState.messages.lastOrNull()?.content?.length) {
        if (uiState.messages.isNotEmpty()) {
            listState.animateScrollToItem(uiState.messages.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .widthIn(max = 780.dp)
    ) {
        GeminiTopBar(
            selectedPreset = uiState.selectedModelPreset,
            activeCustomLlm = activeCustomLlm,
            customLlms = uiState.customLlms,
            autoSpeakEnabled = uiState.autoSpeakReplies,
            hasMessages = uiState.messages.isNotEmpty(),
            savedChatCount = uiState.conversations.size,
            onOpenDrawer = onOpenHistoryDrawer,
            onSelectModelPreset = onSelectModelPreset,
            onSelectCustomLlm = onSelectCustomLlm,
            onOpenLlmStudio = onOpenLlmStudio,
            onToggleAutoSpeak = onToggleAutoSpeak,
            onExportMarkdown = onExportMarkdown,
            onNewChatClick = onNewChatClick
        )

        if (activeCustomLlm != null) {
            ActiveCustomLlmStrip(
                llm = activeCustomLlm,
                onManageClick = onOpenLlmStudio,
                onClearClick = onClearCustomLlm
            )
        } else {
            ModeSelectorRow(
                selectedMode = uiState.selectedMode,
                webGroundingEnabled = uiState.webGroundingEnabled,
                onToggleWebGrounding = onToggleWebGrounding,
                onSelectMode = onSelectMode
            )
        }

        AnimatedVisibility(
            visible = uiState.errorMessage != null,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            uiState.errorMessage?.let { error ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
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
                                modifier = Modifier.testTag("chat_fix_app_check_button")
                            ) {
                                Text(stringResource(R.string.fix_app_check_action))
                            }
                        }
                        if (uiState.lastFailedPrompt != null) {
                            TextButton(
                                onClick = onRetryClick,
                                modifier = Modifier.testTag("retry_prompt_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.chat_retry))
                            }
                        } else if (uiState.voiceState.voiceFallbackSuggested &&
                            uiState.voiceInputMode != VoiceInputMode.RECORD_AUDIO
                        ) {
                            TextButton(
                                onClick = onUseRecordAudioFallback,
                                modifier = Modifier.testTag("chat_record_audio_fallback_button")
                            ) {
                                Text(stringResource(R.string.voice_mode_record_audio))
                            }
                        } else if (!uiState.isAppCheckError) {
                            TextButton(onClick = onDismissError) {
                                Text("OK")
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = uiState.statusNotice != null,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            uiState.statusNotice?.let { notice ->
                Surface(
                    onClick = onDismissNotice,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = notice,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when {
                uiState.isLoadingConversation -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(strokeWidth = 2.5.dp)
                            Text(
                                text = stringResource(R.string.chat_loading_history),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                uiState.messages.isEmpty() -> {
                    GeminiWelcomeCanvas(
                        preferredName = preferredName,
                        profileCompletion = profileCompletion,
                        memoryCount = uiState.memories.size,
                        mode = uiState.selectedMode,
                        activeCustomLlm = activeCustomLlm,
                        onPickPhoto = onPickPhotoClick,
                        onStarterClick = onStarterClick,
                        onOpenVoiceStudio = onOpenVoiceStudio,
                        onOpenProfileTab = onOpenProfileTab,
                        onOpenLlmStudio = onOpenLlmStudio
                    )
                }

                else -> {
                    val lastAssistantIndex = uiState.messages.indexOfLast {
                        it.role == MessageRole.ASSISTANT
                    }
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        itemsIndexed(uiState.messages, key = { _, msg -> msg.id }) { index, message ->
                            val isSpeakingThis = uiState.voiceState.isSpeaking &&
                                uiState.voiceState.speakingMessageId == message.id
                            val isLatestAssistant = index == lastAssistantIndex
                            GeminiMessageRow(
                                message = message,
                                assistantDisplayName = activeCustomLlm?.name ?: "Voxa",
                                isSpeaking = isSpeakingThis,
                                showRegenerate = isLatestAssistant && !uiState.isGenerating,
                                canEditUserMessage = !uiState.isGenerating,
                                onEditUserMessage = { editingUserMessage = message },
                                onOpenCitation = { url ->
                                    if (isSafeHttpUrl(url)) {
                                        try {
                                            uriHandler.openUri(url)
                                        } catch (_: Exception) {
                                        }
                                    }
                                },
                                onCopy = {
                                    clipboardManager.setText(AnnotatedString(message.content))
                                    onNotifyCopied()
                                },
                                onCodeCopied = onNotifyCopied,
                                onShare = {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, message.content)
                                    }
                                    context.startActivity(
                                        Intent.createChooser(shareIntent, "Share Voxa response")
                                    )
                                },
                                onRemember = { onRememberMessage(message.content) },
                                onRegenerate = onRegenerateLast,
                                onToggleSpeak = { onSpeakMessage(message) }
                            )
                        }

                        // Smart follow-up chips right below the latest completed assistant turn
                        val lastMsg = uiState.messages.lastOrNull()
                        if (!uiState.isGenerating &&
                            lastMsg?.role == MessageRole.ASSISTANT &&
                            !lastMsg.isStreaming &&
                            lastMsg.content.isNotBlank()
                        ) {
                            item(key = "follow_up_chips") {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    contentPadding = PaddingValues(top = 2.dp, bottom = 6.dp)
                                ) {
                                    items(FOLLOW_UP_REFINEMENTS) { chipPrompt ->
                                        AssistChip(
                                            onClick = { onStarterClick(chipPrompt) },
                                            label = {
                                                Text(
                                                    text = chipPrompt,
                                                    style = MaterialTheme.typography.labelMedium
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Filled.AutoAwesome,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            },
                                            colors = AssistChipDefaults.assistChipColors(
                                                containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                                            ),
                                            modifier = Modifier.testTag("follow_up_chip")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        val isVoiceCapturing = uiState.voiceState.isListening || uiState.voiceState.isRecordingAudio
        AnimatedVisibility(visible = isVoiceCapturing) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.GraphicEq,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = if (uiState.voiceState.isRecordingAudio) {
                            "Recording voice audio (${uiState.voiceState.recordingDurationSec}s)… Tap stop to send"
                        } else {
                            uiState.voiceState.partialTranscript.ifBlank {
                                stringResource(R.string.chat_listening_placeholder)
                            }
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        GeminiChatComposer(
            text = uiState.inputText,
            attachedImage = uiState.attachedImage,
            attachedDocument = uiState.attachedDocument,
            isGenerating = uiState.isGenerating,
            isListening = isVoiceCapturing,
            onTextChanged = onInputChanged,
            onPickPhotoClick = onPickPhotoClick,
            onTakeCameraPhotoClick = onTakeCameraPhotoClick,
            onPickFileClick = onPickFileClick,
            onRemovePhotoClick = onRemovePhotoClick,
            onRemoveDocumentClick = onRemoveDocumentClick,
            onMicClick = onMicClick,
            onStopMicClick = onStopMicClick,
            onSendClick = onSendClick,
            onCancelGeneration = onCancelGeneration,
            onOpenVoiceLive = onOpenVoiceStudio
        )
    }

    editingUserMessage?.let { target ->
        var editedText by remember(target.id) { mutableStateOf(target.content) }
        AlertDialog(
            onDismissRequest = { editingUserMessage = null },
            title = { Text(stringResource(R.string.chat_edit_dialog_title)) },
            text = {
                OutlinedTextField(
                    value = editedText,
                    onValueChange = { editedText = it },
                    minLines = 2,
                    maxLines = 6,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_message_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleaned = editedText.trim()
                        if (cleaned.isNotEmpty()) {
                            onEditAndResendMessage(target.id, cleaned)
                        }
                        editingUserMessage = null
                    },
                    enabled = editedText.isNotBlank(),
                    modifier = Modifier.testTag("confirm_edit_resend_button")
                ) {
                    Text(stringResource(R.string.chat_edit_resend_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { editingUserMessage = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun GeminiTopBar(
    selectedPreset: AiModelPreset,
    activeCustomLlm: CustomLlmConfig?,
    customLlms: List<CustomLlmConfig>,
    autoSpeakEnabled: Boolean,
    hasMessages: Boolean,
    savedChatCount: Int,
    onOpenDrawer: () -> Unit,
    onSelectModelPreset: (AiModelPreset) -> Unit,
    onSelectCustomLlm: (CustomLlmConfig) -> Unit,
    onOpenLlmStudio: () -> Unit,
    onToggleAutoSpeak: () -> Unit,
    onExportMarkdown: () -> Unit,
    onNewChatClick: () -> Unit
) {
    var showModelMenu by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(
            onClick = onOpenDrawer,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("open_history_drawer_button")
        ) {
            Icon(
                imageVector = Icons.Filled.Menu,
                contentDescription = stringResource(R.string.chat_open_history_cd),
                tint = MaterialTheme.colorScheme.onBackground
            )
        }

        Box {
            Surface(
                onClick = { showModelMenu = true },
                shape = RoundedCornerShape(22.dp),
                color = if (activeCustomLlm != null) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLowest
                },
                border = BorderStroke(
                    1.dp,
                    if (activeCustomLlm != null) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)
                ),
                modifier = Modifier.testTag("model_selector_pill")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (activeCustomLlm != null) {
                        Icon(
                            imageVector = Icons.Filled.Psychology,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        Image(
                            painter = painterResource(id = R.drawable.img_light_avatar_1796706534131),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                        )
                    }
                    Text(
                        text = activeCustomLlm?.name ?: selectedPreset.label,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 165.dp)
                    )
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.chat_select_model_cd),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            DropdownMenu(
                expanded = showModelMenu,
                onDismissRequest = { showModelMenu = false }
            ) {
                AiModelPreset.entries.forEach { preset ->
                    val isSelected = activeCustomLlm == null && preset == selectedPreset
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = preset.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        trailingIcon = {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        },
                        onClick = {
                            showModelMenu = false
                            onSelectModelPreset(preset)
                        },
                        modifier = Modifier.testTag("model_preset_${preset.id}")
                    )
                }

                if (customLlms.isNotEmpty()) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    customLlms.forEach { llm ->
                        val isSelected = activeCustomLlm?.id == llm.id
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Psychology,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            text = {
                                Column {
                                    Text(
                                        text = llm.name,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = llm.resolvedOutputStyle().label,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            trailingIcon = {
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            },
                            onClick = {
                                showModelMenu = false
                                onSelectCustomLlm(llm)
                            }
                        )
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                DropdownMenuItem(
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    },
                    text = {
                        Text(
                            text = stringResource(R.string.chat_quick_create_llm),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    },
                    onClick = {
                        showModelMenu = false
                        onOpenLlmStudio()
                    },
                    modifier = Modifier.testTag("menu_create_new_llm")
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onToggleAutoSpeak,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("auto_speak_toggle_button")
            ) {
                Icon(
                    imageVector = if (autoSpeakEnabled) {
                        Icons.AutoMirrored.Filled.VolumeUp
                    } else {
                        Icons.AutoMirrored.Filled.VolumeOff
                    },
                    contentDescription = stringResource(
                        if (autoSpeakEnabled) R.string.chat_auto_speak_on else R.string.chat_auto_speak_off
                    ),
                    tint = if (autoSpeakEnabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
            if (hasMessages || savedChatCount > 0) {
                Box {
                    IconButton(
                        onClick = { showOverflowMenu = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("chat_overflow_menu_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.chat_more_options_cd),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false }
                    ) {
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(Icons.Filled.AddComment, contentDescription = null)
                            },
                            text = { Text(stringResource(R.string.chat_new_session)) },
                            onClick = {
                                showOverflowMenu = false
                                onNewChatClick()
                            },
                            modifier = Modifier.testTag("new_chat_button")
                        )
                        if (hasMessages) {
                            DropdownMenuItem(
                                leadingIcon = {
                                    Icon(Icons.Outlined.Download, contentDescription = null)
                                },
                                text = { Text(stringResource(R.string.chat_export_markdown)) },
                                onClick = {
                                    showOverflowMenu = false
                                    onExportMarkdown()
                                },
                                modifier = Modifier.testTag("export_markdown_button")
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveCustomLlmStrip(
    llm: CustomLlmConfig,
    onManageClick: () -> Unit,
    onClearClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Psychology,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Custom LLM • ${llm.resolvedOutputStyle().label}${if (llm.hasKnowledgeData()) " • Knowledge active" else ""}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(onClick = onManageClick) {
                Text("Studio")
            }
            IconButton(
                onClick = onClearClick,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("clear_custom_llm_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Switch back to default Voxa",
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun ModeSelectorRow(
    selectedMode: AssistantMode,
    webGroundingEnabled: Boolean,
    onToggleWebGrounding: () -> Unit,
    onSelectMode: (AssistantMode) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        item(key = "web_grounding_toggle") {
            FilterChip(
                selected = webGroundingEnabled,
                onClick = onToggleWebGrounding,
                label = {
                    Text(
                        text = stringResource(R.string.chat_web_grounding),
                        style = MaterialTheme.typography.labelLarge
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Language,
                        contentDescription = stringResource(
                            if (webGroundingEnabled) R.string.chat_web_grounding_on_cd
                            else R.string.chat_web_grounding_off_cd
                        ),
                        modifier = Modifier.size(17.dp)
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer
                ),
                modifier = Modifier.testTag("web_grounding_chip")
            )
        }
        items(AssistantMode.entries, key = { it.id }) { mode ->
            val selected = mode == selectedMode
            FilterChip(
                selected = selected,
                onClick = { onSelectMode(mode) },
                label = {
                    Text(
                        text = mode.label,
                        style = MaterialTheme.typography.labelLarge
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = modeIcon(mode),
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                modifier = Modifier.testTag("mode_chip_${mode.id}")
            )
        }
    }
}

@Composable
private fun GeminiWelcomeCanvas(
    preferredName: String,
    profileCompletion: Int,
    memoryCount: Int,
    mode: AssistantMode,
    activeCustomLlm: CustomLlmConfig?,
    onPickPhoto: () -> Unit,
    onStarterClick: (String) -> Unit,
    onOpenVoiceStudio: () -> Unit,
    onOpenProfileTab: () -> Unit,
    onOpenLlmStudio: () -> Unit
) {
    val greetingBrush = Brush.linearGradient(
        colors = listOf(
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.secondary,
            MaterialTheme.colorScheme.tertiary
        )
    )

    val prompts = remember(activeCustomLlm, mode) {
        if (activeCustomLlm != null && activeCustomLlm.starterPrompts.isNotEmpty()) {
            activeCustomLlm.starterPrompts
        } else if (activeCustomLlm != null) {
            listOf(
                "Give me a structured data table overview of your specialty",
                "What facts are stored in your custom knowledge data?",
                "Walk me through your top 5 recommendations step-by-step"
            )
        } else {
            mode.starterPrompts
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(top = 8.dp, bottom = 6.dp)
            ) {
                Text(
                    text = activeCustomLlm?.name ?: "Hello, $preferredName",
                    style = MaterialTheme.typography.headlineLarge.merge(
                        TextStyle(brush = greetingBrush)
                    )
                )
                Text(
                    text = activeCustomLlm?.tagline?.ifBlank { null }
                        ?: stringResource(R.string.chat_gemini_prompt_subhead),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Quick capability pills (Create New LLM, Photo analysis, Voice Live, Personal Profile)
        item {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                item {
                    QuickActionPill(
                        icon = Icons.Filled.Psychology,
                        label = stringResource(R.string.chat_quick_create_llm),
                        accentTint = MaterialTheme.colorScheme.primary,
                        onClick = onOpenLlmStudio,
                        tag = "welcome_create_llm_pill"
                    )
                }
                item {
                    QuickActionPill(
                        icon = Icons.Outlined.AddPhotoAlternate,
                        label = stringResource(R.string.chat_quick_analyze_photo),
                        accentTint = MaterialTheme.colorScheme.secondary,
                        onClick = onPickPhoto,
                        tag = "welcome_photo_pill"
                    )
                }
                item {
                    QuickActionPill(
                        icon = Icons.Filled.GraphicEq,
                        label = stringResource(R.string.chat_quick_voice_live),
                        accentTint = MaterialTheme.colorScheme.tertiary,
                        onClick = onOpenVoiceStudio,
                        tag = "welcome_start_voice_button"
                    )
                }
                item {
                    QuickActionPill(
                        icon = Icons.Filled.Person,
                        label = if (profileCompletion > 0 || memoryCount > 0) {
                            "My Details ($memoryCount)"
                        } else {
                            "Add My Details"
                        },
                        accentTint = MaterialTheme.colorScheme.primary,
                        onClick = onOpenProfileTab,
                        tag = "welcome_open_profile_button"
                    )
                }
            }
        }

        item {
            Text(
                text = if (activeCustomLlm != null) {
                    "ASK ${activeCustomLlm.name.uppercase()}"
                } else {
                    "SUGGESTED FOR ${mode.label.uppercase()}"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp, start = 2.dp)
            )
        }

        items(prompts) { prompt ->
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .clickable { onStarterClick(prompt) }
                    .testTag("starter_prompt_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = if (activeCustomLlm != null) Icons.Filled.Psychology else modeIcon(mode),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = prompt,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickActionPill(
    icon: ImageVector,
    label: String,
    accentTint: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
    tag: String
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accentTint,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun GeminiMessageRow(
    message: ChatMessage,
    assistantDisplayName: String,
    isSpeaking: Boolean,
    showRegenerate: Boolean,
    canEditUserMessage: Boolean,
    onEditUserMessage: () -> Unit,
    onOpenCitation: (String) -> Unit,
    onCopy: () -> Unit,
    onCodeCopied: () -> Unit,
    onShare: () -> Unit,
    onRemember: () -> Unit,
    onRegenerate: () -> Unit,
    onToggleSpeak: () -> Unit
) {
    val isUser = message.role == MessageRole.USER

    if (isUser) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            message.attachedImage?.let { bmp ->
                val imgBitmap = remember(bmp) { bmp.asImageBitmap() }
                Image(
                    bitmap = imgBitmap,
                    contentDescription = stringResource(R.string.chat_attached_photo_cd),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(160.dp)
                        .clip(RoundedCornerShape(18.dp))
                )
            }
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.End
            ) {
                if (canEditUserMessage) {
                    IconButton(
                        onClick = onEditUserMessage,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("edit_user_message_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = stringResource(R.string.chat_edit_message),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(
                        topStart = 22.dp,
                        topEnd = 6.dp,
                        bottomStart = 22.dp,
                        bottomEnd = 22.dp
                    ),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.widthIn(max = 300.dp)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        if (message.isVoiceOrigin || message.hasAudioAttachment ||
                            message.hasFileAttachment ||
                            (message.hasImageAttachment && message.attachedImage == null)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(bottom = 4.dp)
                            ) {
                                if (message.isVoiceOrigin || message.hasAudioAttachment) {
                                    Icon(
                                        imageVector = if (message.hasAudioAttachment) {
                                            Icons.Filled.GraphicEq
                                        } else {
                                            Icons.Filled.Mic
                                        },
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = if (message.hasAudioAttachment) "AUDIO" else "VOICE",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                if (message.hasImageAttachment && message.attachedImage == null) {
                                    Icon(
                                        imageVector = Icons.Outlined.AddPhotoAlternate,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = "PHOTO",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                                if (message.hasFileAttachment && !message.attachmentName.isNullOrBlank()) {
                                    Icon(
                                        imageVector = Icons.Filled.Description,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = message.attachmentName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        Text(
                            text = message.content,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }
    } else {
        // Spacious Google Gemini-style full-width AI response
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_light_avatar_1796706534131),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                )
                Text(
                    text = assistantDisplayName,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                if (message.isStreaming) {
                    Spacer(Modifier.width(4.dp))
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            if (message.content.isBlank() && message.isStreaming) {
                Text(
                    text = stringResource(R.string.chat_thinking),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 32.dp)
                )
            } else {
                MarkdownMessageText(
                    markdown = message.content,
                    textColor = MaterialTheme.colorScheme.onSurface,
                    onCodeCopied = onCodeCopied,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp)
                )
            }

            if (message.citations.isNotEmpty()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp)
                ) {
                    Text(
                        text = stringResource(R.string.chat_sources_label).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(message.citations, key = { it.uri }) { citation ->
                            AssistChip(
                                onClick = { onOpenCitation(citation.uri) },
                                label = {
                                    Text(
                                        text = citation.title.ifBlank { citation.uri },
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 180.dp)
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.OpenInNew,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                },
                                modifier = Modifier.testTag("citation_source_chip")
                            )
                        }
                    }
                }
            }

            if (!message.isStreaming && message.content.isNotBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Start,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onToggleSpeak,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("speak_message_button")
                    ) {
                        Icon(
                            imageVector = if (isSpeaking) Icons.Filled.Stop else Icons.Outlined.RecordVoiceOver,
                            contentDescription = stringResource(
                                if (isSpeaking) R.string.chat_stop_speaking else R.string.chat_speak
                            ),
                            tint = if (isSpeaking) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    if (showRegenerate) {
                        IconButton(
                            onClick = onRegenerate,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("regenerate_message_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = stringResource(R.string.chat_regenerate),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = onCopy,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("copy_message_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = stringResource(R.string.chat_copy),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onShare,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("share_message_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Share,
                            contentDescription = stringResource(R.string.chat_share),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onRemember,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("remember_message_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.BookmarkAdd,
                            contentDescription = stringResource(R.string.chat_remember),
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun modeIcon(mode: AssistantMode): ImageVector = when (mode) {
    AssistantMode.PERSONAL -> Icons.Filled.AutoAwesome
    AssistantMode.TECH_MENTOR -> Icons.Filled.Code
    AssistantMode.CAREER_STUDY -> Icons.Filled.School
    AssistantMode.PLANNER -> Icons.Filled.CalendarMonth
    AssistantMode.WRITER -> Icons.Filled.EditNote
    AssistantMode.WELLNESS -> Icons.Filled.SelfImprovement
}
