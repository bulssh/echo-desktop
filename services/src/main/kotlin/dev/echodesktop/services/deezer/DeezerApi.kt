package dev.echodesktop.services.deezer

import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.Date
import dev.brahmkshatriya.echo.common.models.ImageHolder.Companion.toImageHolder
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.services.fetch
import kotlinx.coroutines.delay
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.io.IOException

@Serializable
internal data class DeezerPage<T>(val data: List<T> = emptyList(), val next: String? = null)

@Serializable
internal data class DeezerArtist(
    val id: Long = 0, val name: String = "", @SerialName("picture_xl") val large: String? = null, @SerialName("picture_big") val medium: String? = null,
) {
    fun toArtist() = Artist("$id", name, cover = picture(large, medium), isFollowable = false)
}

@Serializable
internal data class DeezerAlbum(
    val id: Long = 0, val title: String = "", @SerialName("cover_xl") val large: String? = null, @SerialName("cover_big") val medium: String? = null,
    val artist: DeezerArtist? = null, val contributors: List<DeezerArtist> = emptyList(), @SerialName("nb_tracks") val trackCount: Long? = null,
    @SerialName("release_date") val released: String? = null, val label: String? = null, val duration: Long? = null,
    @SerialName("record_type") val kind: String? = null, @SerialName("explicit_lyrics") val explicit: Boolean = false,
) {
    fun toAlbum() = Album(
        "$id", title, type = when (kind) { "single" -> Album.Type.Single; "ep" -> Album.Type.EP; "compile" -> Album.Type.Compilation; else -> null },
        cover = picture(large, medium), artists = contributors.ifEmpty { listOfNotNull(artist) }.map { it.toArtist() },
        trackCount = trackCount, releaseDate = date(released), label = label, isExplicit = explicit, duration = duration?.times(1000),
    )
}

@Serializable
internal data class DeezerTrack(
    val id: Long = 0, val title: String = "", val duration: Long = 0, val isrc: String? = null, val artist: DeezerArtist? = null,
    val contributors: List<DeezerArtist> = emptyList(), val album: DeezerAlbum? = null, @SerialName("track_position") val position: Long? = null,
    @SerialName("disk_number") val disc: Long? = null, @SerialName("release_date") val released: String? = null,
    @SerialName("explicit_lyrics") val explicit: Boolean = false,
) {
    /** The tracks of an album come without it. */
    fun toTrack(from: Album? = null): Track {
        val album = from ?: album?.toAlbum()
        return Track(
            "$id", title, cover = album?.cover, artists = contributors.ifEmpty { listOfNotNull(artist) }.map { it.toArtist() }, album = album,
            duration = (duration * 1000).takeIf { it > 0 }, releaseDate = date(released) ?: album?.releaseDate, isrc = isrc,
            albumOrderNumber = position, albumDiscNumber = disc, isExplicit = explicit,
        )
    }
}

@Serializable
internal data class DeezerPlaylist(
    val id: Long = 0, val title: String = "", val description: String? = null, @SerialName("picture_xl") val large: String? = null,
    @SerialName("picture_big") val medium: String? = null, @SerialName("nb_tracks") val trackCount: Long? = null, val duration: Long? = null,
    val creator: DeezerArtist? = null, val user: DeezerArtist? = null, @SerialName("is_loved_track") val loved: Boolean = false,
) {
    fun toPlaylist(lovedTitle: String) = Playlist(
        "$id", if (loved) lovedTitle else title, isEditable = false, isPrivate = false, cover = picture(large, medium), trackCount = trackCount,
        authors = listOfNotNull((creator ?: user)?.name?.ifBlank { null }?.let { Artist("", it) }), description = description?.ifBlank { null },
        duration = duration?.takeIf { it > 0 }?.times(1000),
    )
}

@Serializable
internal data class DeezerGenre(val id: Long = 0, val name: String = "", @SerialName("picture_big") val picture: String? = null)

@Serializable
internal data class DeezerChart(
    val tracks: DeezerPage<DeezerTrack> = DeezerPage(), val albums: DeezerPage<DeezerAlbum> = DeezerPage(),
    val artists: DeezerPage<DeezerArtist> = DeezerPage(), val playlists: DeezerPage<DeezerPlaylist> = DeezerPage(),
)

private fun picture(vararg addresses: String?) = addresses.firstOrNull { !it.isNullOrBlank() }?.toImageHolder()

/** Deezer writes 0000-00-00 when it does not know. */
private fun date(text: String?): Date? {
    val parts = text?.split('-')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 3 && it[0] > 0 } ?: return null
    return Date(parts[0], parts[1].takeIf { it in 1..12 }, parts[2].takeIf { it in 1..31 })
}

/** The public catalogue of Deezer (https://api.deezer.com), which asks for no key and no account. */
internal class DeezerApi(private val http: OkHttpClient, private val server: HttpUrl) {
    /** Deezer has nothing under this address, or keeps it private. */
    class Refused(message: String) : IOException(message)

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    suspend fun <T> get(type: DeserializationStrategy<T>, path: String, vararg query: Pair<String, String>): T {
        val url = server.newBuilder().addPathSegments(path).apply { query.forEach { (name, value) -> addQueryParameter(name, value) } }.build()
        repeat(TRIES) {
            val answer = try {
                json.parseToJsonElement(http.fetch(url) ?: throw Refused("Not found")).jsonObject
            } catch (e: SerializationException) {
                throw IOException("Unreadable answer from ${url.host}", e)
            }
            // Refusals come as a normal answer.
            val error = answer["error"] as? JsonObject ?: return json.decodeFromJsonElement(type, answer)
            if (error["code"]?.jsonPrimitive?.intOrNull != TOO_MANY) throw Refused(error["message"]?.jsonPrimitive?.contentOrNull ?: "Refused")
            // 50 questions every 5 seconds are allowed.
            delay(PAUSE_MS)
        }
        throw IOException("Deezer asks to wait")
    }

    companion object {
        val SERVER = "https://api.deezer.com/".toHttpUrl()
        private const val TOO_MANY = 4
        private const val TRIES = 3
        private const val PAUSE_MS = 2_500L
    }
}
