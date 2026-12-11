package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class CommunicationStyle(val label: String, val guidance: String) {
    BALANCED("Balanced", "Clear, structured, and warm with helpful depth."),
    CONCISE("Concise", "Short, direct bullet answers with zero fluff."),
    DETAILED("Detailed", "Thorough step-by-step explanations with examples."),
    FRIENDLY("Friendly", "Casual, encouraging, conversational tone."),
    DIRECT("Direct", "Action-oriented, executive summary style.");

    companion object {
        fun fromWireName(raw: String?): CommunicationStyle =
            entries.firstOrNull { it.name == raw } ?: BALANCED
    }
}

enum class MemoryCategory(val label: String) {
    PERSONAL("Personal"),
    WORK("Work & Study"),
    GOALS("Goals"),
    ROUTINE("Routine"),
    PREFERENCES("Preferences"),
    CONTACTS("People & Notes");

    companion object {
        fun fromWireName(raw: String?): MemoryCategory =
            entries.firstOrNull { it.name == raw } ?: PERSONAL
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    val userId: String = "",
    val fullName: String = "",
    val nickname: String = "",
    val roleTitle: String = "",
    val location: String = "",
    val languages: String = "",
    val skills: String = "",
    val learningGoals: String = "",
    val dailyRoutine: String = "",
    val interests: String = "",
    val communicationStyle: String = CommunicationStyle.BALANCED.name,
    val bioNotes: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun completionPercent(): Int {
        val fields = listOf(
            fullName, nickname, roleTitle, location, languages,
            skills, learningGoals, dailyRoutine, interests, bioNotes
        )
        val filled = fields.count { it.isNotBlank() }
        return ((filled.toFloat() / fields.size.toFloat()) * 100f).toInt().coerceIn(0, 100)
    }

    fun preferredDisplayName(fallback: String = "there"): String =
        nickname.trim().ifBlank { fullName.trim().split(" ").firstOrNull().orEmpty() }
            .ifBlank { fallback }
}

@Keep
@IgnoreExtraProperties
data class PersonalMemory(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val detail: String = "",
    val category: String = MemoryCategory.PERSONAL.name,
    val pinned: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

fun buildPersonalContextBlock(
    profile: UserProfile?,
    memories: List<PersonalMemory>
): String {
    val lines = mutableListOf<String>()

    if (profile != null) {
        if (profile.fullName.isNotBlank()) lines.add("Full Name: ${profile.fullName.trim()}")
        if (profile.nickname.isNotBlank()) lines.add("Preferred Name / Nickname: ${profile.nickname.trim()}")
        if (profile.roleTitle.isNotBlank()) lines.add("Role / Occupation: ${profile.roleTitle.trim()}")
        if (profile.location.isNotBlank()) lines.add("Location / Timezone: ${profile.location.trim()}")
        if (profile.languages.isNotBlank()) lines.add("Languages: ${profile.languages.trim()}")
        if (profile.skills.isNotBlank()) lines.add("Skills & Strengths: ${profile.skills.trim()}")
        if (profile.learningGoals.isNotBlank()) lines.add("Active Learning & Career Goals: ${profile.learningGoals.trim()}")
        if (profile.dailyRoutine.isNotBlank()) lines.add("Daily Routine & Schedule: ${profile.dailyRoutine.trim()}")
        if (profile.interests.isNotBlank()) lines.add("Interests & Hobbies: ${profile.interests.trim()}")
        if (profile.bioNotes.isNotBlank()) lines.add("Additional Personal Details: ${profile.bioNotes.trim()}")
        val style = CommunicationStyle.fromWireName(profile.communicationStyle)
        lines.add("Preferred Reply Style: ${style.label} (${style.guidance})")
    }

    val sortedMemories = memories
        .sortedWith(compareByDescending<PersonalMemory> { it.pinned }.thenByDescending { it.updatedAt?.seconds ?: 0L })
        .take(25)

    if (sortedMemories.isNotEmpty()) {
        lines.add("")
        lines.add("Saved Personal Memories & Facts:")
        sortedMemories.forEach { mem ->
            val cat = MemoryCategory.fromWireName(mem.category).label
            val pinMark = if (mem.pinned) "[Priority] " else ""
            lines.add("- $pinMark[$cat] ${mem.title.trim()}: ${mem.detail.trim()}")
        }
    }

    if (lines.isEmpty()) return ""

    return buildString {
        appendLine("USER PERSONAL CONTEXT (Use this naturally whenever relevant so you act like a true personal assistant who knows the user well):")
        lines.forEach { appendLine(it) }
    }.trim()
}
