package com.example.ai

import android.util.Log
import com.example.model.AssistantMode
import com.example.model.ChatMessage
import com.example.model.MessageRole
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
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

class VoxaAiRepository {

    private val primaryModels by lazy {
        mutableMapOf<AssistantMode, GenerativeModel>()
    }

    private val fallbackModels by lazy {
        mutableMapOf<AssistantMode, GenerativeModel>()
    }

    private fun createModel(
        modelName: String,
        level: ThinkingLevel,
        mode: AssistantMode
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
            temperature = 0.7f
        },
        systemInstruction = content {
            text(mode.systemPrompt)
        }
    )

    private fun getPrimaryModel(mode: AssistantMode): GenerativeModel =
        primaryModels.getOrPut(mode) {
            // gemini-4-hydrogen requires ThinkingLevel.LOW or higher (MINIMAL throws HTTP 400).
            createModel(
                modelName = PRIMARY_MODEL_NAME,
                level = ThinkingLevel.LOW,
                mode = mode
            )
        }

    private fun getFallbackModel(mode: AssistantMode): GenerativeModel =
        fallbackModels.getOrPut(mode) {
            createModel(
                modelName = FALLBACK_MODEL_NAME,
                level = ThinkingLevel.MINIMAL,
                mode = mode
            )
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
        mode: AssistantMode,
        block: suspend (GenerativeModel) -> T
    ): T {
        val primary = getPrimaryModel(mode)
        val fallback = getFallbackModel(mode)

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

    suspend fun streamReply(
        mode: AssistantMode,
        historyMessages: List<ChatMessage>,
        userPrompt: String,
        isVoiceConversation: Boolean,
        onResetStream: () -> Unit,
        onTokenAccumulated: (String) -> Unit
    ): String {
        val sdkHistory: List<Content> = historyMessages
            .filter { it.content.isNotBlank() && !it.isStreaming }
            .takeLast(16)
            .map { msg ->
                val roleName = if (msg.role == MessageRole.USER) "user" else "model"
                content(roleName) { text(msg.content) }
            }

        val effectivePrompt = if (isVoiceConversation) {
            "$userPrompt\n\n(Voice mode note: Reply naturally and concisely so it sounds great spoken aloud, around 2 to 4 clear sentences unless detailed steps are needed.)"
        } else {
            userPrompt
        }

        return runWithFallback(mode) { model ->
            onResetStream()
            val chat = model.startChat(history = sdkHistory)
            val accumulated = StringBuilder()
            chat.sendMessageStream(effectivePrompt).collect { chunk ->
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
