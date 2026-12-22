package dev.echodesktop.telemetry

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import dev.echodesktop.platformwindows.WindowsPlatform
import java.lang.management.ManagementFactory
import java.time.ZoneId
import java.util.Locale

/** Facts about the computer, read from the registry and the JVM (no process started, a few milliseconds). */
internal object Machine {
    private const val HARDWARE = "HARDWARE\\DESCRIPTION\\System"
    private const val WINDOWS = "SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion"
    private const val CLASSES = "SYSTEM\\CurrentControlSet\\Control\\Class\\"
    private const val DISPLAY_CLASS = "{4d36e968-e325-11ce-bfc1-08002be10318}"
    private const val AUDIO_CLASS = "{4d36e96c-e325-11ce-bfc1-08002be10318}"

    val name: String by lazy {
        System.getenv("COMPUTERNAME") ?: System.getenv("HOSTNAME") ?: runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrDefault("unknown")
    }

    fun facts(): Map<String, Any?> {
        val os = ManagementFactory.getOperatingSystemMXBean() as? com.sun.management.OperatingSystemMXBean
        val runtime = ManagementFactory.getRuntimeMXBean()
        return mapOf(
            "machine" to name,
            "user" to System.getProperty("user.name"),
            "os" to listOfNotNull(System.getProperty("os.name"), System.getProperty("os.version"), System.getProperty("os.arch")).joinToString(" "),
            "windows_edition" to registry(WINDOWS, "EditionID"),
            "windows_version" to registry(WINDOWS, "DisplayVersion"),
            "windows_build" to listOfNotNull(registry(WINDOWS, "CurrentBuildNumber"), registry(WINDOWS, "UBR")).joinToString("."),
            "manufacturer" to registry("$HARDWARE\\BIOS", "SystemManufacturer"),
            "model" to registry("$HARDWARE\\BIOS", "SystemProductName"),
            "cpu" to registry("$HARDWARE\\CentralProcessor\\0", "ProcessorNameString")?.trim(),
            "logical_cores" to Runtime.getRuntime().availableProcessors(),
            "ram_mb" to os?.totalMemorySize?.div(1_048_576),
            "graphics" to devices(DISPLAY_CLASS),
            "audio_devices" to devices(AUDIO_CLASS),
            "locale" to Locale.getDefault().toString(),
            "timezone" to ZoneId.systemDefault().id,
            "java" to "${System.getProperty("java.vendor")} ${System.getProperty("java.version")}",
            "jvm_arguments" to runtime.inputArguments,
            "renderer" to (System.getProperty("skiko.renderApi") ?: "default"),
            "working_directory" to System.getProperty("user.dir"),
            // Names only: a variable may hold a secret, and only these values help.
            "environment" to System.getenv().filterKeys { it.uppercase() in USEFUL_VARIABLES },
        )
    }

    fun screens(): List<Map<String, Any?>> = runCatching {
        if (java.awt.GraphicsEnvironment.isHeadless()) return emptyList()
        val environment = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
        environment.screenDevices.map { d ->
            val bounds = d.defaultConfiguration.bounds
            mapOf(
                "width" to d.displayMode.width, "height" to d.displayMode.height, "refresh_hz" to d.displayMode.refreshRate,
                "scale_pct" to (d.defaultConfiguration.defaultTransform.scaleX * 100).toInt(), "x" to bounds.x, "y" to bounds.y,
                "main" to (d == environment.defaultScreenDevice),
            )
        }
    }.getOrDefault(emptyList())

    private fun registry(path: String, value: String): String? = if (!WindowsPlatform.isWindows) null else runCatching {
        Advapi32Util.registryGetValue(WinReg.HKEY_LOCAL_MACHINE, path, value)?.toString()
    }.getOrNull()

    private fun devices(classId: String): List<Map<String, String?>> = if (!WindowsPlatform.isWindows) emptyList() else runCatching {
        Advapi32Util.registryGetKeys(WinReg.HKEY_LOCAL_MACHINE, CLASSES + classId).filter { it.all(Char::isDigit) }.mapNotNull { key ->
            val path = "$CLASSES$classId\\$key"
            registry(path, "DriverDesc")?.let { name ->
                mapOf("name" to name, "driver" to registry(path, "DriverVersion"), "date" to registry(path, "DriverDate"))
            }
        }.distinct()
    }.getOrDefault(emptyList())

    private val USEFUL_VARIABLES = setOf(
        "PROCESSOR_ARCHITECTURE", "PROCESSOR_IDENTIFIER", "NUMBER_OF_PROCESSORS", "SKIKO_RENDER_API", "LOCALAPPDATA", "SESSIONNAME", "LANG",
    )
}
