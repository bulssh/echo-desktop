package dev.echodesktop.app.ui.components

/**
 * Switches for measuring each rendering optimisation on the real machine (A/B), all on by
 * default. Turned off with JVM properties, for example through the environment variable
 * `JAVA_TOOL_OPTIONS=-Decho.perf.blurCache=false`; never needed in normal use.
 */
object PerfFlags {
    /** Lyric lines blurred once and drawn as bitmaps ([cachedWhiteBlur]). */
    val blurCache = flag("blurCache")

    /** Animated widgets in their own layers, vinyl turned by layer rotation. */
    val layers = flag("layers")

    /** Decorative animations aligned on one shared clock ([awaitDecorFrame]). */
    val decorClock = flag("decorClock")

    private fun flag(name: String) = System.getProperty("echo.perf.$name")?.toBooleanStrictOrNull() ?: true
}
