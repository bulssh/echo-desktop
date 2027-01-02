package dev.echodesktop.app.ui.components

import coil3.Bitmap
import dev.echodesktop.app.platform.imageContext
import dev.echodesktop.app.platform.readable
import dev.echodesktop.app.platform.colorAt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import coil3.SingletonImageLoader
import coil3.intercept.Interceptor
import coil3.request.ImageResult
import coil3.request.SuccessResult
import coil3.toBitmap
import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.brahmkshatriya.echo.common.models.ImageHolder.Companion.toImageHolder
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.playback.mix.TrackFeatures
import dev.echodesktop.core.util.AtomicFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Deezer answers with a grey disc for an album whose picture it has lost, mostly old editions. The same song on another
 * album has one: Echo looks for it once, on the same service then on the others, and shows it instead. When nobody has
 * one, the plain square of the covers that do not exist takes the place of the disc.
 */
object MissingCovers {
    /** The service whose pictures are looked at, and searched first. */
    const val EXTENSION = "deezer"

    private val log = LoggerFactory.getLogger(MissingCovers::class.java)
    @Volatile private var folder: File? = null
    @Volatile private var services: () -> List<Service> = { emptyList() }

    /** Somewhere to look for covers. */
    class Service(val id: String, val search: suspend (query: String) -> List<EchoMediaItem>)

    /** Addresses that gave the grey disc, and those that were looked at. */
    private val missing = mutableStateMapOf<String, Unit>()
    private val checked = ConcurrentHashMap.newKeySet<String>()

    /** Covers found, by [key]. */
    private val found = mutableStateMapOf<String, ImageHolder>()
    private val seen = ConcurrentHashMap.newKeySet<String>()

    /** Searches go on when the item leaves the screen: a cover seen for a moment would never get its replacement. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val asked = ConcurrentHashMap.newKeySet<String>()

    /** Items without a cover anywhere, by [key]. */
    private val nowhere = mutableStateMapOf<String, Unit>()

    /** One search at a time: a long list must not flood the service. */
    private val turn = Mutex()

    /** [services] are asked in their order. */
    fun install(folder: File, services: () -> List<Service>) {
        this.folder = folder
        this.services = services
    }

    /** The cover to show for a track or an album: its own, until it turns out to be missing and another one is found. */
    @Composable
    fun coverOf(item: EchoMediaItem?): ImageHolder? {
        val url = item?.cover?.url() ?: return item?.cover
        if (item !is Track && item !is Album || url !in missing) return item.cover
        val key = remember(item.id, item.title) { key(item) }
        LaunchedEffect(key) { if (asked.add(key)) scope.launch { look(key, item) } }
        return found[key] ?: item.cover.takeIf { key !in nowhere }
    }

    /** Another cover when that of [item] is missing; null when its own is good, or when there is no other. */
    suspend fun replacement(item: EchoMediaItem): ImageHolder? {
        val url = item.cover?.url() ?: return null
        if (!comesFromService(url)) return null
        if (url !in checked) load(url)
        if (url !in missing) return null
        return key(item).let { look(it, item); found[it] }
    }

    private suspend fun look(key: String, item: EchoMediaItem) {
        val dir = folder ?: return
        if (key in seen) return
        withContext(Dispatchers.IO) {
            val kept = File(dir, key)
            AtomicFiles.readOrNull(kept)?.decodeToString()?.let { found[key] = it.toImageHolder(); seen += key; return@withContext }
            turn.withLock {
                if (key in seen) return@withLock
                try {
                    val url = services().firstNotNullOfOrNull { searchOn(it, item) }
                    if (url != null) {
                        dir.mkdirs()
                        AtomicFiles.write(kept, url.encodeToByteArray())
                        found[key] = url.toImageHolder()
                    } else {
                        nowhere[key] = Unit
                    }
                    seen += key
                } catch (e: IOException) {
                    seen += key
                    log.warn("Cannot keep a cover: {}", e.toString())
                }
            }
        }
    }

    /** The address of a cover of [item] on [service]; null when it has none, or does not answer. */
    private suspend fun searchOn(service: Service, item: EchoMediaItem): String? = try {
        val results = service.search("${item.title} ${artists(item).firstOrNull()?.name.orEmpty()}".trim())
        val same = same(item, results)
        val url = same.mapNotNull { it.cover?.url() }.filterNot { it.startsWith(VIDEO_STILLS) }.distinct().take(MOST_READ).firstOrNull { load(it) && it !in missing }
        log.info("Another cover on {}: {} results, {} of them the same, {}", service.id, results.size, same.size, if (url == null) "none" else "found")
        url
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.warn("Cannot look for another cover on {}: {}", service.id, e.toString())
        null
    }

    /** What [candidates] have of the same song, or of the same album, by the same artist; those of the same album first. */
    internal fun same(item: EchoMediaItem, candidates: List<EchoMediaItem>): List<EchoMediaItem> {
        val title = TrackFeatures.normalizeTitle(item.title)
        val by = names(item)
        val album = (item as? Track)?.album?.title?.let(TrackFeatures::normalizeTitle)
        return candidates.filter {
            (it is Track) == (item is Track) && (it as? Track)?.type !in VIDEOS && (it is Album) == (item is Album) &&
                TrackFeatures.normalizeTitle(it.title) == title && names(it).any(by::contains)
        }.sortedByDescending { (it as? Track)?.album?.title?.let(TrackFeatures::normalizeTitle) == album }
    }

    private fun artists(item: EchoMediaItem) = when (item) { is Track -> item.artists; is Album -> item.artists; else -> emptyList() }
    private fun names(item: EchoMediaItem) = TrackFeatures.artistNames(artists(item).map { it.name })

    private fun key(item: EchoMediaItem): String {
        val text = listOf(item is Album, item.title, names(item).sorted(), (item as? Track)?.album?.title).joinToString("\n")
        return MessageDigest.getInstance("SHA-256").digest(text.encodeToByteArray()).take(16).joinToString("") { "%02x".format(it) }
    }

    private fun ImageHolder.url() = (this as? ImageHolder.NetworkRequestImageHolder)?.request?.url
    private fun comesFromService(url: String) = "dzcdn.net/images/" in url

    /** Loads a picture, which [Watcher] looks at on its way. */
    private suspend fun load(url: String): Boolean {
        val context = imageContext
        val request = coil3.request.ImageRequest.Builder(context).data(url).size(SIDE, SIDE).build()
        return SingletonImageLoader.get(context).execute(request) is SuccessResult
    }

    /** Looks once at each picture of the service that is loaded for the screen. */
    object Watcher : Interceptor {
        override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
            val url = chain.request.data as? String
            val result = chain.proceed()
            if (url != null && result is SuccessResult && comesFromService(url) && checked.add(url)) {
                withContext(Dispatchers.Default) { if (isGreyDisc(result.image.toBitmap().readable())) { log.info("A cover is missing on {}", EXTENSION); missing[url] = Unit } }
            }
            return result
        }
    }

    private fun isGreyDisc(bitmap: Bitmap): Boolean = isGreyDisc(IntArray(SAMPLES * SAMPLES) { i ->
        bitmap.colorAt((i % SAMPLES * 2 + 1) * bitmap.width / (2 * SAMPLES), (i / SAMPLES * 2 + 1) * bitmap.height / (2 * SAMPLES))
    })

    /** One light grey nearly everywhere, and no other colour. */
    internal fun isGreyDisc(pixels: IntArray): Boolean {
        fun part(colour: Int, shift: Int) = colour shr shift and 0xFF
        fun near(colour: Int) = (0..16 step 8).all { abs(part(colour, it) - part(BACKGROUND, it)) <= 6 }
        fun grey(colour: Int) = (0..16 step 8).map { part(colour, it) }.let { it.max() - it.min() <= 16 }
        return pixels.count(::near) >= pixels.size * SHARE && pixels.all(::grey)
    }

    /** Pictures of the videos of YouTube, which its extension gives as songs. */
    private const val VIDEO_STILLS = "https://i.ytimg.com/vi"

    /** Their pictures are scenes of the video, not covers. */
    private val VIDEOS = setOf(Track.Type.Video, Track.Type.VideoSong, Track.Type.HorizontalVideo)

    private const val BACKGROUND = 0xE9E8ED
    private const val SHARE = 0.8
    private const val SAMPLES = 32
    private const val SIDE = 240
    private const val MOST_READ = 5
}

/** The cover of a track wherever it is shown, see [MissingCovers]. */
@Composable
fun Track.shownCover(): ImageHolder? = if (isStation) StationLogos.coverOf(this) else MissingCovers.coverOf(this)
