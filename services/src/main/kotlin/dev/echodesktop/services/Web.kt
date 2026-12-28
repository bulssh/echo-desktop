package dev.echodesktop.services

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** How the built-in services introduce themselves. */
internal const val USER_AGENT = "EchoDesktop"
private const val NOT_FOUND = 404

/** The page at [url]; null when the service does not know it. Any other refusal is an error. */
internal suspend fun OkHttpClient.fetch(url: HttpUrl): String? = runInterruptible(Dispatchers.IO) {
    newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT).build()).execute().use { answer ->
        when {
            answer.isSuccessful -> answer.body.string()
            answer.code == NOT_FOUND -> null
            else -> throw IOException("${url.host} answered HTTP ${answer.code}")
        }
    }
}
