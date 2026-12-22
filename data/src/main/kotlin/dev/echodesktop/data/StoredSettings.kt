package dev.echodesktop.data

import dev.brahmkshatriya.echo.common.models.Metadata
import dev.brahmkshatriya.echo.common.settings.Settings
import dev.echodesktop.core.AppPaths
import dev.echodesktop.core.extensions.ExtensionSettingsProvider
import dev.echodesktop.core.security.SecretCipher
import dev.echodesktop.core.settings.KeyValueStore
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Settings files: one global store (plain JSON, no secrets) and one encrypted store per
 * extension (extensions keep tokens and cookies in their settings).
 */
class StoredSettings(private val paths: AppPaths, private val cipher: SecretCipher) : ExtensionSettingsProvider {
    val app: KeyValueStore = KeyValueStore(File(paths.settings, "settings.json"))
    private val perExtension = ConcurrentHashMap<String, KeyValueStore>()

    fun forExtension(type: String, id: String): KeyValueStore {
        require(id.matches(SAFE)) { "invalid extension id" }
        return perExtension.getOrPut("$type-$id") { KeyValueStore(File(paths.settings, "ext-$type-$id.bin"), cipher) }
    }

    override fun settingsFor(metadata: Metadata): Settings = forExtension(metadata.type.name, metadata.id)
    override fun globalSettings(): Settings = app

    private companion object {
        val SAFE = Regex("^[A-Za-z0-9._-]{1,64}$")
    }
}
