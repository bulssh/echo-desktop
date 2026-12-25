package dev.echodesktop.core.settings

import dev.brahmkshatriya.echo.common.settings.Settings
import dev.echodesktop.core.security.SecretCipher
import dev.echodesktop.core.util.AtomicFiles
import dev.echodesktop.core.util.withoutByteOrderMark
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.slf4j.LoggerFactory
import java.io.File

/**
 * Persistent key/value store (the desktop equivalent of Android SharedPreferences).
 *
 * Values are kept in memory and written to a JSON file atomically after every change.
 * A corrupted file is moved aside (`*.corrupt`) and the store starts empty instead of crashing.
 */
class KeyValueStore(
    private val file: File,
    /** When set, the file is encrypted at rest. */
    private val cipher: SecretCipher? = null,
) : Settings {
    private val log = LoggerFactory.getLogger(KeyValueStore::class.java)
    private val lock = Any()
    private val values: MutableMap<String, JsonElement> = load()
    private val _changes = MutableStateFlow(0L)

    /** Told about every changed value, on the caller's thread (debug telemetry). */
    @Volatile var onChange: ((key: String, before: JsonElement?, after: JsonElement?) -> Unit)? = null

    /** Incremented after every change; collect it to react to updates. */
    val changes: StateFlow<Long> = _changes.asStateFlow()

    private fun load(): MutableMap<String, JsonElement> {
        val bytes = try {
            AtomicFiles.readOrNull(file)
        } catch (e: java.io.IOException) {
            log.error("Cannot read {}", file, e)
            null
        } ?: return LinkedHashMap()
        return try {
            val plain = cipher?.decrypt(bytes) ?: bytes
            LinkedHashMap((json.parseToJsonElement(plain.decodeToString().withoutByteOrderMark()) as JsonObject))
        } catch (e: Exception) {
            val backup = File(file.parentFile, file.name + ".corrupt")
            log.error("Settings file {} is corrupted, moved to {}", file, backup, e)
            file.renameTo(backup)
            LinkedHashMap()
        }
    }

    private fun persist() {
        val snapshot = synchronized(lock) { JsonObject(LinkedHashMap(values)) }
        try {
            val plain = json.encodeToString(JsonObject.serializer(), snapshot).encodeToByteArray()
            AtomicFiles.write(file, cipher?.encrypt(plain) ?: plain)
        } catch (e: java.io.IOException) {
            log.error("Cannot save {} (disk full or read-only?)", file, e)
        }
        _changes.value++
    }

    private fun set(key: String, value: JsonElement?) {
        require(key.length <= MAX_KEY) { "key too long" }
        val before = synchronized(lock) {
            if (value == null || value is JsonNull) values.remove(key) else values.put(key, value)
        }
        if (before != value) onChange?.invoke(key, before, value)
        persist()
    }

    private fun get(key: String): JsonElement? = synchronized(lock) { values[key] }

    /** The stored value as it is, for the debug telemetry. */
    fun element(key: String): JsonElement? = get(key)

    fun contains(key: String): Boolean = get(key) != null
    fun remove(key: String) = set(key, null)
    fun keys(): Set<String> = synchronized(lock) { values.keys.toSet() }

    override fun getString(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    override fun putString(key: String, value: String?) = set(key, value?.let(::JsonPrimitive))
    override fun getStringSet(key: String): Set<String>? =
        (get(key) as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }?.toSet()
    override fun putStringSet(key: String, value: Set<String>?) =
        set(key, value?.let { set -> JsonArray(set.map(::JsonPrimitive)) })
    override fun getInt(key: String): Int? = (get(key) as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
    override fun putInt(key: String, value: Int?) = set(key, value?.let(::JsonPrimitive))
    override fun getBoolean(key: String): Boolean? = (get(key) as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
    override fun putBoolean(key: String, value: Boolean?) = set(key, value?.let(::JsonPrimitive))

    fun getLong(key: String): Long? = (get(key) as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toLongOrNull()
    fun putLong(key: String, value: Long?) = set(key, value?.let(::JsonPrimitive))

    /** Full content as JSON, for export. */
    fun exportJson(): String = synchronized(lock) { json.encodeToString(JsonObject.serializer(), JsonObject(values)) }

    /** Replaces the content with [text] (validated JSON object). */
    fun importJson(text: String) {
        val parsed = json.parseToJsonElement(text.withoutByteOrderMark()) as? JsonObject ?: throw IllegalArgumentException("not a JSON object")
        synchronized(lock) {
            values.clear()
            values.putAll(parsed)
        }
        persist()
    }

    companion object {
        private const val MAX_KEY = 512
        private val json = Json { prettyPrint = true }
    }
}
