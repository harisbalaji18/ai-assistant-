package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.CommunicationStyle
import com.example.model.MemoryCategory
import com.example.model.PersonalMemory
import com.example.model.UserProfile
import com.example.ui.theme.ThemeMode
import com.example.viewmodel.CloudDataState
import com.example.viewmodel.VoxaUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileScreen(
    uiState: VoxaUiState,
    userEmail: String?,
    defaultDisplayName: String?,
    onBackToChat: () -> Unit,
    onSaveProfile: (UserProfile) -> Unit,
    onAddMemory: (String, String, MemoryCategory, Boolean) -> Unit,
    onUpdateMemory: (String, String, String, MemoryCategory, Boolean) -> Unit,
    onTogglePinMemory: (PersonalMemory) -> Unit,
    onDeleteMemory: (String) -> Unit,
    onTestPersonalKnowledge: (UserProfile) -> Unit,
    onSelectThemeMode: (ThemeMode) -> Unit = {},
    onToggleAutoExtractMemories: () -> Unit = {},
    onToggleWebGrounding: () -> Unit = {},
    onToggleContinuousVoice: () -> Unit = {},
    onOpenAppCheckSetup: () -> Unit = {},
    onSignOut: () -> Unit,
    onDismissNotice: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cloudProfile = uiState.userProfile
    val accountKey = uiState.authAccount.uid
    var hasUnsavedEdits by remember(accountKey) { mutableStateOf(false) }

    var fullName by remember(accountKey) { mutableStateOf(defaultDisplayName.orEmpty()) }
    var nickname by remember(accountKey) { mutableStateOf("") }
    var roleTitle by remember(accountKey) { mutableStateOf("") }
    var location by remember(accountKey) { mutableStateOf("") }
    var languages by remember(accountKey) { mutableStateOf("") }
    var skills by remember(accountKey) { mutableStateOf("") }
    var learningGoals by remember(accountKey) { mutableStateOf("") }
    var dailyRoutine by remember(accountKey) { mutableStateOf("") }
    var interests by remember(accountKey) { mutableStateOf("") }
    var communicationStyle by remember(accountKey) { mutableStateOf(CommunicationStyle.BALANCED) }
    var bioNotes by remember(accountKey) { mutableStateOf("") }

    var showMemoryDialog by remember { mutableStateOf(false) }
    var editingMemory by remember { mutableStateOf<PersonalMemory?>(null) }
    var selectedMemoryFilter by remember { mutableStateOf<MemoryCategory?>(null) }

    LaunchedEffect(accountKey, cloudProfile) {
        if (cloudProfile != null && !hasUnsavedEdits) {
            fullName = cloudProfile.fullName
            nickname = cloudProfile.nickname
            roleTitle = cloudProfile.roleTitle
            location = cloudProfile.location
            languages = cloudProfile.languages
            skills = cloudProfile.skills
            learningGoals = cloudProfile.learningGoals
            dailyRoutine = cloudProfile.dailyRoutine
            interests = cloudProfile.interests
            communicationStyle = CommunicationStyle.fromWireName(cloudProfile.communicationStyle)
            bioNotes = cloudProfile.bioNotes
        }
    }

    val draftProfile = UserProfile(
        fullName = fullName,
        nickname = nickname,
        roleTitle = roleTitle,
        location = location,
        languages = languages,
        skills = skills,
        learningGoals = learningGoals,
        dailyRoutine = dailyRoutine,
        interests = interests,
        communicationStyle = communicationStyle.name,
        bioNotes = bioNotes
    )
    val completion = draftProfile.completionPercent()

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
        ) {
            // Top header with Back to Chat & Sign-in/out
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(
                        onClick = onBackToChat,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("profile_back_to_chat_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.voice_go_to_chat),
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.profile_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = userEmail ?: stringResource(R.string.profile_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(
                        onClick = onSignOut,
                        modifier = Modifier.testTag("sign_out_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.profile_sign_out))
                    }
                }
            }

            // Completeness & Quick AI Test Card
            item {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Voxa Personalization",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "$completion% complete • ${uiState.memories.size} memories",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        LinearProgressIndicator(
                            progress = { completion / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerLowest
                        )
                        Text(
                            text = "Everything you save below syncs privately to your account and guides Voxa's text & voice answers automatically.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        FilledTonalButton(
                            onClick = {
                                hasUnsavedEdits = false
                                onTestPersonalKnowledge(draftProfile)
                            },
                            enabled = !uiState.isSavingProfile,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("test_personal_knowledge_button")
                        ) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.profile_test_ai))
                        }
                    }
                }
            }

            // Status / Error banners
            item {
                AnimatedVisibility(visible = uiState.statusNotice != null) {
                    uiState.statusNotice?.let { notice ->
                        Surface(
                            onClick = onDismissNotice,
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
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
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                    }
                }
            }

            uiState.errorMessage?.let { errMsg ->
                item {
                    Surface(
                        onClick = onDismissError,
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = errMsg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            if (uiState.profileState is CloudDataState.Error) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = uiState.profileState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            // Section 1: Identity & Background
            item {
                ProfileSectionCard(title = "Identity & Background") {
                    ProfileInputField(
                        value = fullName,
                        onValueChange = { fullName = it.take(100); hasUnsavedEdits = true },
                        label = "Full Name",
                        placeholder = "e.g. Haris Mayan",
                        tag = "profile_full_name_input"
                    )
                    ProfileInputField(
                        value = nickname,
                        onValueChange = { nickname = it.take(50); hasUnsavedEdits = true },
                        label = "Preferred Nickname",
                        placeholder = "What should Voxa call you?",
                        tag = "profile_nickname_input"
                    )
                    ProfileInputField(
                        value = roleTitle,
                        onValueChange = { roleTitle = it.take(120); hasUnsavedEdits = true },
                        label = "Role / Occupation / Study",
                        placeholder = "e.g. Mobile Developer, CS Student, Founder",
                        tag = "profile_role_input"
                    )
                    ProfileInputField(
                        value = location,
                        onValueChange = { location = it.take(100); hasUnsavedEdits = true },
                        label = "City & Timezone",
                        placeholder = "e.g. Chennai, India (IST)",
                        tag = "profile_location_input"
                    )
                    ProfileInputField(
                        value = languages,
                        onValueChange = { languages = it.take(120); hasUnsavedEdits = true },
                        label = "Languages Spoken",
                        placeholder = "e.g. English, Tamil, Hindi",
                        tag = "profile_languages_input"
                    )
                }
            }

            // Section 2: Skills, Goals & Daily Routine
            item {
                ProfileSectionCard(title = "Skills, Goals & Daily Routine") {
                    ProfileInputField(
                        value = skills,
                        onValueChange = { skills = it.take(500); hasUnsavedEdits = true },
                        label = "Current Skills & Tools",
                        placeholder = "e.g. Kotlin, Jetpack Compose, Python, Git",
                        singleLine = false,
                        tag = "profile_skills_input"
                    )
                    ProfileInputField(
                        value = learningGoals,
                        onValueChange = { learningGoals = it.take(500); hasUnsavedEdits = true },
                        label = "Active Learning & Career Goals",
                        placeholder = "e.g. Master AI agents, ship my voice assistant app",
                        singleLine = false,
                        tag = "profile_goals_input"
                    )
                    ProfileInputField(
                        value = dailyRoutine,
                        onValueChange = { dailyRoutine = it.take(500); hasUnsavedEdits = true },
                        label = "Daily Routine & Peak Focus Hours",
                        placeholder = "e.g. Wake 7 AM, deep coding 9 AM-12 PM, workout 6 PM",
                        singleLine = false,
                        tag = "profile_routine_input"
                    )
                    ProfileInputField(
                        value = interests,
                        onValueChange = { interests = it.take(400); hasUnsavedEdits = true },
                        label = "Interests & Hobbies",
                        placeholder = "e.g. Startups, cricket, music, photography",
                        singleLine = false,
                        tag = "profile_interests_input"
                    )
                }
            }

            // Section 3: Communication Style & Extra Personal Notes
            item {
                ProfileSectionCard(title = "Assistant Style & Personal Context") {
                    Text(
                        text = "How should Voxa reply to you?",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CommunicationStyle.entries.forEach { style ->
                            FilterChip(
                                selected = communicationStyle == style,
                                onClick = { communicationStyle = style; hasUnsavedEdits = true },
                                label = { Text(style.label) },
                                modifier = Modifier.testTag("style_chip_${style.name.lowercase()}")
                            )
                        }
                    }
                    ProfileInputField(
                        value = bioNotes,
                        onValueChange = { bioNotes = it.take(1000); hasUnsavedEdits = true },
                        label = "Extra Personal Details (Diet, Health, Preferences)",
                        placeholder = "Anything else you want Voxa to keep in mind…",
                        singleLine = false,
                        minLines = 3,
                        tag = "profile_bio_notes_input"
                    )

                    Button(
                        onClick = {
                            hasUnsavedEdits = false
                            onSaveProfile(draftProfile)
                        },
                        enabled = !uiState.isSavingProfile,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("save_profile_button")
                    ) {
                        if (uiState.isSavingProfile) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.profile_saving))
                        } else {
                            Text(stringResource(R.string.profile_save))
                        }
                    }
                }
            }

            // Section 4: Personal Memory Vault Header
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.profile_memory_vault),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "Custom facts, projects & people Voxa always remembers",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            editingMemory = null
                            showMemoryDialog = true
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.testTag("add_memory_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.profile_add_memory))
                    }
                }
            }

            // Quick-add memory templates
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val quickTemplates = listOf(
                        Triple("Current Project", MemoryCategory.WORK, "Working on: "),
                        Triple("Daily Habit", MemoryCategory.ROUTINE, "Every day I want to: "),
                        Triple("Food & Health", MemoryCategory.PREFERENCES, "Preferences / allergies: "),
                        Triple("Important Person", MemoryCategory.CONTACTS, "Name & relation: ")
                    )
                    quickTemplates.forEach { (title, cat, starter) ->
                        FilterChip(
                            selected = false,
                            onClick = {
                                editingMemory = PersonalMemory(
                                    id = "",
                                    title = title,
                                    detail = starter,
                                    category = cat.name,
                                    pinned = true
                                )
                                showMemoryDialog = true
                            },
                            label = { Text("+ $title", style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }
            }

            if (uiState.memories.size > 1) {
                item {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        FilterChip(
                            selected = selectedMemoryFilter == null,
                            onClick = { selectedMemoryFilter = null },
                            label = { Text("All (${uiState.memories.size})", style = MaterialTheme.typography.labelMedium) }
                        )
                        MemoryCategory.entries.forEach { cat ->
                            val count = uiState.memories.count { MemoryCategory.fromWireName(it.category) == cat }
                            if (count > 0) {
                                FilterChip(
                                    selected = selectedMemoryFilter == cat,
                                    onClick = {
                                        selectedMemoryFilter = if (selectedMemoryFilter == cat) null else cat
                                    },
                                    label = { Text("${cat.label} ($count)", style = MaterialTheme.typography.labelMedium) }
                                )
                            }
                        }
                    }
                }
            }

            val visibleMemories = if (selectedMemoryFilter == null) {
                uiState.memories
            } else {
                uiState.memories.filter { MemoryCategory.fromWireName(it.category) == selectedMemoryFilter }
            }

            if (visibleMemories.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.profile_memory_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(18.dp)
                        )
                    }
                }
            } else {
                items(visibleMemories, key = { it.id }) { memory ->
                    MemoryItemCard(
                        memory = memory,
                        onTogglePin = { onTogglePinMemory(memory) },
                        onEdit = {
                            editingMemory = memory
                            showMemoryDialog = true
                        },
                        onDelete = { onDeleteMemory(memory.id) }
                    )
                }
            }

            item {
                ProfileSectionCard(title = stringResource(R.string.profile_appearance_title)) {
                    Text(
                        text = stringResource(R.string.profile_appearance_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = uiState.themeMode == mode,
                                onClick = { onSelectThemeMode(mode) },
                                label = { Text(mode.label) },
                                modifier = Modifier.testTag("theme_mode_${mode.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            item {
                ProfileSectionCard(title = stringResource(R.string.profile_assistant_settings_title)) {
                    PreferenceSwitchRow(
                        title = stringResource(R.string.profile_auto_extract_memories),
                        subtitle = stringResource(R.string.profile_auto_extract_memories_desc),
                        checked = uiState.autoExtractMemories,
                        onCheckedChange = { onToggleAutoExtractMemories() },
                        tag = "toggle_auto_extract_memories"
                    )
                    PreferenceSwitchRow(
                        title = stringResource(R.string.profile_web_grounding_default),
                        subtitle = stringResource(R.string.profile_web_grounding_default_desc),
                        checked = uiState.webGroundingEnabled,
                        onCheckedChange = { onToggleWebGrounding() },
                        tag = "toggle_web_grounding_default"
                    )
                    PreferenceSwitchRow(
                        title = stringResource(R.string.profile_hands_free_voice),
                        subtitle = stringResource(R.string.profile_hands_free_voice_desc),
                        checked = uiState.continuousVoiceEnabled,
                        onCheckedChange = { onToggleContinuousVoice() },
                        tag = "toggle_continuous_voice_setting"
                    )
                }
            }

            item {
                ProfileSectionCard(title = "App Check & Device Diagnostics") {
                    Text(
                        text = "Inspect APK signing certificate fingerprints or register a Firebase App Check debug token for physical phone testing.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FilledTonalButton(
                        onClick = onOpenAppCheckSetup,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("open_app_check_diagnostics_button")
                    ) {
                        Text("Open App Check Setup")
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    if (showMemoryDialog) {
        MemoryEditorDialog(
            initial = editingMemory,
            onDismiss = { showMemoryDialog = false },
            onSave = { title, detail, category, pinned ->
                val existing = editingMemory
                if (existing == null || existing.id.isBlank()) {
                    onAddMemory(title, detail, category, pinned)
                } else {
                    onUpdateMemory(existing.id, title, detail, category, pinned)
                }
                showMemoryDialog = false
            }
        )
    }
}

@Composable
private fun ProfileSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            content()
        }
    }
}

@Composable
private fun PreferenceSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag)
        )
    }
}

@Composable
private fun ProfileInputField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    tag: String,
    singleLine: Boolean = true,
    minLines: Int = 1
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text(placeholder, style = MaterialTheme.typography.bodySmall) },
        singleLine = singleLine,
        minLines = minLines,
        maxLines = if (singleLine) 1 else 4,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
    )
}

@Composable
private fun MemoryItemCard(
    memory: PersonalMemory,
    onTogglePin: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val category = MemoryCategory.fromWireName(memory.category)
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(
            1.dp,
            if (memory.pinned) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (memory.pinned) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = category.label.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (memory.pinned) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onTogglePin,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = if (memory.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                            contentDescription = if (memory.pinned) "Unpin memory" else "Pin priority memory",
                            tint = if (memory.pinned) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = "Edit memory",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = "Delete memory",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Text(
                text = memory.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = memory.detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MemoryEditorDialog(
    initial: PersonalMemory?,
    onDismiss: () -> Unit,
    onSave: (String, String, MemoryCategory, Boolean) -> Unit
) {
    var title by remember(initial) { mutableStateOf(initial?.title.orEmpty()) }
    var detail by remember(initial) { mutableStateOf(initial?.detail.orEmpty()) }
    var category by remember(initial) {
        mutableStateOf(MemoryCategory.fromWireName(initial?.category))
    }
    var pinned by remember(initial) { mutableStateOf(initial?.pinned ?: true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initial == null || initial.id.isBlank()) "Add Personal Detail" else "Edit Personal Detail",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(120) },
                    label = { Text("Title") },
                    placeholder = { Text("e.g. Current Side Project or Dietary Note") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("memory_title_input")
                )
                OutlinedTextField(
                    value = detail,
                    onValueChange = { detail = it.take(800) },
                    label = { Text("Details for Voxa to Remember") },
                    placeholder = { Text("Write clear details Voxa should know…") },
                    minLines = 3,
                    maxLines = 5,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("memory_detail_input")
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MemoryCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat.label, style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = pinned,
                        onCheckedChange = { pinned = it }
                    )
                    Text(
                        text = "Prioritize in Voxa's AI context",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title.trim(), detail.trim(), category, pinned) },
                enabled = title.isNotBlank() && detail.isNotBlank(),
                modifier = Modifier.testTag("confirm_save_memory_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
