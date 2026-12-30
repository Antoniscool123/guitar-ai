package com.aiguitarcoach.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aiguitarcoach.ui.theme.GuitarShapes
import com.aiguitarcoach.ui.theme.GuitarTheme
import com.aiguitarcoach.ui.theme.MonospaceTabTextStyle
import com.aiguitarcoach.ui.theme.tabularStyle

/**
 * Letvægts Markdown-renderer til coach-svar:
 * **fed**, *kursiv*, ***fed kursiv***, `kode`, punktopstillinger
 * (-, * og •) og nummererede lister samt fenced kode/tab-blokke.
 * Kodeblokke får vandret scroll (ingen wrapping på ASCII-tabs).
 */
@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    // Roligere linjehøjde til lange svar (1,5×).
    val bodyStyle = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp)
    Column(modifier = modifier) {
        val blocks = remember(text) { splitBlocks(text) }
        blocks.forEach { block ->
            when (block.kind) {
                MdBlockKind.CODE -> {
                    val lines = block.lines
                    val hasClosingFence =
                        lines.size > 1 && lines.last().trimStart().startsWith("```")
                    val code = lines.drop(1).let { if (hasClosingFence) it.dropLast(1) else it }
                        .joinToString("\n")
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
                    Spacer(modifier = Modifier.height(6.dp))
                }
                MdBlockKind.BULLET -> {
                    block.lines.forEach { line ->
                        Row(modifier = Modifier.padding(vertical = 3.dp)) {
                            Text(
                                text = "•  ",
                                style = bodyStyle,
                                color = scheme.onSurfaceVariant
                            )
                            Text(
                                text = rememberInlineMarkdown(bulletContent(line)),
                                style = bodyStyle,
                                color = scheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                MdBlockKind.NUMBERED -> {
                    block.lines.forEach { line ->
                        val parts = numberedParts(line)
                        if (parts != null) {
                            Row(modifier = Modifier.padding(vertical = 3.dp)) {
                                Text(
                                    text = parts.first + ".  ",
                                    style = tabularStyle(bodyStyle),
                                    color = scheme.onSurfaceVariant
                                )
                                Text(
                                    text = rememberInlineMarkdown(parts.second),
                                    style = bodyStyle,
                                    color = scheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
                MdBlockKind.TEXT -> {
                    Text(
                        text = rememberInlineMarkdown(block.lines.joinToString("\n")),
                        style = bodyStyle,
                        color = scheme.onSurface,
                        modifier = Modifier.padding(vertical = 3.dp)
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

internal enum class MdBlockKind { TEXT, BULLET, NUMBERED, CODE }

internal data class MdBlock(val kind: MdBlockKind, val lines: List<String>)

private val NUMBERED_REGEX = Regex("^(\\d+)[.)]\\s+(.*)$")

/** Er linjen et punkttegn med efterfølgende mellemrum? (`*kursiv*` i linjestart er ikke punkt.) */
internal fun isBulletLine(line: String): Boolean {
    val t = line.trimStart()
    return t.length >= 2 && (t[0] == '-' || t[0] == '*' || t[0] == '•') && t[1].isWhitespace()
}

/**
 * Fjern præcis ét bullettegn fra linjestart.
 * (Tidligere blev hele tegnstrengen trimmet med trimStart('-','*',' '), som
 * også slugte åbnings-`**` i fx "* **Brug kun spidsen...**" — lukke-`**` blev
 * så stående bogstaveligt.)
 */
internal fun bulletContent(line: String): String {
    val t = line.trimStart()
    return if (t.isNotEmpty() && (t[0] == '-' || t[0] == '*' || t[0] == '•')) {
        t.substring(1).trimStart()
    } else {
        t
    }
}

/** Nummeret og resten af en nummereret linje, fx ("2", "Gør sådan") — eller null. */
internal fun numberedParts(line: String): Pair<String, String>? {
    val match = NUMBERED_REGEX.find(line.trim()) ?: return null
    return match.groupValues[1] to match.groupValues[2]
}

private fun blockKindOf(line: String): MdBlockKind = when {
    isBulletLine(line) -> MdBlockKind.BULLET
    NUMBERED_REGEX.containsMatchIn(line.trimStart()) -> MdBlockKind.NUMBERED
    else -> MdBlockKind.TEXT
}

/**
 * Opdel i typede blokke: afsnit brydes ved blank linje ELLER type-skift
 * (tekst ↔ punkt ↔ nummereret ↔ kode), så blandede svar renderes korrekt
 * uden at bullettegn efterlades i brødteksten.
 */
internal fun splitBlocks(text: String): List<MdBlock> {
    val result = mutableListOf<MdBlock>()
    val current = mutableListOf<String>()
    var currentKind: MdBlockKind? = null
    var inCode = false

    fun flush() {
        if (current.isNotEmpty()) {
            result.add(MdBlock(currentKind ?: MdBlockKind.TEXT, current.toList()))
            current.clear()
        }
        currentKind = null
    }

    for (line in text.lines()) {
        when {
            line.trimStart().startsWith("```") -> {
                if (!inCode) {
                    flush()
                    currentKind = MdBlockKind.CODE
                    current.add(line)
                    inCode = true
                } else {
                    current.add(line)
                    flush()
                    inCode = false
                }
            }
            inCode -> current.add(line)
            line.isBlank() -> flush()
            else -> {
                val kind = blockKindOf(line)
                if (currentKind != null && currentKind != kind) flush()
                currentKind = kind
                current.add(line)
            }
        }
    }
    flush()
    return result
}

/**
 * Inline-parser: ***fed kursiv***, **fed**, *kursiv* og `kode`.
 * Ren funktion — kan memoizeres med remember. Uafsluttede markører
 * udskrives bogstaveligt (en enkelt * i fx "2 * 3" forbliver intakt).
 */
internal fun parseInline(input: String, codeBackground: Color): AnnotatedString = buildAnnotatedString {
    var i = 0
    val n = input.length

    fun appendRunToNextSpecial(from: Int): Int {
        var next = n
        var j = from
        while (j < n) {
            val c = input[j]
            if (c == '*' || c == '`') {
                next = j
                break
            }
            j++
        }
        append(input.substring(from, next))
        return next
    }

    while (i < n) {
        i = when {
            input.startsWith("***", i) -> {
                val end = input.indexOf("***", i + 3)
                if (end > i + 3) {
                    withStyle(
                        SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)
                    ) {
                        append(input.substring(i + 3, end))
                    }
                    end + 3
                } else {
                    append(input[i])
                    i + 1
                }
            }
            input.startsWith("**", i) -> {
                val end = input.indexOf("**", i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                        append(input.substring(i + 2, end))
                    }
                    end + 2
                } else {
                    append(input[i])
                    i + 1
                }
            }
            input[i] == '*' -> {
                val end = input.indexOf('*', i + 1)
                if (end > i + 1) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(input.substring(i + 1, end))
                    }
                    end + 1
                } else {
                    append(input[i])
                    i + 1
                }
            }
            input[i] == '`' -> {
                val end = input.indexOf('`', i + 1)
                if (end > i + 1) {
                    withStyle(
                        SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground)
                    ) {
                        append(input.substring(i + 1, end))
                    }
                    end + 1
                } else {
                    append(input[i])
                    i + 1
                }
            }
            else -> appendRunToNextSpecial(i)
        }
    }
}
