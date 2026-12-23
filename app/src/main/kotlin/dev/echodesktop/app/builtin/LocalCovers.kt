package dev.echodesktop.app.builtin

import coil3.intercept.Interceptor
import coil3.request.ImageResult
import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.brahmkshatriya.echo.common.models.ImageHolder.Companion.toResourceUriImageHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.slf4j.LoggerFactory
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Cover art of local files: a picture next to the files (cover.jpg, folder.jpg…) or the
 * artwork embedded in the tags.
 *
 * Embedded artwork is extracted lazily, only when a cover is actually shown: [imageFor]
 * returns the URI of a file in the cover cache, and [CoilInterceptor] writes that file the
 * first time Coil asks for it. A file without artwork leaves an empty marker so it is never
 * read again.
 */
object LocalCovers {
    private val log = LoggerFactory.getLogger(LocalCovers::class.java)
    private const val MAX_ART = 16L * 1024 * 1024
    private val FOLDER_NAMES = listOf("cover", "folder", "front", "album", "albumart")
    private val FOLDER_EXTS = listOf("jpg", "jpeg", "png", "webp")

    @Volatile private var dir: File? = null
    private val sources = ConcurrentHashMap<String, String>()
    private val folderImages = ConcurrentHashMap<String, String>()
    private const val NONE = ""

    /**
     * Covers of the files Echo downloaded, from the source they came from (path key, see
     * [pathKey]). Downloads made before the cover was embedded in the file have no artwork:
     * without this the Offline library showed them with no cover.
     */
    @Volatile var downloadCovers: Map<String, ImageHolder> = emptyMap()

    fun pathKey(path: String): String = File(path).absolutePath.lowercase()

    fun install(cacheDir: File) {
        Logger.getLogger("org.jaudiotagger").level = Level.OFF
        runCatching { cacheDir.mkdirs() }
        dir = cacheDir
    }

    /** Cover for the album [albumKey] whose file [audioPath] is one of its tracks, or null if known to have none. */
    fun imageFor(albumKey: String, audioPath: String): ImageHolder? {
        folderImage(audioPath)?.let { return it.toURI().toString().toResourceUriImageHolder() }
        downloadCovers[pathKey(audioPath)]?.let { return it }
        val d = dir ?: return null
        val file = File(d, cacheName(albumKey))
        if (file.isFile && file.length() == 0L) return null
        sources.putIfAbsent(file.name, audioPath)
        return file.toURI().toString().toResourceUriImageHolder()
    }

    private fun folderImage(audioPath: String): File? {
        val folder = File(audioPath).parentFile ?: return null
        val cached = folderImages.getOrPut(folder.path) {
            val names = runCatching { folder.list()?.toList() }.getOrNull().orEmpty()
            names.firstOrNull { n ->
                val base = n.substringBeforeLast('.').lowercase()
                val ext = n.substringAfterLast('.', "").lowercase()
                base in FOLDER_NAMES && ext in FOLDER_EXTS
            }?.let { File(folder, it).path } ?: NONE
        }
        return cached.takeIf { it != NONE }?.let(::File)
    }

    /** Writes the cached cover [target] from its source file if needed. True if a non-empty file is there. */
    fun ensure(target: File): Boolean {
        if (target.isFile) return target.length() > 0
        val d = dir ?: return false
        if (target.parentFile?.canonicalPath != d.canonicalPath) return false
        val source = sources[target.name] ?: return false
        synchronized(target.name.intern()) {
            if (target.isFile) return target.length() > 0
            val bytes = extract(File(source))
            runCatching {
                val tmp = File(d, target.name + ".tmp")
                tmp.writeBytes(bytes ?: ByteArray(0))
                if (!tmp.renameTo(target)) { target.writeBytes(bytes ?: ByteArray(0)); tmp.delete() }
            }.onFailure { log.debug("Cannot cache cover of {}: {}", source, it.message) }
            return bytes != null
        }
    }

    internal fun extract(file: File): ByteArray? = try {
        val art = AudioFileIO.read(file).tag?.firstArtwork
        art?.binaryData?.takeIf { it.isNotEmpty() && it.size <= MAX_ART }
    } catch (e: Exception) {
        log.debug("No artwork in {}: {}", file.name, e.message)
        null
    } catch (e: StackOverflowError) {
        log.warn("Malformed tags in {}: {}", file.name, e.javaClass.simpleName)
        null
    }

    internal fun cacheName(albumKey: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(albumKey.encodeToByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(24) + ".img"
    }

    /**
     * Hands local covers to Coil as files, after extracting embedded artwork if needed.
     *
     * Coil 3.3 misreads the text form of a file URI: "file:/C:/…" (what Java writes on Windows)
     * gets the scheme "file:/C", and a path with both an escaped space and an accent is garbled.
     */
    object CoilInterceptor : Interceptor {
        override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
            val data = chain.request.data as? String
            if (data == null || !data.startsWith("file:")) return chain.proceed()
            val file = runCatching { File(java.net.URI(data)) }.getOrNull() ?: return chain.proceed()
            if (file.name.endsWith(".img")) withContext(Dispatchers.IO) { runCatching { ensure(file) } }
            return chain.withRequest(chain.request.newBuilder().data(file).build()).proceed()
        }
    }
}
