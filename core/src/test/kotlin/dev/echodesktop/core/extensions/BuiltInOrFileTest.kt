package dev.echodesktop.core.extensions

import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.ImportType
import dev.brahmkshatriya.echo.common.models.Metadata
import dev.brahmkshatriya.echo.common.models.User
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.brahmkshatriya.echo.common.settings.Settings
import dev.echodesktop.core.AppEvents
import dev.echodesktop.core.settings.KeyValueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals

/** A service that is both built in and installed as a file. */
class BuiltInOrFileTest {
    @TempDir lateinit var dir: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterEach fun stop() = scope.cancel()

    private object Client : ExtensionClient {
        override suspend fun getSettingItems() = emptyList<Setting>()
        override fun setSettings(settings: Settings) = Unit
    }

    private class Source(vararg entries: Pair<String, ImportType>) : ExtensionSource {
        override val extensions = MutableStateFlow<List<Result<ExtensionEntry>>?>(list(*entries))
        override suspend fun refresh() = Unit
        fun list(vararg entries: Pair<String, ImportType>) = entries.map { (id, import) ->
            Result.success<ExtensionEntry>(Metadata("x", "", import, ExtensionType.MUSIC, id, id, "1", "", "test") to lazy<ExtensionClient> { Client })
        }
    }

    private val files = Source("radio" to ImportType.File, "other" to ImportType.File)

    private fun manager() = ExtensionManager(
        listOf(Source("radio" to ImportType.BuiltIn, "offline" to ImportType.BuiltIn), files),
        KeyValueStore(File(dir, "settings.json")),
        object : ExtensionSettingsProvider {
            override fun settingsFor(metadata: Metadata): Settings = KeyValueStore(File(dir, "${metadata.id}.json"))
            override fun globalSettings(): Settings = KeyValueStore(File(dir, "global.json"))
        },
        object : UserStore {
            override val currentUsers = MutableStateFlow(emptyMap<Pair<ExtensionType, String>, String?>())
            override suspend fun users(type: ExtensionType, extensionId: String) = emptyList<User>()
            override suspend fun saveUsers(type: ExtensionType, extensionId: String, users: List<User>) = Unit
            override suspend fun setCurrent(type: ExtensionType, extensionId: String, userId: String?) = Unit
            override suspend fun remove(type: ExtensionType, extensionId: String, userId: String) = Unit
        },
        AppEvents(), scope = scope,
    )

    private fun ExtensionManager.awaitRadio(import: ImportType) = runBlocking {
        withTimeout(5000) { music.first { all -> all.any { it.id == "radio" && it.metadata.importType == import } } }
    }

    @Test fun `the built-in one is used until the file is chosen, and the choice is kept`() {
        val first = manager()
        assertEquals(setOf("radio", "offline", "other"), first.awaitRadio(ImportType.BuiltIn).map { it.id }.toSet())
        assertEquals(mapOf((ExtensionType.MUSIC to "radio") to false), first.replaceable.value)
        first.useFile(ExtensionType.MUSIC, "radio", true)
        assertEquals(3, first.awaitRadio(ImportType.File).size)

        val next = manager()
        next.awaitRadio(ImportType.File)
        assertEquals(mapOf((ExtensionType.MUSIC to "radio") to true), next.replaceable.value)
        // The file is uninstalled: the service is still there.
        files.extensions.value = emptyList()
        next.awaitRadio(ImportType.BuiltIn)
        assertEquals(emptyMap(), next.replaceable.value)
    }
}
