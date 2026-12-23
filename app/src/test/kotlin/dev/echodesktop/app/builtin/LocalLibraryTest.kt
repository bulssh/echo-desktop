package dev.echodesktop.app.builtin

import dev.echodesktop.core.library.PlaylistStore
import dev.echodesktop.core.settings.KeyValueStore
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.CleanupMode
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LocalLibraryTest {
    // A watched folder can stay open for a moment after the test: Windows then refuses to delete it.
    @TempDir(cleanup = CleanupMode.NEVER)
    lateinit var dir: File

    private val music by lazy { File(dir, "Musique été 音楽").apply { mkdirs() } }
    private val index by lazy { File(dir, "index.json") }

    private fun wav(file: File, seconds: Int = 12): File {
        val rate = 8000
        val size = rate * seconds
        val b = ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + size).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate).putShort(1).putShort(8)
        b.put("data".toByteArray()).putInt(size)
        file.parentFile.mkdirs()
        file.writeBytes(b.array())
        return file
    }

    private fun titles(library: LocalLibrary) = library.tracks.map { it.title }.sorted()

    @Test
    fun `damaged files never stop a scan`() {
        wav(File(music, "good.wav"))
        File(music, "empty.mp3").writeBytes(ByteArray(0))
        val random = Random(7)
        // Real headers followed by noise reach deeper into the tag readers than plain noise.
        val headers = mapOf("flac" to "fLaC", "ogg" to "OggS", "mp3" to "ID3\u0004", "m4a" to "\u0000\u0000\u0000\u0020ftypM4A ", "wma" to "0&²u", "aiff" to "FORM")
        repeat(120) { i ->
            val (type, header) = headers.entries.elementAt(i % headers.size)
            File(music, "bad$i.$type").writeBytes(header.toByteArray(Charsets.ISO_8859_1) + random.nextBytes(random.nextInt(1, 4000)))
        }
        val library = LocalLibrary(index)
        library.scan(listOf(music), emptyList(), 0)
        assertTrue("good" in titles(library))
        assertEquals(library.tracks, LocalLibrary(index).tracks, "the saved index gives the same library")
    }

    @Test
    fun `long and accented paths are read`() {
        val deep = generateSequence(music) { File(it, "Très long dossier d'album 音楽 — édition spéciale") }.elementAt(7)
        wav(File(deep, "Éléphant 🎵.wav"))
        val library = LocalLibrary(index)
        library.scan(listOf(music), emptyList(), 0)
        assertEquals(listOf("Éléphant 🎵"), titles(library))
        assertTrue(library.tracks.single().path.length > 260)
    }

    @Test
    fun `a folder chosen twice or inside another lists each file once`() {
        wav(File(music, "Rock/one.wav"))
        val library = LocalLibrary(index)
        library.scan(listOf(music, File(music, "Rock"), music), emptyList(), 0)
        assertEquals(listOf("one"), titles(library))
    }

    @Test
    fun `short files come back when the minimum duration is lowered`() {
        wav(File(music, "jingle.wav"), seconds = 3)
        wav(File(music, "song.wav"))
        val library = LocalLibrary(index)
        library.scan(listOf(music), emptyList(), 10_000)
        assertEquals(listOf("song"), titles(library))
        library.scan(listOf(music), emptyList(), 0)
        assertEquals(listOf("jingle", "song"), titles(library))
    }

    @Test
    fun `an unreadable index is rebuilt`() {
        index.writeText("{ not json")
        wav(File(music, "song.wav"))
        val library = LocalLibrary(index)
        assertEquals(emptyList(), library.tracks)
        library.scan(listOf(music), emptyList(), 0)
        assertEquals(listOf("song"), titles(library))
    }

    @Test
    fun `changed settings and a refresh are applied without a restart`() = runBlocking {
        wav(File(music, "one.wav"))
        val other = File(dir, "Autres").also { wav(File(it, "two.wav")) }
        val library = LocalLibrary(index)
        val store = KeyValueStore(File(dir, "settings.json"))
        val offline = OfflineExtension(library, music, PlaylistStore(File(dir, "playlists"))).apply { setSettings(store) }
        offline.ensureScanned(force = false)
        assertEquals(listOf("one"), titles(library))

        store.putString("folders", "${music.path}; ${other.path}")
        offline.ensureScanned(force = false)
        assertEquals(listOf("one", "two"), titles(library))

        wav(File(music, "three.wav"))
        offline.ensureScanned(force = true)
        assertEquals(listOf("one", "three", "two"), titles(library))
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun `a file added in a sub-folder shows without a refresh`() = runBlocking {
        val sub = File(music, "Album").apply { mkdirs() }
        wav(File(sub, "one.wav"))
        val library = LocalLibrary(index)
        val offline = OfflineExtension(library, music, PlaylistStore(File(dir, "playlists"))).apply { setSettings(KeyValueStore(File(dir, "settings.json"))) }
        offline.ensureScanned(force = false)
        wav(File(sub, "two.wav"))
        val end = System.nanoTime() + 10_000_000_000
        while (library.tracks.size < 2 && System.nanoTime() < end) {
            Thread.sleep(50)
            offline.ensureScanned(force = false)
        }
        assertEquals(listOf("one", "two"), titles(library))
    }
}
