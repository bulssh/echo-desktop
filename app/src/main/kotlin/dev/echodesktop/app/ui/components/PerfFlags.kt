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

    /**
     * On: the energy saver also asks Windows for efficiency mode (EcoQoS). Off by default: measured
     * on the PC (19/12, playing), eco without it used 8.4 % of a core, with it 12 % (slower cores
     * stretch the same work).
     */
    val ecoQos = System.getProperty("echo.perf.ecoQos")?.toBooleanStrictOrNull() ?: false

    private fun flag(name: String) = System.getProperty("echo.perf.$name")?.toBooleanStrictOrNull() ?: true
}
