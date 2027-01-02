package dev.echodesktop.app

import dev.echodesktop.core.lyrics.BetterLyricsWords
import dev.echodesktop.core.lyrics.FoundLyrics
import dev.echodesktop.core.lyrics.LrclibWords
import dev.echodesktop.core.lyrics.WordSource
import dev.echodesktop.playback.StreamProxy
import dev.echodesktop.voice.HeardWords
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Open lyrics databases asked for the times of the words, when no extension has them. They get the title, the artist and the length of the song. */
object WordServices {
    private val log = org.slf4j.LoggerFactory.getLogger(WordServices::class.java)
    private const val TIMEOUT_S = 10L

    /** Larger than any lyrics: something else, not read. */
    private const val MAX_BYTES = 1024L * 1024

    @Volatile var all: List<WordSource> = emptyList()
        private set

    /** Places the words by listening to the song on this computer: nothing is asked. */
    @Volatile var heard: HeardWords? = null

    /** Streams as they come in, for [heard]. */
    @Volatile var streams: StreamProxy? = null

    /** [lyrics] placed on an online [song] from what the player downloads of its [stream]; nothing when it keeps nothing of it. */
    fun hearStream(song: HeardWords.Song, stream: String, lyrics: FoundLyrics, durationMs: Long?, onlyKept: Boolean): Flow<FoundLyrics> = flow {
        val heard = heard ?: return@flow
        // Already known, or not to be listened to now: the stream is not needed.
        val address = if (onlyKept || heard.isKept(song, lyrics)) null else streams?.follow(stream) ?: run {
            log.info("Cannot listen to {}: the player keeps nothing of this stream", song.name)
            return@flow
        }
        coroutineScope {
            // Given back as soon as the song changes: the reader may be waiting for sound that will not come.
            val following = launch(start = CoroutineStart.UNDISPATCHED) { try { awaitCancellation() } finally { address?.let { streams?.unfollow(it) } } }
            emitAll(heard.follow(HeardWords.Song(song.id, address.orEmpty(), song.name), lyrics, durationMs, onlyKept = address == null))
            following.cancel()
        }
    }

    fun install(http: OkHttpClient) {
        val client = http.newBuilder().callTimeout(TIMEOUT_S, TimeUnit.SECONDS).build()
        all = listOf(BetterLyricsWords { url -> page(client, url) }, LrclibWords { url -> page(client, url) })
    }

    /** Null when the song is unknown there. */
    private suspend fun page(client: OkHttpClient, url: String): String? = runInterruptible(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("User-Agent", "EchoDesktop/${AppInfo.VERSION}").build()
        client.newCall(request).execute().use { r ->
            if (r.isSuccessful) r.peekBody(MAX_BYTES).string() else null
        }
    }
}
