package dev.echodesktop.app.telemetry

import dev.brahmkshatriya.echo.common.Extension
import dev.echodesktop.app.AppContainer
import dev.echodesktop.app.AppInfo
import dev.echodesktop.app.energy.EnergySaver
import dev.echodesktop.core.AppPaths
import dev.echodesktop.core.telemetry.Telemetry
import dev.echodesktop.core.telemetry.TelemetryEnvironment
import dev.echodesktop.core.telemetry.TelemetrySources
import dev.echodesktop.platformwindows.AutoStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import org.slf4j.LoggerFactory
import kotlin.math.abs

/** Connects the application to the local debug telemetry. Does nothing when the build ships no recorder. */
object AppTelemetry {
    private const val MAX_VALUE = 200
    private const val INVENTORY_DELAY_MS = 1_500L
    private const val MAX_EXTENSION_NUMBER = 10_000

    /** To call as early as possible: what happens before is not recorded. */
    fun install(paths: AppPaths, args: List<String>, launchedAtMs: Long) {
        val background = AutoStart.BACKGROUND_ARG in args
        val source = when {
            background -> "autostart"
            args.any { it.startsWith("echo:", ignoreCase = true) } -> "link"
            args.isNotEmpty() -> "file"
            else -> "user"
        }
        runCatching { Telemetry.install(TelemetryEnvironment(paths.root, AppInfo.VERSION, args, launchedAtMs, source)) }
            .onFailure { LoggerFactory.getLogger(AppTelemetry::class.java).warn("Debug telemetry unavailable", it) }
        if (background) Telemetry.state.window = "hidden"
    }

    /** One step of the start-up, timed from the launch of the process. */
    fun startupStep(step: String, sinceLaunchMs: Long) = Telemetry.event("app.startup_step") {
        this["step"] = step
        durationMs = sinceLaunchMs
    }

    /** Gives the recorder its readings and follows the settings and the extensions. */
    fun connect(container: AppContainer) {
        val backend = Telemetry.backend ?: return
        val player = container.player
        backend.attach(
            TelemetrySources(
                engineState = player?.engineState,
                engineProperties = { player?.engineProperties().orEmpty() },
                engineRate = { player?.engineNetworkRate() },
                volume = { container.audio.volume.value },
                speed = { container.audio.effects.value.speed },
                ecoMode = { EnergySaver.active },
            ),
        )
        val settings = container.settings.app
        backend.sessionDetails("settings", settings.keys().associateWith { key -> settings.element(key)?.let(::shown) })
        settings.onChange = { key, before, after ->
            // Lists (search history, folders) are only counted: their content is recorded where it is used.
            Telemetry.event("settings.changed") {
                this["setting"] = key; this["old"] = before?.let(::shown); this["new"] = after?.let(::shown); this["scope"] = "app"
            }
        }
        container.settings.onExtensionChange = { extension, key, before, after ->
            // Extensions keep their sessions in there: the name of the setting, and only switches and small numbers.
            Telemetry.event("settings.changed") {
                this["setting"] = key; this["old"] = harmless(before); this["new"] = harmless(after); this["scope"] = extension
            }
        }
        container.scope.launch {
            val all = container.extensions
            combine(all.music, all.lyrics, all.tracker, all.misc) { lists -> lists.flatMap { it } }.collectLatest { list ->
                if (list.isEmpty()) return@collectLatest
                // The lists fill one after the other at the start.
                delay(INVENTORY_DELAY_MS)
                val described = list.map(::describe)
                backend.sessionDetails("extensions", mapOf("extensions" to described))
                Telemetry.event("extension.inventory") { this["extensions"] = described }
            }
        }
    }

    private fun describe(e: Extension<*>) = with(e.metadata) {
        mapOf("extension" to id, "name" to name, "type" to type.name, "version" to version, "author" to author, "enabled" to isEnabled, "import" to importType.name)
    }

    private fun shown(value: JsonElement): Any? = when (value) {
        is JsonNull -> null
        is JsonPrimitive -> if (value.isString) value.content.take(MAX_VALUE) else value.booleanOrNull ?: value.longOrNull ?: value.content
        is JsonArray -> "${value.size} items"
        else -> "object"
    }

    private fun harmless(value: JsonElement?): Any? =
        (value as? JsonPrimitive)?.takeIf { !it.isString }?.let { v -> v.booleanOrNull ?: v.intOrNull?.takeIf { abs(it) < MAX_EXTENSION_NUMBER } }
}
