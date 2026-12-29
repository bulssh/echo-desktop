package dev.echodesktop.app

import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Track
import java.io.File
import java.net.URI
import java.net.URLDecoder

/** What a command-line argument or an `echo://` link asks the application to do. */
sealed interface LaunchRequest {
    data object Focus : LaunchRequest
    data class OpenExtension(val extensionId: String) : LaunchRequest
    data class OpenItem(val extensionId: String, val item: EchoMediaItem) : LaunchRequest
    data class InstallExtension(val file: File) : LaunchRequest
    data class PlayFiles(val files: List<File>) : LaunchRequest
}

/**
 * Parses launch arguments. Supported links:
 * `echo://music/<extension>`, `echo://music/<extension>/<track|album|artist|playlist>/<id>[?title=...]`.
 * Unknown or malformed input is ignored (never executed).
 */
object DeepLinks {
    /** Asks only for the window to come to the front. */
    const val FOCUS = "--focus"

    private val ID = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$")
    private val AUDIO = setOf("mp3", "flac", "m4a", "aac", "ogg", "opus", "wav", "wma", "webm", "mka", "alac", "aiff", "ape", "wv")

    fun parse(args: List<String>): List<LaunchRequest> {
        val files = mutableListOf<File>()
        val result = mutableListOf<LaunchRequest>()
        for (arg in args) {
            when {
                arg == FOCUS -> result += LaunchRequest.Focus
                arg.startsWith("echo:", ignoreCase = true) -> parseLink(arg)?.let { result += it }
                else -> {
                    val f = runCatching { File(arg).canonicalFile }.getOrNull() ?: continue
                    if (!f.isFile) continue
                    when (f.extension.lowercase()) {
                        "eapk" -> result += LaunchRequest.InstallExtension(f)
                        in AUDIO -> files += f
                    }
                }
            }
        }
        if (files.isNotEmpty()) result += LaunchRequest.PlayFiles(files)
        return result.ifEmpty { listOf(LaunchRequest.Focus) }
    }

    fun parseLink(link: String): LaunchRequest? = runCatching {
        if (link.length > 2048) return null
        val uri = URI(link)
        if (!uri.scheme.equals("echo", true)) return null
        val segments = listOfNotNull(uri.host) + uri.rawPath.orEmpty().split('/').filter { it.isNotEmpty() }.map { URLDecoder.decode(it, Charsets.UTF_8) }
        if (segments.firstOrNull() != "music") return null
        val ext = segments.getOrNull(1)?.takeIf { ID.matches(it) } ?: return null
        if (segments.size == 2) return LaunchRequest.OpenExtension(ext)
        val type = segments[2]
        val id = segments.getOrNull(3)?.takeIf { it.isNotBlank() && it.length <= 1024 } ?: return null
        val title = query(uri.rawQuery)["title"]?.take(300) ?: id
        val item: EchoMediaItem = when (type) {
            "track" -> Track(id, title)
            "album" -> Album(id, title)
            "artist" -> Artist(id, title)
            "playlist" -> Playlist(id, title, isEditable = false)
            else -> return null
        }
        LaunchRequest.OpenItem(ext, item)
    }.getOrNull()

    private fun query(raw: String?): Map<String, String> = raw.orEmpty().split('&').mapNotNull {
        val i = it.indexOf('=')
        if (i <= 0) null else URLDecoder.decode(it.substring(0, i), Charsets.UTF_8) to URLDecoder.decode(it.substring(i + 1), Charsets.UTF_8)
    }.toMap()
}
