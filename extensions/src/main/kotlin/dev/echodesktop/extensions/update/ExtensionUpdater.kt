package dev.echodesktop.extensions.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/** A downloadable extension file. */
data class RemoteExtension(val version: String, val fileName: String, val downloadUrl: String, val size: Long)

/** An entry of an extension repository list (Echo's JSON format). */
data class RepoEntry(val id: String, val name: String, val subtitle: String?, val iconUrl: String?, val updateUrl: String)

/**
 * Finds and downloads extension updates. Like Echo, `update_url` is usually the GitHub
 * releases API of the extension (`https://api.github.com/repos/<owner>/<repo>/releases`).
 * Only HTTPS is used and downloads are size-limited; the file is then validated like any
 * other `.eapk` before being installed.
 */
class ExtensionUpdater(
    private val http: OkHttpClient,
    /** Tests only: allows plain http to a local server. */
    private val allowHttp: Boolean = false,
    /** Largest accepted extension file (configurable, never above [MAX_SIZE]). */
    maxSize: Long = MAX_SIZE,
    /** Processors of this device, as Android names them, best first; null on the desktop. */
    private val abis: List<String>? = null,
) {
    private val maxSize = maxSize.coerceIn(1, MAX_SIZE)
    private val json = Json { ignoreUnknownKeys = true }

    /** Latest release if its version differs from [currentVersion], else null. */
    suspend fun findUpdate(updateUrl: String, currentVersion: String): RemoteExtension? {
        val latest = latest(updateUrl) ?: return null
        return latest.takeIf { normalize(it.version) != normalize(currentVersion) }
    }

    /** Latest release of a GitHub repository, releases API URL, or a direct `.eapk` link. */
    suspend fun latest(url: String): RemoteExtension? {
        val api = toReleasesApi(url)
            ?: url.takeIf { allowHttp && isLocal(it) && "/releases" in it }
            ?: return directLink(url)
        val releases = when (val answer = getJson(api)) {
            is JsonArray -> answer.map { it.jsonObject }.filter { !it.flag("draft") }
            is JsonObject -> listOf(answer)
            else -> emptyList()
        }
        // GitHub's list is not always in the order of publication, and starts with trial versions that may have no
        // file for Echo: the last published one counts, a trial version only when there is nothing else.
        return releases.sortedByDescending { it.text("published_at").orEmpty() }.sortedBy { it.flag("prerelease") }
            .firstNotNullOfOrNull(::extensionOf)
    }

    private fun extensionOf(release: JsonObject): RemoteExtension? {
        val version = release.text("tag_name") ?: return null
        val assets = release["assets"]?.jsonArray.orEmpty().map { it.jsonObject }.filter { it.text("name").orEmpty().endsWith(".eapk", true) }
        val asset = pickAsset(assets.map { it.text("name")!! }, abis) ?: return null
        val obj = assets.first { it.text("name") == asset }
        val download = obj.text("browser_download_url") ?: return null
        check(download)
        return RemoteExtension(version, asset, download, obj.text("size")?.toLongOrNull() ?: -1)
    }

    private fun JsonObject.text(name: String) = this[name]?.jsonPrimitive?.contentOrNull
    private fun JsonObject.flag(name: String) = text(name).toBoolean()

    /** Parses an extension repository list (array of entries with an update URL). */
    suspend fun repository(url: String): List<RepoEntry> {
        val list = getJson(resolveLink(url)) as? JsonArray ?: throw IOException("Not an extension list")
        return list.take(500).mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            fun s(k: String) = o[k]?.jsonPrimitive?.content
            val update = s("updateUrl") ?: s("url") ?: return@mapNotNull null
            RepoEntry(s("id") ?: return@mapNotNull null, s("name") ?: s("id")!!, s("subtitle"), s("iconUrl"), update)
        }
    }

    suspend fun download(remote: RemoteExtension, target: File): File = withContext(Dispatchers.IO) {
        check(remote.downloadUrl)
        http.newCall(Request.Builder().url(remote.downloadUrl).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Download failed: HTTP ${response.code}")
            val length = response.body.contentLength()
            if (length > maxSize) throw IOException("Extension file too large")
            target.parentFile?.mkdirs()
            // A cut connection or a size violation leaves no partial file behind.
            try { response.body.byteStream().use { input ->
                target.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > maxSize) throw IOException("Extension file too large")
                        out.write(buffer, 0, n)
                    }
                }
            } } catch (e: Exception) {
                target.delete()
                throw e
            }
        }
        target
    }

    private suspend fun getJson(url: String): JsonElement = withContext(Dispatchers.IO) {
        check(url)
        val request = Request.Builder().url(url).header("Accept", "application/vnd.github+json, application/json")
            // Same as Echo for Android: skips the preview page of the link shortener used for repository codes.
            .apply { if (url.startsWith(SHORT_LINK_BASE)) header("Cookie", "preview=1") }
            .build()
        http.newCall(request).execute().use { response ->
            if (response.code == 403 || response.code == 429) throw IOException("The update server is rate limiting requests, try again later")
            if (!response.isSuccessful) throw IOException("HTTP ${response.code} for $url")
            // The length is often unknown (chunked or compressed answers): read up to the limit.
            val source = response.body.source()
            if (source.request(MAX_JSON + 1L)) throw IOException("Answer too large")
            val text = source.buffer.readUtf8()
            json.parseToJsonElement(text)
        }
    }

    private fun check(url: String) {
        if (allowHttp && isLocal(url)) return
        requireHttps(url)
    }

    private fun isLocal(url: String) = url.startsWith("http://127.0.0.1:") || url.startsWith("http://localhost:")

    /** The file at a direct `.eapk` link, without asking the releases API. */
    fun directLink(url: String): RemoteExtension? {
        if (!url.substringBefore('?').endsWith(".eapk", true)) return null
        check(url)
        return RemoteExtension("", url.substringBefore('?').substringAfterLast('/'), url, -1)
    }

    companion object {
        const val MAX_SIZE = 300L * 1024 * 1024
        private const val MAX_JSON = 4 * 1024 * 1024
        private val GITHUB_REPO = Regex("^https://github\\.com/([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+?)(?:\\.git)?/?(?:releases.*)?$")
        private val GITHUB_API = Regex("^https://api\\.github\\.com/repos/[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+/releases(/latest)?/?$")

        fun toReleasesApi(url: String): String? = when {
            GITHUB_API.matches(url) -> url
            else -> GITHUB_REPO.matchEntire(url)?.let { "https://api.github.com/repos/${it.groupValues[1]}/${it.groupValues[2]}/releases" }
        }

        /** Base of repository codes: typing "extension" opens https://v.gd/extension, like Echo for Android. */
        const val SHORT_LINK_BASE = "https://v.gd/"
        private val CODE = Regex("^[A-Za-z0-9_-]{1,64}$")

        /** A full https link is kept; a short code becomes its link-shortener URL. */
        fun resolveLink(input: String): String {
            val link = input.trim()
            return when {
                link.startsWith("https://", ignoreCase = true) || link.startsWith("http://", ignoreCase = true) -> link
                CODE.matches(link) -> SHORT_LINK_BASE + link
                else -> throw IllegalArgumentException("Enter an https link or a repository code (letters, digits, - and _)")
            }
        }

        fun requireHttps(url: String) {
            require(url.startsWith("https://", ignoreCase = true) && url.none { it == '\r' || it == '\n' || it == ' ' }) { "Only https links are allowed" }
        }

        fun normalize(v: String) = v.trim().removePrefix("v").removePrefix("V")

        /** Several ABI builds (EchoDown): prefer x86_64, then a universal file, never ARM-only when another exists. */
        fun pickAsset(names: List<String>, abis: List<String>? = null): String? {
            if (names.size <= 1) return names.firstOrNull()
            if (abis != null) return pickForPhone(names, abis)
            val lower = names.associateBy { it.lowercase() }
            return lower.entries.firstOrNull { "x86_64" in it.key || "x64" in it.key }?.value
                ?: lower.entries.firstOrNull { listOf("arm", "x86").none { abi -> abi in it.key } }?.value
                ?: names.first()
        }

        /** The build for the processor of the phone, else the universal one. */
        private fun pickForPhone(names: List<String>, abis: List<String>): String {
            fun find(match: (String) -> Boolean) = names.firstOrNull { match(it.lowercase()) }
            return abis.firstNotNullOfOrNull { abi ->
                find { name ->
                    // "x86" is also the start of "x86_64".
                    if (abi == "x86") "x86" in name.replace("x86_64", "") else abi in name || (abi == "arm64-v8a" && "arm64" in name) || (abi == "x86_64" && "x64" in name)
                }
            } ?: find { name -> listOf("arm", "x86", "x64").none { it in name } } ?: names.first()
        }
    }
}
