package dev.echodesktop.app.builtin

import dev.echodesktop.core.telemetry.Telemetry
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.slf4j.LoggerFactory
import java.io.File
import java.nio.file.Path
import java.util.logging.Level
import java.util.logging.Logger

/** One audio file of the local library. */
@Serializable
data class LocalTrack(
    val path: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val durationMs: Long?,
    val trackNumber: Long?,
    val discNumber: Long?,
    val year: String?,
    val genre: String?,
    val modified: Long,
    val size: Long,
)

/**
 * Scans music folders and reads tags. The index is cached in a JSON file and only
 * files whose size or modification date changed are read again. Unreadable or
 * corrupted files are skipped (and logged), never fatal.
 */
class LocalLibrary(private val indexFile: File) {
    private val log = LoggerFactory.getLogger(LocalLibrary::class.java)
    @Volatile
    var tracks: List<LocalTrack> = loadIndex()
        private set

    /** Files hidden by the minimum duration, kept so that a new scan does not read them again. */
    private var tooShort: Map<String, LocalTrack> = emptyMap()

    init {
        Logger.getLogger("org.jaudiotagger").level = Level.OFF
    }

    private fun loadIndex(): List<LocalTrack> = runCatching {
        if (!indexFile.isFile) emptyList() else json.decodeFromString<List<LocalTrack>>(indexFile.readText())
    }.getOrElse { log.warn("Local library index unreadable, rescanning", it); emptyList() }

    @Synchronized
    fun scan(folders: List<File>, excludedKeywords: List<String>, minDurationMs: Long) {
        val start = System.nanoTime()
        val previous = tracks.associateBy { it.path }
        val result = mutableListOf<LocalTrack>()
        val short = HashMap<String, LocalTrack>()
        // Real paths of the folders read: a link back to a parent, or a chosen folder inside another, is read once.
        val seen = HashSet<Path>()
        var visited = 0
        folders.filter { it.isDirectory }.forEach { root ->
            root.walkTopDown()
                .onEnter { dir ->
                    excludedKeywords.none { k -> k.isNotBlank() && dir.name.contains(k, ignoreCase = true) } &&
                        seen.add(runCatching { dir.toPath().toRealPath() }.getOrElse { dir.absoluteFile.toPath() })
                }
                .maxDepth(MAX_DEPTH)
                .filter { it.isFile && it.extension.lowercase() in EXTENSIONS }
                .forEach { file ->
                    if (++visited > MAX_FILES) return@forEach
                    val cached = previous[file.absolutePath] ?: tooShort[file.absolutePath]
                    val track = if (cached != null && cached.modified == file.lastModified() && cached.size == file.length()) {
                        cached
                    } else {
                        read(file)
                    }
                    if (track != null) {
                        if ((track.durationMs ?: Long.MAX_VALUE) >= minDurationMs) result += track else short[track.path] = track
                    }
                }
        }
        tooShort = short
        tracks = result.sortedWith(compareBy({ it.albumArtist.lowercase() }, { it.album.lowercase() }, { it.discNumber }, { it.trackNumber }, { it.title.lowercase() }))
        runCatching {
            indexFile.parentFile?.mkdirs()
            dev.echodesktop.core.util.AtomicFiles.write(indexFile, json.encodeToString(tracks).encodeToByteArray())
        }.onFailure { log.warn("Cannot save local library index", it) }
        Telemetry.event("library.scan") {
            this["files"] = result.size
            // Files indexed by name only: their tags could not be read.
            this["errors"] = result.count { it.durationMs == null }
            this["folder"] = folders.map { it.path }
            durationMs = (System.nanoTime() - start) / 1_000_000
        }
    }

    fun read(file: File): LocalTrack? = try {
        val audio = AudioFileIO.read(file)
        val tag = audio.tag
        fun field(key: FieldKey) = runCatching { tag?.getFirst(key) }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
        val artist = field(FieldKey.ARTIST) ?: UNKNOWN_ARTIST
        LocalTrack(
            path = file.absolutePath,
            title = field(FieldKey.TITLE) ?: file.nameWithoutExtension,
            artist = artist,
            album = field(FieldKey.ALBUM) ?: file.parentFile?.name ?: UNKNOWN_ALBUM,
            albumArtist = field(FieldKey.ALBUM_ARTIST) ?: artist,
            durationMs = audio.audioHeader?.trackLength?.toLong()?.times(1000),
            trackNumber = field(FieldKey.TRACK)?.substringBefore('/')?.toLongOrNull(),
            discNumber = field(FieldKey.DISC_NO)?.substringBefore('/')?.toLongOrNull(),
            year = field(FieldKey.YEAR),
            genre = field(FieldKey.GENRE),
            modified = file.lastModified(),
            size = file.length(),
        )
    } catch (e: Exception) {
        // Corrupted or unsupported file: index it by name only so it can still be tried.
        log.debug("Cannot read tags of {}: {}", file.name, e.message)
        LocalTrack(file.absolutePath, file.nameWithoutExtension, UNKNOWN_ARTIST, file.parentFile?.name ?: UNKNOWN_ALBUM,
            UNKNOWN_ARTIST, null, null, null, null, null, file.lastModified(), file.length())
    } catch (e: OutOfMemoryError) {
        // A damaged tag can announce a size of several gigabytes.
        log.warn("Unreadable tags in {}: {}", file.name, e.message)
        null
    } catch (e: StackOverflowError) {
        log.warn("Malformed tags in {}: {}", file.name, e.javaClass.simpleName)
        null
    }

    companion object {
        val EXTENSIONS = setOf("mp3", "flac", "m4a", "aac", "ogg", "opus", "wav", "wma", "aiff", "aif", "alac", "ape", "mka", "webm")
        const val UNKNOWN_ARTIST = "Unknown artist"
        const val UNKNOWN_ALBUM = "Unknown album"
        private const val MAX_DEPTH = 32
        private const val MAX_FILES = 200_000
        private val json = Json { ignoreUnknownKeys = true }
    }
}
