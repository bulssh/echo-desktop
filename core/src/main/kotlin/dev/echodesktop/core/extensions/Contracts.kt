package dev.echodesktop.core.extensions

import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.helpers.WebViewClient
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.Metadata
import dev.brahmkshatriya.echo.common.models.User
import dev.brahmkshatriya.echo.common.settings.Settings
import kotlinx.coroutines.flow.Flow

/** One loadable extension: its metadata and a lazily created client. */
typealias ExtensionEntry = Pair<Metadata, Lazy<ExtensionClient>>

/** Supplies extensions (installed files, built-ins...). `null` means "still loading". */
interface ExtensionSource {
    val extensions: Flow<List<Result<ExtensionEntry>>?>

    /** Forces a rescan (after an install or removal). */
    suspend fun refresh()
}

/** Per-extension and global settings storage. */
interface ExtensionSettingsProvider {
    fun settingsFor(metadata: Metadata): Settings
    fun globalSettings(): Settings
}

/** Accounts logged in to extensions. Stored encrypted by the implementation. */
interface UserStore {
    /** Map of (type, extension id) to the id of the current user. */
    val currentUsers: Flow<Map<Pair<ExtensionType, String>, String?>>

    suspend fun users(type: ExtensionType, extensionId: String): List<User>
    suspend fun saveUsers(type: ExtensionType, extensionId: String, users: List<User>)
    suspend fun setCurrent(type: ExtensionType, extensionId: String, userId: String?)
    suspend fun remove(type: ExtensionType, extensionId: String, userId: String)
}

/** Creates the browser-based client that extensions use for web logins and scraping. */
fun interface WebViewClientFactory {
    fun createFor(metadata: Metadata): WebViewClient
}
