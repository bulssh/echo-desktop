package dev.echodesktop.app.builtin

import dev.brahmkshatriya.echo.common.clients.DownloadClient
import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.models.DownloadContext
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.ImportType
import dev.brahmkshatriya.echo.common.models.Metadata
import dev.brahmkshatriya.echo.common.models.Progress
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.brahmkshatriya.echo.common.settings.SettingList
import dev.brahmkshatriya.echo.common.settings.Settings
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.playback.SourceFetcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.slf4j.LoggerFactory
import java.io.File
import java.util.UUID

/**
 * Simple built-in downloader: saves the best audio source as-is (no re-encoding) and
 * writes basic tags when the format supports it. Third-party downloaders (EchoDown...)
 * can be installed and given a higher priority.
 */
class BuiltinDownloader(
    private val fetcher: SourceFetcher,
    private val tempDir: File,
    private val loadTracks: suspend (extensionId: String, item: EchoMediaItem) -> List<Track>,
) : ExtensionClient, DownloadClient {
    private val log = LoggerFactory.getLogger(BuiltinDownloader::class.java)
    private lateinit var settings: Settings

    override suspend fun getSettingItems(): List<Setting> = listOf(
        SettingList(
            tr("Download quality"), KEY_QUALITY, tr("Quality of the downloaded file"),
            listOf(tr("Highest"), tr("Medium"), tr("Lowest")), listOf("highest", "medium", "lowest"), 0,
        ),
    )

    override fun setSettings(settings: Settings) {
        this.settings = settings
    }

    override suspend fun getDownloadTracks(extensionId: String, item: EchoMediaItem, context: EchoMediaItem?): List<DownloadContext> {
        if (item is Track) return listOf(DownloadContext(extensionId, item, null, context))
        return loadTracks(extensionId, item).mapIndexed { i, t -> DownloadContext(extensionId, t, i, item) }
    }

    override val concurrentDownloads: Int = 2

    private fun <T> pick(list: List<T>, quality: (T) -> Int): T {
        val sorted = list.sortedByDescending(quality)
        return when (if (::settings.isInitialized) settings.getString(KEY_QUALITY) else null) {
            "lowest" -> sorted.last()
            "medium" -> sorted[sorted.size / 2]
            else -> sorted.first()
        }
    }

    override suspend fun selectServer(context: DownloadContext): Streamable {
        val servers = context.track.servers
        require(servers.isNotEmpty()) { "This track has no downloadable stream" }
        return pick(servers) { it.quality }
    }

    override suspend fun selectSources(context: DownloadContext, server: Streamable.Media.Server): List<Streamable.Source> {
        require(server.sources.isNotEmpty()) { "No source" }
        val audio = server.sources.filterNot { it.isVideo || it.isLive }.ifEmpty { server.sources.filterNot { it.isLive } }
        require(audio.isNotEmpty()) { "Live streams cannot be downloaded" }
        return listOf(pick(audio) { it.quality })
    }

    override suspend fun download(progressFlow: MutableStateFlow<Progress>, context: DownloadContext, source: Streamable.Source): File {
        val started = System.nanoTime()
        val target = File(tempDir, UUID.randomUUID().toString() + "." + guessExtension(source))
        return fetcher.fetch(source, target) { done, total ->
            val seconds = ((System.nanoTime() - started) / 1e9).coerceAtLeast(0.001)
            progressFlow.value = Progress(total, done, (done / seconds).toLong())
        }
    }

    override suspend fun merge(progressFlow: MutableStateFlow<Progress>, context: DownloadContext, files: List<File>): File =
        files.first().also { first -> files.drop(1).forEach { it.delete() } }

    override suspend fun tag(progressFlow: MutableStateFlow<Progress>, context: DownloadContext, file: File): File = withContext(Dispatchers.IO) {
        val renamed = detectContainer(file)
        runCatching {
            val audio = AudioFileIO.read(renamed)
            val tag = audio.tagOrCreateAndSetDefault
            val t = context.track
            tag.setField(FieldKey.TITLE, t.title)
            if (t.artists.isNotEmpty()) tag.setField(FieldKey.ARTIST, t.artists.joinToString("; ") { it.name })
            t.album?.let { album ->
                tag.setField(FieldKey.ALBUM, album.title)
                album.artists.firstOrNull()?.let { tag.setField(FieldKey.ALBUM_ARTIST, it.name) }
            }
            t.albumOrderNumber?.let { tag.setField(FieldKey.TRACK, it.toString()) }
            t.releaseDate?.let { tag.setField(FieldKey.YEAR, it.year.toString()) }
            t.genres.firstOrNull()?.let { tag.setField(FieldKey.GENRE, it) }
            // The cover goes into the file, so the Offline library and other players show it, offline too.
            coverBytes(dev.echodesktop.app.ui.components.MissingCovers.replacement(t) ?: t.cover ?: t.album?.cover)?.let { bytes ->
                runCatching {
                    tag.deleteArtworkField()
                    tag.setField(org.jaudiotagger.tag.images.ArtworkFactory.getNew().apply {
                        binaryData = bytes
                        mimeType = org.jaudiotagger.tag.id3.valuepair.ImageFormats.getMimeTypeForBinarySignature(bytes)
                        pictureType = org.jaudiotagger.tag.reference.PictureTypes.DEFAULT_ID
                    })
                }.onFailure { log.info("Cover not embedded in {}: {}", renamed.name, it.message) }
            }
            audio.commit()
        }.onFailure { log.info("Tags not written for {}: {}", renamed.name, it.message) }
        renamed
    }

    private fun coverBytes(cover: dev.brahmkshatriya.echo.common.models.ImageHolder?): ByteArray? {
        val holder = cover as? dev.brahmkshatriya.echo.common.models.ImageHolder.NetworkRequestImageHolder ?: return null
        return runCatching {
            val request = okhttp3.Request.Builder().url(holder.request.url)
                .apply { holder.request.headers.forEach { (k, v) -> header(k, v) } }.build()
            dev.echodesktop.app.ui.player.SharedHttp.client.newCall(request).execute().use { r ->
                if (!r.isSuccessful) return null
                val length = r.body.contentLength()
                if (length > MAX_COVER) return null
                r.body.bytes().takeIf { it.isNotEmpty() && it.size <= MAX_COVER }
            }
        }.getOrNull()
    }

    private fun guessExtension(source: Streamable.Source): String = when (source) {
        is Streamable.Source.Http -> source.request.url.substringBefore('?').substringAfterLast('/').substringAfterLast('.', "")
            .lowercase().takeIf { it in KNOWN } ?: "bin"
        is Streamable.Source.Raw -> "bin"
    }

    /** Gives the file the extension matching its content so players and taggers recognise it. */
    private fun detectContainer(file: File): File {
        val head = ByteArray(12)
        val n = file.inputStream().use { it.read(head) }
        if (n < 4) return file
        val ext = when {
            head.startsWith("fLaC") -> "flac"
            head.startsWith("OggS") -> "ogg"
            head.startsWith("ID3") || (head[0] == 0xFF.toByte() && (head[1].toInt() and 0xE0) == 0xE0 && (head[1].toInt() and 0x06) != 0) -> "mp3"
            n >= 8 && String(head, 4, 4, Charsets.ISO_8859_1) == "ftyp" -> "m4a"
            head.startsWith("RIFF") -> "wav"
            head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() -> "webm"
            head[0] == 0xFF.toByte() && (head[1].toInt() and 0xF6) == 0xF0 -> "aac"
            else -> return file
        }
        if (file.extension.equals(ext, true)) return file
        val target = File(file.parentFile, file.nameWithoutExtension + "." + ext)
        return if (file.renameTo(target)) target else file
    }

    private fun ByteArray.startsWith(s: String) = s.indices.all { this[it] == s[it].code.toByte() }

    companion object {
        const val ID = "builtin-downloader"
        private const val KEY_QUALITY = "quality"
        private const val MAX_COVER = 8L * 1024 * 1024
        private val KNOWN = setOf("mp3", "m4a", "mp4", "aac", "flac", "ogg", "opus", "webm", "wav")

        val metadata = Metadata(
            className = BuiltinDownloader::class.java.name, path = "", importType = ImportType.BuiltIn, type = ExtensionType.MISC,
            id = ID, name = "Built-in downloader", version = "1.0",
            description = "Saves tracks to your Music folder without re-encoding", author = "Echo Desktop",
        )
    }
}
