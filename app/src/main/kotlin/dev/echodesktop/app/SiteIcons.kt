package dev.echodesktop.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** The icons that a web site gives for a shortcut to it: they are its logo, large and square. */
class SiteIcons(http: OkHttpClient) {
    private val client = http.newBuilder().callTimeout(10, TimeUnit.SECONDS).build()

    /** Their addresses, the most useful first; none when the site does not answer. */
    suspend fun of(site: String): List<String> {
        val url = site.trim().toHttpUrlOrNull()?.takeUnless { isOfNetwork(it) } ?: return emptyList()
        return try {
            runInterruptible(Dispatchers.IO) {
                client.newCall(Request.Builder().url(url).header("User-Agent", "EchoDesktop/${AppInfo.VERSION}").build()).execute().use { r ->
                    // The address after the redirections is the one that the links start from.
                    if (isOfNetwork(r.request.url)) emptyList() else if (r.isSuccessful) icons(r.peekBody(MAX_BYTES).string(), r.request.url) else icons("", url)
                }
            }
        } catch (_: IOException) {
            emptyList()
        }
    }

    companion object {
        private const val MAX_BYTES = 512L * 1024
        private val LINK = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)
        private val ATTRIBUTE = Regex("""([a-zA-Z-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'>]+))""")

        internal fun icons(html: String, page: HttpUrl): List<String> {
            val links = LINK.findAll(html).mapNotNull { link ->
                val said = ATTRIBUTE.findAll(link.value).associate { a -> a.groupValues[1].lowercase() to a.groupValues.drop(2).firstOrNull { it.isNotEmpty() }.orEmpty() }
                val kinds = said["rel"].orEmpty().lowercase().split(' ')
                val forPhone = kinds.any { it.startsWith("apple-touch-icon") }
                val side = said["sizes"].orEmpty().substringBefore(' ').lowercase().substringBefore('x').toIntOrNull() ?: if (forPhone || said["href"].orEmpty().substringBefore('?').endsWith(".svg", true)) PHONE_SIDE else 0
                if (!forPhone && "icon" !in kinds) null
                else page.resolve(said["href"].orEmpty().replace("&amp;", "&"))?.let { side to it.toString() }
            }.sortedByDescending { it.first }.map { it.second }.toList()
            return (links.filterNot(::isOfNetwork) + listOfNotNull(page.resolve("/apple-touch-icon.png"), page.resolve("/favicon.ico")).map { it.toString() }).distinct()
        }

        /** Whether [address] is that of a social network, where the only logo is its own. Pictures sent by its members come from other servers. */
        fun isOfNetwork(address: String): Boolean = address.trim().toHttpUrlOrNull()?.let(::isOfNetwork) == true

        private fun isOfNetwork(url: HttpUrl): Boolean = NETWORKS.any { url.host == it || url.host.endsWith(".$it") } || STATIC.matches(url.host)

        private val NETWORKS = listOf("facebook.com", "fb.com", "fb.me", "instagram.com", "twitter.com", "x.com", "t.co", "abs.twimg.com", "youtube.com", "youtu.be", "tiktok.com", "linkedin.com", "whatsapp.com", "t.me", "telegram.org", "linktr.ee")
        private val STATIC = Regex("static\\..*(fbcdn\\.net|cdninstagram\\.com)")
        private const val PHONE_SIDE = 180
    }
}
