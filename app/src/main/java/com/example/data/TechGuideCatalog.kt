package com.example.data

import com.example.model.GuideCategory
import com.example.model.TechGuideItem

object TechGuideCatalog {
    val pipelineSteps: List<Pair<String, String>> = listOf(
        "1. Capture" to "Mic audio via Android SpeechRecognizer or AudioRecord",
        "2. Understand" to "Streaming LLM inference (Gemini via Firebase AI Logic) + conversation memory",
        "3. Act" to "Structured JSON, tool calling, or personal workflow integrations",
        "4. Respond" to "Live text stream + natural spoken audio via TextToSpeech / Live Voice"
    )

    val items: List<TechGuideItem> = listOf(
        TechGuideItem(
            id = "firebase_ai_logic",
            title = "Firebase AI Logic & Gemini SDK",
            category = GuideCategory.AI_FRAMEWORKS,
            level = "Essential",
            tags = listOf("Gemini", "Streaming", "App Check", "Mobile AI"),
            summary = "Run multimodal Gemini models directly from Android, iOS, or Web without exposing API keys in your client app.",
            whyItMatters = "Protects your AI backend with App Check attestation while giving you streaming chat, structured JSON output, and multimodal vision/audio out of the box.",
            howToUse = "Initialize Firebase.ai.generativeModel(...) with explicit ThinkingLevel and stream tokens via sendMessageStream() for instant conversational replies.",
            askVoxaPrompt = "Explain how Firebase AI Logic works with Gemini streaming and App Check, and show me a clean Kotlin example."
        ),
        TechGuideItem(
            id = "agent_orchestration",
            title = "Agentic Workflows, MCP & Tool Calling",
            category = GuideCategory.AI_FRAMEWORKS,
            level = "Trending",
            tags = listOf("MCP", "ADK", "LangGraph", "Function Calling"),
            summary = "Move beyond chat bubbles by letting your assistant call calendars, reminders, APIs, and local tools through Model Context Protocol (MCP) and agent frameworks.",
            whyItMatters = "A true personal assistant doesn't just answer questions—it books tasks, summarizes notes, and chains multi-step actions reliably.",
            howToUse = "Learn Function Calling / Structured Outputs first, then explore Google ADK, LangGraph, or MCP servers in Python or TypeScript to connect real personal tools.",
            askVoxaPrompt = "What are MCP (Model Context Protocol), Google ADK, and LangGraph? How do I connect my personal assistant to real tools like calendar and notes?"
        ),
        TechGuideItem(
            id = "voice_pipeline_architecture",
            title = "Voice AI: Cascade vs Native Audio",
            category = GuideCategory.VOICE_PIPELINE,
            level = "Core Concept",
            tags = listOf("STT", "TTS", "Live Audio", "Low Latency"),
            summary = "Understand the two ways voice assistants work: classic STT -> LLM -> TTS pipelines (like Voxa uses right now) and real-time speech-to-speech Live APIs.",
            whyItMatters = "Knowing both architectures lets you balance cost, offline privacy, interruption handling, and natural conversational latency.",
            howToUse = "Start with Android SpeechRecognizer + streaming LLM + TextToSpeech for reliable, zero-extra-cost voice control. Upgrade to WebRTC / Multimodal Live API when you need real-time barge-in voice.",
            askVoxaPrompt = "Compare the STT -> LLM -> TTS voice pipeline against native Multimodal Live audio APIs. Which should I build first and how do I reduce latency?"
        ),
        TechGuideItem(
            id = "kotlin_jetpack_compose",
            title = "Kotlin + Jetpack Compose (Android Native)",
            category = GuideCategory.MOBILE_STACK,
            level = "Recommended",
            tags = listOf("Kotlin", "Compose", "Coroutines", "Material 3"),
            summary = "The modern standard for Android apps—declarative UI, Kotlin Coroutines & Flow for token streaming, and first-class access to SpeechRecognizer, TTS, and Widgets.",
            whyItMatters = "Native Android gives you rock-solid microphone access, background audio controls, smooth 60fps voice visualizers, and seamless Material 3 polish.",
            howToUse = "Pair ViewModel + StateFlow with Jetpack Compose UI, collect streaming AI responses in viewModelScope, and store preferences in DataStore.",
            askVoxaPrompt = "How is a modern Kotlin + Jetpack Compose AI assistant structured with MVVM, StateFlow, and streaming responses?"
        ),
        TechGuideItem(
            id = "cross_platform_stack",
            title = "Flutter, React Native & FastAPI Backends",
            category = GuideCategory.MOBILE_STACK,
            level = "Cross-Platform",
            tags = listOf("Flutter", "React Native", "Python", "FastAPI"),
            summary = "Target Android, iOS, and Web from one codebase while running custom Python AI pipelines, memory search, and RAG on a lightweight FastAPI server.",
            whyItMatters = "Python dominates the AI ecosystem (PyTorch, PydanticAI, LangGraph, Whisper), so pairing a sleek mobile client with a Python/TypeScript backend unlocks full-stack AI power.",
            howToUse = "Use Kotlin/Compose for Android-first speed or Flutter/React Native for iOS+Android, and add a FastAPI WebSocket/SSE service when you need custom server-side agents.",
            askVoxaPrompt = "Compare Kotlin Compose, Flutter, and React Native for building a personal AI assistant, plus when I should add a Python FastAPI backend."
        ),
        TechGuideItem(
            id = "on_device_edge_ai",
            title = "On-Device AI: Gemini Nano, LiteRT & Whisper",
            category = GuideCategory.AI_FRAMEWORKS,
            level = "Rising",
            tags = listOf("Edge AI", "Privacy", "Offline", "LiteRT"),
            summary = "Run fast, private inference directly on the phone for wake-word detection, quick summaries, and offline speech transcription without cloud round-trips.",
            whyItMatters = "Hybrid AI (fast local models for privacy & speed + frontier cloud models for deep reasoning) is one of the strongest trends in personal assistants.",
            howToUse = "Use cloud Gemini for complex reasoning and conversation, and pair it with on-device Android SpeechRecognizer, ML Kit, or LiteRT for instant local processing.",
            askVoxaPrompt = "How does hybrid on-device + cloud AI work on Android using Gemini Nano, LiteRT, and cloud Gemini?"
        ),
        TechGuideItem(
            id = "rag_personal_memory",
            title = "RAG & Personal Memory Systems",
            category = GuideCategory.AI_FRAMEWORKS,
            level = "Intermediate",
            tags = listOf("Embeddings", "Vector DB", "RAG", "Memory"),
            summary = "Give your assistant long-term memory over your personal notes, PDFs, and preferences using Retrieval-Augmented Generation (RAG).",
            whyItMatters = "Without memory, an assistant forgets your projects every session. RAG retrieves just the relevant context before calling the LLM.",
            howToUse = "Chunk personal documents, generate text embeddings, store them in Firestore Vector Search or pgvector, and inject the top matches into your system prompt.",
            askVoxaPrompt = "Explain how to build a personal memory system with RAG and embeddings for my own AI assistant step by step."
        ),
        TechGuideItem(
            id = "learning_roadmap_4_weeks",
            title = "4-Week Personal AI Assistant Roadmap",
            category = GuideCategory.ROADMAP,
            level = "Action Plan",
            tags = listOf("Week 1-4", "Projects", "Hands-On"),
            summary = "A practical step-by-step path from zero to shipping your own text + voice personal assistant with tools and memory.",
            whyItMatters = "Focusing on one real project beats passive tutorials. Each week adds one core layer to your assistant.",
            howToUse = "Week 1: Prompting, streaming chat & Kotlin/Compose basics. Week 2: Voice STT + TTS & audio UX. Week 3: Structured JSON & tool calling. Week 4: Memory (RAG) & cloud deployment.",
            askVoxaPrompt = "Create a detailed, day-by-day 4-week study and project plan for me to master building text and voice AI assistant apps."
        )
    )
}
