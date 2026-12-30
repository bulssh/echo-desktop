package dev.echodesktop.core

import dev.echodesktop.core.util.withoutByteOrderMark
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.slf4j.LoggerFactory
import java.io.File

/**
 * Operational settings kept out of the code: defaults ship in the `app.json` resource, and a
 * user may override any value in `%LOCALAPPDATA%\EchoDesktop\config.json` (same structure,
 * only the keys to change). Values are clamped to safe ranges; security limits are not configurable.
 */
@Serializable
data class AppConfig(
    val network: Network = Network(),
    val updates: Updates = Updates(),
    val playback: Playback = Playback(),
    /** Installed by themselves at the first launch; an empty list in `config.json` installs none. */
    val starterExtensions: List<StarterExtension> = emptyList(),
) {
    /**
     * An extension and where its author publishes it. [file] is a known release, used when GitHub refuses to
     * tell the latest one: it limits the requests of an address, which many phones can share. The usual
     * update check then offers the newer one.
     */
    @Serializable
    data class StarterExtension(val id: String, val name: String, val url: String, val file: String? = null)

    @Serializable
    data class Network(
        val connectTimeoutSeconds: Int = 20,
        val readTimeoutSeconds: Int = 60,
    )

    @Serializable
    data class Updates(
        val checkIntervalHours: Int = 2,
        val maxExtensionSizeMb: Int = 300,
    )

    @Serializable
    data class Playback(
        val bufferMb: Int = 64,
        val networkTimeoutSeconds: Int = 30,
        val resumeAttempts: Int = 3,
    )

    /** The same configuration with every value inside its allowed range. */
    fun clamped() = copy(
        network = network.copy(
            connectTimeoutSeconds = network.connectTimeoutSeconds.coerceIn(1, 300),
            readTimeoutSeconds = network.readTimeoutSeconds.coerceIn(1, 600),
        ),
        updates = updates.copy(
            checkIntervalHours = updates.checkIntervalHours.coerceIn(1, 24 * 7),
            maxExtensionSizeMb = updates.maxExtensionSizeMb.coerceIn(1, 300),
        ),
        playback = playback.copy(
            bufferMb = playback.bufferMb.coerceIn(8, 512),
            networkTimeoutSeconds = playback.networkTimeoutSeconds.coerceIn(5, 300),
            resumeAttempts = playback.resumeAttempts.coerceIn(0, 10),
        ),
    )

    companion object {
        private val log = LoggerFactory.getLogger(AppConfig::class.java)
        private val json = Json { ignoreUnknownKeys = true; isLenient = false }
        private const val MAX_FILE = 64 * 1024

        /** Loads the bundled defaults, then applies [override] if it exists and is valid. */
        fun load(defaults: String?, override: File?): AppConfig {
            var tree: JsonObject = defaults?.let { parse(it, "bundled defaults") } ?: JsonObject(emptyMap())
            if (override != null && override.isFile) {
                val text = if (override.length() <= MAX_FILE) runCatching { override.readText().withoutByteOrderMark() }.getOrNull() else null
                val user = text?.let { parse(it, override.name) }
                if (user != null) tree = merge(tree, user) else log.warn("Ignoring {}: invalid or too large", override.name)
            }
            return runCatching { json.decodeFromJsonElement(serializer(), tree) }
                .onFailure { log.warn("Invalid configuration, using defaults: {}", it.message) }
                .getOrDefault(AppConfig())
                .clamped()
        }

        private fun parse(text: String, source: String): JsonObject? = runCatching { json.parseToJsonElement(text) as? JsonObject }
            .onFailure { log.warn("Cannot read configuration from {}: {}", source, it.message) }
            .getOrNull()

        /** Deep merge: values of [top] replace those of [base]; nested objects are merged. */
        fun merge(base: JsonObject, top: JsonObject): JsonObject = JsonObject(
            (base.keys + top.keys).associateWith { key ->
                val b: JsonElement? = base[key]
                val t: JsonElement? = top[key]
                if (b is JsonObject && t is JsonObject) merge(b, t) else (t ?: b)!!
            },
        )
    }
}
