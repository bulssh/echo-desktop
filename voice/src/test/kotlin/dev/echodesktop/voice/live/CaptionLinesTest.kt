package dev.echodesktop.voice.live

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CaptionLinesTest {
    private fun said(text: String, fromMs: Double = 0.0, sure: Float = 0.9f) = text.split(' ').mapIndexed { i, w -> SpokenPiece("▁$w", fromMs + i * 300, sure) }

    @Test
    fun `a sentence is a line`() {
        val lines = CaptionLines()
        val out = lines.add(said("Il est huit heures à Paris. Voici les titres"), emptyList(), 2_800.0)
        assertEquals(listOf("Il est huit heures à Paris.", "Voici les titres"), out.map { it.text })
        assertEquals(listOf(true, false), out.map { it.isWhole })
        assertEquals(1_800, out[1].startMs)
    }

    @Test
    fun `pieces make words, and what is not certain can change`() {
        val lines = CaptionLines()
        val bon = listOf(SpokenPiece("▁Bon", 0.0, 1f))
        assertEquals("Bonsoir", lines.add(bon, listOf(SpokenPiece("soir", 200.0, 1f)), 400.0).single().text)
        assertEquals("Bonjour", lines.add(listOf(SpokenPiece("jour", 200.0, 1f)), emptyList(), 600.0).single().text)
    }

    @Test
    fun `a silence ends a line, whether something follows or not`() {
        val lines = CaptionLines()
        lines.add(said("On écoute"), emptyList(), 500.0)
        assertTrue(lines.add(emptyList(), emptyList(), 2_500.0).single().isWhole)
        val next = lines.add(said("Et voilà", 9_000.0), emptyList(), 9_600.0).single()
        assertEquals("Et voilà" to 1L, next.text to next.id)
    }

    @Test
    fun `a long line is cut, after a comma if there is one`() {
        val words = List(40) { "parole" }
        assertTrue(CaptionLines().add(said(words.joinToString(" ")), emptyList(), 12_000.0).all { it.text.length <= 157 })
        val comma = words.toMutableList().also { it[13] = "parole," }.joinToString(" ")
        assertTrue(CaptionLines().add(said(comma), emptyList(), 12_000.0).first().text.endsWith(","))
    }

    @Test
    fun `a long line without a comma is cut before a word that begins a group`() {
        val words = List(40) { if (it == 15) "qui" else "parole" }.joinToString(" ")
        val (first, second) = CaptionLines().add(said(words), emptyList(), 12_000.0)
        assertTrue(first.text.endsWith("parole") && second.text.startsWith("qui"))
        assertEquals(40, CaptionLines().add(said(words), emptyList(), 12_000.0).sumOf { it.words.size })
    }

    @Test
    fun `a word that is not over waits`() {
        val lines = CaptionLines()
        assertEquals("tirée par", lines.add(said("tirée par une"), emptyList(), 650.0).single().text)
        assertEquals("tirée par une", lines.add(emptyList(), emptyList(), 1_000.0).single().text)
    }

    @Test
    fun `a space comes before its word`() {
        val space = listOf(SpokenPiece("▁", 600.0, 1f))
        assertEquals("Bonjour à", CaptionLines().add(said("Bonjour à"), space, 700.0).single().text)
        val lines = CaptionLines()
        lines.add(said("Bonjour à") + space, emptyList(), 2_000.0)
        assertEquals("Bonjour à tous", lines.add(listOf(SpokenPiece("tous", 800.0, 1f)), emptyList(), 1_200.0).single().text)
        val long = said(List(30) { "parole" }.joinToString(" ")).flatMap { listOf(SpokenPiece("▁", it.atMs, 1f), it) }
        assertEquals(30, CaptionLines().add(long, emptyList(), 12_000.0).sumOf { it.words.size })
    }

    @Test
    fun `unlikely words are not shown`() = assertTrue(CaptionLines().add(said("la la oh", sure = 0.2f), emptyList(), 900.0).isEmpty())
}
