package dev.echodesktop.app

import dev.echodesktop.core.lyrics.BetterLyricsWords
import dev.echodesktop.core.lyrics.LrclibWords
import dev.echodesktop.core.lyrics.WordSource
import dev.echodesktop.voice.HeardWords
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Open lyrics databases asked for the times of the words, when no extension has them. They get the title, the artist and the length of the song. */
object WordServices {
    private const val TIMEOUT_S = 10L

    /** Larger than any lyrics: something else, not read. */
    private const val MAX_BYTES = 1024L * 1024

    @Volatile var all: List<WordSource> = emptyList()
        private set

    /** Songs of this computer are listened to instead: nothing is asked. */
    @Volatile var heard: HeardWords? = null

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
