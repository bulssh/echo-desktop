package dev.echodesktop.core.extensions

import dev.brahmkshatriya.echo.common.Extension
import dev.brahmkshatriya.echo.common.LyricsExtension
import dev.brahmkshatriya.echo.common.MiscExtension
import dev.brahmkshatriya.echo.common.MusicExtension
import dev.brahmkshatriya.echo.common.TrackerExtension
import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.clients.LoginClient
import dev.brahmkshatriya.echo.common.helpers.Injectable
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.ImportType
import dev.brahmkshatriya.echo.common.models.Metadata
import dev.brahmkshatriya.echo.common.providers.GlobalSettingsProvider
import dev.brahmkshatriya.echo.common.providers.LyricsExtensionsProvider
import dev.brahmkshatriya.echo.common.providers.MessageFlowProvider
import dev.brahmkshatriya.echo.common.providers.MetadataProvider
import dev.brahmkshatriya.echo.common.providers.MiscExtensionsProvider
import dev.brahmkshatriya.echo.common.providers.MusicExtensionsProvider
import dev.brahmkshatriya.echo.common.providers.NetworkConnectionProvider
import dev.brahmkshatriya.echo.common.providers.TrackerExtensionsProvider
import dev.brahmkshatriya.echo.common.providers.WebViewClientProvider
import dev.echodesktop.core.AppEvents
import dev.echodesktop.core.extensions.AppException.Companion.toAppException
import dev.echodesktop.core.extensions.ExtensionCalls.get
import dev.echodesktop.core.extensions.ExtensionCalls.getOrEmit
import dev.echodesktop.core.extensions.ExtensionCalls.inject
import dev.echodesktop.core.settings.KeyValueStore
import dev.echodesktop.core.telemetry.Telemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Central registry of extensions (desktop port of Echo's `ExtensionLoader`).
 *
 * Merges all [ExtensionSource]s, applies enabled flags and priorities, injects the
 * providers each extension asks for, tracks the current music extension and logged-in
 * users. Failures are reported on [AppEvents.errors]; one broken extension never
 * prevents the others from loading.
 */
class ExtensionManager(
    private val sources: List<ExtensionSource>,
    private val settings: KeyValueStore,
    private val extensionSettings: ExtensionSettingsProvider,
    private val users: UserStore,
    private val events: AppEvents,
    private val webViewClientFactory: WebViewClientFactory? = null,
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val enabledOverrides = MutableStateFlow(loadEnabled())

    val priorityMap: Map<ExtensionType, MutableStateFlow<List<String>>> = ExtensionType.entries.associateWith {
        MutableStateFlow(settings.getString(it.priorityKey()).orEmpty().split(',').filter(String::isNotBlank))
    }

    val current = MutableStateFlow<MusicExtension?>(null)

    /** Load errors of individual extensions (shown in the extension manager). */
    val loadErrors = MutableStateFlow<List<Throwable>>(emptyList())

    private val log = org.slf4j.LoggerFactory.getLogger(ExtensionManager::class.java)
    @Volatile private var logged = ""
    private val fileChosen = MutableStateFlow(settings.getString(FILE_CHOSEN_KEY).orEmpty().split(',').filter(String::isNotBlank).toSet())

    /** Services that are both built in and installed as a file: true when the installed file is the one in use. */
    val replaceable = MutableStateFlow<Map<Pair<ExtensionType, String>, Boolean>>(emptyMap())

    private val merged = combine(sources.map { it.extensions }) { lists ->
        if (lists.all { it == null }) null else lists.filterNotNull().flatten()
    }

    private val injected = merged.combine(fileChosen) { list, chosen ->
        val all = list.orEmpty()
        loadErrors.value = all.mapNotNull { it.exceptionOrNull() }
        val byId = all.mapNotNull { it.getOrNull() }.groupBy { it.first.type to it.first.id }
        replaceable.value = byId.filterValues { entries -> entries.any { it.isBuiltIn() } && entries.any { !it.isBuiltIn() } }
            .mapValues { (id, _) -> key(id.first, id.second) in chosen }
        // Same id provided twice: the built-in one, unless the user chose the installed file.
        byId.map { (id, entries) ->
            val preferred = if (key(id.first, id.second) in chosen) entries.filterNot { it.isBuiltIn() }.ifEmpty { entries } else entries
            preferred.minBy { it.first.importType.ordinal }
        }
    }.combine(enabledOverrides) { list, enabled ->
        list.map { (metadata, lazy) ->
            val isEnabled = enabled[key(metadata.type, metadata.id)] ?: metadata.isEnabled
            metadata.copy(isEnabled = isEnabled) to lazy
        }
    }.map { list ->
        logOnce(list.map { it.first })
        list.map { (metadata, lazy) -> metadata to lazy.injected(metadata) }
    }.combine(users.currentUsers) { list, currentUsers ->
        list.onEach { (metadata, injectable) ->
            scope.launch {
                try {
                    injectable.injectOrRun("user") {
                        if (this !is LoginClient) return@injectOrRun
                        val userId = currentUsers[metadata.type to metadata.id]
                        val user = userId?.let { id -> users.users(metadata.type, metadata.id).find { it.id == id } }
                        setLoginUser(user)
                    }
                } catch (e: Throwable) {
                    events.errors.emit(e.toAppException(metadata))
                }
            }
        }
    }

    /** The flow is read once per kind of extension: only a change is written. */
    private fun logOnce(list: List<Metadata>) {
        val text = list.joinToString { "${it.id} ${it.version} (${if (it.importType == ImportType.BuiltIn) "built in" else "file"}${if (it.isEnabled) "" else ", off"})" }
        if (text == logged) return
        logged = text
        log.info("Extensions: {}", text)
    }

    private fun Lazy<ExtensionClient>.injected(metadata: Metadata) = Injectable(
        ::value,
        mutableListOf({
            if (this is MetadataProvider) setMetadata(metadata)
            if (this is MessageFlowProvider) setMessageFlow(events.messages)
            if (this is GlobalSettingsProvider) setGlobalSettings(extensionSettings.globalSettings())
            setSettings(extensionSettings.settingsFor(metadata))
            if (this is WebViewClientProvider) {
                val factory = webViewClientFactory
                    ?: throw UnsupportedOperationException("Web login is not available")
                setWebViewClient(factory.createFor(metadata))
            }
            onInitialize()
        }),
    )

    private fun <T : Extension<*>> mapped(type: ExtensionType, transform: (Metadata, Injectable<ExtensionClient>) -> T) =
        injected.map { list ->
            list.filter { it.first.type == type }.map { (m, i) -> transform(m, i) }
        }.combine(priorityMap.getValue(type)) { list, priority ->
            list.sortedBy { ext -> priority.indexOf(ext.id).let { if (it < 0) Int.MAX_VALUE else it } }
        }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    val music: StateFlow<List<MusicExtension>> = mapped(ExtensionType.MUSIC) { m, i -> MusicExtension(m, i) }
    val tracker: StateFlow<List<TrackerExtension>> = mapped(ExtensionType.TRACKER) { m, i -> TrackerExtension(m, i.casted()) }
    val lyrics: StateFlow<List<LyricsExtension>> = mapped(ExtensionType.LYRICS) { m, i -> LyricsExtension(m, i.casted()) }
    val misc: StateFlow<List<MiscExtension>> = mapped(ExtensionType.MISC) { m, i -> MiscExtension(m, i) }
    val all: StateFlow<List<Extension<*>>> = combine(music, tracker, lyrics, misc) { a, b, c, d -> a + b + c + d }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    fun flowOf(type: ExtensionType): StateFlow<List<Extension<*>>> = when (type) {
        ExtensionType.MUSIC -> music
        ExtensionType.TRACKER -> tracker
        ExtensionType.LYRICS -> lyrics
        ExtensionType.MISC -> misc
    }

    init {
        scope.launch {
            all.collect { list ->
                list.filter { it.isEnabled }.forEach { ext -> ext.inject("providers", events.errors) { injectProviders(this) } }
            }
        }
        scope.launch { music.collectLatest { selectInitialExtension(it) } }
        scope.launch {
            events.network.combine(all) { a, b -> a to b }.collect { (connection, list) ->
                list.filter { it.isEnabled }.forEach {
                    it.inject("network", events.errors) {
                        (this as? NetworkConnectionProvider)?.setNetworkConnection(connection)
                    }
                }
            }
        }
    }

    @Volatile private var chosenByHand = false

    private fun selectInitialExtension(list: List<MusicExtension>) {
        val last = settings.getString(LAST_EXTENSION_KEY)
        val currentId = current.value?.id
        val stillValid = list.find { it.id == currentId && it.isEnabled }
        // Extensions arrive in several steps: until the user picks a source, the last one they used replaces its stand-in.
        val standIn = !chosenByHand && currentId != last && list.any { it.id == last && it.isEnabled }
        if (stillValid != null && !standIn) {
            current.value = stillValid
            return
        }
        val extension = list.find { it.id == last && it.isEnabled } ?: list.firstOrNull { it.isEnabled }
        if (extension == null) {
            current.value = null
            return
        }
        select(extension, manual = false)
    }

    /** Makes [extension] the current music source. */
    fun select(extension: MusicExtension, manual: Boolean = true) {
        if (manual) {
            chosenByHand = true
            settings.putString(LAST_EXTENSION_KEY, extension.id)
        }
        current.value = extension
        Telemetry.event("extension.selected") { this["extension"] = extension.id; this["manual"] = manual }
        scope.launch { extension.get("onExtensionSelected") { onExtensionSelected() }.getOrEmit(events.errors) }
    }

    fun setEnabled(type: ExtensionType, id: String, enabled: Boolean) {
        val updated = enabledOverrides.value + (key(type, id) to enabled)
        enabledOverrides.value = updated
        Telemetry.event("extension.enabled") { this["extension"] = id; this["type"] = type.name; this["enabled"] = enabled }
        settings.putString(ENABLED_KEY, updated.entries.joinToString(",") { "${it.key}=${it.value}" })
    }

    /** Uses the installed file of a service that is also built in, or the built-in version again. */
    fun useFile(type: ExtensionType, id: String, file: Boolean) {
        fileChosen.value = if (file) fileChosen.value + key(type, id) else fileChosen.value - key(type, id)
        Telemetry.event("extension.version") { this["extension"] = id; this["type"] = type.name; this["file"] = file }
        settings.putString(FILE_CHOSEN_KEY, fileChosen.value.joinToString(","))
    }

    fun setPriority(type: ExtensionType, orderedIds: List<String>) {
        priorityMap.getValue(type).value = orderedIds
        settings.putString(type.priorityKey(), orderedIds.joinToString(","))
    }

    suspend fun refresh() = sources.forEach { it.refresh() }

    private fun loadEnabled(): Map<String, Boolean> = settings.getString(ENABLED_KEY).orEmpty()
        .split(',').mapNotNull { entry ->
            val parts = entry.split('=')
            if (parts.size == 2) parts[0] to (parts[1] == "true") else null
        }.toMap()

    private fun injectProviders(client: ExtensionClient) {
        (client as? MusicExtensionsProvider)?.run { provide(requiredMusicExtensions, music.value) { setMusicExtensions(it) } }
        (client as? TrackerExtensionsProvider)?.run { provide(requiredTrackerExtensions, tracker.value) { setTrackerExtensions(it) } }
        (client as? LyricsExtensionsProvider)?.run { provide(requiredLyricsExtensions, lyrics.value) { setLyricsExtensions(it) } }
        (client as? MiscExtensionsProvider)?.run { provide(requiredMiscExtensions, misc.value) { setMiscExtensions(it) } }
    }

    companion object {
        const val LAST_EXTENSION_KEY = "last_extension"
        private const val ENABLED_KEY = "extensions_enabled"
        private const val FILE_CHOSEN_KEY = "extensions_file_chosen"

        fun ExtensionType.priorityKey() = "priority_$feature"
        private fun ExtensionEntry.isBuiltIn() = first.importType == ImportType.BuiltIn
        private fun key(type: ExtensionType, id: String) = "${type.feature}:$id"

        private fun <T, R : Extension<*>> T.provide(required: List<String>, extensions: List<R>, set: T.(List<R>) -> Unit) {
            if (required.isEmpty()) {
                set(extensions)
            } else {
                val filtered = extensions.filter { it.metadata.id in required }
                if (filtered.size == required.size) set(filtered) else throw RequiredExtensionsMissingException(required)
            }
        }
    }
}
