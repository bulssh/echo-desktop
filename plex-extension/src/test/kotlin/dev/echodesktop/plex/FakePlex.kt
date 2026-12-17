package dev.echodesktop.plex

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import dev.brahmkshatriya.echo.common.settings.Settings
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList

/** In-process fake of plex.tv and of a Plex Media Server, answering like the real APIs. */
class FakePlex : AutoCloseable {
    data class Call(val method: String, val path: String, val query: Map<String, String>, val token: String?, val body: String)

    val calls = CopyOnWriteArrayList<Call>()
    private val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val url: String get() = "http://127.0.0.1:${http.address.port}"

    init {
        http.createContext("/") { exchange -> exchange.use { handle(it) } }
        http.start()
    }

    override fun close() = http.stop(0)

    private fun handle(ex: HttpExchange) {
        val path = ex.requestURI.rawPath
        val query = ex.requestURI.rawQuery.orEmpty().split('&').filter { it.isNotEmpty() }.associate {
            URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
        }
        val token = ex.requestHeaders.getFirst("X-Plex-Token")
        val body = ex.requestBody.readBytes().decodeToString()
        calls += Call(ex.requestMethod, path, query, token, body)
        if (ex.requestHeaders.getFirst("X-Plex-Client-Identifier").isNullOrBlank()) return send(ex, 400, "{}")

        when (path) {
            "/identity" -> return send(ex, 200, container(JSONObject().put("machineIdentifier", "machine-1")))
            "/api/v2/users/signin" -> {
                val form = body.split('&').associate {
                    URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
                }
                return if (form["login"] == "me@example.org" && form["password"] == "secret") {
                    send(ex, 201, JSONObject().put("authToken", "account-token").put("username", "me").toString())
                } else {
                    send(ex, 401, """{"errors":[{"code":1001}]}""")
                }
            }
            "/api/v2/resources" -> {
                if (token != "account-token") return send(ex, 401, "{}")
                val server = JSONObject()
                    .put("name", "Maison").put("provides", "server").put("owned", true)
                    .put("clientIdentifier", "machine-1").put("accessToken", TOKEN)
                    .put("connections", JSONArray()
                        .put(JSONObject().put("uri", "https://relay.example.invalid:8443").put("relay", true).put("local", false))
                        .put(JSONObject().put("uri", "http://127.0.0.1:1").put("relay", false).put("local", false))
                        .put(JSONObject().put("uri", url).put("relay", false).put("local", true))
                        .put(JSONObject().put("uri", "file:///etc/passwd").put("local", true)))
                val player = JSONObject().put("name", "TV").put("provides", "player").put("clientIdentifier", "tv")
                return send(ex, 200, JSONArray().put(player).put(server).toString())
            }
        }
        if (token != TOKEN) return send(ex, 401, "<html>Unauthorized</html>")
        when {
            path == "/" -> send(ex, 200, container(JSONObject().put("friendlyName", "Maison")))
            path == "/library/sections" -> send(ex, 200, container(JSONObject().put("Directory", JSONArray()
                .put(JSONObject().put("key", "1").put("type", "artist").put("title", "Musique"))
                .put(JSONObject().put("key", "2").put("type", "movie").put("title", "Films")))))
            path == "/library/sections/1/all" -> {
                val start = query["X-Plex-Container-Start"]?.toInt() ?: 0
                val size = query["X-Plex-Container-Size"]?.toInt() ?: 50
                val all = when (query["type"]) {
                    "8" -> (1..3).map { artist(it) }
                    "10" -> (1..5).map { track(200 + it) }
                    else -> (1..ALBUMS).map { album(it) }
                }
                val page = all.drop(start).take(size)
                send(ex, 200, container(JSONObject().put("totalSize", all.size).put("size", page.size).put("Metadata", JSONArray(page))))
            }
            path == "/hubs/search" -> send(ex, 200, container(JSONObject().put("Hub", JSONArray()
                .put(JSONObject().put("type", "track").put("title", "Titres")
                    .put("Metadata", JSONArray().put(track(100)).put(track(101).put("librarySectionID", "2"))))
                .put(JSONObject().put("type", "album").put("title", "Albums").put("Metadata", JSONArray().put(album(7))))
                .put(JSONObject().put("type", "movie").put("title", "Films")
                    .put("Metadata", JSONArray().put(JSONObject().put("type", "movie").put("ratingKey", "9")))))))
            path == "/library/metadata/100" -> send(ex, 200, container(JSONObject().put("Metadata", JSONArray().put(track(100)))))
            path == "/library/metadata/7" -> send(ex, 200, container(JSONObject().put("Metadata", JSONArray().put(album(7)))))
            path == "/library/metadata/7/children" ->
                send(ex, 200, container(JSONObject().put("Metadata", JSONArray((1..3).map { track(300 + it) }))))
            path == "/playlists" -> send(ex, 200, container(JSONObject().put("Metadata", JSONArray()
                .put(JSONObject().put("type", "playlist").put("playlistType", "audio").put("ratingKey", "77").put("title", "Soirée").put("smart", true))
                .put(JSONObject().put("type", "playlist").put("playlistType", "video").put("ratingKey", "78").put("title", "Films")))))
            path == "/garbage/broken" -> send(ex, 200, "{not json")
            path == "/:/rate" || path == "/:/scrobble" || path == "/:/timeline" -> send(ex, 200, "")
            else -> send(ex, 404, "{}")
        }
    }

    private fun send(ex: HttpExchange, code: Int, body: String) {
        val bytes = body.toByteArray()
        ex.responseHeaders.add("Content-Type", "application/json")
        ex.sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
        if (bytes.isNotEmpty()) ex.responseBody.use { it.write(bytes) }
    }

    private fun container(content: JSONObject) = JSONObject().put("MediaContainer", content).toString()

    companion object {
        const val TOKEN = "server-token-123"
        const val ALBUMS = 120

        fun album(i: Int): JSONObject = JSONObject().put("type", "album").put("ratingKey", "$i").put("title", "Album $i")
            .put("parentTitle", "Artiste").put("parentRatingKey", "1").put("thumb", "/library/metadata/$i/thumb/1")
            .put("year", 2001).put("leafCount", 10).put("librarySectionID", 1)

        fun artist(i: Int): JSONObject = JSONObject().put("type", "artist").put("ratingKey", "$i").put("title", "Artiste $i")
            .put("librarySectionID", 1)

        fun track(i: Int): JSONObject = JSONObject().put("type", "track").put("ratingKey", "$i").put("title", "Titre $i ✓")
            .put("grandparentTitle", "Artiste").put("grandparentRatingKey", "1")
            .put("parentTitle", "Album 7").put("parentRatingKey", "7").put("parentThumb", "/library/metadata/7/thumb/1")
            .put("index", 1).put("parentIndex", 1).put("duration", 215000).put("librarySectionID", 1)
            .put("Media", JSONArray().put(JSONObject().put("bitrate", 1411).put("audioCodec", "flac").put("audioChannels", 2)
                .put("Part", JSONArray().put(JSONObject().put("key", "/library/parts/$i/1700000000/file.flac")))))
    }
}

/** In-memory extension settings. */
class MapSettings : Settings {
    private val values = HashMap<String, Any?>()
    override fun getString(key: String) = values[key] as? String
    override fun putString(key: String, value: String?) { values[key] = value }
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String) = values[key] as? Set<String>
    override fun putStringSet(key: String, value: Set<String>?) { values[key] = value }
    override fun getInt(key: String) = values[key] as? Int
    override fun putInt(key: String, value: Int?) { values[key] = value }
    override fun getBoolean(key: String) = values[key] as? Boolean
    override fun putBoolean(key: String, value: Boolean?) { values[key] = value }
}
