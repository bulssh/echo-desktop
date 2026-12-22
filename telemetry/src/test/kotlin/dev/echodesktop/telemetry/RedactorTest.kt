package dev.echodesktop.telemetry

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RedactorTest {
    private val secret = listOf("a8F3kd92", "LmQ0zX7v", "B1nT5yR6").joinToString("") // invented

    @Test
    fun `secrets are masked in urls, headers and messages`() {
        listOf(
            "https://cdn.example.com/audio.mp3?token=$secret&quality=320",
            "https://cdn.example.com/audio.mp3?sig=$secret",
            "https://cdn.example.com/audio.mp3?unknown=$secret",
            "https://user:$secret@example.com/path",
            "Authorization: Bearer $secret",
            "Cookie: sid=$secret; other=$secret",
            "login failed for password=$secret",
            "{\"access_token\":\"$secret\",\"title\":\"Song\"}",
            "header eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0In0.$secret",
            "X-Plex-Token=$secret",
            "arl=$secret",
        ).forEach { assertFalse(secret in Redactor.text(it), "leaked: ${Redactor.text(it)}") }
    }

    @Test
    fun `useful data stays readable`() {
        assertEquals("https://api.example.com/search?q=summer+song&limit=20", Redactor.text("https://api.example.com/search?q=summer+song&limit=20"))
        val path = "C:\\Users\\someone\\Music\\Echo\\01 - A Song.flac"
        assertEquals(path, Redactor.text(path))
        assertEquals("Song: the return = 12", Redactor.text("Song: the return = 12"))
        assertEquals("http://127.0.0.1:5123/p", Redactor.text("http://127.0.0.1:5123/p"))
    }

    @Test
    fun `personal server addresses are masked`() {
        assertEquals("http://[server]/library", Redactor.text("http://192.168.1.20:32400/library"))
        assertEquals("http://[server]/library/parts/1/file.flac", Redactor.text("http://nas.example.org:32400/library/parts/1/file.flac"))
        assertFalse("nas.example" in Redactor.text("https://nas.example.org/library?X-Plex-Token=$secret"))
        assertFalse("10-0-0-4" in Redactor.text("https://10-0-0-4.abcdef.plex.direct:32400/x"))
    }

    @Test
    fun `property names decide too`() {
        assertEquals(Redactor.MASK, Redactor.value("refresh_token", "short"))
        assertEquals("trk_12", Redactor.value("track_uid", "trk_12"))
        val nested = Redactor.value("settings", mapOf("password" to "x", "theme" to "Dark")) as Map<*, *>
        assertEquals(Redactor.MASK, nested["password"])
        assertTrue(nested["theme"] == "Dark")
    }
}
