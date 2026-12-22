package dev.echodesktop.plex

import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.Date
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.brahmkshatriya.echo.common.models.ImageHolder.Companion.toImageHolder
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Track
import org.json.JSONObject

/**
 * Converts Plex `Metadata` objects to Echo models.
 *
 * [base] is the server address in use and [headers] the authentication headers for images.
 */
class PlexMapper(private val base: String, private val headers: Map<String, String>) {

    fun image(path: String?, size: Int = COVER_SIZE): ImageHolder? {
        if (path.isNullOrBlank()) return null
        if (path.startsWith("http://") || path.startsWith("https://")) return path.toImageHolder()
        if (!path.startsWith("/")) return null
        val url = "$base/photo/:/transcode?width=$size&height=$size&minSize=1&upscale=1&url=" + PlexHttp.encode(path)
        return url.toImageHolder(headers)
    }

    /** Any supported item (`track`, `album`, `artist`, `playlist`), or null. */
    fun item(json: JSONObject): EchoMediaItem? = when (json.optString("type")) {
        "track" -> track(json)
        "album" -> album(json)
        "artist" -> artist(json)
        "playlist" -> if (json.optString("playlistType", "audio") == "audio") playlist(json) else null
        else -> null
    }

    fun track(json: JSONObject): Track {
        val id = json.str("ratingKey") ?: error("track without ratingKey")
        val artistName = json.str("originalTitle") ?: json.str("grandparentTitle")
        val artist = artistName?.let {
            Artist(id = json.str("grandparentRatingKey") ?: "name:$it", name = it, cover = image(json.str("grandparentThumb")))
        }
        val album = json.str("parentRatingKey")?.let {
            Album(id = it, title = json.str("parentTitle") ?: "", cover = image(json.str("parentThumb")))
        }
        val medias = json.array("Media").objects()
        val streamables = medias.flatMapIndexed { mediaIndex, media ->
            media.array("Part").objects().mapNotNull { part ->
                val key = part.str("key") ?: return@mapNotNull null
                val bitrate = media.long("bitrate")?.toInt() ?: 0
                Streamable.server(
                    id = key,
                    quality = bitrate,
                    title = streamTitle(media),
                    extras = mapOf("media" to mediaIndex.toString()),
                )
            }
        }
        val rating = json.long("userRating")
        return Track(
            id = id,
            title = json.str("title") ?: "",
            cover = image(json.str("thumb") ?: json.str("parentThumb")),
            artists = listOfNotNull(artist),
            album = album,
            duration = json.long("duration"),
            plays = json.long("viewCount"),
            releaseDate = date(json),
            albumOrderNumber = json.long("index"),
            albumDiscNumber = json.long("parentIndex"),
            description = json.str("summary"),
            extras = buildMap {
                put(EXTRA_KEY, "/library/metadata/$id")
                if (rating != null) put(EXTRA_RATING, rating.toString())
            },
            streamables = streamables,
            isRadioSupported = false,
        )
    }

    fun album(json: JSONObject): Album {
        val id = json.str("ratingKey") ?: error("album without ratingKey")
        val artist = json.str("parentTitle")?.let {
            Artist(id = json.str("parentRatingKey") ?: "name:$it", name = it, cover = image(json.str("parentThumb")))
        }
        return Album(
            id = id,
            title = json.str("title") ?: "",
            cover = image(json.str("thumb")),
            artists = listOfNotNull(artist),
            trackCount = json.long("leafCount"),
            duration = json.long("duration"),
            releaseDate = date(json),
            description = json.str("summary"),
            label = json.str("studio"),
            isRadioSupported = false,
        )
    }

    fun artist(json: JSONObject): Artist {
        val id = json.str("ratingKey") ?: error("artist without ratingKey")
        return Artist(
            id = id,
            name = json.str("title") ?: "",
            cover = image(json.str("thumb")),
            bio = json.str("summary"),
            background = image(json.str("art"), BACKGROUND_SIZE) ?: image(json.str("thumb")),
            extras = json.str("librarySectionID")?.let { mapOf(EXTRA_SECTION to it) } ?: emptyMap(),
            isRadioSupported = false,
            isFollowable = false,
        )
    }

    fun playlist(json: JSONObject): Playlist {
        val id = json.str("ratingKey") ?: error("playlist without ratingKey")
        return Playlist(
            id = id,
            title = json.str("title") ?: "",
            isEditable = false,
            cover = image(json.str("composite") ?: json.str("thumb")),
            trackCount = json.long("leafCount"),
            duration = json.long("duration"),
            description = json.str("summary"),
            subtitle = if (json.optBoolean("smart")) "Playlist intelligente" else null,
            isRadioSupported = false,
        )
    }

    private fun date(json: JSONObject): Date? {
        val full = json.str("originallyAvailableAt")
        if (full != null) {
            val parts = full.take(10).split('-').mapNotNull { it.toIntOrNull() }
            if (parts.size == 3) return Date(parts[0], parts[1], parts[2])
        }
        return json.long("year")?.toInt()?.takeIf { it in 1..9999 }?.let { Date(it) }
    }

    companion object {
        const val COVER_SIZE = 600
        const val BACKGROUND_SIZE = 1280
        const val EXTRA_KEY = "plex_key"
        const val EXTRA_RATING = "plex_rating"
        const val EXTRA_SECTION = "plex_section"

        /** Human-readable stream description, e.g. "FLAC · 1411 kbps · 2 ch". */
        fun streamTitle(media: JSONObject): String = listOfNotNull(
            media.str("audioCodec")?.uppercase(),
            media.long("bitrate")?.let { "$it kbps" },
            media.long("audioChannels")?.let { "$it ch" },
        ).joinToString(" · ").ifEmpty { "Original" }
    }
}
