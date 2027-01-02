package dev.echodesktop.app.captions

import dev.echodesktop.app.ui.player.StationClock
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CaptionPartsTest {
    private val folder = Files.createTempDirectory("echo-captions").toFile()
    private val parts = CaptionParts(folder, OkHttpClient())

    @AfterTest fun clean() { folder.deleteRecursively() }

    private fun entry(name: String, content: ByteArray): ByteArray {
        val header = ByteArray(512)
        name.toByteArray().copyInto(header)
        content.size.toString(8).padStart(11, '0').toByteArray().copyInto(header, 124)
        return header + content + ByteArray((512 - content.size % 512) % 512)
    }
    private fun sum(content: ByteArray) = MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }

    @Test
    fun `the files that are wanted leave the archive, and only if they are the right ones`() {
        val encoder = ByteArray(1300) { it.toByte() }
        val tokens = "a 1\n".toByteArray()
        val tar = entry("model/README.md", ByteArray(700)) + entry("model/encoder.onnx", encoder) + entry("model/tokens.txt", tokens) + ByteArray(1024)
        CaptionParts.unpack(tar.inputStream(), mapOf("encoder.onnx" to sum(encoder), "tokens.txt" to sum(tokens)), folder)
        assertEquals(setOf("encoder.onnx", "tokens.txt"), folder.list()!!.toSet())
        assertTrue(encoder.contentEquals(File(folder, "encoder.onnx").readBytes()))
        assertFailsWith<IOException> { CaptionParts.unpack(tar.inputStream(), mapOf("tokens.txt" to sum(encoder)), folder) }
        assertFailsWith<IOException> { CaptionParts.unpack(tar.inputStream(), mapOf("joiner.onnx" to sum(encoder)), folder) }
        assertFailsWith<IOException> { CaptionParts.unpack(tar.copyOf(1500).inputStream(), mapOf("encoder.onnx" to sum(encoder)), folder) }
    }

    @Test
    fun `a translation goes through English when it must`() {
        fun way(from: String, to: String) = parts.translations(from, to)?.map { it.name }
        assertEquals(listOf("fr-en"), way("fr", "en"))
        assertEquals(listOf("en-fr"), way("en", "fr"))
        assertEquals(listOf("de-en", "en-es"), way("de", "es"))
        assertEquals(emptyList(), way("fr", "fr"))
        assertNull(way("fr", "xx"))
        for (spoken in SpokenLanguage.entries) for (to in parts.targets) assertNotNull(parts.translations(spoken.code, to), "${spoken.code} to $to")
    }

    @Test
    fun `only what is not there has to be downloaded, until it is deleted`() {
        val toEnglish = parts.translations("fr", "en")!!
        assertEquals(SpokenLanguage.French.size + toEnglish.sumOf { it.size }, parts.missing(SpokenLanguage.French, toEnglish))
        File(parts.speech(SpokenLanguage.French).apply { mkdirs() }, "tokens.txt").writeText("a 1")
        assertEquals(toEnglish.sumOf { it.size }, parts.missing(SpokenLanguage.French, toEnglish))
        assertEquals(3, parts.keptBytes())
        parts.remove()
        assertEquals(0, folder.list()!!.size)
    }

    @Test
    fun `the clock runs between two reports of the engine and stops with it`() {
        var report = Triple(5_000L, false, 0L)
        val clock = StationClock { report }
        assertEquals(5_000, clock.now())
        report = Triple(5_000L, false, 700_000_000L)
        assertEquals(5_700, clock.now())
        report = Triple(5_000L, false, 9_000_000_000L)
        assertEquals(6_500, clock.now())
        report = Triple(5_000L, true, 9_100_000_000L)
        assertEquals(5_000, clock.now())
        report = Triple(6_000L, false, 9_200_000_000L)
        assertEquals(6_000, clock.now())
    }

    /** Downloads the real models: only when asked. */
    @Test
    fun `the real models arrive whole`() {
        val pair = System.getenv("ECHO_CAPTIONS_DOWNLOAD")
        assumeTrue(pair != null)
        val (from, to) = pair!!.split('-')
        val language = SpokenLanguage.of(from)!!
        val models = parts.translations(from, to)!!
        val start = System.nanoTime()
        var last = 0f
        parts.fetch(language, models, { false }) { last = it }
        println("DOWNLOAD $pair in ${(System.nanoTime() - start) / 1_000_000} ms, progress ended at $last, ${parts.keptBytes()} bytes kept")
        assertEquals(0, parts.missing(language, models))
    }
}
