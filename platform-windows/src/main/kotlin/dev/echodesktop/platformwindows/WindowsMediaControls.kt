package dev.echodesktop.platformwindows

import com.sun.jna.platform.win32.Guid.GUID
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.LongByReference
import dev.echodesktop.core.playback.RemoteCommand
import dev.echodesktop.core.playback.SystemMediaControls
import dev.echodesktop.core.playback.SystemMediaState
import org.slf4j.LoggerFactory
import java.io.File
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Windows media session (SystemMediaTransportControls): keyboard media keys, headset buttons,
 * volume overlay and lock screen. Windows sends the keys here even when Echo is in the background
 * or hidden, and gives them to another application when that one is playing instead.
 *
 * Every call runs on one thread, which owns the hidden window the session is attached to.
 */
class WindowsMediaControls(
    private val onCommand: (RemoteCommand) -> Unit,
    private val onSeek: (Long) -> Unit,
) : SystemMediaControls {
    private class Update(val state: SystemMediaState?)

    private val log = LoggerFactory.getLogger(WindowsMediaControls::class.java)
    private val pending = AtomicReference<Update?>()
    private val ready = CountDownLatch(1)

    /** Windows id of the session's thread; 0 while it is not running. */
    @Volatile private var threadId = 0

    // Kept in fields: Windows calls them for as long as the session exists.
    private val buttonHandler = EventHandler(BUTTON_HANDLER) { args -> guarded("button") { onButton(args) } }
    private val seekHandler = EventHandler(SEEK_HANDLER) { args ->
        guarded("seek") { onSeek(LongByReference().also { args.call(6, it) }.value / TICKS_PER_MS) }
    }

    private val thread = Thread(::run, "media-controls").apply { isDaemon = true; start() }

    override fun update(state: SystemMediaState?) {
        pending.set(Update(state))
        wake(WM_UPDATE)
    }

    override fun close() {
        // Waits for the thread to have a message queue, or the request to stop would be lost.
        ready.await(CLOSE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        wake(WinUser.WM_QUIT)
        thread.join(CLOSE_TIMEOUT_MS)
    }

    private fun wake(message: Int) {
        val id = threadId
        if (id != 0) User32.INSTANCE.PostThreadMessage(id, message, null, null)
    }

    private fun run() {
        try {
            WinRt.initialize()
            try { session() } finally { WinRt.uninitialize() }
        } catch (e: Throwable) {
            log.warn("Windows media controls unavailable: the keyboard media keys will not work", e)
        } finally {
            threadId = 0
            ready.countDown()
        }
    }

    private fun session() {
        val user32 = User32.INSTANCE
        val window = user32.CreateWindowEx(0, "Static", "Echo media controls", 0, 0, 0, 0, 0, null, null, null, null)
            ?: error("Cannot create the media controls window: ${Kernel32.INSTANCE.GetLastError()}")
        try {
            WinRt.factory("Windows.Media.SystemMediaTransportControls", INTEROP).use { interop ->
                interop.get(6, window, GUID(CONTROLS))
            }.use { controls ->
                controls.query(CONTROLS_2).use { controls2 ->
                    controls.call(32, buttonHandler.pointer, LongByReference())
                    controls2.call(13, seekHandler.pointer, LongByReference())
                    threadId = Kernel32.INSTANCE.GetCurrentThreadId()
                    ready.countDown()
                    log.info("Windows media controls ready")
                    val session = Session(controls, controls2)
                    val message = WinUser.MSG()
                    do {
                        user32.DispatchMessage(message)
                        pending.getAndSet(null)?.let { guarded("update") { session.show(it.state) } }
                    } while (user32.GetMessage(message, null, 0, 0) > 0)
                    controls.set(IS_ENABLED, false)
                }
            }
        } finally {
            user32.DestroyWindow(window)
        }
    }

    private fun onButton(args: ComObject) {
        val button = IntByReference().also { args.call(6, it) }.value
        val command = when (button) {
            0 -> RemoteCommand.Play
            1 -> RemoteCommand.Pause
            2 -> RemoteCommand.Stop
            6 -> RemoteCommand.Next
            7 -> RemoteCommand.Previous
            else -> return
        }
        log.debug("Media key: {}", command)
        onCommand(command)
    }

    /** A failure here must neither end the session nor reach Windows. */
    private inline fun guarded(what: String, block: () -> Unit) {
        try { block() } catch (e: Throwable) { log.warn("Media controls: {} failed", what, e) }
    }

    /** The session as Windows currently shows it. */
    private class Session(private val controls: ComObject, private val controls2: ComObject) {
        private val log = LoggerFactory.getLogger(WindowsMediaControls::class.java)
        private var shown: SystemMediaState? = null

        fun show(state: SystemMediaState?) {
            if (state == null) {
                controls.call(SET_STATUS, STATUS_CLOSED)
                controls.set(IS_ENABLED, false)
                shown = null
                return
            }
            if (shown == null) {
                controls.set(IS_ENABLED, true)
                // Next and previous stay on: at the ends of the queue the player restarts the track
                // or starts a radio by itself.
                BUTTONS.forEach { controls.set(it, true) }
            }
            controls.call(SET_STATUS, if (state.isPlaying) STATUS_PLAYING else STATUS_PAUSED)
            val before = shown
            if (before == null || before.title != state.title || before.artist != state.artist || before.cover != state.cover) {
                showTrack(state)
            }
            showPosition(state)
            shown = state
        }

        private fun showTrack(state: SystemMediaState) = controls.get(8).use { display ->
            display.call(16) // ClearAll
            display.call(7, TYPE_MUSIC)
            display.get(12).use { music ->
                WinRt.withString(state.title) { music.call(7, it) }
                WinRt.withString(state.artist.orEmpty()) { music.call(11, it) }
            }
            display.call(17) // The title is shown at once, the cover when it is available.
            val cover = state.cover ?: return@use
            try {
                thumbnail(cover)?.use { display.call(11, it.pointer); display.call(17) }
            } catch (e: IllegalStateException) {
                log.debug("No cover for the media controls", e)
            }
        }

        private fun thumbnail(cover: String): ComObject? {
            val scheme = cover.substringBefore(':').lowercase()
            if (scheme != "http" && scheme != "https" && scheme != "file") return null
            return WinRt.factory("Windows.Storage.Streams.RandomAccessStreamReference", STREAM_REFERENCES).use { references ->
                if (scheme == "file") {
                    storageFile(File(URI(cover)))?.use { references.get(6, it.pointer) }
                } else {
                    WinRt.factory("Windows.Foundation.Uri", URI_FACTORY).use { uris ->
                        WinRt.withString(cover) { uris.get(6, it) }.use { references.get(7, it.pointer) }
                    }
                }
            }
        }

        private fun storageFile(file: File): ComObject? {
            if (!file.isFile) return null
            return WinRt.factory("Windows.Storage.StorageFile", STORAGE_FILES).use { files ->
                WinRt.withString(file.absolutePath) { files.get(6, it) }.use { operation ->
                    operation.query(ASYNC_INFO).use { info ->
                        val status = IntByReference()
                        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
                        info.call(7, status)
                        while (status.value == ASYNC_STARTED && System.nanoTime() < deadline) {
                            Thread.sleep(5)
                            info.call(7, status)
                        }
                        if (status.value == ASYNC_COMPLETED) operation.get(8) else null
                    }
                }
            }
        }

        private fun showPosition(state: SystemMediaState) {
            WinRt.activate("Windows.Media.SystemMediaTransportControlsTimelineProperties").use { instance ->
                instance.query(TIMELINE).use { timeline ->
                    val end = (state.durationMs ?: 0L).coerceAtLeast(0) * TICKS_PER_MS
                    timeline.call(7, 0L)
                    timeline.call(9, end)
                    timeline.call(11, 0L)
                    timeline.call(13, end)
                    timeline.call(15, (state.positionMs * TICKS_PER_MS).coerceIn(0L, end))
                    controls2.call(12, timeline.pointer)
                }
            }
        }
    }

    /** Interface ids and method positions come from the Windows SDK (windows.media.idl). */
    private companion object {
        const val CLOSE_TIMEOUT_MS = 1_000L
        const val WM_UPDATE = 0x8000 // WM_APP
        const val TICKS_PER_MS = 10_000L

        const val INTEROP = "{DDB0472D-C911-4A1F-86D9-DC3D71A95F5A}"
        const val CONTROLS = "{99FA3FF4-1742-42A6-902E-087D41F965EC}"
        const val CONTROLS_2 = "{EA98D2F6-7F3C-4AF2-A586-72889808EFB1}"
        const val TIMELINE = "{5125316A-C3A2-475B-8507-93534DC88F15}"
        const val BUTTON_HANDLER = "{0557E996-7B23-5BAE-AA81-EA0D671143A4}"
        const val SEEK_HANDLER = "{44E34F15-BDC0-50A7-ACE4-39E91FB753F1}"
        const val STREAM_REFERENCES = "{857309DC-3FBF-4E7D-986F-EF3B1A07A964}"
        const val STORAGE_FILES = "{5984C710-DAF2-43C8-8BB4-A4D3EACFD03F}"
        const val URI_FACTORY = "{44A9796F-723E-4FDF-A218-033E75B0C084}"
        const val ASYNC_INFO = "{00000036-0000-0000-C000-000000000046}"

        // SystemMediaTransportControls property setters.
        const val SET_STATUS = 7
        const val IS_ENABLED = 11
        val BUTTONS = listOf(13, 15, 17, 25, 27) // play, stop, pause, previous, next

        const val STATUS_CLOSED = 0
        const val STATUS_PLAYING = 3
        const val STATUS_PAUSED = 4
        const val TYPE_MUSIC = 1
        const val ASYNC_STARTED = 0
        const val ASYNC_COMPLETED = 1
    }
}
