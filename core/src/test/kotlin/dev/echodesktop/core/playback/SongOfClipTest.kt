package dev.echodesktop.core.playback

import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.ImageHolder.Companion.toImageHolder
import dev.brahmkshatriya.echo.common.models.Track
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SongOfClipTest {
    private fun clip(title: String, artist: String = "The Demo Band", length: Long? = 251_000) =
        Track("clip", title, cover = "https://i.ytimg.com/vi/x/hq720.jpg".toImageHolder(), artists = listOf(Artist("a", artist)), duration = length)

    private fun song(id: String, title: String, artist: String = "The Demo Band", length: Long? = 225_000) =
        Track(id, title, cover = "https://lh3.googleusercontent.com/x".toImageHolder(), artists = listOf(Artist("b", artist)), album = Album("al", "First Album"), duration = length)

    @Test
    fun `a video is told from a song`() {
        assertTrue(SongOfClip.isClip(clip("Harbour")))
        assertFalse(SongOfClip.isClip(song("s", "Harbour")))
    }

    @Test
    fun `the song of the album is found whatever the title of the video adds`() {
        val results = listOf(song("other", "Harbour Lights"), song("cover", "Harbour", "Somebody Else"), song("live", "Harbour (Live in Paris)"), song("right", "Harbour"))
        for (title in listOf("Harbour", "Harbour (Official Video)", "The Demo Band - Harbour [Clip officiel]", "Harbour (feat. A Guest)"))
            assertEquals("right", SongOfClip.choose(clip(title), results)?.id, title)
        assertEquals("right", SongOfClip.choose(clip("The Demo Band - Harbour", "TheDemoBandVEVO"), results)?.id)
        assertEquals("Harbour The Demo Band", SongOfClip.query(clip("The Demo Band - Harbour (Official Video)")))
    }

    @Test
    fun `in doubt the video stays`() {
        assertNull(SongOfClip.choose(clip("Harbour (Live at the Pier)"), listOf(song("right", "Harbour"))))
        assertNull(SongOfClip.choose(clip("Harbour", length = 1_200_000), listOf(song("right", "Harbour"))))
        assertNull(SongOfClip.choose(clip("Harbour"), listOf(clip("Harbour").copy(id = "another video"), song("remix", "Harbour (Remix)"))))
        assertNull(SongOfClip.choose(clip("???"), listOf(song("right", "Harbour"))))
    }
}
