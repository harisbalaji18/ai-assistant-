package com.example.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun sortConversationsPinnedFirst(conversations: List<ChatConversation>): List<ChatConversation> {
    return conversations.sortedWith(
        compareByDescending<ChatConversation> { it.pinned }
            .thenByDescending { it.updatedAt?.seconds ?: 0L }
            .thenByDescending { it.updatedAt?.nanoseconds ?: 0 }
    )
}

fun formatConversationAsMarkdown(
    title: String,
    messages: List<ChatMessage>,
    exportedAtMillis: Long = System.currentTimeMillis()
): String {
    val cleanTitle = title.trim().ifBlank { "Voxa Conversation" }
    val dateFormat = SimpleDateFormat("MMM d, yyyy 'at' h:mm a", Locale.US)
    val sb = StringBuilder()
    sb.append("# ").append(cleanTitle).append("\n\n")
    sb.append("_Exported from Voxa on ").append(dateFormat.format(Date(exportedAtMillis))).append("_\n\n")

    messages.filter { !it.isStreaming && it.content.isNotBlank() }.forEach { msg ->
        val speaker = if (msg.role == MessageRole.USER) "You" else "Voxa"
        sb.append("### ").append(speaker).append("\n\n")
        if (msg.hasFileAttachment && !msg.attachmentName.isNullOrBlank()) {
            sb.append("> Attached file: ").append(msg.attachmentName).append("\n\n")
        } else if (msg.hasImageAttachment) {
            sb.append("> Attached photo\n\n")
        }
        sb.append(msg.content.trim()).append("\n")
        if (msg.citations.isNotEmpty()) {
            sb.append("\n**Sources:**\n")
            msg.citations.forEach { source ->
                val label = source.title.ifBlank { source.uri }
                sb.append("- [").append(label).append("](").append(source.uri).append(")\n")
            }
        }
        sb.append("\n---\n\n")
    }
    return sb.toString().trimEnd() + "\n"
}

fun isSafeHttpUrl(rawUrl: String): Boolean {
    val trimmed = rawUrl.trim()
    return trimmed.startsWith("https://", ignoreCase = true) ||
        trimmed.startsWith("http://", ignoreCase = true)
}
