package dev.echodesktop.core.playback

import dev.brahmkshatriya.echo.common.models.NetworkRequest
import dev.brahmkshatriya.echo.common.models.Streamable

/** Exposes streams the engine cannot open directly as local URLs (see the playback module's proxy). */
interface StreamRegistry {
    fun register(provider: Streamable.InputProvider): String
    fun register(request: NetworkRequest): String
    fun clear()
}

/** Turns an extension [Streamable.Media.Server] into something the engine can play. */
object SourceResolver {
    class UnsupportedStreamException(message: String) : Exception(message)

    fun resolve(
        server: Streamable.Media.Server,
        preference: QualityPreference,
        registry: StreamRegistry,
    ): EngineSource {
        val sources = server.sources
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
            val mainSource = url(main, registry)
            mainSource.copy(
                externalAudio = extraAudio.map { url(it, registry).url },
                isVideo = video.isNotEmpty(),
                isLive = main.isLive,
            )
        } else {
            url(StreamSelection.source(playable, preference)!!, registry)
        }
    }

    private fun url(source: Streamable.Source, registry: StreamRegistry): EngineSource = when (source) {
        is Streamable.Source.Raw -> {
            val provider = source.streamProvider ?: throw UnsupportedStreamException("Stream is not available")
            EngineSource(registry.register(provider), isVideo = source.isVideo, isLive = source.isLive)
        }
        is Streamable.Source.Http -> {
            val request = source.request
            validateUrl(request.url)
            val needsProxy = request.method != dev.brahmkshatriya.echo.common.models.NetworkRequest.Method.GET ||
                request.body != null || request.headers.isNotEmpty()
            when {
                request.url.startsWith("file:", ignoreCase = true) ->
                    EngineSource(java.io.File(java.net.URI(request.url)).absolutePath, isVideo = source.isVideo, isLive = source.isLive)
                source.type != Streamable.SourceType.Progressive ->
                    EngineSource(request.url, headers = request.headers, isVideo = source.isVideo, isLive = source.isLive)
                needsProxy -> EngineSource(registry.register(request), isVideo = source.isVideo, isLive = source.isLive)
                else -> EngineSource(request.url, isVideo = source.isVideo, isLive = source.isLive)
            }
        }
    }

    /** Only remote http(s) and local files are accepted from extensions. */
    fun validateUrl(url: String) {
        val lower = url.lowercase()
        val ok = lower.startsWith("https://") || lower.startsWith("http://") || lower.startsWith("file:")
        if (!ok || url.any { it == '\n' || it == '\r' }) throw UnsupportedStreamException("Unsupported stream address")
    }
}
