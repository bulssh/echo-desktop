package dev.echodesktop.data

import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.User
import dev.echodesktop.core.extensions.UserStore
import dev.echodesktop.core.security.SecretCipher
import dev.echodesktop.core.util.AtomicFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.io.File

/** Logged-in accounts, encrypted at rest with [cipher]. */
class EncryptedUserStore(private val file: File, private val cipher: SecretCipher) : UserStore {
    private val log = LoggerFactory.getLogger(EncryptedUserStore::class.java)
    private val mutex = Mutex()

    @Serializable
    private data class Content(
        val users: Map<String, List<User>> = emptyMap(),
        val current: Map<String, String> = emptyMap(),
    )

    private var content: Content = load()
    private val current = MutableStateFlow(content.toCurrentMap())
    override val currentUsers: StateFlow<Map<Pair<ExtensionType, String>, String?>> = current

    private fun load(): Content {
        if (!file.isFile) return Content()
        return try {
            json.decodeFromString(Content.serializer(), cipher.decrypt(file.readBytes()).decodeToString())
        } catch (e: Exception) {
            log.error("Account file unreadable, starting without accounts", e)
            file.renameTo(File(file.parentFile, file.name + ".corrupt"))
            Content()
        }
    }

    private suspend fun update(transform: (Content) -> Content) = withContext(Dispatchers.IO) {
        mutex.withLock {
            content = transform(content)
            AtomicFiles.write(file, cipher.encrypt(json.encodeToString(Content.serializer(), content).encodeToByteArray()))
            current.value = content.toCurrentMap()
        }
    }

    override suspend fun users(type: ExtensionType, extensionId: String): List<User> =
        mutex.withLock { content.users[key(type, extensionId)].orEmpty() }

    override suspend fun saveUsers(type: ExtensionType, extensionId: String, users: List<User>) = update { c ->
        val k = key(type, extensionId)
        val merged = (c.users[k].orEmpty().filter { old -> users.none { it.id == old.id } } + users)
        c.copy(users = c.users + (k to merged))
    }

    override suspend fun setCurrent(type: ExtensionType, extensionId: String, userId: String?) = update { c ->
        val k = key(type, extensionId)
        c.copy(current = if (userId == null) c.current - k else c.current + (k to userId))
    }

    override suspend fun remove(type: ExtensionType, extensionId: String, userId: String) = update { c ->
        val k = key(type, extensionId)
        val current = if (c.current[k] == userId) c.current - k else c.current
        c.copy(users = c.users + (k to c.users[k].orEmpty().filter { it.id != userId }), current = current)
    }

    private fun Content.toCurrentMap(): Map<Pair<ExtensionType, String>, String?> = current.mapNotNull { (k, v) ->
        val type = ExtensionType.entries.find { k.startsWith(it.name + ":") } ?: return@mapNotNull null
        (type to k.removePrefix(type.name + ":")) to v
    }.toMap()

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
        fun key(type: ExtensionType, id: String) = "${type.name}:$id"
    }
}
