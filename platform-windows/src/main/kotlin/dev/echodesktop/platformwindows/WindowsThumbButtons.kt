package dev.echodesktop.platformwindows

import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import org.slf4j.LoggerFactory
import java.awt.Color
import java.awt.RenderingHints
import java.awt.Shape
import java.awt.Window
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

/** A button under the window preview of the taskbar. [shape] is drawn in a 24 x 24 square. */
data class ThumbButton(val tip: String, val shape: Shape, val enabled: Boolean = true)

/**
 * Buttons under the taskbar preview of [window] (`ITaskbarList3`). Their number is fixed by the
 * first [show]; Windows forgets them when the window is hidden, so they are added again each time
 * the taskbar button comes back.
 */
class WindowsThumbButtons(window: Window, private val onClick: (Int) -> Unit) : AutoCloseable {
    @Suppress("FunctionName")
    private interface User32 : StdCallLibrary {
        fun SetWindowLongPtr(window: Pointer, index: Int, value: Pointer): Pointer?
        fun SetWindowLongPtr(window: Pointer, index: Int, value: WindowProc): Pointer?
        fun GetWindowLongPtr(window: Pointer, index: Int): Pointer?
        fun CallWindowProc(previous: Pointer, window: Pointer, message: Int, w: Pointer?, l: Pointer?): Pointer?
        fun RegisterWindowMessage(name: String): Int
        fun CreateIconFromResourceEx(bytes: ByteArray, size: Int, icon: Boolean, version: Int, width: Int, height: Int, flags: Int): Pointer?
        fun DestroyIcon(icon: Pointer): Boolean
    }

    private fun interface WindowProc : StdCallLibrary.StdCallCallback {
        fun callback(window: Pointer, message: Int, w: Pointer?, l: Pointer?): Pointer?
    }

    private val user32 = Native.load("user32", User32::class.java, W32APIOptions.UNICODE_OPTIONS)
    private val handle: Pointer = checkNotNull(Native.getWindowPointer(window)) { "No window handle" }
    private val buttonCreated = user32.RegisterWindowMessage("TaskbarButtonCreated")

    // One at a time and in order; the thread goes away when there is nothing to do.
    private val worker = ThreadPoolExecutor(1, 1, 5, TimeUnit.SECONDS, LinkedBlockingQueue()) { Thread(it, "thumb-buttons").apply { isDaemon = true } }
        .apply { allowCoreThreadTimeOut(true) }

    @Volatile private var buttons: List<ThumbButton> = emptyList()
    private var added = false

    private val previous: Pointer = checkNotNull(user32.GetWindowLongPtr(handle, WINDOW_PROC)) { "No window procedure" }

    // Kept in a field: Windows calls it as long as the window lives.
    private val proc = WindowProc { target, message, w, l ->
        val command = Pointer.nativeValue(w).toInt()
        if (message == WM_COMMAND && command ushr 16 == CLICKED) {
            onClick((command and 0xFFFF) - FIRST_ID)
            // Never passed on: Java takes every command for one of its menu items and reads memory that is not there.
            null
        } else {
            if (message == buttonCreated) submit { added = false; apply() }
            user32.CallWindowProc(previous, target, message, w, l)
        }
    }

    init {
        checkNotNull(user32.SetWindowLongPtr(handle, WINDOW_PROC, proc)) { "Cannot follow the window" }
    }

    fun show(buttons: List<ThumbButton>) {
        if (buttons == this.buttons) return
        this.buttons = buttons
        submit { apply() }
    }

    private fun submit(task: () -> Unit) {
        worker.execute { runCatching(task).onFailure { log.debug("Taskbar buttons unavailable", it) } }
    }

    private fun apply() {
        val shown = buttons.ifEmpty { return }
        val colour = if (lightTaskbar()) Color(0x20, 0x20, 0x20) else Color.WHITE
        val icons = shown.map { icon(it.shape, colour) }
        try {
            ShellCom.run {
                ShellCom.create(TASKBAR_CLASS, TASKBAR).use { taskbar ->
                    taskbar.call(INITIALIZE)
                    taskbar.call(if (added) UPDATE_BUTTONS else ADD_BUTTONS, handle, shown.size, describe(shown, icons))
                }
            }.getOrThrow()
            added = true
        } finally {
            // The taskbar keeps its own copy.
            icons.forEach { icon -> icon?.let(user32::DestroyIcon) }
        }
    }

    private fun icon(shape: Shape, colour: Color): Pointer? {
        val png = png(shape, colour)
        return user32.CreateIconFromResourceEx(png, png.size, true, ICON_VERSION, ICON_SIZE, ICON_SIZE, 0)
    }

    override fun close() {
        worker.shutdown()
        user32.SetWindowLongPtr(handle, WINDOW_PROC, previous)
    }

    internal companion object {
        private val log = LoggerFactory.getLogger(WindowsThumbButtons::class.java)
        private const val WINDOW_PROC = -4
        const val WM_COMMAND = 0x111
        const val CLICKED = 0x1800
        const val FIRST_ID = 0x4500
        private const val ICON_VERSION = 0x30000
        private const val ICON_SIZE = 32
        private const val TASKBAR_CLASS = "{56FDF344-FD6D-11D0-958A-006097C9A090}"
        private const val TASKBAR = "{EA1AFB91-9E28-4B86-90E9-9E9F8A5EEFAF}"
        private const val INITIALIZE = 3
        private const val ADD_BUTTONS = 15
        private const val UPDATE_BUTTONS = 16

        // THUMBBUTTON on 64-bit Windows.
        const val STRUCT_SIZE = 552L
        const val ICON_AT = 16L
        const val TIP_AT = 24L
        const val FLAGS_AT = 544L
        private const val TIP_LENGTH = 259
        private const val ICON_TIP_FLAGS = 0x2 or 0x4 or 0x8
        private const val DISABLED = 0x1

        fun describe(buttons: List<ThumbButton>, icons: List<Pointer?>): Memory = Memory(STRUCT_SIZE * buttons.size).apply {
            clear()
            buttons.forEachIndexed { i, button ->
                val at = i * STRUCT_SIZE
                setInt(at, ICON_TIP_FLAGS)
                setInt(at + 4, FIRST_ID + i)
                setPointer(at + ICON_AT, icons[i])
                setWideString(at + TIP_AT, button.tip.take(TIP_LENGTH))
                setInt(at + FLAGS_AT, if (button.enabled) 0 else DISABLED)
            }
        }

        fun png(shape: Shape, colour: Color): ByteArray {
            val image = BufferedImage(ICON_SIZE, ICON_SIZE, BufferedImage.TYPE_INT_ARGB)
            image.createGraphics().run {
                setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                scale(ICON_SIZE / 24.0, ICON_SIZE / 24.0)
                color = colour
                fill(shape)
                dispose()
            }
            return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
        }

        private fun lightTaskbar(): Boolean = runCatching {
            Advapi32Util.registryGetIntValue(
                WinReg.HKEY_CURRENT_USER, "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", "SystemUsesLightTheme",
            ) == 1
        }.getOrDefault(false)
    }
}
