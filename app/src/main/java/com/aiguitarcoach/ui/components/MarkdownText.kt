package com.aiguitarcoach.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.aiguitarcoach.ui.theme.GuitarShapes
import com.aiguitarcoach.ui.theme.GuitarTheme
import com.aiguitarcoach.ui.theme.MonospaceTabTextStyle
import com.aiguitarcoach.ui.theme.tabularStyle

/**
 * Letvægts Markdown-renderer til coach-svar:
 * **fed**, `kode`, punktopstillinger, nummererede lister og fenced kode/tab-blokke.
 * Kodeblokke får vandret scroll (ingen wrapping på ASCII-tabs).
 */
@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = modifier) {
        val blocks = remember(text) { splitBlocks(text) }
        blocks.forEach { block ->
            when {
                block.startsWith("```") -> {
                    val code = block.removePrefix("```").removeSuffix("```").trim('\n')
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(GuitarShapes.CodeBlock)
                            .background(scheme.surfaceContainerHigh)
                            .padding(12.dp)
                    ) {
                        Text(
                            text = code,
                            style = MonospaceTabTextStyle,
                            color = scheme.onSurface,
                            softWrap = false,
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        )
                    }
                    Spacer(modifier = Modifier.width(1.dp))
                }
                block.trimStart().startsWith("- ") || block.trimStart().startsWith("* ") -> {
                    block.lines().forEach { line ->
                        if (line.isNotBlank()) {
                            Row(modifier = Modifier.padding(vertical = 2.dp)) {
                                Text("•  ", style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant)
                                Text(
                                    text = rememberInlineMarkdown(line.trimStart().trimStart('-', '*', ' ')),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = scheme.onSurface
                                )
                            }
                        }
                    }
                }
                block.trimStart().matches(Regex("^\\d+\\..*")) -> {
                    block.lines().forEach { line ->
                        val match = Regex("^(\\d+)\\.\\s+(.*)$").find(line.trim())
                        if (match != null) {
                            Row(modifier = Modifier.padding(vertical = 2.dp)) {
                                Text(
                                    text = match.groupValues[1] + ".  ",
                                    style = tabularStyle(MaterialTheme.typography.bodyLarge),
                                    color = scheme.onSurfaceVariant
                                )
                                Text(
                                    text = rememberInlineMarkdown(match.groupValues[2]),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = scheme.onSurface
                                )
                            }
                        }
                    }
                }
                else -> {
                    Text(
                        text = rememberInlineMarkdown(block),
                        style = MaterialTheme.typography.bodyLarge,
                        color = scheme.onSurface,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            }
        }
    }
}

/** Memoiseret inline-formatering: genparser kun når linjen (eller kodefarven) ændrer sig. */
@Composable
private fun rememberInlineMarkdown(input: String): AnnotatedString {
    val codeBackground = GuitarTheme.colors.canvasMeasureBar
    return remember(input, codeBackground) { parseInline(input, codeBackground) }
}

/** Inline-parser: **bold** og `code`. Ren funktion — kan memoizeres med remember. */
private fun parseInline(input: String, codeBackground: Color): AnnotatedString = buildAnnotatedString {
    var remaining = input
    while (remaining.isNotEmpty()) {
        val boldStart = remaining.indexOf("**")
        val codeStart = remaining.indexOf('`')
        val nextBold = if (boldStart >= 0) boldStart else Int.MAX_VALUE
        val nextCode = if (codeStart >= 0) codeStart else Int.MAX_VALUE
        when {
            nextBold == Int.MAX_VALUE && nextCode == Int.MAX_VALUE -> {
                append(remaining)
                remaining = ""
            }
            nextBold < nextCode -> {
                append(remaining.substring(0, nextBold))
                val boldEnd = remaining.indexOf("**", nextBold + 2)
                if (boldEnd < 0) {
                    append(remaining.substring(nextBold))
                    remaining = ""
                } else {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                        append(remaining.substring(nextBold + 2, boldEnd))
                    }
                    remaining = remaining.substring(boldEnd + 2)
                }
            }
            else -> {
                append(remaining.substring(0, nextCode))
                val codeEnd = remaining.indexOf('`', nextCode + 1)
                if (codeEnd < 0) {
                    append(remaining.substring(nextCode))
                    remaining = ""
                } else {
                    withStyle(
                        SpanStyle(
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            background = codeBackground
                        )
                    ) {
                        append(remaining.substring(nextCode + 1, codeEnd))
                    }
                    remaining = remaining.substring(codeEnd + 1)
                }
            }
        }
    }
}

/** Opdel i afsnit / lister / kodeblokke så renderingen forbliver simpel og stabil. */
private fun splitBlocks(text: String): List<String> {
    val result = mutableListOf<String>()
    val current = StringBuilder()
    var inCode = false

    fun flush() {
        val value = current.toString().trim('\n')
        if (value.isNotBlank()) result.add(value)
        current.clear()
    }

    for (line in text.lines()) {
        when {
            line.trimStart().startsWith("```") -> {
                if (!inCode) {
                    flush()
                    current.append(line).append('\n')
                    inCode = true
                } else {
                    current.append(line)
                    flush()
                    inCode = false
                }
            }
            inCode -> current.append(line).append('\n')
            line.isBlank() -> flush()
            else -> current.append(line).append('\n')
        }
    }
    flush()
    return result
}
