package dev.echodesktop.app.builtin

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import dev.brahmkshatriya.echo.common.models.ImageHolder
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.URI
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocalCoversTest {
    @TempDir lateinit var tmp: File

    private fun uriOf(image: ImageHolder?) = (image as ImageHolder.ResourceUriImageHolder).uri

    @Test
    fun `picture next to the files wins`() {
        val album = File(tmp, "Album A").apply { mkdirs() }
        File(album, "Folder.JPG").writeBytes(byteArrayOf(1, 2, 3))
        val song = File(album, "01.mp3").apply { writeBytes(ByteArray(10)) }
        LocalCovers.install(File(tmp, "covers"))
        assertEquals(File(album, "Folder.JPG").canonicalPath, File(URI(uriOf(LocalCovers.imageFor("k", song.path)))).canonicalPath)
    }

    @Test
    fun `file without artwork leaves an empty marker and then no cover`() {
        val album = File(tmp, "Album B").apply { mkdirs() }
        val song = File(album, "01.mp3").apply { writeBytes(ByteArray(64)) } // not a real MP3: no artwork
        val dir = File(tmp, "covers2")
        LocalCovers.install(dir)
        val target = File(URI(uriOf(LocalCovers.imageFor("artist\u0000album B", song.path))))
        assertEquals(dir.canonicalPath, target.parentFile.canonicalPath)
        assertFalse(LocalCovers.ensure(target))
        assertTrue(target.isFile)
        assertEquals(0L, target.length())
        assertNull(LocalCovers.imageFor("artist\u0000album B", song.path))
    }

    @Test
    fun `files outside the cover cache are never written`() {
        LocalCovers.install(File(tmp, "covers3"))
        val outside = File(tmp, "elsewhere.img")
        assertFalse(LocalCovers.ensure(outside))
        assertFalse(outside.exists())
    }

    @Test
    fun `cache names are stable and safe`() {
        val a = LocalCovers.cacheName("Artist\u0000Album / ..\\x")
        assertEquals(a, LocalCovers.cacheName("Artist\u0000Album / ..\\x"))
        assertTrue(a.matches(Regex("[0-9a-f]{24}\\.img")))
    }

    @Test
    fun `the image loader shows covers whatever the folder is called`() {
        LocalCovers.install(File(tmp, "covers4"))
        val loader = ImageLoader.Builder(PlatformContext.INSTANCE).components { add(LocalCovers.CoilInterceptor) }.build()
        for (name in listOf("Plain", "With space", "Été", "Café de la Gare", "100% #1", "夜の 歌")) {
            val album = File(tmp, name).apply { mkdirs() }
            ImageIO.write(BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB), "png", File(album, "cover.png"))
            val uri = uriOf(LocalCovers.imageFor("k", File(album, "01.mp3").path))
            val result = runBlocking { loader.execute(ImageRequest.Builder(PlatformContext.INSTANCE).data(uri).build()) }
            assertTrue(result is SuccessResult, "No cover for \"$name\": $result")
        }
        loader.shutdown()
    }
}
