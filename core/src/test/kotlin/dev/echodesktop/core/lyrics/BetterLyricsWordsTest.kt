package dev.echodesktop.core.lyrics

import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.Track
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BetterLyricsWordsTest {
    private val xml = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><body><div>""" +
        """<p begin="0:09.5" end="12.0"><span begin="9.5" end="9.9">Bril</span><span begin="9.9" end="10.4">liant</span> <span begin="10.5" end="12">light</span>""" +
        """<span ttm:role="x-bg"><span begin="11" end="12">(oh)</span></span></p>""" +
        """<p begin="00:01:30.500" end="1:32">Only a line</p></div></body></tt>"""

    @Test
    fun `syllables of a word stay together and backing vocals are left out`() {
        val lines = TimedText.parse(xml)!!
        assertEquals(listOf("Bril", "liant ", "light"), lines[0].map { it.text })
        assertEquals(listOf(9_500L, 9_900L, 10_500L), lines[0].map { it.startTime })
        assertEquals("Only a line" to 90_500L, lines[1].single().let { it.text to it.startTime })
    }

    @Test
    fun `text without word times, or that is something else, gives nothing`() {
        assertNull(TimedText.parse("""<tt><p begin="1" end="2">line</p></tt>"""))
        assertNull(TimedText.parse("nothing"))
        assertNull(TimedText.parse("""<!DOCTYPE tt [<!ENTITY x SYSTEM "file:///etc/hosts">]><tt><p begin="1">&x;</p></tt>"""))
    }

    @Test
    fun `QRC lines are read without the credits`() {
        val text = "[ti:Song]\n[0,900]Song (0,400)- Ann(400,500)\n[900,500]Lyrics by：(900,200)Ann(1100,300)\n[2000,900]Hey (2000,400)(you)(2400,500)\n"
        val lines = QrcText.parse(text)!!
        assertEquals(listOf("Hey ", "(you)"), lines.single().map { it.text })
        assertEquals(2_900L, lines.single().last().endTime)
        assertNull(QrcText.parse("[00:01.00]line"))
    }

    @Test
    fun `the exact question is asked first, then looser ones`() = runBlocking {
        val asked = mutableListOf<String>()
        val track = Track("private-id", "Song", artists = listOf(Artist("a", "Ann")), album = Album("b", "Disc"))
        val page = buildJsonObject { put("ttml", JsonPrimitive(xml)) }.toString()
        val found = BetterLyricsWords { asked += it.substringAfter("org"); page.takeIf { asked.size == 2 } }.find(track, 200_000)!!
        assertEquals(listOf("/getLyrics?s=Song&a=Ann&al=Disc&d=200", "/getLyrics?s=Song&a=Ann&d=200"), asked)
        assertEquals("Brilliant light", found.lines.first().text)
        assertNull(BetterLyricsWords { null }.find(track, null))
        val linesOnly = buildJsonObject { put("ttml", JsonPrimitive("""<tt><p begin="1" end="2">Two words</p></tt>""")) }.toString()
        assertNull(BetterLyricsWords { linesOnly }.find(track, null))
        val lines = BetterLyricsWords { linesOnly }.any(track, null)!!
        assertEquals("Two words" to 1_000L, lines.lines.single().let { it.text to it.startTime })
        assertNull(lines.words)
        assertNull(BetterLyricsWords { error("not asked") }.find(Track("x", "No artist"), 200_000))
    }
}
