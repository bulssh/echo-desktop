package dev.echodesktop.telemetry

/**
 * Removes credentials from everything that is stored. Titles, searches and local paths stay in
 * clear on purpose (docs/TELEMETRIE.md); passwords, tokens, cookies, authorization headers and
 * signed URL parameters never reach a file.
 */
internal object Redactor {
    const val MASK = "[SECRET]"
    private const val MAX_TEXT = 16_000

    private val secretKey = Regex(
        "(?i)(passw|pwd|secret|token|cookie|authori[sz]ation|credential|api[_-]?key|^key$|^auth$|session[_-]?key|" +
            "signature|^sig$|hmac|hdnea|policy|bearer|jwt|^arl$|^sp_dc$|^otp$|private[_-]?key|licen[sc]e[_-]?key)",
    )
    private val headerLike = Regex(
        "(?i)\\b((?:proxy-)?authorization|(?:set-)?cookie|x-[a-z-]*(?:token|auth|key)[a-z-]*)(\"?\\s*[:=]\\s*\"?)[^\\r\\n\"]+",
    )
    private val assignment = Regex(
        "(?i)\\b([\\w.-]*(?:password|passwd|secret|token|api[_-]?key|credential|session[_-]?key)[\\w.-]*|arl|sp_dc)" +
            "(\"?\\s*[:=]\\s*\"?)(?!\\[SECRET])[^\\s\"'&,;}\\])]+",
    )
    private val bearer = Regex("(?i)\\b(Bearer|Basic)\\s+[A-Za-z0-9._~+/=-]{8,}")
    private val jwt = Regex("\\beyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}(?:\\.[A-Za-z0-9_-]*)?")
    private val url = Regex("(?i)\\b(https?|wss?)://[^\\s\"'<>\\\\]+")

    fun isSecretKey(key: String) = secretKey.containsMatchIn(key)

    fun text(value: String): String {
        val short = if (value.length > MAX_TEXT) value.take(MAX_TEXT) + "… (${value.length} characters)" else value
        // Most strings hold neither: skip the expressions, they cost more than everything else here.
        var out = if ("://" in short) url.replace(short) { url(it.value) } else short
        if (out.any { it == '=' || it == ':' }) {
            out = headerLike.replace(out, "$1$2$MASK_REPLACEMENT")
            out = assignment.replace(out, "$1$2$MASK_REPLACEMENT")
        }
        if (out.length > MIN_TOKEN) {
            if (out.contains("bearer", true) || out.contains("basic", true)) out = bearer.replace(out, "$1 $MASK_REPLACEMENT")
            if ("eyJ" in out) out = jwt.replace(out, MASK_REPLACEMENT)
        }
        return out
    }

    /** Keeps scheme, host, path and harmless parameters; masks user info, secret or long random values. */
    fun url(value: String): String {
        val scheme = value.substringBefore("://", "")
        if (scheme.isEmpty()) return value
        val rest = value.substringAfter("://")
        val authorityEnd = rest.indexOfAny(charArrayOf('/', '?', '#')).let { if (it < 0) rest.length else it }
        val personal = rest.contains("X-Plex", ignoreCase = true)
        val host = if (personal) "[server]" else host(rest.take(authorityEnd))
        val tail = rest.substring(authorityEnd).substringBefore('#')
        val path = tail.substringBefore('?').split('/').joinToString("/") { if (looksRandom(it, PATH_TOKEN)) MASK else it }
        val query = tail.substringAfter('?', "")
        if (query.isEmpty()) return "$scheme://$host$path"
        val shown = query.split('&').joinToString("&") { pair ->
            val key = pair.substringBefore('=')
            val v = pair.substringAfter('=', "")
            if (v.isEmpty()) pair else if (isSecretKey(key) || key.lowercase() in signedKeys || looksRandom(v, QUERY_TOKEN)) "$key=$MASK" else pair
        }
        return "$scheme://$host$path?$shown"
    }

    /** Without user info. Personal server addresses (LAN or public IP, plex.direct) are masked. */
    private fun host(authority: String): String {
        val name = authority.substringAfterLast('@')
        val bare = name.substringBeforeLast(':').ifEmpty { name }
        return when {
            bare == "127.0.0.1" || bare == "localhost" -> name
            bare.endsWith(".plex.direct") -> "[server].plex.direct"
            name.endsWith(PLEX_PORT) -> "[server]$PLEX_PORT"
            ipv4.matches(bare) || name.startsWith("[") -> "[server]"
            else -> name
        }
    }

    private fun looksRandom(value: String, minimum: Int): Boolean {
        if (value.length < minimum) return false
        val digits = value.count(Char::isDigit)
        // Words, file names and titles have spaces, few digits or percent-encoded separators.
        return digits >= value.length / 12 && value.none { it == '+' || it == ' ' } && !value.contains("%20")
    }

    private val ipv4 = Regex("\\d{1,3}(\\.\\d{1,3}){3}")
    private val signedKeys = setOf("expires", "expire", "e", "sig", "lsig", "s", "st", "h", "x-amz-credential", "x-amz-security-token", "x-plex-token", "code", "state")
    private const val PLEX_PORT = ":32400"
    private const val MIN_TOKEN = 12
    private const val QUERY_TOKEN = 24
    private const val PATH_TOKEN = 40
    private const val MASK_REPLACEMENT = "[SECRET]"

    /** Same rules for a tree of event properties. */
    fun value(key: String, value: Any?): Any? = when {
        value is String && isSecretKey(key) && !key.endsWith("_uid") -> MASK
        value is String && key == "host" -> host(value)
        value is String -> text(value)
        value is Map<*, *> -> value.entries.associate { (k, v) -> k.toString() to value(k.toString(), v) }
        value is Iterable<*> -> value.map { value(key, it) }
        else -> value
    }
}
