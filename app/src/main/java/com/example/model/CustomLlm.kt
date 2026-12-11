package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class LlmOutputStyle(
    val label: String,
    val description: String,
    val formattingDirective: String
) {
    BALANCED(
        label = "Balanced",
        description = "Clear explanations with bullets and examples",
        formattingDirective = "Provide clear, accurate, well-structured Markdown answers using headings, concise bullets, and Markdown tables whenever comparing items or presenting metrics."
    ),
    DATA_TABLES(
        label = "Data & Tables",
        description = "Structured tables, metrics, key figures & summaries",
        formattingDirective = "Prioritize concrete data, exact metrics, structured comparisons, and clean GFM Markdown tables (| Column | Value |) followed by crisp bullet takeaways."
    ),
    STEP_BY_STEP(
        label = "Step-by-Step",
        description = "Numbered actionable guides & checklists",
        formattingDirective = "Break every answer into clear, sequential numbered steps with prerequisites, concrete commands/code blocks when useful, and a quick verification checklist."
    ),
    CONCISE_FACTS(
        label = "Concise Facts",
        description = "Fast, high-density bullet facts with zero fluff",
        formattingDirective = "Answer directly with high-density factual bullet points, exact numbers, and short clear conclusions without unnecessary filler."
    );

    companion object {
        fun fromWireName(raw: String?): LlmOutputStyle =
            entries.firstOrNull { it.name == raw } ?: BALANCED
    }
}

@Keep
@IgnoreExtraProperties
data class CustomLlmConfig(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val tagline: String = "",
    val systemInstructions: String = "",
    val knowledgeData: String = "",
    val modelPresetId: String = AiModelPreset.BALANCED.id,
    val outputStyle: String = LlmOutputStyle.BALANCED.name,
    val temperature: Double = 0.6,
    val starterPrompts: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun resolvedModelPreset(): AiModelPreset = AiModelPreset.fromId(modelPresetId)

    fun resolvedOutputStyle(): LlmOutputStyle = LlmOutputStyle.fromWireName(outputStyle)

    fun resolvedTemperature(): Float = temperature.toFloat().coerceIn(0.0f, 1.0f)

    fun hasKnowledgeData(): Boolean = knowledgeData.isNotBlank()
}

data class CustomLlmDraft(
    val id: String? = null,
    val name: String = "",
    val tagline: String = "",
    val systemInstructions: String = "",
    val knowledgeData: String = "",
    val modelPreset: AiModelPreset = AiModelPreset.BALANCED,
    val outputStyle: LlmOutputStyle = LlmOutputStyle.DATA_TABLES,
    val temperature: Float = 0.5f,
    val starterPrompts: List<String> = emptyList()
)

object BuiltInLlmTemplates {
    val templates: List<CustomLlmDraft> = listOf(
        CustomLlmDraft(
            name = "Data & Fact Analyst",
            tagline = "Turns any question into structured tables, stats & key insights",
            systemInstructions = "You are a precise Data & Research Analyst LLM. Whenever the user asks about any topic, technology, product, market, country, or comparison, deliver accurate, well-organized factual data, structured Markdown tables, pros/cons, and clear executive takeaways.",
            knowledgeData = "",
            modelPreset = AiModelPreset.BALANCED,
            outputStyle = LlmOutputStyle.DATA_TABLES,
            temperature = 0.3f,
            starterPrompts = listOf(
                "Compare top 5 AI models in a structured data table",
                "Give me key specs, pricing & tradeoffs of Android vs iOS dev stacks",
                "Break down global EV adoption trends with metrics & summary"
            )
        ),
        CustomLlmDraft(
            name = "Full-Stack Code Architect",
            tagline = "Production Kotlin, Python, APIs & system design blueprints",
            systemInstructions = "You are a senior Principal Software Architect LLM specializing in Android (Kotlin + Jetpack Compose), Firebase, Python, TypeScript, and AI systems. Give clean, copy-ready production code, architecture diagrams in text, edge-case checks, and best practices.",
            knowledgeData = "",
            modelPreset = AiModelPreset.DEEP_THINK,
            outputStyle = LlmOutputStyle.STEP_BY_STEP,
            temperature = 0.35f,
            starterPrompts = listOf(
                "Design a clean MVVM + Repository architecture for an AI chat app",
                "Write a production Kotlin Flow retry helper with exponential backoff",
                "Compare REST vs GraphQL vs gRPC in a technical decision table"
            )
        ),
        CustomLlmDraft(
            name = "Personal Knowledge Brain",
            tagline = "Answers directly from your custom notes, facts & daily data",
            systemInstructions = "You are the user's dedicated Personal Knowledge LLM. Always prioritize the Custom Knowledge Data and saved Personal Profile when answering. If the user asks something covered in their custom data, cite those exact facts first, then expand with helpful advice.",
            knowledgeData = "Add your own projects, goals, business numbers, study notes, or reference facts here so this LLM answers directly from your data.",
            modelPreset = AiModelPreset.BALANCED,
            outputStyle = LlmOutputStyle.CONCISE_FACTS,
            temperature = 0.45f,
            starterPrompts = listOf(
                "Summarize everything stored in my custom knowledge data",
                "Turn my notes into a prioritized weekly action table",
                "Quiz me on the key facts in my knowledge base"
            )
        )
    )
}
