package dev.echodesktop.core.settings

import dev.echodesktop.core.security.KeyFileCipher
import kotlinx.serialization.SerializationException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KeyValueStoreTest {
    @TempDir
    lateinit var dir: File

    private fun store(cipher: KeyFileCipher? = null) = KeyValueStore(File(dir, "s.json"), cipher)

    @Test
    fun `put and get each type`() {
        val s = store()
        s.putString("a", "hello")
        s.putInt("b", 42)
        s.putBoolean("c", true)
        s.putLong("d", 1L shl 40)
        s.putStringSet("e", setOf("x", "y"))
        assertEquals("hello", s.getString("a"))
        assertEquals(42, s.getInt("b"))
        assertEquals(true, s.getBoolean("c"))
        assertEquals(1L shl 40, s.getLong("d"))
        assertEquals(setOf("x", "y"), s.getStringSet("e"))
        assertTrue(s.contains("a"))
        assertEquals(setOf("a", "b", "c", "d", "e"), s.keys())
    }

    @Test
    fun `null removes the key`() {
        val s = store()
        s.putString("a", "x")
        s.putInt("b", 1)
        s.putString("a", null)
        s.remove("b")
        assertNull(s.getString("a"))
        assertNull(s.getInt("b"))
        assertFalse(s.contains("a"))
        assertTrue(s.keys().isEmpty())
    }

    @Test
    fun `persists across instances`() {
        val s = store()
        s.putString("a", "x")
        s.putBoolean("b", false)
        val s2 = store()
        assertEquals("x", s2.getString("a"))
        assertEquals(false, s2.getBoolean("b"))
    }

    @Test
    fun `type mismatch returns null`() {
        val s = store()
        s.putString("str", "12")
        s.putInt("int", 5)
        s.putBoolean("bool", true)
        assertNull(s.getInt("str"))
        assertNull(s.getBoolean("str"))
        assertNull(s.getLong("str"))
        assertNull(s.getString("int"))
        assertNull(s.getString("bool"))
        assertNull(s.getStringSet("str"))
        assertNull(s.getInt("bool"))
        assertNull(s.getInt("missing"))
    }

    @Test
    fun `corrupted file is moved aside and store starts empty`() {
        val f = File(dir, "s.json")
        f.writeText("{ not json !!")
        val s = KeyValueStore(f)
        assertTrue(s.keys().isEmpty())
        assertTrue(File(dir, "s.json.corrupt").isFile)
        assertFalse(f.exists())
        s.putString("a", "b")
        assertEquals("b", KeyValueStore(f).getString("a"))
    }

    @Test
    fun `non object json is treated as corrupted`() {
        val f = File(dir, "s.json")
        f.writeText("[1,2,3]")
        assertTrue(KeyValueStore(f).keys().isEmpty())
        assertTrue(File(dir, "s.json.corrupt").isFile)
    }

    @Test
    fun `plaintext file under encrypted store is treated as corrupted`() {
        val f = File(dir, "s.json")
        f.writeText("""{"a":"b"}""")
        val s = KeyValueStore(f, KeyFileCipher(File(dir, "k")))
        assertTrue(s.keys().isEmpty())
        assertTrue(File(dir, "s.json.corrupt").isFile)
    }

    @Test
    fun `encrypted mode writes no plaintext`() {
        val cipher = KeyFileCipher(File(dir, "k"))
        val s = store(cipher)
        s.putString("secretKeyName", "SuperSecretToken123")
        s.putInt("n", 987654)
        val raw = File(dir, "s.json").readBytes()
        val text = raw.decodeToString()
        assertFalse("SuperSecretToken123" in text)
        assertFalse("secretKeyName" in text)
        assertFalse("987654" in text)
        // and it round-trips with the same key
        val s2 = store(KeyFileCipher(File(dir, "k")))
        assertEquals("SuperSecretToken123", s2.getString("secretKeyName"))
        assertEquals(987654, s2.getInt("n"))
    }

    @Test
    fun `export import roundtrip`() {
        val s = store()
        s.putString("a", "x")
        s.putInt("b", 3)
        s.putStringSet("c", setOf("p", "q"))
        val exported = s.exportJson()
        val other = KeyValueStore(File(dir, "other.json"))
        other.putString("old", "gone")
        other.importJson(exported)
        assertEquals("x", other.getString("a"))
        assertEquals(3, other.getInt("b"))
        assertEquals(setOf("p", "q"), other.getStringSet("c"))
        assertNull(other.getString("old"))
        assertEquals("x", KeyValueStore(File(dir, "other.json")).getString("a"))
    }

    @Test
    fun `import of invalid json throws without wiping data`() {
        val s = store()
        s.putString("a", "keep")
        assertFailsWith<SerializationException> { s.importJson("{ broken") }
        assertEquals("keep", s.getString("a"))
        assertFailsWith<IllegalArgumentException> { s.importJson("[1,2]") }
        assertFailsWith<IllegalArgumentException> { s.importJson("\"text\"") }
        assertEquals("keep", s.getString("a"))
        assertEquals("keep", store().getString("a"))
    }

    @Test
    fun `changes flow increments`() {
        val s = store()
        val start = s.changes.value
        s.putString("a", "1")
        assertEquals(start + 1, s.changes.value)
        s.putString("a", "2")
        s.remove("a")
        assertEquals(start + 3, s.changes.value)
    }

    @Test
    fun `too long key is rejected`() {
        val s = store()
        assertFailsWith<IllegalArgumentException> { s.putString("k".repeat(600), "v") }
    }

    @Test
    fun `a file saved by Notepad with a byte order mark is read, not set aside`() {
        val file = File(dir, "s.json").apply { writeText("\uFEFF{\"a\":\"kept\"}") }
        val s = store()
        assertEquals("kept", s.getString("a"))
        assertFalse(File(dir, "s.json.corrupt").exists())
        s.importJson("\uFEFF{\"a\":\"imported\"}")
        assertEquals("imported", s.getString("a"))
        assertTrue(file.readText().startsWith("{"))
    }
}
