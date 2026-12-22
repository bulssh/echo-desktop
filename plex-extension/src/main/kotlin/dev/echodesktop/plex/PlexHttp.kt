package dev.echodesktop.plex

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder

/** An HTTP answer other than 2xx. The body is never included: it may echo credentials. */
class PlexHttpException(val code: Int, message: String) : IOException(message)

/**
 * Minimal HTTP client for the Plex APIs (plex.tv and Plex Media Server).
 *
 * Uses only `java.net` so the extension has no dependency of its own. Redirects are not
 * followed, so the token header is never sent to another host.
 */
class PlexHttp(
    private val clientId: () -> String,
    private val timeoutMs: Int = DEFAULT_TIMEOUT_MS,
) {
    /** Headers that identify this client to Plex (required by plex.tv sign-in and timelines). */
    fun identityHeaders(): Map<String, String> = linkedMapOf(
        "Accept" to "application/json",
        "X-Plex-Client-Identifier" to clientId(),
        "X-Plex-Product" to PRODUCT,
        "X-Plex-Version" to VERSION,
        "X-Plex-Platform" to (System.getProperty("os.name") ?: "Desktop"),
        "X-Plex-Device-Name" to "Echo Desktop",
    )

    /** Performs a blocking request and returns the body as text. */
    fun request(
        method: String,
        url: String,
        token: String? = null,
        form: Map<String, String>? = null,
        timeoutMs: Int = this.timeoutMs,
    ): String {
        val uri = checkedUri(url)
        val connection = uri.toURL().openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.instanceFollowRedirects = false
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            identityHeaders().forEach { (k, v) -> connection.setRequestProperty(k, v) }
            if (token != null) connection.setRequestProperty(TOKEN_HEADER, token)
            if (form != null) {
                val body = encodeForm(form).toByteArray(Charsets.UTF_8)
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                connection.errorStream?.close()
                throw PlexHttpException(code, "HTTP $code from ${uri.host}")
            }
            return connection.inputStream.use { readLimited(it) }.toString(Charsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val TOKEN_HEADER = "X-Plex-Token"
        const val PRODUCT = "Echo"
        const val VERSION = "1.0.0"
        const val DEFAULT_TIMEOUT_MS = 15_000
        const val MAX_BODY_BYTES = 32 * 1024 * 1024

        /** Accepts absolute http(s) URLs with a host only. */
        fun checkedUri(url: String): URI {
            val uri = try {
                URI(url)
            } catch (e: java.net.URISyntaxException) {
                throw IllegalArgumentException(t("Invalid address", "Adresse invalide"), e)
            }
            val scheme = uri.scheme?.lowercase()
            require(scheme == "http" || scheme == "https") { t("Invalid address: only http:// and https:// are accepted", "Adresse invalide : seules http:// et https:// sont acceptées") }
            require(!uri.host.isNullOrBlank()) { t("Invalid address: host missing", "Adresse invalide : hôte manquant") }
            require(uri.userInfo == null) { t("Invalid address: it must not contain credentials", "Adresse invalide : identifiants dans l'adresse") }
            return uri
        }

        /** Normalises a server address typed by the user (`host:32400` → `http://host:32400`). */
        fun normaliseServerUrl(input: String): String {
            val trimmed = input.trim()
            require(trimmed.isNotEmpty() && trimmed.length <= 2048) { t("Server address missing", "Adresse du serveur manquante") }
            val withScheme = (if ("://" in trimmed) trimmed else "http://$trimmed")
            val uri = checkedUri(withScheme)
            require(uri.rawQuery == null && uri.rawFragment == null) { t("Invalid address: remove the part after \"?\"", "Adresse invalide : retirez la partie après « ? »") }
            return withScheme.trimEnd('/')
        }

        fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

        fun encodeForm(values: Map<String, String>): String =
            values.entries.joinToString("&") { (k, v) -> encode(k) + "=" + encode(v) }

        private fun readLimited(input: InputStream): ByteArray {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                if (out.size() + n > MAX_BODY_BYTES) throw IOException(t("Response too large", "Réponse trop volumineuse"))
                out.write(buffer, 0, n)
            }
            return out.toByteArray()
        }
    }
}
