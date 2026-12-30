package com.aiguitarcoach

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.aiguitarcoach.ui.components.MdBlockKind
import com.aiguitarcoach.ui.components.bulletContent
import com.aiguitarcoach.ui.components.isBulletLine
import com.aiguitarcoach.ui.components.numberedParts
import com.aiguitarcoach.ui.components.parseInline
import com.aiguitarcoach.ui.components.splitBlocks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for den omskrevne Markdown-renderer:
 * - bullets (-, *, •) strippes med præcis ét tegn, så åbnings-** ikke sluges
 * - **fed**, *kursiv*, ***fed kursiv*** og `kode` parses korrekt
 * - uafsluttede markører forbliver bogstavelige
 * - blok-opdeling ved blank linje ELLER type-skift
 */
class MarkdownTextTest {

    private fun parse(text: String) = parseInline(text, Color.Transparent)

    @Test
    fun `bulletContent strips exactly one marker`() {
        assertEquals("Punkt", bulletContent("- Punkt"))
        assertEquals("Punkt", bulletContent("* Punkt"))
        assertEquals("Punkt", bulletContent("• Punkt"))
        // Det gamle bug: trimStart('-','*',' ') slugte også åbnings-** — nu strippes kun bullettegn.
        assertEquals("**Brug kun spidsen.**", bulletContent("* **Brug kun spidsen.**"))
        assertEquals("**Vigtigt:**", bulletContent("- **Vigtigt:**"))
    }

    @Test
    fun `isBulletLine requires whitespace after marker`() {
        assertTrue(isBulletLine("- Punkt"))
        assertTrue(isBulletLine("* Punkt"))
        assertTrue(isBulletLine("• Punkt"))
        assertFalse(isBulletLine("*kursiv tekst*"))
        assertFalse(isBulletLine("Almindelig tekst"))
        assertFalse(isBulletLine("-- dobbelt streg"))
    }

    @Test
    fun `bold with colon inside markers`() {
        val result = parse("**Tjek dit tryk:**")
        assertEquals("Tjek dit tryk:", result.text)
        assertTrue(result.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
    }

    @Test
    fun `bold at bullet start leaves no stray markers`() {
        val content = bulletContent("* **Brug kun spidsen:** hold den stille")
        val result = parse(content)
        assertEquals("Brug kun spidsen: hold den stille", result.text)
        assertFalse(result.text.contains("**"))
        assertFalse(result.text.contains("*"))
        assertTrue(result.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
    }

    @Test
    fun `italic and bold-italic`() {
        val italic = parse("Spil *langsomt* først")
        assertEquals("Spil langsomt først", italic.text)
        assertTrue(italic.spanStyles.any { it.item.fontStyle == FontStyle.Italic })
        assertFalse(italic.spanStyles.any { it.item.fontWeight == FontWeight.Bold })

        val boldItalic = parse("***virkelig vigtigt***")
        assertEquals("virkelig vigtigt", boldItalic.text)
        assertTrue(boldItalic.spanStyles.any {
            it.item.fontWeight == FontWeight.Bold && it.item.fontStyle == FontStyle.Italic
        })
    }

    @Test
    fun `inline code span`() {
        val result = parse("Brug `Em` her")
        assertEquals("Brug Em her", result.text)
        assertTrue(result.spanStyles.any { it.item.background != Color.Unspecified })
    }

    @Test
    fun `unclosed markers stay literal`() {
        val result = parse("2 * 3 = 6")
        assertEquals("2 * 3 = 6", result.text)
        assertTrue(result.spanStyles.isEmpty())
        val unclosed = parse("**glemt lukning")
        assertEquals("**glemt lukning", unclosed.text)
    }

    @Test
    fun `splitBlocks splits on kind change without blank line`() {
        val text = "Intro her\n- punkt et\n- punkt to\nAfsnit igen\n1. nummereret"
        val blocks = splitBlocks(text)
        assertEquals(
            listOf(
                MdBlockKind.TEXT,
                MdBlockKind.BULLET,
                MdBlockKind.TEXT,
                MdBlockKind.NUMBERED
            ),
            blocks.map { it.kind }
        )
        assertEquals(2, blocks[1].lines.size)
    }

    @Test
    fun `splitBlocks splits on blank lines`() {
        val blocks = splitBlocks("Første afsnit.\n\nAndet afsnit.")
        assertEquals(2, blocks.size)
        assertTrue(blocks.all { it.kind == MdBlockKind.TEXT })
    }

    @Test
    fun `numberedParts parses index and rest`() {
        assertEquals("2" to "Gør sådan her", numberedParts("2. Gør sådan her"))
        assertEquals("10" to "Sidste punkt", numberedParts("10) Sidste punkt"))
        assertNotNull(numberedParts("3. Tre"))
        assertEquals(null, numberedParts("Ikke nummereret"))
    }
}
