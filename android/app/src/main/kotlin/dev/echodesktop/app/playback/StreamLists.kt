package dev.echodesktop.app.playback

import dev.brahmkshatriya.echo.common.models.Streamable
import dev.echodesktop.app.ui.player.SharedHttp
import okhttp3.Request

/** Text files that lead to a stream: M3U and PLS of radios, HLS and DASH whose address does not tell what they are. */
internal object StreamLists {
    class Found(val url: String, val type: Streamable.SourceType)

    private const val MAX_BYTES = 64L * 1024

    /** Blocking; null when the address holds no known list. */
    fun look(url: String, headers: Map<String, String>): Found? {
        val request = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        return SharedHttp.client.newCall(request).execute().use { answer ->
            val body = answer.body.source().apply { request(MAX_BYTES) }
            read(answer.request.url.toString(), body.buffer.readByteArray(minOf(MAX_BYTES, body.buffer.size)).decodeToString())
        }
    }

    internal fun read(url: String, text: String): Found? {
        val start = text.trimStart('\uFEFF', ' ', '\r', '\n')
        if (start.startsWith("#EXTM3U") && "#EXT-X-" in start) return Found(url, Streamable.SourceType.HLS)
        if ("<MPD" in start.take(1000)) return Found(url, Streamable.SourceType.DASH)
        val lines = start.lineSequence().map { it.trim() }
        val first = if (start.startsWith("[playlist]", ignoreCase = true)) lines.firstOrNull { it.startsWith("File", ignoreCase = true) }?.substringAfter('=')
        else lines.firstOrNull { it.startsWith("http://") || it.startsWith("https://") }
        val target = first?.trim()?.takeIf { it.startsWith("http") && it != url } ?: return null
        return Found(target, if (".m3u8" in target) Streamable.SourceType.HLS else Streamable.SourceType.Progressive)
    }
}
