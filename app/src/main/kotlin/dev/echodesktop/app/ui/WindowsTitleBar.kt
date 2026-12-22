package dev.echodesktop.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import org.slf4j.LoggerFactory

/**
 * Native Windows title bar in the app's colours (no white strip above a dark interface), the
 * clean way: the window keeps its system frame (snap layouts, resizing, shadows, accessibility)
 * and only asks the Desktop Window Manager for dark mode and a caption colour.
 * Windows 11 honours the colours; Windows 10 only the dark mode. Elsewhere it does nothing.
 */
object WindowsTitleBar {
    private val log = LoggerFactory.getLogger(WindowsTitleBar::class.java)
    private val isWindows = System.getProperty("os.name").orEmpty().startsWith("Windows")

    // DWMWINDOWATTRIBUTE values (dwmapi.h).
    private const val USE_IMMERSIVE_DARK_MODE = 20
    private const val USE_IMMERSIVE_DARK_MODE_OLD = 19
    private const val BORDER_COLOR = 34
    private const val CAPTION_COLOR = 35
    private const val TEXT_COLOR = 36
    private const val WINDOW_CORNER_PREFERENCE = 33
    private const val CORNER_ROUND = 2

    @Suppress("FunctionName")
    private interface DwmApi : Library {
        fun DwmSetWindowAttribute(hwnd: Pointer, attribute: Int, value: IntByReference, size: Int): Int
    }

    private val dwm: DwmApi? by lazy {
        if (!isWindows) null else runCatching { Native.load("dwmapi", DwmApi::class.java) }
            .onFailure { log.debug("dwmapi unavailable", it) }.getOrNull()
    }

    /** Applies the colours to [window] (must be displayable). Safe to call again on theme changes. */
    fun apply(window: java.awt.Window, caption: Color, text: Color, dark: Boolean) {
        val api = dwm ?: return
        runCatching {
            val hwnd = Native.getWindowPointer(window) ?: return
            fun set(attribute: Int, value: Int) = api.DwmSetWindowAttribute(hwnd, attribute, IntByReference(value), 4)
            if (set(USE_IMMERSIVE_DARK_MODE, if (dark) 1 else 0) != 0) set(USE_IMMERSIVE_DARK_MODE_OLD, if (dark) 1 else 0)
            set(CAPTION_COLOR, colorRef(caption))
            set(BORDER_COLOR, colorRef(caption))
            set(TEXT_COLOR, colorRef(text))
            log.debug("Title bar colours applied (dark={})", dark)
        }.onFailure { log.debug("Cannot colour the title bar", it) }
    }

    /**
     * Rounded corners and a thin border for a frameless window (Windows 11; ignored on Windows 10).
     * Drawn by the window manager, so it costs nothing per frame, unlike a transparent window.
     */
    fun roundFrameless(window: java.awt.Window, border: Color) {
        val api = dwm ?: return
        runCatching {
            val hwnd = Native.getWindowPointer(window) ?: return
            api.DwmSetWindowAttribute(hwnd, WINDOW_CORNER_PREFERENCE, IntByReference(CORNER_ROUND), 4)
            api.DwmSetWindowAttribute(hwnd, BORDER_COLOR, IntByReference(colorRef(border)), 4)
        }.onFailure { log.debug("Cannot round the window corners", it) }
    }

    /** COLORREF is 0x00BBGGRR. */
    private fun colorRef(c: Color): Int {
        val argb = c.copy(alpha = 1f).toArgb()
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return (b shl 16) or (g shl 8) or r
    }
}
