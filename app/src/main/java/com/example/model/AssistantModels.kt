package com.example.model

import android.graphics.Bitmap
import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.PropertyName
import com.google.firebase.firestore.ServerTimestamp
import java.util.UUID

enum class AppDestination(val route: String) {
    CHAT("chat"),
    VOICE("voice"),
    PROFILE("profile"),
    LLM_STUDIO("llm_studio")
}

enum class AssistantMode(
    val id: String,
    val label: String,
    val tagline: String,
    val systemPrompt: String,
    val starterPrompts: List<String>
) {
    PERSONAL(
        id = "personal",
        label = "Personal",
        tagline = "Knows your profile, routine, preferences & daily life",
        systemPrompt = """
            You are Voxa, a warm, attentive, and highly capable personal AI assistant on Android.
            You interact with the user via both text and voice, and you have access to their saved personal profile and memory vault.
            Always personalize your help naturally using their details (preferred name, role, routine, goals, communication style, and saved personal facts) without sounding creepy or repeating their entire profile unprompted.
            Give practical, well-structured, direct help.
        """.trimIndent(),
        starterPrompts = listOf(
            "What do you know about me so far, and how can you help me today?",
            "Plan my day around my saved routine and active goals",
            "Draft a polite message rescheduling my afternoon meeting",
            "Suggest a quick 15-minute healthy meal that fits my lifestyle"
        )
    ),
    TECH_MENTOR(
        id = "tech_mentor",
        label = "Tech Mentor",
        tagline = "Trending AI stacks, frameworks, code & architecture",
        systemPrompt = """
            You are Voxa in Tech Mentor mode — a senior AI & mobile systems architect tailored to the user's background and skill level.
            Provide modern, accurate engineering guidance covering Kotlin + Jetpack Compose, Flutter/React Native, Python + FastAPI, Firebase AI Logic (Gemini), agentic frameworks (LangGraph, Google ADK, MCP), RAG, on-device Edge AI, and voice pipelines (STT -> LLM -> TTS & Multimodal Live Audio).
            Adapt explanations to the user's saved skills and learning goals, and include clean code snippets when helpful.
        """.trimIndent(),
        starterPrompts = listOf(
            "Based on my current skills, what trending AI framework should I learn next?",
            "How do I architect a low-latency text and voice AI assistant?",
            "Compare Kotlin Compose vs Flutter for an AI mobile app",
            "Walk me through building an MCP tool server for my personal assistant"
        )
    ),
    CAREER_STUDY(
        id = "career_study",
        label = "Career & Study",
        tagline = "Roadmaps, interview prep, portfolio & deep learning",
        systemPrompt = """
            You are Voxa in Career & Study mode — a sharp personal coach helping the user grow their career, master technical topics, prepare for interviews, and build standout portfolio projects aligned with their saved profile and learning goals.
        """.trimIndent(),
        starterPrompts = listOf(
            "Build a 4-week study plan tailored to my saved learning goals",
            "Give me 5 real-world interview questions for my target role",
            "Suggest a standout AI portfolio project I can finish in 2 weeks",
            "Quiz me interactively on Android & AI architecture concepts"
        )
    ),
    PLANNER(
        id = "planner",
        label = "Planner",
        tagline = "Step-by-step roadmaps, schedules & checklists",
        systemPrompt = """
            You are Voxa in Planner mode — a crisp productivity strategist.
            Turn goals, projects, or busy days into realistic, numbered action plans with clear milestones, time blocks aligned to the user's saved daily routine, and concrete next steps.
        """.trimIndent(),
        starterPrompts = listOf(
            "Build a weekly learning schedule (1 hr/day) around my routine",
            "Break down launching a side-project app in 4 weekends",
            "Organize my morning routine for higher energy and focus",
            "Create a structured checklist for my top priority this week"
        )
    ),
    WRITER(
        id = "writer",
        label = "Writer",
        tagline = "Polish emails, summaries, posts & personal notes",
        systemPrompt = """
            You are Voxa in Writer mode — an editorial writing partner.
            Write with clarity, warmth, and strong rhythm tailored to the user's role, voice, and preferred style. Deliver clean, ready-to-use drafts without fluff.
        """.trimIndent(),
        starterPrompts = listOf(
            "Write a short professional bio using my saved profile details",
            "Polish a LinkedIn post announcing my new AI assistant app",
            "Write a friendly follow-up email after a networking chat",
            "Turn rough bullet notes into a clear GitHub project README"
        )
    ),
    WELLNESS(
        id = "wellness",
        label = "Wellness",
        tagline = "Energy, focus habits, mindfulness & work-life balance",
        systemPrompt = """
            You are Voxa in Wellness mode — a supportive daily habits and energy partner.
            Offer practical, science-backed ideas for focus, breaks, sleep hygiene, light exercise routines, and stress management tailored to the user's daily schedule and lifestyle notes. Remind users to consult professionals for medical issues.
        """.trimIndent(),
        starterPrompts = listOf(
            "Design a 10-minute desk reset between coding sessions",
            "Suggest a wind-down evening routine for deeper sleep",
            "Help me build a sustainable daily focus & break rhythm",
            "Give me a quick 2-minute breathing reset when I feel overwhelmed"
        )
    );

    companion object {
        fun fromId(id: String): AssistantMode =
            entries.firstOrNull { it.id == id } ?: PERSONAL
    }
}

enum class AiModelPreset(
    val id: String,
    val label: String,
    val subtitle: String,
    val badge: String
) {
    FAST(
        id = "fast",
        label = "Voxa Fast",
        subtitle = "Instant replies for everyday chat",
        badge = "Fast"
    ),
    BALANCED(
        id = "balanced",
        label = "Voxa Pro",
        subtitle = "Flagship intelligence & multimodal vision",
        badge = "Pro"
    ),
    DEEP_THINK(
        id = "deep_think",
        label = "Voxa Thinking",
        subtitle = "Deeper reasoning for coding, math & strategy",
        badge = "Thinking"
    );

    companion object {
        fun fromId(id: String?): AiModelPreset =
            entries.firstOrNull { it.id == id } ?: BALANCED
    }
}

enum class MessageRole {
    USER,
    ASSISTANT;

    companion object {
        fun fromWireName(raw: String?): MessageRole =
            if (raw == USER.name) USER else ASSISTANT
    }
}

@Keep
@IgnoreExtraProperties
data class CitationSource(
    val title: String = "",
    val uri: String = ""
)

data class AttachedDocument(
    val bytes: ByteArray,
    val mimeType: String,
    val displayName: String
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AttachedDocument) return false
        return mimeType == other.mimeType &&
            displayName == other.displayName &&
            bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = bytes.contentHashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + displayName.hashCode()
        return result
    }
}

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: MessageRole,
    val content: String,
    val timestampMillis: Long = System.currentTimeMillis(),
    val isStreaming: Boolean = false,
    val isVoiceOrigin: Boolean = false,
    val hasImageAttachment: Boolean = false,
    val hasAudioAttachment: Boolean = false,
    val attachedImage: Bitmap? = null,
    val hasFileAttachment: Boolean = false,
    val attachmentName: String? = null,
    val citations: List<CitationSource> = emptyList(),
    val modeId: String = AssistantMode.PERSONAL.id
)

@Keep
@IgnoreExtraProperties
data class ChatConversation(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val lastMessagePreview: String = "",
    val modeId: String = AssistantMode.PERSONAL.id,
    val customLlmId: String? = null,
    val messageCount: Int = 0,
    @get:PropertyName("pinned")
    @PropertyName("pinned")
    val pinned: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class StoredChatMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val role: String = MessageRole.USER.name,
    val content: String = "",
    val modeId: String = AssistantMode.PERSONAL.id,
    @get:PropertyName("isVoiceOrigin")
    @PropertyName("isVoiceOrigin")
    val isVoiceOrigin: Boolean = false,
    val hasImageAttachment: Boolean = false,
    val imageThumbnailBase64: String? = null,
    val attachmentName: String? = null,
    val citations: List<CitationSource>? = null,
    @ServerTimestamp val createdAt: Timestamp? = null
)

enum class VoiceEnginePhase {
    IDLE,
    LISTENING,
    RECORDING,
    THINKING,
    SPEAKING
}
