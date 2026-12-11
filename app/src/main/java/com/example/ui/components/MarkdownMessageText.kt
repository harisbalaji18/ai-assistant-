package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.JetBrainsMonoFamily

private sealed interface MarkdownBlock {
    data class TextBlock(val lines: List<String>) : MarkdownBlock
    data class CodeBlock(val language: String, val code: String) : MarkdownBlock
    data class TableBlock(val headers: List<String>, val rows: List<List<String>>) : MarkdownBlock
}

private val NUMBERED_LIST_REGEX = Regex("^(\\d+\\.)\\s+(.*)$")
private val TABLE_SEPARATOR_REGEX = Regex("^\\|?\\s*:?-+:?\\s*(\\|\\s*:?-+:?\\s*)+\\|?$")

@Composable
fun MarkdownMessageText(
    markdown: String,
    textColor: Color,
    modifier: Modifier = Modifier,
    onCodeCopied: (() -> Unit)? = null
) {
    val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }
    val codeBackground = MaterialTheme.colorScheme.surfaceContainerLow
    val inlineCodeBg = MaterialTheme.colorScheme.surfaceContainerHighest
    val accentColor = MaterialTheme.colorScheme.primary
    val clipboardManager = LocalClipboardManager.current

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        blocks.forEach { block ->
            when (block) {
                is MarkdownBlock.TableBlock -> {
                    MarkdownDataTable(
                        headers = block.headers,
                        rows = block.rows,
                        textColor = textColor,
                        inlineCodeBg = inlineCodeBg,
                        accentColor = accentColor
                    )
                }

                is MarkdownBlock.CodeBlock -> {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = codeBackground,
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = block.language.ifBlank { "code" }.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                IconButton(
                                    onClick = {
                                        clipboardManager.setText(AnnotatedString(block.code))
                                        onCodeCopied?.invoke()
                                    },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ContentCopy,
                                        contentDescription = stringResource(R.string.chat_copy),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(12.dp)
                            ) {
                                Text(
                                    text = block.code,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 12.5.sp,
                                    lineHeight = 19.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                is MarkdownBlock.TextBlock -> {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        block.lines.forEach { rawLine ->
                            val trimmed = rawLine.trim()
                            val numberedMatch = NUMBERED_LIST_REGEX.matchEntire(trimmed)
                            when {
                                trimmed == "---" || trimmed == "***" -> {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                                        modifier = Modifier.padding(vertical = 4.dp)
                                    )
                                }

                                trimmed.startsWith("### ") -> {
                                    Text(
                                        text = buildInlineStyledText(
                                            trimmed.removePrefix("### "),
                                            inlineCodeBg,
                                            accentColor
                                        ),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = textColor,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }

                                trimmed.startsWith("## ") -> {
                                    Text(
                                        text = buildInlineStyledText(
                                            trimmed.removePrefix("## "),
                                            inlineCodeBg,
                                            accentColor
                                        ),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = textColor,
                                        modifier = Modifier.padding(top = 6.dp)
                                    )
                                }

                                trimmed.startsWith("# ") -> {
                                    Text(
                                        text = buildInlineStyledText(
                                            trimmed.removePrefix("# "),
                                            inlineCodeBg,
                                            accentColor
                                        ),
                                        style = MaterialTheme.typography.titleLarge,
                                        color = textColor,
                                        modifier = Modifier.padding(top = 6.dp)
                                    )
                                }

                                trimmed.startsWith("> ") -> {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(IntrinsicSize.Min)
                                            .padding(vertical = 2.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(3.dp)
                                                .fillMaxHeight()
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(accentColor)
                                        )
                                        Text(
                                            text = buildInlineStyledText(
                                                trimmed.removePrefix("> "),
                                                inlineCodeBg,
                                                accentColor
                                            ),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }

                                numberedMatch != null -> {
                                    val numberPrefix = numberedMatch.groupValues[1]
                                    val bodyText = numberedMatch.groupValues[2]
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Text(
                                            text = numberPrefix,
                                            style = MaterialTheme.typography.bodyLarge.copy(
                                                fontWeight = FontWeight.SemiBold
                                            ),
                                            color = accentColor
                                        )
                                        Text(
                                            text = buildInlineStyledText(
                                                bodyText,
                                                inlineCodeBg,
                                                accentColor
                                            ),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = textColor,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }

                                trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ") -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .padding(top = 9.dp)
                                                .size(5.dp)
                                                .clip(RoundedCornerShape(50))
                                                .background(accentColor)
                                        )
                                        Text(
                                            text = buildInlineStyledText(
                                                trimmed.drop(2),
                                                inlineCodeBg,
                                                accentColor
                                            ),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = textColor,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }

                                trimmed.isNotEmpty() -> {
                                    Text(
                                        text = buildInlineStyledText(
                                            trimmed,
                                            inlineCodeBg,
                                            accentColor
                                        ),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = textColor
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MarkdownDataTable(
    headers: List<String>,
    rows: List<List<String>>,
    textColor: Color,
    inlineCodeBg: Color,
    accentColor: Color
) {
    val colCount = maxOf(headers.size, rows.maxOfOrNull { it.size } ?: 0)
    if (colCount == 0) return

    // Compute a uniform width per column across header + all body rows so columns stay aligned
    val colWidths = remember(headers, rows, colCount) {
        List(colCount) { col ->
            val maxChars = maxOf(
                headers.getOrNull(col)?.length ?: 0,
                rows.maxOfOrNull { it.getOrNull(col)?.length ?: 0 } ?: 0
            )
            (maxChars * 7.8f + 32f).dp.coerceIn(108.dp, 224.dp)
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            Column(modifier = Modifier.width(IntrinsicSize.Max)) {
                // Header row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                        .padding(vertical = 10.dp, horizontal = 8.dp)
                ) {
                    for (col in 0 until colCount) {
                        val cell = headers.getOrNull(col).orEmpty()
                        Text(
                            text = buildInlineStyledText(cell, inlineCodeBg, accentColor),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier
                                .width(colWidths[col])
                                .padding(horizontal = 8.dp)
                        )
                    }
                }

                // Body rows
                rows.forEachIndexed { rowIndex, row ->
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )
                    val rowBg = if (rowIndex % 2 == 1) {
                        MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.65f)
                    } else {
                        Color.Transparent
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(rowBg)
                            .padding(vertical = 9.dp, horizontal = 8.dp)
                    ) {
                        for (col in 0 until colCount) {
                            val cell = row.getOrNull(col).orEmpty()
                            Text(
                                text = buildInlineStyledText(cell, inlineCodeBg, accentColor),
                                style = MaterialTheme.typography.bodyMedium,
                                color = textColor,
                                modifier = Modifier
                                    .width(colWidths[col])
                                    .padding(horizontal = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun splitTableRow(line: String): List<String> {
    var trimmed = line.trim()
    if (trimmed.startsWith("|")) trimmed = trimmed.drop(1)
    if (trimmed.endsWith("|")) trimmed = trimmed.dropLast(1)
    return trimmed.split("|").map { it.trim() }
}

private fun parseMarkdownBlocks(input: String): List<MarkdownBlock> {
    val result = mutableListOf<MarkdownBlock>()
    val lines = input.lines()
    val currentTextLines = mutableListOf<String>()
    var inCodeBlock = false
    var codeLang = ""
    val codeLines = mutableListOf<String>()

    fun flushText() {
        if (currentTextLines.isNotEmpty()) {
            result.add(MarkdownBlock.TextBlock(currentTextLines.toList()))
            currentTextLines.clear()
        }
    }

    var idx = 0
    while (idx < lines.size) {
        val line = lines[idx]
        val trimmed = line.trim()

        if (trimmed.startsWith("```")) {
            if (!inCodeBlock) {
                flushText()
                inCodeBlock = true
                codeLang = trimmed.removePrefix("```").trim()
                codeLines.clear()
            } else {
                result.add(MarkdownBlock.CodeBlock(codeLang, codeLines.joinToString("\n")))
                inCodeBlock = false
                codeLang = ""
                codeLines.clear()
            }
            idx++
            continue
        }

        if (inCodeBlock) {
            codeLines.add(line)
            idx++
            continue
        }

        // Detect GFM Markdown table: header line containing '|' followed by separator line
        val nextTrimmed = lines.getOrNull(idx + 1)?.trim().orEmpty()
        if (trimmed.contains("|") && TABLE_SEPARATOR_REGEX.matches(nextTrimmed)) {
            flushText()
            val headers = splitTableRow(trimmed)
            val rows = mutableListOf<List<String>>()
            idx += 2
            while (idx < lines.size) {
                val rowTrimmed = lines[idx].trim()
                if (rowTrimmed.isBlank() || !rowTrimmed.contains("|") || rowTrimmed.startsWith("```")) {
                    break
                }
                rows.add(splitTableRow(rowTrimmed))
                idx++
            }
            result.add(MarkdownBlock.TableBlock(headers, rows))
            continue
        }

        currentTextLines.add(line)
        idx++
    }

    if (inCodeBlock && codeLines.isNotEmpty()) {
        result.add(MarkdownBlock.CodeBlock(codeLang, codeLines.joinToString("\n")))
    }
    flushText()
    return result
}

private fun buildInlineStyledText(
    text: String,
    inlineCodeBg: Color,
    accentColor: Color
): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        when {
            text[i] == '[' -> {
                val closeBracket = text.indexOf("](", i + 1)
                val closeParen = if (closeBracket != -1) text.indexOf(')', closeBracket + 2) else -1
                if (closeBracket != -1 && closeParen != -1) {
                    val label = text.substring(i + 1, closeBracket)
                    val url = text.substring(closeBracket + 2, closeParen).trim()
                    val isSafeWebUrl = url.startsWith("https://", ignoreCase = true) ||
                        url.startsWith("http://", ignoreCase = true)
                    if (label.isNotEmpty() && isSafeWebUrl) {
                        withLink(
                            LinkAnnotation.Url(
                                url = url,
                                styles = TextLinkStyles(
                                    style = SpanStyle(
                                        color = accentColor,
                                        fontWeight = FontWeight.Medium,
                                        textDecoration = TextDecoration.Underline
                                    )
                                )
                            )
                        ) {
                            append(label)
                        }
                        i = closeParen + 1
                    } else {
                        append(text[i])
                        i++
                    }
                } else {
                    append(text[i])
                    i++
                }
            }

            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end != -1) {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                        append(text.substring(i + 2, end))
                    }
                    i = end + 2
                } else {
                    append(text[i])
                    i++
                }
            }

            text[i] == '*' && (i + 1 < text.length && text[i + 1] != ' ') -> {
                val end = text.indexOf('*', i + 1)
                if (end != -1) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(text.substring(i + 1, end))
                    }
                    i = end + 1
                } else {
                    append(text[i])
                    i++
                }
            }

            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end != -1) {
                    withStyle(
                        SpanStyle(
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 13.5.sp,
                            background = inlineCodeBg,
                            color = accentColor
                        )
                    ) {
                        append(" ${text.substring(i + 1, end)} ")
                    }
                    i = end + 1
                } else {
                    append(text[i])
                    i++
                }
            }

            else -> {
                append(text[i])
                i++
            }
        }
    }
}
