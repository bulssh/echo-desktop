package dev.echodesktop.plex

import dev.brahmkshatriya.echo.common.models.ImageHolder.Companion.toImageHolder
import dev.brahmkshatriya.echo.common.models.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

/**
 * Sign-in: with a plex.tv account (every server shared with it becomes one Echo "user"),
 * or directly with a server address and an `X-Plex-Token`.
 *
 * Only server access tokens are kept (in [User.extras], which the application stores
 * encrypted). Passwords are sent once to plex.tv over HTTPS and never stored.
 */
class PlexAuth(private val http: PlexHttp, private val plexTv: String = PLEX_TV) {

    suspend fun signInWithAccount(login: String, password: String, code: String?): List<User> {
        require(login.isNotBlank() && password.isNotEmpty()) { t("Username and password are required", "Identifiant et mot de passe requis") }
        val form = buildMap {
            put("login", login.trim())
            put("password", password)
            put("rememberMe", "true")
            if (!code.isNullOrBlank()) put("verificationCode", code.trim())
        }
        val body = withContext(Dispatchers.IO) {
            try {
                http.request("POST", "$plexTv/api/v2/users/signin", form = form)
            } catch (e: PlexHttpException) {
                throw IllegalStateException(
                    when (e.code) {
                        401 -> t(
                            "Plex rejected these credentials. If two-step verification is on, also enter the code.",
                            "Identifiants refusés par Plex. Si la validation en deux étapes est activée, saisissez aussi le code.",
                        )
                        429 -> t("Too many attempts: try again in a few minutes.", "Trop de tentatives : réessayez dans quelques minutes.")
                        else -> t("Cannot connect to plex.tv (HTTP ${e.code})", "Connexion à plex.tv impossible (HTTP ${e.code})")
                    },
                    e,
                )
            }
        }
        val account = parse(body) { JSONObject(it) }
        val accountToken = account.str("authToken") ?: throw IOException(t("plex.tv returned no token", "Réponse de plex.tv sans jeton"))
        return servers(accountToken, account.str("thumb"))
    }

    /** Servers the account can access, best addresses first. */
    suspend fun servers(accountToken: String, accountThumb: String? = null): List<User> {
        val body = withContext(Dispatchers.IO) {
            http.request("GET", "$plexTv/api/v2/resources?includeHttps=1&includeRelay=1", token = accountToken)
        }
        val resources = parse(body) { JSONArray(it) }.objects()
        val users = resources
            .filter { it.optString("provides").split(',').contains("server") }
            .mapNotNull { server ->
                val id = server.str("clientIdentifier") ?: return@mapNotNull null
                val token = server.str("accessToken") ?: return@mapNotNull null
                val connections = orderedConnections(server.array("connections").objects())
                if (connections.isEmpty()) return@mapNotNull null
                user(id, server.str("name") ?: "Plex", token, connections,
                    subtitle = if (server.optBoolean("owned")) t("Your Plex server", "Votre serveur Plex") else t("Shared Plex server", "Serveur Plex partagé"),
                    thumb = accountThumb)
            }
        if (users.isEmpty()) throw IllegalStateException(t("No Plex server is reachable with this account", "Aucun serveur Plex n'est accessible avec ce compte"))
        return users
    }

    /** Direct sign-in to one server (for example a server on the local network). */
    suspend fun signInWithServer(address: String, token: String): List<User> {
        val url = PlexHttp.normaliseServerUrl(address)
        require(token.isNotBlank() && token.length <= 512) { "Jeton X-Plex-Token requis" }
        val identity = withContext(Dispatchers.IO) {
            try {
                http.request("GET", "$url/identity")
            } catch (e: IOException) {
                throw IOException(t("No Plex server reachable at this address", "Serveur Plex injoignable à cette adresse"), e)
            }
        }
        val id = parse(identity) { JSONObject(it) }.optJSONObject("MediaContainer")?.str("machineIdentifier")
            ?: throw IOException(t("This address does not respond like a Plex server", "Cette adresse ne répond pas comme un serveur Plex"))
        val root = withContext(Dispatchers.IO) {
            try {
                http.request("GET", "$url/", token = token.trim())
            } catch (e: PlexHttpException) {
                if (e.code == 401) throw IllegalStateException(t("Token rejected by the Plex server", "Jeton refusé par le serveur Plex"), e)
                throw e
            }
        }
        val name = parse(root) { JSONObject(it) }.optJSONObject("MediaContainer")?.str("friendlyName") ?: "Plex"
        return listOf(user(id, name, token.trim(), listOf(url), subtitle = url, thumb = null))
    }

    private fun user(id: String, name: String, token: String, connections: List<String>, subtitle: String, thumb: String?) =
        User(
            id = id,
            name = name,
            cover = thumb?.takeIf { it.startsWith("https://") }?.toImageHolder(),
            subtitle = subtitle,
            extras = mapOf(EXTRA_TOKEN to token, EXTRA_CONNECTIONS to connections.joinToString("\n")),
        )

    private fun <T> parse(body: String, block: (String) -> T): T = try {
        block(body)
    } catch (e: JSONException) {
        throw IOException(t("Unexpected response from Plex", "Réponse inattendue de Plex"), e)
    }

    companion object {
        const val PLEX_TV = "https://plex.tv"
        const val EXTRA_TOKEN = "token"
        const val EXTRA_CONNECTIONS = "connections"

        /** Local direct addresses first, then remote direct ones, then Plex relays. */
        fun orderedConnections(connections: List<JSONObject>): List<String> = connections
            .filter { c -> c.str("uri")?.let { runCatching { PlexHttp.checkedUri(it) }.isSuccess } == true }
            .sortedBy { c ->
                when {
                    c.optBoolean("relay") -> 2
                    c.optBoolean("local") -> 0
                    else -> 1
                }
            }
            .mapNotNull { it.str("uri")?.trimEnd('/') }
            .distinct()

        /** Rebuilds the server of a stored user, or null if the user is not a Plex server. */
        fun server(http: PlexHttp, user: User): PlexServer? {
            val token = user.extras[EXTRA_TOKEN]?.takeIf { it.isNotBlank() } ?: return null
            val connections = user.extras[EXTRA_CONNECTIONS].orEmpty().lines()
                .filter { runCatching { PlexHttp.checkedUri(it) }.isSuccess }
            if (connections.isEmpty()) return null
            return PlexServer(http, user.id, token, connections)
        }
    }
}
