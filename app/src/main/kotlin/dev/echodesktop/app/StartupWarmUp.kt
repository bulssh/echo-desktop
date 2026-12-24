package dev.echodesktop.app

import dev.echodesktop.playback.mpv.MpvEngine
import kotlin.concurrent.thread

/**
 * Loads the slow, independent pieces of the start-up side by side, while the main path goes on.
 * Nothing here is required: whoever needs a piece first loads it, or waits for the rest of it.
 */
internal object StartupWarmUp {
    val OLD = java.lang.Boolean.getBoolean("bench.old")

    fun start() {
        warm("graphics", ::graphics)
        warm("windowing", ::windowing)
        if (!OLD) warm("icon") { AppIcon.painter }
        warm("network") { javax.net.ssl.SSLContext.getDefault(); okhttp3.OkHttpClient() }
        warm("audio") { MpvEngine.preload() }
    }

    private fun warm(name: String, load: () -> Unit) {
        thread(isDaemon = true, name = "warm-up-$name") { runCatching(load) }
    }

    /** The graphics library (a large native DLL), then what the first text layout and the window need from it. */
    private fun graphics() {
        val library = Class.forName("org.jetbrains.skiko.Library")
        library.getMethod("load").invoke(library.getField("INSTANCE").get(null))
        if (OLD) warm("icon") { AppIcon.painter }
        // The system font manager (DirectWrite) and the default typeface.
        val fonts = org.jetbrains.skia.FontMgr.default
        fonts.matchFamilyStyle("Segoe UI", org.jetbrains.skia.FontStyle.NORMAL)
        fonts.legacyMakeTypeface("", org.jetbrains.skia.FontStyle.NORMAL)
    }

    /** AWT's toolkit and screen list. */
    private fun windowing() {
        java.awt.Toolkit.getDefaultToolkit()
        // Java's own font manager, which the window's native frame asks for (Compose has another one).
        if (!OLD) warm("fonts") { java.awt.Font(java.awt.Font.DIALOG, java.awt.Font.PLAIN, 12).canDisplay('a') }
        java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
        javax.swing.UIManager.getDefaults() // Colours and fonts of the window's frame.
    }
}
