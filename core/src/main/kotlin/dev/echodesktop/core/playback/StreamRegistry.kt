package dev.echodesktop.core.playback

import dev.brahmkshatriya.echo.common.models.NetworkRequest
import dev.brahmkshatriya.echo.common.models.Streamable

/** Exposes streams the engine cannot open directly as local URLs (see the playback module's proxy). */
interface StreamRegistry {
    /** Whether the streams registered with a key are kept on disk. */
    val keepsStreams: Boolean get() = false

    /** Whether live streams must go through here, to find the adverts that they announce. */
    val marksAdverts: Boolean get() = false

    /** [key] names the content for good, unlike its address, which often expires; null for a stream not to keep. */
    fun register(provider: Streamable.InputProvider, key: String? = null): String
    fun register(request: NetworkRequest, key: String? = null): String

    /** Asks the source whether [request] leads to a file with an end, which can be kept, and not to a radio. Blocks for a moment. */
    fun hasEnd(request: NetworkRequest): Boolean = false
    fun clear()

    /** The current stream does not play: what was kept of it is not to be trusted. */
    fun forget() = Unit
}

/** Turns an extension [Streamable.Media.Server] into something the engine can play. */
object SourceResolver {
    class UnsupportedStreamException(message: String) : Exception(message)

    fun resolve(
        server: Streamable.Media.Server,
        preference: QualityPreference,
        registry: StreamRegistry,
        /** Names the stream for the disk cache; null for one not to keep. */
        cacheKey: String? = null,
        /** False when the extension does not give the length of the track: a song, or a radio. The source is then asked. */
        lengthKnown: Boolean = true,
    ): EngineSource {
        val sources = server.sources
        fun hasEnd(source: Streamable.Source) = lengthKnown ||
            (source is Streamable.Source.Http && source.type == Streamable.SourceType.Progressive && isRemote(source.request.url) && registry.hasEnd(source.request))
        fun key(source: Streamable.Source) = cacheKey?.takeIf { registry.keepsStreams && !source.isLive && !source.isVideo && hasEnd(source) }
            ?.let { "$it|${sources.indexOf(source)}|${source.title}|${source.quality}" }
        if (sources.isEmpty()) throw UnsupportedStreamException("No source available for this track")
        val playable = sources.filterNot { it is Streamable.Source.Http && it.decryption != null }
        if (playable.isEmpty()) {
            throw UnsupportedStreamException("This stream is protected by DRM (Widevine), which Echo Desktop cannot play")
        }
        return if (server.merged) {
            val video = playable.filter { it.isVideo }
            val audio = playable.filter { !it.isVideo }
            val main = StreamSelection.source(video.ifEmpty { audio }, preference)!!
            val extraAudio = if (video.isNotEmpty()) listOfNotNull(StreamSelection.source(audio, preference)) else emptyList()
            val mainSource = url(main, registry, key(main))
            mainSource.copy(
                label = qualityLabel(StreamSelection.source(audio, preference) ?: main),
                externalAudio = extraAudio.map { url(it, registry, key(it)).url },
                isVideo = video.isNotEmpty(),
                isLive = main.isLive,
            )
        } else {
            val chosen = StreamSelection.source(playable, preference)!!
            url(chosen, registry, key(chosen)).copy(label = qualityLabel(chosen))
        }
    }

    private val formats = Regex("\\b(flac|alac|wav|aiff|hi-?res|lossless|mp3|aac|m4a|opus|ogg|vorbis|webm|\\d{2,4}\\s?kbps)\\b", RegexOption.IGNORE_CASE)

    /**
     * Technical badge for the player bar: the format the extension names in the source title
     * (FLAC, MP3, AAC, OPUS…), else the bitrate in kbps; streams of 700+ kbps are lossless.
     */
    fun qualityLabel(source: Streamable.Source): String? {
        val named = source.title?.let { formats.find(it)?.value }
        val kbps = source.quality.takeIf { it > 0 }
        return when {
            named != null && kbps != null && kbps < LOSSLESS_KBPS && !named.contains("kbps", true) -> "${named.uppercase()} $kbps"
            named != null -> named.uppercase().replace("KBPS", "kbps")
            kbps == null -> null
            kbps >= LOSSLESS_KBPS -> "FLAC"
            else -> "$kbps kbps"
        }
    }

    private const val LOSSLESS_KBPS = 700

    private fun url(source: Streamable.Source, registry: StreamRegistry, key: String?): EngineSource = when (source) {
        is Streamable.Source.Raw -> {
            val provider = source.streamProvider ?: throw UnsupportedStreamException("Stream is not available")
            EngineSource(registry.register(provider, key), isVideo = source.isVideo, isLive = source.isLive)
        }
        is Streamable.Source.Http -> {
            val request = source.request
            validateUrl(request.url)
            val needsProxy = key != null || request.method != dev.brahmkshatriya.echo.common.models.NetworkRequest.Method.GET ||
                request.body != null || request.headers.isNotEmpty() || (source.isLive && !source.isVideo && registry.marksAdverts)
            when {
                request.url.startsWith("file:", ignoreCase = true) ->
                    EngineSource(java.io.File(java.net.URI(request.url)).absolutePath, isVideo = source.isVideo, isLive = source.isLive)
                source.type != Streamable.SourceType.Progressive ->
                    EngineSource(request.url, headers = request.headers, isVideo = source.isVideo, isLive = source.isLive, type = source.type)
                needsProxy -> EngineSource(registry.register(request, key), isVideo = source.isVideo, isLive = source.isLive)
                else -> EngineSource(request.url, isVideo = source.isVideo, isLive = source.isLive)
            }
        }
    }

    /** Only remote http(s) and local files are accepted from extensions. */
    fun validateUrl(url: String) {
        val lower = url.lowercase()
        val ok = isRemote(url) || lower.startsWith("file:")
        if (!ok || url.any { it == '\n' || it == '\r' }) throw UnsupportedStreamException("Unsupported stream address")
    }

    private fun isRemote(url: String) = url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)
}
