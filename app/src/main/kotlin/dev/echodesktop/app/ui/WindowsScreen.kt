package dev.echodesktop.app.ui

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import org.slf4j.LoggerFactory
import java.awt.Dimension
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.beans.PropertyChangeListener
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What floats over the desktop needs two facts only Windows knows: how light the screen is there,
 * and the real size of a window in pixels. Elsewhere every call answers "unknown".
 */
object WindowsScreen {
    private val log = LoggerFactory.getLogger(WindowsScreen::class.java)
    val supported = System.getProperty("os.name").orEmpty().startsWith("Windows")

    // The picture is shrunk by Windows to this size before it is read: no detail is kept.
    private const val SAMPLE_WIDTH = 64
    private const val SAMPLE_HEIGHT = 16
    private const val COPY = 0x00CC0020 // SRCCOPY
    private const val DROP_PIXELS = 3 // COLORONCOLOR: skip pixels instead of blending them
    private val MOUSE_BUTTONS = 1..2 // VK_LBUTTON, VK_RBUTTON: the main one depends on a setting of Windows.
    private const val INFO_SIZE = 40L // sizeof(BITMAPINFOHEADER)

    @Suppress("FunctionName")
    private interface User32 : Library {
        fun GetDC(hwnd: Pointer?): Pointer?
        fun ReleaseDC(hwnd: Pointer?, dc: Pointer): Int
        fun GetWindowRect(hwnd: Pointer, rect: IntArray): Int
        fun GetAsyncKeyState(key: Int): Short

        /** Since Windows 10 version 1903. */
        fun IsWindowArranged(hwnd: Pointer): Int
    }

    @Suppress("FunctionName", "LongParameterList")
    private interface Gdi32 : Library {
        fun CreateCompatibleDC(dc: Pointer): Pointer?
        fun CreateCompatibleBitmap(dc: Pointer, width: Int, height: Int): Pointer?
        fun SelectObject(dc: Pointer, item: Pointer): Pointer?
        fun SetStretchBltMode(dc: Pointer, mode: Int): Int
        fun StretchBlt(
            to: Pointer, x: Int, y: Int, width: Int, height: Int,
            from: Pointer, fromX: Int, fromY: Int, fromWidth: Int, fromHeight: Int, operation: Int,
        ): Int
        fun GetDIBits(dc: Pointer, bitmap: Pointer, start: Int, lines: Int, pixels: IntArray, info: Pointer, usage: Int): Int
        fun DeleteObject(item: Pointer): Int
        fun DeleteDC(dc: Pointer): Int
    }

    private val user32: User32? by lazy { load("user32", User32::class.java) }
    private val gdi32: Gdi32? by lazy { load("gdi32", Gdi32::class.java) }

    private fun <T : Library> load(name: String, type: Class<T>): T? =
        if (!supported) null else runCatching { Native.load(name, type) }
            .onFailure { log.debug("{} unavailable", name, it) }.getOrNull()

    /** Whether a mouse button is down, whatever window it was pressed in: a window is perhaps being moved. */
    fun isMouseHeld(): Boolean = runCatching { user32?.let { api -> MOUSE_BUTTONS.any { api.GetAsyncKeyState(it) < 0 } } }.getOrNull() ?: false

    /** Whether Windows holds [window] against an edge of the screen, next to others. */
    fun isSnapped(window: java.awt.Window): Boolean =
        runCatching { user32?.let { it.IsWindowArranged(Native.getWindowPointer(window)) != 0 } }.getOrNull() ?: false

    /** Left, top, right and bottom of [window] in real pixels. */
    private fun bounds(window: java.awt.Window): IntArray? {
        val api = user32 ?: return null
        if (!window.isShowing) return null
        val rect = IntArray(4)
        return rect.takeIf { api.GetWindowRect(Native.getWindowPointer(window), it) != 0 }
    }

    /**
     * How light the screen is, from 0 (black) to 1 (white), in the top [height] pixels of [window].
     * Null when unknown. The pixels stay in memory for the time of this call: never logged or saved.
     */
    fun lightness(window: java.awt.Window, height: Int): Float? = runCatching {
        val (left, top, right, _) = bounds(window) ?: return null
        if (right <= left || height <= 0) return null
        sample(left, top, right - left, height)?.let(::medianLightness)
    }.onFailure { log.debug("Cannot read how light the screen is", it) }.getOrNull()

    private fun sample(x: Int, y: Int, width: Int, height: Int): IntArray? {
        val user = user32 ?: return null
        val gdi = gdi32 ?: return null
        val screen = user.GetDC(null) ?: return null
        val memory = gdi.CreateCompatibleDC(screen)
        val bitmap = gdi.CreateCompatibleBitmap(screen, SAMPLE_WIDTH, SAMPLE_HEIGHT)
        try {
            if (memory == null || bitmap == null) return null
            val previous = gdi.SelectObject(memory, bitmap) ?: return null
            gdi.SetStretchBltMode(memory, DROP_PIXELS)
            val copied = gdi.StretchBlt(memory, 0, 0, SAMPLE_WIDTH, SAMPLE_HEIGHT, screen, x, y, width, height, COPY)
            gdi.SelectObject(memory, previous)
            if (copied == 0) return null
            // BITMAPINFOHEADER: 32-bit pixels, uncompressed.
            val info = Memory(INFO_SIZE).apply {
                clear()
                setInt(0, INFO_SIZE.toInt())
                setInt(4, SAMPLE_WIDTH)
                setInt(8, SAMPLE_HEIGHT)
                setShort(12, 1)
                setShort(14, 32)
            }
            val pixels = IntArray(SAMPLE_WIDTH * SAMPLE_HEIGHT)
            return pixels.takeIf { gdi.GetDIBits(memory, bitmap, 0, SAMPLE_HEIGHT, it, info, 0) == SAMPLE_HEIGHT }
        } finally {
            bitmap?.let(gdi::DeleteObject)
            memory?.let(gdi::DeleteDC)
            user.ReleaseDC(null, screen)
        }
    }

    /**
     * Keeps a fixed-size [window] at [size] (in dp) on every screen. A window created for one screen
     * and shown on another with a different zoom can keep the pixel size of the first one: its
     * content, drawn at the right zoom, is then cut. Returns the function that stops watching.
     */
    fun keepSize(window: java.awt.Window, size: Dimension): () -> Unit {
        if (!supported) return {}
        var attempts = 0
        fun check() {
            val (left, top, right, bottom) = runCatching { bounds(window) }.getOrNull() ?: return
            val scale = window.graphicsConfiguration.defaultTransform.scaleX
            if (fits(right - left, bottom - top, size, scale)) {
                attempts = 0
            } else if (attempts < MAX_ATTEMPTS) {
                attempts++
                log.debug("Window of {}x{} px resized for a zoom of {}", right - left, bottom - top, scale)
                // AWT ignores a size it believes is already set: go through another one.
                window.setSize(size.width + 1, size.height + 1)
                window.size = size
            }
        }
        val listener = object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent) = check()
            override fun componentMoved(e: ComponentEvent) = check()
            override fun componentShown(e: ComponentEvent) = check()
        }
        val screenChange = PropertyChangeListener {
            attempts = 0
            check()
        }
        window.addComponentListener(listener)
        window.addPropertyChangeListener("graphicsConfiguration", screenChange)
        check()
        return {
            window.removeComponentListener(listener)
            window.removePropertyChangeListener("graphicsConfiguration", screenChange)
        }
    }

    private const val MAX_ATTEMPTS = 3
    private const val ROUNDING_PX = 2

    /** Whether a window of [width] x [height] pixels shows [size] whole at this zoom. */
    internal fun fits(width: Int, height: Int, size: Dimension, scale: Double): Boolean =
        abs(width - (size.width * scale).roundToInt()) <= ROUNDING_PX &&
            abs(height - (size.height * scale).roundToInt()) <= ROUNDING_PX
}

/** Median lightness (0 to 1) of 0xRRGGBB pixels: a few letters over a plain background do not move it. */
internal fun medianLightness(pixels: IntArray): Float? {
    if (pixels.isEmpty()) return null
    val values = IntArray(pixels.size) {
        val p = pixels[it]
        (299 * ((p shr 16) and 0xFF) + 587 * ((p shr 8) and 0xFF) + 114 * (p and 0xFF)) / 1000
    }
    values.sort()
    return values[values.size / 2] / 255f
}
