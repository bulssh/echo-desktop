package dev.echodesktop.app

import androidx.compose.ui.geometry.Offset
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference

/**
 * Draws in the window of Java's splash screen with Windows' own GDI+, transparency included. Java's
 * drawing would need all of AWT, which is ready about when the window of Echo appears.
 * To use from one thread, then [close].
 */
internal class SplashCanvas private constructor(private val window: Pointer, private val left: Int, private val top: Int, val size: Int) : AutoCloseable {
    private val cleanUp = ArrayDeque<() -> Unit>()
    private val memory: Pointer
    private val graphics: Pointer
    private val extent = Memory(8)
    private val origin = Memory(8).apply { clear() }
    private val blend = Memory(4).apply { setInt(0, SOURCE_ALPHA) }

    init {
        extent.setInt(0, size)
        extent.setInt(4, size)
        val token = PointerByReference()
        val input = Memory(24).apply { clear(); setInt(0, 1) }
        check(plus.GdiplusStartup(token, input, null) == 0) { "GDI+ unavailable" }
        cleanUp.addFirst { plus.GdiplusShutdown(token.value) }
        memory = checkNotNull(gdi.CreateCompatibleDC(null))
        cleanUp.addFirst { gdi.DeleteDC(memory) }
        val bits = PointerByReference()
        val bitmap = checkNotNull(gdi.CreateDIBSection(null, header(size), 0, bits, null, 0))
        val previous = gdi.SelectObject(memory, bitmap)
        cleanUp.addFirst { gdi.SelectObject(memory, previous); gdi.DeleteObject(bitmap) }
        graphics = drawingOn(image(size, bits.value, PREMULTIPLIED))
    }

    /** The screen under the window, shrunk to [side] x [side] 0xRRGGBB pixels. They stay in memory: never logged or saved. */
    fun behind(side: Int): IntArray {
        val screen = checkNotNull(user.GetDC(null))
        val small = checkNotNull(gdi.CreateCompatibleDC(screen))
        val bits = PointerByReference()
        val bitmap = checkNotNull(gdi.CreateDIBSection(null, header(side), 0, bits, null, 0))
        val previous = gdi.SelectObject(small, bitmap)
        try {
            gdi.SetStretchBltMode(small, AVERAGE)
            check(gdi.StretchBlt(small, 0, 0, side, side, screen, left, top, size, size, COPY) != 0) { "screen not readable" }
            gdi.GdiFlush()
            return bits.value.getIntArray(0, side * side)
        } finally {
            gdi.SelectObject(small, previous)
            gdi.DeleteObject(bitmap)
            gdi.DeleteDC(small)
            user.ReleaseDC(null, screen)
        }
    }

    /** A layer of the size of the window, drawn once by [draw] and laid under each picture with [lay]. */
    fun layer(draw: Brushes.() -> Unit): Pointer {
        val image = image(size, null, PREMULTIPLIED)
        Brushes(drawingOn(image)).draw()
        return image
    }

    /** One picture: [layer] at [opacity], what [draw] adds, then on the screen. False once the window is gone. */
    fun show(layer: Pointer, opacity: Float, draw: Brushes.() -> Unit): Boolean {
        plus.GdipGraphicsClear(graphics, 0)
        lay(layer, opacity)
        Brushes(graphics).draw()
        plus.GdipFlush(graphics, 1)
        return user.UpdateLayeredWindow(window, null, null, extent, memory, origin, 0, blend, WITH_ALPHA) != 0
    }

    private fun lay(layer: Pointer, opacity: Float) {
        if (opacity >= 1f) {
            plus.GdipDrawImageRectI(graphics, layer, 0, 0, size, size)
            return
        }
        val attributes = made { plus.GdipCreateImageAttributes(it) }
        // The identity, but for the opacity.
        val matrix = FloatArray(25) { if (it % 6 == 0) 1f else 0f }.also { it[18] = opacity }
        plus.GdipSetImageAttributesColorMatrix(attributes, 0, 1, matrix, null, 0)
        plus.GdipDrawImageRectRectI(graphics, layer, 0, 0, size, size, 0, 0, size, size, IN_PIXELS, attributes, null, null)
        plus.GdipDisposeImageAttributes(attributes)
    }

    override fun close() {
        while (cleanUp.isNotEmpty()) cleanUp.removeFirst()()
    }

    private fun image(side: Int, pixels: Pointer?, format: Int): Pointer =
        made { plus.GdipCreateBitmapFromScan0(side, side, side * 4, format, pixels, it) }.also { cleanUp.addFirst { plus.GdipDisposeImage(it) } }

    private fun drawingOn(image: Pointer): Pointer {
        val drawing = made { plus.GdipGetImageGraphicsContext(image, it) }
        cleanUp.addFirst { plus.GdipDeleteGraphics(drawing) }
        plus.GdipSetSmoothingMode(drawing, SMOOTH)
        plus.GdipSetPixelOffsetMode(drawing, HALF_PIXEL)
        return drawing
    }

    private fun made(create: (PointerByReference) -> Int): Pointer {
        val result = PointerByReference()
        val status = create(result)
        check(status == 0) { "GDI+ error $status" }
        return result.value
    }

    /** What can be drawn. Colours are 0xAARRGGBB, lengths in pixels. */
    inner class Brushes(private val on: Pointer) {
        private fun brush(colour: Int, use: (Pointer) -> Unit) = made { plus.GdipCreateSolidFill(colour, it) }.let { use(it); plus.GdipDeleteBrush(it) }

        private fun pen(colour: Int, width: Float, use: (Pointer) -> Unit) = made { plus.GdipCreatePen1(colour, width, IN_PIXELS, it) }.let {
            plus.GdipSetPenLineJoin(it, ROUND)
            plus.GdipSetPenStartCap(it, ROUND)
            plus.GdipSetPenEndCap(it, ROUND)
            use(it)
            plus.GdipDeletePen(it)
        }

        private fun flat(points: List<Offset>) = FloatArray(points.size * 2) { if (it % 2 == 0) points[it / 2].x else points[it / 2].y }

        fun fill(points: List<Offset>, colour: Int) = brush(colour) { plus.GdipFillPolygon(on, it, flat(points), points.size, 1) }
        fun line(points: List<Offset>, colour: Int, width: Float) = pen(colour, width) { plus.GdipDrawPolygon(on, it, flat(points), points.size) }
        fun disc(x: Float, y: Float, r: Float, colour: Int) = brush(colour) { plus.GdipFillEllipse(on, it, x - r, y - r, 2 * r, 2 * r) }
        fun ring(x: Float, y: Float, r: Float, colour: Int, width: Float) = pen(colour, width) { plus.GdipDrawEllipse(on, it, x - r, y - r, 2 * r, 2 * r) }
        fun arc(x: Float, y: Float, r: Float, from: Float, sweep: Float, colour: Int, width: Float) =
            pen(colour, width) { plus.GdipDrawArc(on, it, x - r, y - r, 2 * r, 2 * r, from, sweep) }
        fun slice(x: Float, y: Float, r: Float, from: Float, sweep: Float, colour: Int) =
            brush(colour) { plus.GdipFillPie(on, it, x - r, y - r, 2 * r, 2 * r, from, sweep) }

        /** Fills [points] with the [side] x [side] opaque [pixels], stretched smoothly over the whole window. */
        fun fillWithPicture(points: List<Offset>, pixels: IntArray, side: Int) {
            val content = Memory(pixels.size * 4L).apply { write(0, pixels, 0, pixels.size) }
            cleanUp.addLast { content.close() } // GDI+ reads it for as long as the image lives.
            val small = image(side, content, OPAQUE)
            val large = image(size, null, OPAQUE)
            val drawing = drawingOn(large)
            plus.GdipSetInterpolationMode(drawing, SMOOTH_STRETCH)
            plus.GdipDrawImageRectI(drawing, small, 0, 0, size, size)
            val brush = made { plus.GdipCreateTexture(large, 0, it) }
            plus.GdipFillPolygon(on, brush, flat(points), points.size, 1)
            plus.GdipDeleteBrush(brush)
        }
    }

    @Suppress("FunctionName", "LongParameterList")
    private interface User32 : Library {
        fun FindWindowExA(parent: Pointer?, after: Pointer?, type: String, title: String?): Pointer?
        fun GetWindowThreadProcessId(window: Pointer, process: IntByReference): Int
        fun IsWindowVisible(window: Pointer): Int
        fun GetWindowRect(window: Pointer, rect: IntArray): Int
        fun GetDC(window: Pointer?): Pointer?
        fun ReleaseDC(window: Pointer?, dc: Pointer): Int
        fun UpdateLayeredWindow(
            window: Pointer, screen: Pointer?, place: Pointer?, size: Pointer, from: Pointer, origin: Pointer, key: Int, blend: Pointer, flags: Int,
        ): Int
    }

    @Suppress("FunctionName", "LongParameterList")
    private interface Gdi32 : Library {
        fun CreateCompatibleDC(dc: Pointer?): Pointer?
        fun CreateDIBSection(dc: Pointer?, info: Pointer, usage: Int, bits: PointerByReference, section: Pointer?, offset: Int): Pointer?
        fun SelectObject(dc: Pointer, item: Pointer?): Pointer?
        fun SetStretchBltMode(dc: Pointer, mode: Int): Int
        fun StretchBlt(
            to: Pointer, x: Int, y: Int, width: Int, height: Int,
            from: Pointer, fromX: Int, fromY: Int, fromWidth: Int, fromHeight: Int, operation: Int,
        ): Int
        fun GdiFlush(): Int
        fun DeleteObject(item: Pointer): Int
        fun DeleteDC(dc: Pointer): Int
    }

    @Suppress("FunctionName", "LongParameterList", "TooManyFunctions")
    private interface GdiPlus : Library {
        fun GdiplusStartup(token: PointerByReference, input: Pointer, output: Pointer?): Int
        fun GdiplusShutdown(token: Pointer?)
        fun GdipCreateBitmapFromScan0(width: Int, height: Int, stride: Int, format: Int, pixels: Pointer?, image: PointerByReference): Int
        fun GdipDisposeImage(image: Pointer): Int
        fun GdipGetImageGraphicsContext(image: Pointer, graphics: PointerByReference): Int
        fun GdipDeleteGraphics(graphics: Pointer): Int
        fun GdipSetSmoothingMode(graphics: Pointer, mode: Int): Int
        fun GdipSetPixelOffsetMode(graphics: Pointer, mode: Int): Int
        fun GdipSetInterpolationMode(graphics: Pointer, mode: Int): Int
        fun GdipGraphicsClear(graphics: Pointer, colour: Int): Int
        fun GdipFlush(graphics: Pointer, wait: Int): Int
        fun GdipCreateSolidFill(colour: Int, brush: PointerByReference): Int
        fun GdipCreateTexture(image: Pointer, wrap: Int, brush: PointerByReference): Int
        fun GdipDeleteBrush(brush: Pointer): Int
        fun GdipCreatePen1(colour: Int, width: Float, unit: Int, pen: PointerByReference): Int
        fun GdipSetPenLineJoin(pen: Pointer, join: Int): Int
        fun GdipSetPenStartCap(pen: Pointer, cap: Int): Int
        fun GdipSetPenEndCap(pen: Pointer, cap: Int): Int
        fun GdipDeletePen(pen: Pointer): Int
        fun GdipFillPolygon(graphics: Pointer, brush: Pointer, points: FloatArray, count: Int, mode: Int): Int
        fun GdipDrawPolygon(graphics: Pointer, pen: Pointer, points: FloatArray, count: Int): Int
        fun GdipFillEllipse(graphics: Pointer, brush: Pointer, x: Float, y: Float, width: Float, height: Float): Int
        fun GdipDrawEllipse(graphics: Pointer, pen: Pointer, x: Float, y: Float, width: Float, height: Float): Int
        fun GdipDrawArc(graphics: Pointer, pen: Pointer, x: Float, y: Float, width: Float, height: Float, from: Float, sweep: Float): Int
        fun GdipFillPie(graphics: Pointer, brush: Pointer, x: Float, y: Float, width: Float, height: Float, from: Float, sweep: Float): Int
        fun GdipDrawImageRectI(graphics: Pointer, image: Pointer, x: Int, y: Int, width: Int, height: Int): Int
        fun GdipDrawImageRectRectI(
            graphics: Pointer, image: Pointer, x: Int, y: Int, width: Int, height: Int,
            fromX: Int, fromY: Int, fromWidth: Int, fromHeight: Int, unit: Int, attributes: Pointer?, abort: Pointer?, data: Pointer?,
        ): Int
        fun GdipCreateImageAttributes(attributes: PointerByReference): Int
        fun GdipSetImageAttributesColorMatrix(attributes: Pointer, type: Int, enabled: Int, matrix: FloatArray, grey: Pointer?, flags: Int): Int
        fun GdipDisposeImageAttributes(attributes: Pointer): Int
    }

    companion object {
        private val user by lazy { Native.load("user32", User32::class.java) }
        private val gdi by lazy { Native.load("gdi32", Gdi32::class.java) }
        private val plus by lazy { Native.load("gdiplus", GdiPlus::class.java) }

        private const val WINDOW_CLASS = "JavaSplash"
        private const val COPY = 0x00CC0020 // SRCCOPY
        private const val AVERAGE = 4 // HALFTONE: each pixel is the average of those it replaces.
        private const val SOURCE_ALPHA = 0x01FF0000 // BLENDFUNCTION: AC_SRC_OVER, 0, opaque, AC_SRC_ALPHA.
        private const val WITH_ALPHA = 2 // ULW_ALPHA
        private const val PREMULTIPLIED = 0x000E200B // PixelFormat32bppPARGB
        private const val OPAQUE = 0x00022009 // PixelFormat32bppRGB
        private const val SMOOTH = 4 // SmoothingModeAntiAlias
        private const val HALF_PIXEL = 4 // PixelOffsetModeHalf: whole numbers are the edges of pixels.
        private const val SMOOTH_STRETCH = 7 // InterpolationModeHighQualityBicubic
        private const val IN_PIXELS = 2 // UnitPixel
        private const val ROUND = 2 // LineJoinRound, LineCapRound

        /** The window of the launcher's picture, or null when there is none. */
        fun open(): SplashCanvas? {
            var window: Pointer? = null
            val owner = IntByReference()
            val own = ProcessHandle.current().pid().toInt()
            do {
                window = user.FindWindowExA(null, window, WINDOW_CLASS, null) ?: return null
                user.GetWindowThreadProcessId(window, owner)
            } while (owner.value != own)
            val rect = IntArray(4)
            if (user.IsWindowVisible(window) == 0 || user.GetWindowRect(window, rect) == 0) return null
            val (left, top, right, _) = rect
            return SplashCanvas(window, left, top, right - left)
        }

        /** BITMAPINFOHEADER of a square of 32-bit pixels, its first line at the top. */
        private fun header(side: Int) = Memory(44).apply {
            clear()
            setInt(0, 40)
            setInt(4, side)
            setInt(8, -side)
            setShort(12, 1)
            setShort(14, 32)
        }
    }
}
