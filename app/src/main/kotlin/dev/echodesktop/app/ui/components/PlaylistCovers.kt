package dev.echodesktop.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.SuccessResult
import coil3.size.Precision
import coil3.toBitmap
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.brahmkshatriya.echo.common.models.ImageHolder.Companion.toResourceUriImageHolder
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.util.AtomicFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import org.slf4j.LoggerFactory
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Services give a playlist without a picture a plain colour with its name on it. Echo shows the covers of its
 * tracks instead. Nothing changes on the service: the pictures are made here, once, and kept in a folder.
 */
object PlaylistCovers {
    private val log = LoggerFactory.getLogger(PlaylistCovers::class.java)
    @Volatile private var folder: File? = null
    @Volatile private var tracks: suspend (extensionId: String, playlist: Playlist) -> List<Track> = { _, _ -> emptyList() }

    /** Pictures to show, by [key]: the one for small places, and the one for the others. */
    private val made = mutableStateMapOf<String, Pair<ImageHolder, ImageHolder>>()

    /** Looked at since Echo started, whatever came out of it. */
    private val seen = ConcurrentHashMap.newKeySet<String>()

    /** One playlist at a time: a page full of them must not flood the service. */
    private val turn = Mutex()

    fun install(folder: File, tracks: suspend (extensionId: String, playlist: Playlist) -> List<Track>) {
        this.folder = folder
        this.tracks = tracks
    }

    /** The cover to show for [item], which may change once the tracks of a playlist are known. */
    @Composable
    fun coverOf(extensionId: String?, item: EchoMediaItem, small: Boolean = false): ImageHolder? {
        if (item !is Playlist) return MissingCovers.coverOf(item)
        if (extensionId == null || folder == null || isFavourites(item.title)) return item.cover
        val key = remember(extensionId, item.id, item.cover) { key(extensionId, item) }
        LaunchedEffect(key) { look(key, extensionId, item) }
        return made[key]?.let { if (small) it.first else it.second } ?: item.cover
    }

    /** The cover that [coverOf] shows once everything is known; null when that of the service stays. */
    internal suspend fun prepare(extensionId: String, playlist: Playlist): ImageHolder? =
        key(extensionId, playlist).let { look(it, extensionId, playlist); made[it]?.second }

    private suspend fun look(key: String, extensionId: String, playlist: Playlist) {
        val dir = folder ?: return
        if (key in seen) return
        withContext(Dispatchers.IO) {
            val one = File(dir, "$key-1.jpg")
            val four = File(dir, "$key-4.jpg")
            val fine = File(dir, "$key.keep")
            fun show() { made[key] = one.holder() to four.holder() }
            if (fine.isFile) { seen += key; return@withContext }
            if (one.isFile && four.isFile) { seen += key; show(); return@withContext }
            turn.withLock {
                if (key in seen) return@withLock
                try {
                    if (!isPlain(playlist.cover)) {
                        dir.mkdirs()
                        fine.createNewFile()
                    } else {
                        val pictures = tracks(extensionId, playlist).mapNotNull { it.cover ?: it.album?.cover }.distinct().take(MOST_READ).let { load(it) }
                        if (pictures.isNotEmpty()) {
                            AtomicFiles.write(one, mosaic(pictures.take(1)))
                            AtomicFiles.write(four, mosaic(if (pictures.size < 4) pictures.take(1) else pictures))
                            show()
                        }
                    }
                    seen += key
                } catch (e: CancellationException) {
                    throw e // Scrolled away: another time.
                } catch (e: Exception) {
                    seen += key
                    log.warn("No cover made for a playlist of {}: {}", extensionId, e.toString())
                }
            }
        }
    }

    private fun File.holder() = toURI().toString().toResourceUriImageHolder()

    private suspend fun load(covers: List<ImageHolder>): List<Bitmap> {
        val found = mutableListOf<Bitmap>()
        for (cover in covers) if (found.size < 4) picture(cover)?.let { found += it }
        return found
    }

    private suspend fun picture(cover: ImageHolder?): Bitmap? {
        val context = PlatformContext.INSTANCE
        val request = when (cover) {
            is ImageHolder.NetworkRequestImageHolder -> cover.toRequest(context)
            is ImageHolder.ResourceUriImageHolder -> coil3.request.ImageRequest.Builder(context).data(cover.uri)
            else -> return null
        }.size(SIDE, SIDE).precision(Precision.INEXACT).build()
        return (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
    }

    /** False when it could not be read: a picture that may be a real one stays. */
    private suspend fun isPlain(cover: ImageHolder?): Boolean {
        if (cover == null || cover is ImageHolder.HexColorImageHolder) return true
        val bitmap = picture(cover) ?: throw java.io.IOException("cover not loaded")
        return isPlain(IntArray(SAMPLES * SAMPLES) { i ->
            bitmap.getColor((i % SAMPLES * 2 + 1) * bitmap.width / (2 * SAMPLES), (i / SAMPLES * 2 + 1) * bitmap.height / (2 * SAMPLES))
        })
    }

    /** One colour nearly everywhere; the rest is the name. */
    internal fun isPlain(pixels: IntArray): Boolean {
        val most = pixels.asIterable().groupingBy { it and 0xF0F0F0 }.eachCount().maxBy { it.value }.key
        val colour = pixels.first { it and 0xF0F0F0 == most }
        fun near(a: Int, b: Int) = (0..16 step 8).all { abs((a shr it and 0xFF) - (b shr it and 0xFF)) <= 20 }
        return pixels.count { near(it, colour) } >= pixels.size * PLAIN_SHARE
    }

    /** The playlist of liked tracks has a picture of its own, a heart on a plain colour. */
    internal fun isFavourites(title: String): Boolean = title.lowercase().let { t -> FAVOURITES.any { it in t } }

    /** One picture, or four in a square. */
    private fun mosaic(pictures: List<Bitmap>): ByteArray {
        val surface = Surface.makeRasterN32Premul(SIDE, SIDE)
        val across = if (pictures.size < 4) 1 else 2
        val side = SIDE.toFloat() / across
        pictures.take(across * across).forEachIndexed { i, bitmap ->
            val edge = minOf(bitmap.width, bitmap.height).toFloat()
            val from = Rect.makeXYWH((bitmap.width - edge) / 2, (bitmap.height - edge) / 2, edge, edge)
            surface.canvas.drawImageRect(Image.makeFromBitmap(bitmap), from, Rect.makeXYWH(i % across * side, i / across * side, side, side), SamplingMode.MITCHELL, null, true)
        }
        return checkNotNull(surface.makeImageSnapshot().encodeToData(EncodedImageFormat.JPEG, 90)) { "not encoded" }.bytes
    }

    /** Another cover on the service gives another key: a picture chosen there is seen at once. */
    private fun key(extensionId: String, playlist: Playlist): String {
        val cover = when (val it = playlist.cover) {
            is ImageHolder.NetworkRequestImageHolder -> it.request.url
            is ImageHolder.ResourceUriImageHolder -> it.uri
            else -> ""
        }
        return MessageDigest.getInstance("SHA-256").digest("$extensionId\n${playlist.id}\n$cover".encodeToByteArray()).take(16).joinToString("") { "%02x".format(it) }
    }

    private const val SIDE = 480
    private const val SAMPLES = 48
    private const val PLAIN_SHARE = 0.88
    private const val MOST_READ = 8
    private val FAVOURITES = listOf(
        "coups de c", "loved tracks", "liked", "favorite", "favourite", "favoris", "lieblings", "me gusta", "favorito", "preferiti", "favoriete", "ulubione",
    )
}
