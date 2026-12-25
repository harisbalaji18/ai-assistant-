package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.model.AiModelPreset
import com.example.model.AssistantMode
import com.example.model.AttachedDocument
import com.example.model.ChatMessage
import com.example.model.CitationSource
import com.example.model.CustomLlmConfig
import com.example.model.CustomLlmDraft
import com.example.model.LlmOutputStyle
import com.example.model.MemoryCategory
import com.example.model.MessageRole
import com.example.model.PersonalMemory
import com.example.model.isSafeHttpUrl
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

private const val TAG = "VoxaAiRepository"
private const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
private const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
private const val APP_CHECK_PREFLIGHT_MS = 12_000L
private const val APP_CHECK_RECOVERY_MS = 12_000L
private const val PRIMARY_FIRST_TOKEN_TIMEOUT_MS = 9_000L
private const val PRIMARY_TOTAL_TIMEOUT_MS = 28_000L
private const val FALLBACK_TIMEOUT_MS = 30_000L

private const val NON_TRANSIENT_HTTP_STATUS = "\\b(?:401|403)\\b"
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex(NON_TRANSIENT_HTTP_STATUS)
private const val MAX_INLINE_TEXT_CHARS = 48_000
private const val MAX_CITATIONS = 8

data class AiStreamResult(
    val text: String,
    val citations: List<CitationSource> = emptyList()
)

data class ExtractedMemoryDraft(
    val title: String,
    val detail: String,
    val category: MemoryCategory
)

private class FirstTokenTimeoutException(message: String) : Exception(message)

class VoxaAiRepository(
    appContext: Context
) {
    private val appContext: Context = appContext.applicationContext ?: appContext

    @Volatile
    private var appCheckReadyThisSession: Boolean = false

    fun invalidateAppCheckSessionCache() {
        appCheckReadyThisSession = false
    }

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

    private val memoryExtractionSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "memories" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "title" to Schema.string(description = "Short 2 to 5 word label for the fact"),
                            "detail" to Schema.string(description = "Concise factual sentence about the user worth remembering long-term"),
                            "category" to Schema.enumeration(
                                values = listOf("PERSONAL", "WORK", "GOALS", "ROUTINE", "PREFERENCES", "CONTACTS"),
                                description = "Category for this memory"
                            )
                        )
                    ),
                    description = "0 to 2 durable personal facts stated by the user. Empty array if none."
                )
            )
        )
    }

    private val memoryExtractionModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = memoryExtractionSchema
                temperature = 0.1f
                maxOutputTokens = 512
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            },
            systemInstruction = content {
                text(
                    "Extract only durable, explicit personal facts the user stated about themselves " +
                        "(name, nickname, role, city, languages, skills, goals, routine, allergies/preferences, ongoing projects, key contacts). " +
                        "Never extract questions, greetings, transient requests, opinions about world news, or facts already listed in EXISTING MEMORIES. " +
                        "Return an empty memories array when nothing durable is shared."
                )
            }
        )
    }

    private fun createModel(
        modelName: String,
        level: ThinkingLevel,
        temperatureValue: Float,
        maxTokens: Int,
        systemInstructionText: String,
        enableWebGrounding: Boolean
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
            temperature = temperatureValue.coerceIn(0.0f, 1.0f)
            topP = 0.92f
            maxOutputTokens = maxTokens
        },
        tools = if (enableWebGrounding) listOf(Tool.googleSearch()) else null,
        systemInstruction = content {
            text(systemInstructionText)
        }
    )

    private fun resolveModels(
        mode: AssistantMode,
        preset: AiModelPreset,
        customLlm: CustomLlmConfig?,
        personalContext: String,
        preferFastFirst: Boolean,
        webGroundingEnabled: Boolean
    ): Pair<GenerativeModel, GenerativeModel> {
        val effectivePreset = customLlm?.resolvedModelPreset() ?: preset
        val effectiveTemp = customLlm?.resolvedTemperature() ?: 0.65f
        val maxTokens = when (effectivePreset) {
            AiModelPreset.FAST -> 2048
            AiModelPreset.BALANCED -> 4096
            AiModelPreset.DEEP_THINK -> 6144
        }
        val fullSystemInstruction = buildString {
            if (customLlm != null) {
                append("You are \"${customLlm.name}\", a high-precision custom AI assistant created by the user.")
                if (customLlm.tagline.isNotBlank()) {
                    append(" Role summary: ${customLlm.tagline}")
                }
                append("\n\nCORE INSTRUCTIONS:\n")
                append(customLlm.systemInstructions.trim())
                append("\n\nRESPONSE RULES:\n")
                append("Answer the user's exact question immediately in your opening sentence with concrete, accurate help—no filler preambles or hedging.\n")
                append(customLlm.resolvedOutputStyle().formattingDirective)
                if (customLlm.knowledgeData.isNotBlank()) {
                    append("\n\nCUSTOM KNOWLEDGE BASE (ground your answers in this data whenever relevant, citing exact details and values):\n")
                    append(customLlm.knowledgeData.trim())
                }
            } else {
                append(mode.systemPrompt)
                append(
                    "\n\nAgent Execution & Formatting Rules:\n" +
                        "1. Answer the user's exact question directly in the very first sentence—skip conversational filler.\n" +
                        "2. Give accurate, practical, complete answers rather than vague summaries.\n" +
                        "3. Use clean Markdown with headings, concise bullet/numbered steps, fenced code blocks with language tags for code, and GFM Markdown tables (| Column | Value |) whenever comparing options, listing specs, or presenting structured data."
                )
            }
            if (webGroundingEnabled) {
                append("\n\nUse live Google Search grounding when up-to-date facts, prices, versions, or current events are relevant.")
            }
            if (personalContext.isNotBlank()) {
                append("\n\n")
                append(personalContext)
            }
        }
        val routeKey = if (preferFastFirst && effectivePreset == AiModelPreset.BALANCED) "voice_fast" else effectivePreset.id
        val signature = "${customLlm?.id ?: mode.id}:$routeKey:$effectiveTemp:$maxTokens:$webGroundingEnabled:${fullSystemInstruction.hashCode()}:${fullSystemInstruction.length}"
        val existingPrimary = cachedPrimary
        val existingFallback = cachedFallback
        if (cachedSignature == signature && existingPrimary != null && existingFallback != null) {
            return existingPrimary to existingFallback
        }

        // gemini-4-hydrogen requires ThinkingLevel.LOW or higher (MINIMAL throws HTTP 400).
        // For FAST preset or real-time voice conversations under BALANCED, use gemini-3.5-flash-lite (MINIMAL) first for sub-second replies.
        val primary = when {
            effectivePreset == AiModelPreset.FAST || (preferFastFirst && effectivePreset == AiModelPreset.BALANCED) -> createModel(
                modelName = FALLBACK_MODEL_NAME,
                level = ThinkingLevel.MINIMAL,
                temperatureValue = effectiveTemp,
                maxTokens = maxTokens,
                systemInstructionText = fullSystemInstruction,
                enableWebGrounding = webGroundingEnabled
            )
            effectivePreset == AiModelPreset.BALANCED -> createModel(
                modelName = PRIMARY_MODEL_NAME,
                level = ThinkingLevel.LOW,
                temperatureValue = effectiveTemp,
                maxTokens = maxTokens,
                systemInstructionText = fullSystemInstruction,
                enableWebGrounding = webGroundingEnabled
            )
            else -> createModel(
                modelName = PRIMARY_MODEL_NAME,
                level = ThinkingLevel.MEDIUM,
                temperatureValue = effectiveTemp,
                maxTokens = maxTokens,
                systemInstructionText = fullSystemInstruction,
                enableWebGrounding = webGroundingEnabled
            )
        }
        // Fallback intentionally omits web grounding tool so unsupported-tool errors recover seamlessly.
        val fallback = createModel(
            modelName = FALLBACK_MODEL_NAME,
            level = ThinkingLevel.MINIMAL,
            temperatureValue = effectiveTemp,
            maxTokens = maxTokens,
            systemInstructionText = fullSystemInstruction,
            enableWebGrounding = false
        )
        cachedSignature = signature
        cachedPrimary = primary
        cachedFallback = fallback
        return primary to fallback
    }

    private fun isRecoverableWithFallback(e: Exception): Boolean {
        if (isAppCheckError(e)) return false
        val msg = e.message.orEmpty().lowercase()
        if (NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg)) return false
        if ("api key" in msg || "permission denied" in msg || "unauthorized" in msg) return false
        if (e is RequestTimeoutException || e is QuotaExceededException || e is ServerException) {
            return true
        }
        // Also fall back if primary model hits serialization, response-stopped, empty output, tool mismatch, or 404/429/5xx issues
        return "400" !in msg || "thinking" in msg || "model" in msg || "tool" in msg || "search" in msg || "grounding" in msg
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        primaryTimeoutMs: Long = PRIMARY_TOTAL_TIMEOUT_MS,
        block: suspend (GenerativeModel) -> T
    ): T {
        if (primary === fallback) {
            return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
        }
        try {
            return withTimeout(primaryTimeoutMs) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${primaryTimeoutMs}ms; falling back to $FALLBACK_MODEL_NAME", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isRecoverableWithFallback(e)) {
                throw e
            }
            Log.w(TAG, "Primary model failed (${e.message}); falling back to $FALLBACK_MODEL_NAME", e)
        }

        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    private suspend fun <T> runWithAppCheckRecovery(block: suspend () -> T): T {
        if (!ensureFirebaseInitialized(appContext)) {
            throw IllegalStateException(
                "Firebase is not configured in this APK build (missing google-services.json resources). Install the configured Voxa APK."
            )
        }
        val usingDebug = getAppCheckStatusInfo(appContext).isUsingDebugProvider
        val cooldownMs = getAppCheckCooldownRemainingMs(appContext)
        if (cooldownMs > 0L) {
            val remainingSeconds = ((cooldownMs + 999L) / 1000L).toInt()
            val backoffError = AppCheckBackoffException(
                remainingSeconds = remainingSeconds,
                message = "Too many attempts. Waiting ${remainingSeconds}s before retrying App Check."
            )
            throw IllegalStateException(
                buildAppCheckDiagnosticMessage(backoffError, backoffError, usingDebug),
                backoffError
            )
        }

        var preflightTimedOut = false
        if (!appCheckReadyThisSession) {
            // Single-flight preflight check with realistic timeout for reCAPTCHA attestation.
            // If it fails explicitly, abort immediately instead of firing a second failing call in block().
            val initialResult = withTimeoutOrNull(APP_CHECK_PREFLIGHT_MS) {
                ensureAppCheckTokenReady(appContext, forceRefresh = false)
            }
            when {
                initialResult == null -> {
                    preflightTimedOut = true
                    Log.w(TAG, "App Check preflight timed out after ${APP_CHECK_PREFLIGHT_MS}ms; attempting request once.")
                }
                initialResult.isSuccess -> {
                    appCheckReadyThisSession = true
                }
                else -> {
                    val err = initialResult.exceptionOrNull()
                        ?: IllegalStateException("Firebase App Check token exchange failed.")
                    throw IllegalStateException(
                        buildAppCheckDiagnosticMessage(err, err, usingDebug),
                        err
                    )
                }
            }
        }

        return try {
            val value = block()
            appCheckReadyThisSession = true
            value
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isAppCheckError(e)) {
                throw e
            }
            appCheckReadyThisSession = false
            // Never trigger forceRefresh when rate-limited or after a preflight timeout.
            if (preflightTimedOut || isAppCheckRateLimitError(e) || getAppCheckCooldownRemainingMs(appContext) > 0L) {
                recordAppCheckFailure(appContext, e)
                throw IllegalStateException(
                    buildAppCheckDiagnosticMessage(e, null, usingDebug),
                    e
                )
            }
            Log.w(TAG, "Gemini rejected App Check token; performing single refresh retry.", e)
            val refreshResult = withTimeoutOrNull(APP_CHECK_RECOVERY_MS) {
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
                        recordAppCheckFailure(appContext, retryError)
                        throw IllegalStateException(
                            buildAppCheckDiagnosticMessage(retryError, null, usingDebug),
                            retryError
                        )
                    }
                    throw retryError
                }
            } else {
                val refreshErr = refreshResult?.exceptionOrNull()
                if (refreshErr != null) {
                    recordAppCheckFailure(appContext, refreshErr)
                } else {
                    recordAppCheckFailure(appContext, e)
                }
                throw IllegalStateException(
                    buildAppCheckDiagnosticMessage(e, refreshErr, usingDebug),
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
                cleaned[cleaned.lastIndex] = roleName to "${cleaned.last().second}\n\n$text"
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

    private suspend fun collectModelStream(
        model: GenerativeModel,
        sdkHistory: List<Content>,
        userTurnContent: Content,
        firstTokenTimeoutMs: Long,
        onResetStream: () -> Unit,
        onTokenAccumulated: (String) -> Unit
    ): AiStreamResult {
        onResetStream()
        val accumulated = StringBuilder()
        val citationMap = LinkedHashMap<String, CitationSource>()
        val receivedFirstText = java.util.concurrent.atomic.AtomicBoolean(false)
        val stream = if (sdkHistory.isEmpty()) {
            model.generateContentStream(userTurnContent)
        } else {
            val chat = model.startChat(history = sdkHistory)
            chat.sendMessageStream(userTurnContent)
        }

        coroutineScope {
            val startTime = System.currentTimeMillis()
            val watchdog = launch {
                delay(firstTokenTimeoutMs)
                if (!receivedFirstText.get()) {
                    throw FirstTokenTimeoutException("No first token within ${firstTokenTimeoutMs}ms")
                }
            }
            try {
                stream.collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        if (receivedFirstText.compareAndSet(false, true)) {
                            watchdog.cancel()
                            Log.d(TAG, "First token arrived in ${System.currentTimeMillis() - startTime}ms")
                        }
                        accumulated.append(delta)
                        onTokenAccumulated(accumulated.toString())
                    }
                    chunk.candidates.firstOrNull()?.groundingMetadata?.groundingChunks?.forEach { gChunk ->
                        val web = gChunk.web ?: return@forEach
                        val uri = web.uri?.trim().orEmpty()
                        if (isSafeHttpUrl(uri) && citationMap.size < MAX_CITATIONS && !citationMap.containsKey(uri)) {
                            val title = web.title?.trim().orEmpty()
                                .ifBlank { web.domain?.trim().orEmpty() }
                                .ifBlank { uri.removePrefix("https://").removePrefix("http://").substringBefore("/") }
                                .take(100)
                            citationMap[uri] = CitationSource(title = title, uri = uri)
                        }
                    }
                }
            } finally {
                watchdog.cancel()
            }
        }

        val finalText = accumulated.toString().trim()
        if (finalText.isEmpty()) {
            throw IllegalStateException("Model returned empty stream output.")
        }
        return AiStreamResult(text = finalText, citations = citationMap.values.toList())
    }

    private fun isTextLikeMime(mimeType: String, displayName: String): Boolean {
        val lowerMime = mimeType.lowercase()
        val lowerName = displayName.lowercase()
        return lowerMime.startsWith("text/") ||
            lowerMime == "application/json" ||
            lowerMime == "application/xml" ||
            lowerName.endsWith(".txt") ||
            lowerName.endsWith(".md") ||
            lowerName.endsWith(".csv") ||
            lowerName.endsWith(".json")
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
        attachedDocument: AttachedDocument? = null,
        webGroundingEnabled: Boolean = false,
        isVoiceConversation: Boolean,
        onResetStream: () -> Unit,
        onTokenAccumulated: (String) -> Unit
    ): AiStreamResult {
        if (!ensureFirebaseInitialized(appContext)) {
            throw IllegalStateException(
                "Firebase is not configured in this APK build (missing google-services.json resources). Install the configured Voxa APK."
            )
        }
        val sdkHistory: List<Content> = buildSanitizedHistory(historyMessages)
        val (primary, fallback) = resolveModels(
            mode = mode,
            preset = preset,
            customLlm = customLlm,
            personalContext = personalContext,
            preferFastFirst = isVoiceConversation || attachedAudio != null,
            webGroundingEnabled = webGroundingEnabled
        )

        val effectivePrompt = when {
            attachedAudio != null && isVoiceConversation ->
                "Listen carefully to the user's recorded voice question and answer it directly and helpfully right away. (Voice mode: reply naturally in 2 to 4 clear spoken sentences unless detailed steps are requested.)"
            attachedAudio != null ->
                "Listen carefully to the user's recorded voice question and answer it directly, accurately, and clearly."
            isVoiceConversation ->
                "$userPrompt\n\n(Voice mode: answer directly in 2 to 4 natural spoken sentences unless detailed steps are requested.)"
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
            if (attachedDocument != null) {
                if (isTextLikeMime(attachedDocument.mimeType, attachedDocument.displayName)) {
                    val decoded = attachedDocument.bytes.toString(Charsets.UTF_8).take(MAX_INLINE_TEXT_CHARS)
                    text("Attached file \"${attachedDocument.displayName}\":\n```\n$decoded\n```")
                } else {
                    inlineData(attachedDocument.bytes, attachedDocument.mimeType.ifBlank { "application/pdf" })
                }
            }
            text(effectivePrompt)
        }

        return runWithAppCheckRecovery {
            runWithFallback(primary, fallback) { model ->
                val firstTokenBudget = if (model === fallback) 20_000L else PRIMARY_FIRST_TOKEN_TIMEOUT_MS
                collectModelStream(
                    model = model,
                    sdkHistory = sdkHistory,
                    userTurnContent = userTurnContent,
                    firstTokenTimeoutMs = firstTokenBudget,
                    onResetStream = onResetStream,
                    onTokenAccumulated = onTokenAccumulated
                )
            }
        }
    }

    suspend fun extractMemoriesFromMessage(
        userMessage: String,
        existingMemories: List<PersonalMemory>
    ): List<ExtractedMemoryDraft> {
        val cleaned = userMessage.trim()
        if (cleaned.length < 10 || cleaned.endsWith("?")) return emptyList()
        if (!ensureFirebaseInitialized(appContext)) return emptyList()
        if (!appCheckReadyThisSession || getAppCheckCooldownRemainingMs(appContext) > 0L) return emptyList()

        val existingSummary = existingMemories.take(25).joinToString("\n") {
            "- ${it.title}: ${it.detail}"
        }
        val prompt = buildString {
            if (existingSummary.isNotBlank()) {
                append("EXISTING MEMORIES:\n").append(existingSummary).append("\n\n")
            }
            append("NEW USER MESSAGE:\n").append(cleaned.take(1000))
        }

        return try {
            val response = withTimeoutOrNull(10_000L) {
                memoryExtractionModel.generateContent(prompt)
            } ?: return emptyList()
            val rawJson = response.text?.trim().orEmpty()
            if (rawJson.isEmpty()) return emptyList()
            val root = JSONObject(rawJson)
            val arr = root.optJSONArray("memories") ?: return emptyList()
            val existingKeys = existingMemories.map {
                "${it.title.lowercase().trim()}|${it.detail.lowercase().trim()}"
            }.toSet()
            buildList {
                for (i in 0 until arr.length().coerceAtMost(2)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val title = obj.optString("title").trim().take(80)
                    val detail = obj.optString("detail").trim().take(400)
                    val catRaw = obj.optString("category", "PERSONAL")
                    val key = "${title.lowercase()}|${detail.lowercase()}"
                    if (title.isNotEmpty() && detail.isNotEmpty() && key !in existingKeys) {
                        add(
                            ExtractedMemoryDraft(
                                title = title,
                                detail = detail,
                                category = MemoryCategory.fromWireName(catRaw)
                            )
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Background memory extraction skipped: ${e.message}")
            emptyList()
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
