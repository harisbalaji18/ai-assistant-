package com.example.model

import com.example.ui.theme.ThemeMode
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatExportFormatterTest {

    @Test
    fun sortConversationsPinnedFirst_placesPinnedAheadOfNewerUnpinned() {
        val olderPinned = ChatConversation(
            id = "pinned-old",
            title = "Pinned Old",
            pinned = true,
            updatedAt = Timestamp(100, 0)
        )
        val newerPinned = ChatConversation(
            id = "pinned-new",
            title = "Pinned New",
            pinned = true,
            updatedAt = Timestamp(300, 0)
        )
        val newestUnpinned = ChatConversation(
            id = "unpinned-newest",
            title = "Newest Unpinned",
            pinned = false,
            updatedAt = Timestamp(999, 0)
        )
        val oldestUnpinned = ChatConversation(
            id = "unpinned-oldest",
            title = "Oldest Unpinned",
            pinned = false,
            updatedAt = Timestamp(10, 0)
        )

        val sorted = sortConversationsPinnedFirst(
            listOf(oldestUnpinned, olderPinned, newestUnpinned, newerPinned)
        )

        assertEquals(
            listOf("pinned-new", "pinned-old", "unpinned-newest", "unpinned-oldest"),
            sorted.map { it.id }
        )
    }

    @Test
    fun formatConversationAsMarkdown_includesAttachmentsCitationsAndSkipsStreaming() {
        val messages = listOf(
            ChatMessage(
                id = "m1",
                role = MessageRole.USER,
                content = "Summarize this PDF",
                hasFileAttachment = true,
                attachmentName = "report.pdf"
            ),
            ChatMessage(
                id = "m2",
                role = MessageRole.ASSISTANT,
                content = "Here is the summary.",
                citations = listOf(
                    CitationSource(title = "Example Docs", uri = "https://example.com/docs")
                )
            ),
            ChatMessage(
                id = "m3",
                role = MessageRole.ASSISTANT,
                content = "Partial streaming text",
                isStreaming = true
            )
        )

        val markdown = formatConversationAsMarkdown(
            title = "Quarterly Report",
            messages = messages,
            exportedAtMillis = 1_700_000_000_000L
        )

        assertTrue(markdown.contains("# Quarterly Report"))
        assertTrue(markdown.contains("> Attached file: report.pdf"))
        assertTrue(markdown.contains("### You"))
        assertTrue(markdown.contains("### Voxa"))
        assertTrue(markdown.contains("**Sources:**"))
        assertTrue(markdown.contains("- [Example Docs](https://example.com/docs)"))
        assertFalse(markdown.contains("Partial streaming text"))
    }

    @Test
    fun isSafeHttpUrl_allowsOnlyHttpAndHttps() {
        assertTrue(isSafeHttpUrl("https://developer.android.com"))
        assertTrue(isSafeHttpUrl("http://example.com/page"))
        assertFalse(isSafeHttpUrl("javascript:alert(1)"))
        assertFalse(isSafeHttpUrl("file:///etc/passwd"))
        assertFalse(isSafeHttpUrl("intent://foo"))
        assertFalse(isSafeHttpUrl(""))
    }

    @Test
    fun themeModeFromWireName_parsesCaseInsensitivelyAndDefaultsToSystem() {
        assertEquals(ThemeMode.DARK, ThemeMode.fromWireName("dark"))
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromWireName("LIGHT"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromWireName("system"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromWireName("unknown"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromWireName(null))
    }
}
