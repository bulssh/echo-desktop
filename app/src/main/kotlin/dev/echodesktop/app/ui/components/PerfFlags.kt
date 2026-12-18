package dev.echodesktop.app.ui.components

/**
 * Switches for measuring each rendering optimisation on the real machine (A/B), all on by
 * default. Turned off with JVM properties, for example through the environment variable
 * `JAVA_TOOL_OPTIONS=-Decho.perf.blurCache=false`; never needed in normal use.
 */
object PerfFlags {
    /** Lyric lines blurred once and drawn as bitmaps ([cachedWhiteBlur]). */
    val blurCache = flag("blurCache")

    /** Off: the lyrics list is drawn without its faded top and bottom edges (A/B of their cost). */
    val lyricsFade = flag("lyricsFade")

    /** Off: the energy saver leaves out Windows efficiency mode (EcoQoS), to measure its effect alone. */
    val ecoQos = flag("ecoQos")

    private fun flag(name: String) = System.getProperty("echo.perf.$name")?.toBooleanStrictOrNull() ?: true
}
