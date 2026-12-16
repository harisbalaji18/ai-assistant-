package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.model.AiModelPreset
import com.example.model.AssistantMode
import com.example.model.ChatMessage
import com.example.model.CustomLlmConfig
import com.example.model.CustomLlmDraft
import com.example.model.LlmOutputStyle
import com.example.model.MessageRole
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

private const val TAG = "VoxaAiRepository"
private const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
private const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

class VoxaAiRepository(
    appContext: Context
) {
    private val appContext: Context = appContext.applicationContext ?: appContext

    @Volatile
    private var appCheckReadyThisSession: Boolean = false

    private var cachedSignature: String? = null
    private var cachedPrimary: GenerativeModel? = null
    private var cachedFallback: GenerativeModel? = null

    private val llmBlueprintSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "name" to Schema.string(description = "Short, memorable name for the custom LLM (2 to 4 words)"),
                "tagline" to Schema.string(description = "One concise sentence describing what this custom LLM does"),
                "systemInstructions" to Schema.string(description = "Detailed, clear system prompt defining persona, domain rules, data accuracy expectations, and tone"),
                "knowledgeTemplate" to Schema.string(description = "Starter factual reference notes or key domain data outline the user can expand"),
                "outputStyle" to Schema.enumeration(
                    values = listOf("BALANCED", "DATA_TABLES", "STEP_BY_STEP", "CONCISE_FACTS"),
                    description = "Best output format for this LLM"
                ),
                "modelPresetId" to Schema.enumeration(
                    values = listOf("fast", "balanced", "deep_think"),
                    description = "Recommended speed vs reasoning preset"
                ),
                "temperature" to Schema.double(description = "Recommended creativity between 0.2 and 0.9"),
                "starterPrompts" to Schema.array(
                    items = Schema.string(),
                    description = "3 practical example questions users can tap to immediately get rich data from this LLM"
                )
            )
        )
    }

    private fun blueprintConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = llmBlueprintSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryBlueprintModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = blueprintConfig(ThinkingLevel.LOW),
            systemInstruction = content {
                text("You are an expert LLM architect. Design practical, high-precision custom AI assistants tailored to the user's goal. Always produce clear instructions and useful starter questions.")
            }
        )
    }

    private val fallbackBlueprintModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = blueprintConfig(ThinkingLevel.MINIMAL),
            systemInstruction = content {
                text("You are an expert LLM architect. Design practical, high-precision custom AI assistants tailored to the user's goal. Always produce clear instructions and useful starter questions.")
            }
        )
    }

    private fun createModel(
        modelName: String,
        level: ThinkingLevel,
        temperatureValue: Float,
        systemInstructionText: String
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
            temperature = temperatureValue.coerceIn(0.0f, 1.0f)
        },
        systemInstruction = content {
            text(systemInstructionText)
        }
    )

    private fun resolveModels(
        mode: AssistantMode,
        preset: AiModelPreset,
        customLlm: CustomLlmConfig?,
        personalContext: String
    ): Pair<GenerativeModel, GenerativeModel> {
        val effectivePreset = customLlm?.resolvedModelPreset() ?: preset
        val effectiveTemp = customLlm?.resolvedTemperature() ?: 0.7f
        val fullSystemInstruction = buildString {
            if (customLlm != null) {
                append("You are \"${customLlm.name}\", a custom AI assistant created by the user.")
                if (customLlm.tagline.isNotBlank()) {
                    append(" Role summary: ${customLlm.tagline}")
                }
                append("\n\nCORE INSTRUCTIONS:\n")
                append(customLlm.systemInstructions.trim())
                append("\n\nOUTPUT FORMAT:\n")
                append(customLlm.resolvedOutputStyle().formattingDirective)
                if (customLlm.knowledgeData.isNotBlank()) {
                    append("\n\nCUSTOM KNOWLEDGE BASE (ground your answers in this data whenever relevant, citing exact details and values):\n")
                    append(customLlm.knowledgeData.trim())
                }
            } else {
                append(mode.systemPrompt)
                append("\n\nFormatting & Data Rules: Always give direct, factual, comprehensive answers. Use clean Markdown with headings, concise paragraphs, bullet/numbered lists, fenced code blocks with language tags for code, and GFM Markdown tables (| Column | Value |) whenever comparing options, listing specs, or presenting structured data.")
            }
            if (personalContext.isNotBlank()) {
                append("\n\n")
                append(personalContext)
            }
        }
        val signature = "${customLlm?.id ?: mode.id}:${effectivePreset.id}:$effectiveTemp:${fullSystemInstruction.hashCode()}:${fullSystemInstruction.length}"
        val existingPrimary = cachedPrimary
        val existingFallback = cachedFallback
        if (cachedSignature == signature && existingPrimary != null && existingFallback != null) {
            return existingPrimary to existingFallback
        }

        // gemini-4-hydrogen requires ThinkingLevel.LOW or higher (MINIMAL throws HTTP 400).
        val primary = when (effectivePreset) {
            AiModelPreset.FAST -> createModel(
                modelName = FALLBACK_MODEL_NAME,
                level = ThinkingLevel.MINIMAL,
                temperatureValue = effectiveTemp,
                systemInstructionText = fullSystemInstruction
            )
            AiModelPreset.BALANCED -> createModel(
                modelName = PRIMARY_MODEL_NAME,
                level = ThinkingLevel.LOW,
                temperatureValue = effectiveTemp,
                systemInstructionText = fullSystemInstruction
            )
            AiModelPreset.DEEP_THINK -> createModel(
                modelName = PRIMARY_MODEL_NAME,
                level = ThinkingLevel.MEDIUM,
                temperatureValue = effectiveTemp,
                systemInstructionText = fullSystemInstruction
            )
        }
        val fallback = createModel(
            modelName = FALLBACK_MODEL_NAME,
            level = ThinkingLevel.MINIMAL,
            temperatureValue = effectiveTemp,
            systemInstructionText = fullSystemInstruction
        )
        cachedSignature = signature
        cachedPrimary = primary
        cachedFallback = fallback
        return primary to fallback
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }

        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    private suspend fun <T> runWithAppCheckRecovery(block: suspend () -> T): T {
        if (!ensureFirebaseInitialized(appContext)) {
            throw IllegalStateException(
                "Firebase is not configured in this APK build (missing google-services.json resources). Install the configured Voxa APK."
            )
        }
        if (!appCheckReadyThisSession) {
            val initialResult = withTimeoutOrNull(10_000L) {
                ensureAppCheckTokenReady(appContext, forceRefresh = false)
            }
            if (initialResult?.isSuccess == true) {
                appCheckReadyThisSession = true
            } else {
                val refreshed = withTimeoutOrNull(10_000L) {
                    ensureAppCheckTokenReady(appContext, forceRefresh = true)
                }
                if (refreshed?.isSuccess == true) {
                    appCheckReadyThisSession = true
                }
            }
        }

        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isAppCheckError(e)) {
                throw e
            }
            appCheckReadyThisSession = false
            Log.w(TAG, "Gemini rejected App Check token; clearing cache and retrying once with fresh attestation.", e)
            val refreshResult = withTimeoutOrNull(12_000L) {
                ensureAppCheckTokenReady(appContext, forceRefresh = true)
            }
            if (refreshResult?.isSuccess == true) {
                appCheckReadyThisSession = true
                try {
                    block()
                } catch (retryError: CancellationException) {
                    throw retryError
                } catch (retryError: Exception) {
                    if (isAppCheckError(retryError)) {
                        throw IllegalStateException(
                            buildAppCheckDiagnosticMessage(retryError, null),
                            retryError
                        )
                    }
                    throw retryError
                }
            } else {
                throw IllegalStateException(
                    buildAppCheckDiagnosticMessage(e, refreshResult?.exceptionOrNull()),
                    e
                )
            }
        }
    }

    private fun buildSanitizedHistory(historyMessages: List<ChatMessage>): List<Content> {
        val cleaned = mutableListOf<Pair<String, String>>()
        for (msg in historyMessages) {
            val text = msg.content.trim()
            if (text.isEmpty() || msg.isStreaming) continue
            val roleName = if (msg.role == MessageRole.USER) "user" else "model"

            if (cleaned.isEmpty()) {
                if (roleName == "user") {
                    cleaned.add(roleName to text)
                }
            } else if (cleaned.last().first == roleName) {
                cleaned[cleaned.lastIndex] = roleName to text
            } else {
                cleaned.add(roleName to text)
            }
        }

        // Because sendMessageStream sends a new "user" message, history must end on "model"
        if (cleaned.isNotEmpty() && cleaned.last().first == "user") {
            cleaned.removeAt(cleaned.lastIndex)
        }

        val trimmed = if (cleaned.size > 16) cleaned.takeLast(16) else cleaned
        val aligned = if (trimmed.isNotEmpty() && trimmed.first().first == "model") {
            trimmed.drop(1)
        } else {
            trimmed
        }

        return aligned.map { (roleName, text) ->
            content(roleName) { text(text) }
        }
    }

    suspend fun streamReply(
        mode: AssistantMode,
        preset: AiModelPreset,
        customLlm: CustomLlmConfig? = null,
        personalContext: String,
        historyMessages: List<ChatMessage>,
        userPrompt: String,
        attachedImage: Bitmap? = null,
        attachedAudio: Pair<ByteArray, String>? = null,
        isVoiceConversation: Boolean,
        onResetStream: () -> Unit,
        onTokenAccumulated: (String) -> Unit
    ): String {
        if (!ensureFirebaseInitialized(appContext)) {
            throw IllegalStateException(
                "Firebase is not configured in this APK build (missing google-services.json resources). Install the configured Voxa APK."
            )
        }
        val sdkHistory: List<Content> = buildSanitizedHistory(historyMessages)
        val (primary, fallback) = resolveModels(mode, preset, customLlm, personalContext)

        val effectivePrompt = when {
            attachedAudio != null && isVoiceConversation ->
                "Listen carefully to the user's recorded voice question and answer it directly and helpfully. (Voice mode note: Reply naturally and concisely so it sounds great spoken aloud, around 2 to 4 clear sentences unless detailed steps are needed.)"
            attachedAudio != null ->
                "Listen carefully to the user's recorded voice question and answer it directly, accurately, and clearly."
            isVoiceConversation ->
                "$userPrompt\n\n(Voice mode note: Reply naturally and concisely so it sounds great spoken aloud, around 2 to 4 clear sentences unless detailed steps are needed.)"
            else ->
                userPrompt
        }

        val userTurnContent = content("user") {
            if (attachedImage != null) {
                image(attachedImage)
            }
            if (attachedAudio != null) {
                inlineData(attachedAudio.first, attachedAudio.second)
            }
            text(effectivePrompt)
        }

        return runWithAppCheckRecovery {
            runWithFallback(primary, fallback) { model ->
                onResetStream()
                val accumulated = StringBuilder()
                val stream = if (sdkHistory.isEmpty()) {
                    model.generateContentStream(userTurnContent)
                } else {
                    val chat = model.startChat(history = sdkHistory)
                    chat.sendMessageStream(userTurnContent)
                }
                stream.collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        accumulated.append(delta)
                        onTokenAccumulated(accumulated.toString())
                    }
                }
                accumulated.toString().trim()
            }
        }
    }

    suspend fun generateCustomLlmBlueprint(ideaPrompt: String): CustomLlmDraft {
        val prompt = "Design a complete, practical custom LLM assistant for this request: \"$ideaPrompt\". " +
            "Provide sharp systemInstructions so whenever the user asks a question, it gives structured, accurate data and practical guidance."

        val rawJson = runWithAppCheckRecovery {
            runWithFallback(primaryBlueprintModel, fallbackBlueprintModel) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                    }
                }
                buffer.toString()
            }
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("AI returned an empty blueprint. Please try again.")
        }

        val json = JSONObject(rawJson)
        val startersArray = json.optJSONArray("starterPrompts")
        val starters = buildList {
            if (startersArray != null) {
                for (i in 0 until startersArray.length()) {
                    val item = startersArray.optString(i).trim()
                    if (item.isNotEmpty()) add(item.take(140))
                }
            }
        }.take(6)

        return CustomLlmDraft(
            name = json.optString("name", "Custom AI").trim().take(80),
            tagline = json.optString("tagline", "").trim().take(160),
            systemInstructions = json.optString("systemInstructions", "").trim().take(4000),
            knowledgeData = json.optString("knowledgeTemplate", "").trim().take(12000),
            modelPreset = AiModelPreset.fromId(json.optString("modelPresetId", "balanced")),
            outputStyle = LlmOutputStyle.fromWireName(json.optString("outputStyle", "DATA_TABLES")),
            temperature = json.optDouble("temperature", 0.5).toFloat().coerceIn(0.1f, 1.0f),
            starterPrompts = starters
        )
    }
}
