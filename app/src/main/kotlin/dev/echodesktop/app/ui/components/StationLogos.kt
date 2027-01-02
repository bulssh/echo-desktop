package dev.echodesktop.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import coil3.SingletonImageLoader
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import coil3.size.Precision
import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.brahmkshatriya.echo.common.models.ImageHolder.Companion.toImageHolder
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.RadioSearch
import dev.echodesktop.app.SiteIcons
import dev.echodesktop.app.platform.imageContext
import dev.echodesktop.core.util.AtomicFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import org.slf4j.LoggerFactory
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Many stations of Radio Browser come without a logo, or with the address of one that is gone. Echo then looks once
 * at the other entries of the same station, and at the icon of its own site.
 */
object StationLogos {
    private val log = LoggerFactory.getLogger(StationLogos::class.java)

    private class Setup(val folder: File, val radios: RadioSearch, val sites: SiteIcons)
    @Volatile private var setup: Setup? = null

    /** Addresses of logos that were shown, and those of them that gave nothing. */
    private val watched = ConcurrentHashMap.newKeySet<String>()
    private val dead = mutableStateMapOf<String, Unit>()

    /** Logos found, by id of the station. */
    private val found = mutableStateMapOf<String, ImageHolder>()
    private val asked = ConcurrentHashMap.newKeySet<String>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val turns = Semaphore(3)

    fun install(folder: File, http: OkHttpClient) {
        setup = Setup(folder, RadioSearch(http), SiteIcons(http))
    }

    /** The logo of [station]: its own, until it turns out to be missing and another one is found. Null when there is none. */
    @Composable
    fun coverOf(station: Track): ImageHolder? {
        val own = station.cover?.takeUnless { cover -> (cover as? ImageHolder.NetworkRequestImageHolder)?.request?.url?.let { it.isBlank() || SiteIcons.isOfNetwork(it) } == true }
        val url = (own as? ImageHolder.NetworkRequestImageHolder)?.request?.url
        if (url != null) watched += url
        val missing = own == null || url != null && url in dead
        if (!missing) return own
        // Only the stations of this service are described on it.
        if (UUID.matches(station.id)) LaunchedEffect(station.id) {
            delay(SETTLED_MS) // Not for what only passes by while scrolling.
            if (setup != null && asked.add(station.id)) scope.launch { turns.withPermit { look(station.id, url) } }
        }
        return found[station.id]
    }

    private suspend fun look(id: String, own: String?) {
        val (folder, radios, sites) = setup?.let { Triple(it.folder, it.radios, it.sites) } ?: return
        val kept = File(folder, id)
        val known = AtomicFiles.readOrNull(kept)?.decodeToString()?.takeUnless(SiteIcons::isOfNetwork)
        if (known != null && (known.isNotEmpty() || System.currentTimeMillis() - kept.lastModified() < AGAIN_MS)) {
            if (known.isNotEmpty()) found[id] = known.toImageHolder()
            return
        }
        try {
            val leads = radios.leads(id)
            val url = leads.logos.filterNot(SiteIcons::isOfNetwork).take(MOST_READ).firstOrNull { it != own && loads(it) }
                ?: leads.sites.take(MOST_SITES).firstNotNullOfOrNull { site -> sites.of(site).take(MOST_READ).firstOrNull { it != own && loads(it) } }
            log.info("Logo of a station: {} other entries, {}", leads.logos.size, if (url == null) "none" else "found")
            folder.mkdirs()
            AtomicFiles.write(kept, url.orEmpty().encodeToByteArray())
            if (url != null) found[id] = url.toImageHolder()
        } catch (e: IOException) {
            log.warn("Cannot look for the logo of a station: {}", e.toString())
            // No network, most likely: its own logo is tried again too, when it is next shown.
            delay(RETRY_MS)
            asked -= id
            if (own != null) dead -= own
        }
    }

    /** Whether it is a picture, and not the tiny one of a browser tab. */
    private suspend fun loads(url: String): Boolean {
        val context = imageContext
        val result = SingletonImageLoader.get(context).execute(ImageRequest.Builder(context).data(url).size(SIDE, SIDE).precision(Precision.INEXACT).build())
        return result is SuccessResult && minOf(result.image.width, result.image.height) >= SMALLEST
    }

    /** Sees which logos cannot be loaded. */
    object Watcher : Interceptor {
        override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
            val result = chain.proceed()
            val url = chain.request.data as? String
            if (result is ErrorResult && url != null && url in watched) dead[url] = Unit
            return result
        }
    }

    private val UUID = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
    private const val SETTLED_MS = 300L
    private const val RETRY_MS = 60_000L
    private const val AGAIN_MS = 7L * 24 * 3600 * 1000
    private const val MOST_READ = 5
    private const val MOST_SITES = 3
    private const val SIDE = 240
    private const val SMALLEST = 48
}

/** A live station: nobody to credit, no album and no end. */
val Track.isStation: Boolean get() = artists.isEmpty() && album == null && (duration ?: 0) <= 0

/** What is written when a station has no logo; null for a song. */
val Track.stationName: String? get() = title.takeIf { isStation }
