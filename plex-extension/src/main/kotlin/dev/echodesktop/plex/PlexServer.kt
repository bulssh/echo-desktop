package dev.echodesktop.plex

import dev.brahmkshatriya.echo.common.helpers.ClientException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

/** A music library section of the server. */
data class PlexSection(val key: String, val title: String)

/**
 * One signed-in Plex Media Server: its access token and the addresses it can be reached at.
 *
 * The first address that answers is used until a request fails with a network error; the
 * addresses are then probed again (for example when the computer leaves the home network).
 */
class PlexServer(
    private val http: PlexHttp,
    val userId: String,
    val token: String,
    val connections: List<String>,
) {
    @Volatile private var base: String? = null
    @Volatile private var sections: List<PlexSection>? = null

    /** The address in use, probing the known addresses if needed. */
    suspend fun baseUrl(): String = base ?: withContext(Dispatchers.IO) {
        val errors = mutableListOf<String>()
        for (candidate in connections) {
            try {
                http.request("GET", "$candidate/identity", timeoutMs = PROBE_TIMEOUT_MS)
                base = candidate
                return@withContext candidate
            } catch (e: IOException) {
                errors += e.message ?: e.javaClass.simpleName
            } catch (e: IllegalArgumentException) {
                errors += e.message ?: t("invalid address", "adresse invalide")
            }
        }
        throw IOException(t("Plex server unreachable: ", "Serveur Plex injoignable : ") + errors.joinToString("; "))
    }

    /** GET [path] and returns its `MediaContainer`. */
    suspend fun get(path: String, params: Map<String, String?> = emptyMap()): JSONObject =
        call("GET", path, params)

    /** Calls [path] and returns its `MediaContainer` (empty for empty answers). */
    suspend fun call(method: String, path: String, params: Map<String, String?> = emptyMap()): JSONObject {
        val body = try {
            send(method, path, params)
        } catch (e: PlexHttpException) {
            throw e
        } catch (e: IOException) {
            // Network change: probe the addresses again, then retry once.
            base = null
            send(method, path, params)
        }
        if (body.isBlank()) return JSONObject()
        return try {
            JSONObject(body).optJSONObject("MediaContainer") ?: JSONObject()
        } catch (e: JSONException) {
            throw IOException(t("Unexpected response from the Plex server", "Réponse inattendue du serveur Plex"), e)
        }
    }

    private suspend fun send(method: String, path: String, params: Map<String, String?>): String {
        val url = url(path, params)
        return withContext(Dispatchers.IO) {
            try {
                http.request(method, url, token)
            } catch (e: PlexHttpException) {
                if (e.code == 401 || e.code == 403) throw ClientException.Unauthorized(userId)
                throw e
            }
        }
    }

    /** Absolute URL of [path] on the server in use (the token is never put in URLs). */
    suspend fun url(path: String, params: Map<String, String?> = emptyMap()): String {
        require(path.startsWith("/")) { "invalid path" }
        val query = params.entries.filter { it.value != null }
            .joinToString("&") { (k, v) -> PlexHttp.encode(k) + "=" + PlexHttp.encode(v!!) }
        val separator = if ('?' in path) "&" else "?"
        return baseUrl() + path + (if (query.isEmpty()) "" else separator + query)
    }

    /** Headers for media and image requests made by the application. */
    val authHeaders: Map<String, String> get() = mapOf(PlexHttp.TOKEN_HEADER to token)

    /** Music libraries of the server (cached for the session). */
    suspend fun musicSections(): List<PlexSection> = sections ?: run {
        val container = get("/library/sections")
        container.array("Directory").objects()
            .filter { it.optString("type") == "artist" }
            .map { PlexSection(it.optString("key"), it.optString("title")) }
            .filter { it.key.isNotEmpty() }
            .also { sections = it }
    }

    companion object {
        const val PROBE_TIMEOUT_MS = 4_000
    }
}

internal fun JSONObject.array(key: String): JSONArray = optJSONArray(key) ?: JSONArray()

internal fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

/** String value, or null when missing, JSON null or blank. */
internal fun JSONObject.str(key: String): String? =
    if (!has(key) || isNull(key)) null else opt(key)?.toString()?.takeIf { it.isNotBlank() }

internal fun JSONObject.long(key: String): Long? =
    if (!has(key) || isNull(key)) null else (opt(key) as? Number)?.toLong() ?: opt(key)?.toString()?.toLongOrNull()
