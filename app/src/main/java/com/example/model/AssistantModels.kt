package com.example.model

import java.util.UUID

enum class AppDestination(val route: String) {
    CHAT("chat"),
    VOICE("voice"),
    GUIDE("guide")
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
        tagline = "Everyday organization, quick answers & daily help",
        systemPrompt = """
            You are Voxa, a sharp, warm, and highly capable personal AI assistant on Android.
            You interact with the user via both text and voice.
            Keep responses clear, practical, well-structured, and conversational.
            When the user asks a quick question, give a direct, concise answer first, followed by helpful details if useful.
            Avoid robotic filler or repeating the user's question verbatim.
        """.trimIndent(),
        starterPrompts = listOf(
            "Help me plan a focused 2-hour deep work session today",
            "Draft a polite message rescheduling my afternoon meeting",
            "Give me a 15-minute healthy weeknight dinner idea",
            "What are the best habits for learning new tech fast?"
        )
    ),
    TECH_MENTOR(
        id = "tech_mentor",
        label = "Tech Mentor",
        tagline = "Trending AI stacks, frameworks, code & architecture",
        systemPrompt = """
            You are Voxa in Tech Mentor mode — a senior AI & mobile systems architect helping the user learn trending AI technologies, app frameworks, and how to build text & voice personal assistants.
            Provide accurate, modern engineering guidance covering Kotlin + Jetpack Compose, Flutter/React Native, Python + FastAPI, Firebase AI Logic (Gemini), agentic frameworks (LangGraph, ADK, MCP), RAG, and voice pipelines (SpeechRecognizer/Whisper -> LLM -> TTS / Multimodal Live Audio).
            Use clean formatting, concrete trade-offs, and short runnable code snippets when helpful.
        """.trimIndent(),
        starterPrompts = listOf(
            "Which trending AI frameworks should I learn first this year?",
            "How do I architect a low-latency text and voice AI assistant?",
            "Compare Kotlin Compose vs Flutter for an AI mobile app",
            "Give me a 30-day roadmap to build my own personal AI agent"
        )
    ),
    PLANNER(
        id = "planner",
        label = "Planner",
        tagline = "Step-by-step roadmaps, schedules & checklists",
        systemPrompt = """
            You are Voxa in Planner mode — a crisp productivity strategist.
            Turn goals, projects, or busy days into realistic, numbered action plans with clear milestones, time estimates, and next concrete steps.
            Keep formatting scannable with bullet points and bold headings.
        """.trimIndent(),
        starterPrompts = listOf(
            "Build a weekly learning schedule for AI engineering (1 hr/day)",
            "Break down launching a side-project app in 4 weekends",
            "Organize my morning routine for higher energy and focus",
            "Create a checklist for preparing a technical interview"
        )
    ),
    WRITER(
        id = "writer",
        label = "Writer",
        tagline = "Polish emails, summaries, notes & creative drafts",
        systemPrompt = """
            You are Voxa in Writer mode — an editorial writing partner.
            Write with clarity, warmth, and strong rhythm. Offer concise, ready-to-send drafts and clear summaries without fluff.
        """.trimIndent(),
        starterPrompts = listOf(
            "Polish a LinkedIn post announcing my new AI assistant project",
            "Summarize the pros and cons of local vs cloud AI models",
            "Write a friendly follow-up email after a networking coffee",
            "Turn rough bullet notes into a clear project README"
        )
    );

    companion object {
        fun fromId(id: String): AssistantMode =
            entries.firstOrNull { it.id == id } ?: PERSONAL
    }
}

enum class MessageRole {
    USER,
    ASSISTANT
}

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: MessageRole,
    val content: String,
    val timestampMillis: Long = System.currentTimeMillis(),
    val isStreaming: Boolean = false,
    val isVoiceOrigin: Boolean = false,
    val modeId: String = AssistantMode.PERSONAL.id
)

enum class VoiceEnginePhase {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING
}

enum class GuideCategory(val label: String) {
    ALL("All"),
    AI_FRAMEWORKS("AI & Agents"),
    MOBILE_STACK("App Frameworks"),
    VOICE_PIPELINE("Voice & Speech"),
    ROADMAP("Learning Path")
}

data class TechGuideItem(
    val id: String,
    val title: String,
    val category: GuideCategory,
    val level: String,
    val tags: List<String>,
    val summary: String,
    val whyItMatters: String,
    val howToUse: String,
    val askVoxaPrompt: String
)
