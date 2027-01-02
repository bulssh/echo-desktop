package dev.echodesktop.app

import dev.echodesktop.core.telemetry.Telemetry
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import dev.echodesktop.core.settings.KeyValueStore
import okio.Path.Companion.toOkioPath
import java.io.File

/**
 * Disk cache for cover art in `%LOCALAPPDATA%\EchoDesktop\cache\images` (LRU, size chosen in the
 * settings). Streams have their own cache: [PlaybackCache].
 */
object ImageCache {
    const val KEY_CACHE_SIZE = "cache_size"
    val SIZES_MB = listOf(100, 250, 500, 1000)
    private const val DEFAULT_MB = 250

    /** Covers kept decoded: about 200 of a page. The others are read again from the disk. */
    private const val MEMORY_BYTES = 56L shl 20

    private var disk: DiskCache? = null

    fun sizeMb(settings: KeyValueStore): Int =
        settings.getInt(KEY_CACHE_SIZE)?.takeIf { it in SIZES_MB } ?: DEFAULT_MB

    fun install(dir: File, settings: KeyValueStore) {
        val cache = DiskCache.Builder()
            .directory(dir.toOkioPath())
            .maxSizeBytes(sizeMb(settings) * 1024L * 1024L)
            .build()
        disk = cache
        SingletonImageLoader.setSafe { context ->
            ImageLoader.Builder(context)
                .diskCache { cache }
                .components {
                    add(dev.echodesktop.app.builtin.LocalCovers.CoilInterceptor)
                    add(dev.echodesktop.app.ui.components.MissingCovers.Watcher)
                    add(dev.echodesktop.app.ui.components.StationLogos.Watcher)
                    // Some sites, Wikimedia for one, refuse who does not say its name.
                    val client = lazy {
                        okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
                            val asked = chain.request()
                            chain.proceed(if (asked.header("User-Agent") != null) asked else asked.newBuilder().header("User-Agent", "EchoDesktop/${AppInfo.VERSION}").build())
                        }.apply { if (Telemetry.backend != null) eventListenerFactory(dev.echodesktop.playback.NetworkTrace.factory("cover")) }.build()
                    }
                    add(coil3.network.okhttp.OkHttpNetworkFetcherFactory(callFactory = { client.value }))
                }
                .memoryCache { MemoryCache.Builder().maxSizeBytes(MEMORY_BYTES).build() }
                .build()
        }
    }

    /** Bytes currently used on disk. */
    fun usedBytes(): Long = disk?.size ?: 0

    fun clear() = disk?.clear()
}

/** Size of the disk cache of streams, in `%LOCALAPPDATA%\EchoDesktop\cache\streams` (Android's `cache_size`; 0 keeps nothing). */
object PlaybackCache {
    const val KEY_SIZE = "playback_cache_size"
    val SIZES_MB = listOf(0, 250, 500, 1000, 2000)
    private const val DEFAULT_MB = 250

    fun sizeMb(settings: KeyValueStore): Int = settings.getInt(KEY_SIZE)?.takeIf { it in SIZES_MB } ?: DEFAULT_MB
}
