package dev.echodesktop.app.ui

import dev.echodesktop.app.AppContainer
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.core.downloads.DownloadBatch
import dev.echodesktop.core.playback.RepeatMode
import dev.echodesktop.platformwindows.ProtocolRegistration
import dev.echodesktop.platformwindows.ThumbButton
import dev.echodesktop.platformwindows.WindowsJumpList
import dev.echodesktop.platformwindows.WindowsPlatform
import dev.echodesktop.platformwindows.WindowsTaskbarProgress
import dev.echodesktop.platformwindows.WindowsThumbButtons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.awt.BasicStroke
import java.awt.Shape
import java.awt.Window
import java.awt.geom.Area
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D

/** What Echo adds to its Windows taskbar button: playback buttons under the preview, sources on a right click. */
object TaskbarControls {
    private val log = LoggerFactory.getLogger(TaskbarControls::class.java)

    private data class Look(val hasTrack: Boolean, val paused: Boolean, val liked: Boolean?, val repeat: RepeatMode)

    /** Keeps the buttons of [window] in step with the player, until cancelled. */
    suspend fun followPlayer(window: Window, container: AppContainer) {
        val player = container.player ?: return
        if (!WindowsPlatform.isWindows) return
        withContext(Dispatchers.Default) { Shapes } // Drawn there, not on the interface's thread.
        val controls = runCatching {
            WindowsThumbButtons(window) { index ->
                container.scope.launch {
                    when (index) {
                        0 -> player.previous()
                        1 -> player.togglePlay()
                        2 -> player.next()
                        3 -> player.toggleLike()
                        4 -> player.setRepeat(player.state.value.repeat.toggled())
                    }
                }
            }
        }.onFailure { log.debug("No taskbar buttons", it) }.getOrNull() ?: return
        controls.use {
            val paused = player.engineState.map { it.isPaused }.distinctUntilChanged()
            combine(player.state, paused) { state, isPaused -> Look(state.current != null, isPaused, state.liked, state.repeat) }
                .distinctUntilChanged()
                .collect { controls.show(buttons(it)) }
        }
    }

    private fun buttons(look: Look) = listOf(
        ThumbButton(tr("Previous"), Shapes.previous, look.hasTrack),
        if (look.paused) ThumbButton(tr("Play"), Shapes.play, look.hasTrack) else ThumbButton(tr("Pause"), Shapes.pause, look.hasTrack),
        ThumbButton(tr("Next"), Shapes.next, look.hasTrack),
        ThumbButton(tr("Like"), if (look.liked == true) Shapes.heart else Shapes.heartOutline, look.hasTrack && look.liked != null),
        ThumbButton(tr("Repeat"), when (look.repeat) {
            RepeatMode.Off -> Shapes.repeat
            RepeatMode.All -> Shapes.repeatAll
            RepeatMode.One -> Shapes.repeatOne
        }, look.hasTrack),
    )

    /** Keeps one shortcut per enabled music source in the jump list, until cancelled. */
    suspend fun followSources(container: AppContainer) {
        val launcher = ProtocolRegistration.launcher() ?: return
        container.extensions.music
            .map { all -> all.filter { it.isEnabled }.take(MAX_SOURCES).map { WindowsJumpList.Entry(it.name, "echotube://music/${it.id}") } }
            .distinctUntilChanged()
            .collect { entries -> withContext(Dispatchers.IO) { WindowsJumpList.set(launcher, entries) } }
    }

    /** Shows on the taskbar icon of [window] how far the downloads are, until cancelled. */
    suspend fun followDownloads(window: Window, container: AppContainer) {
        if (!WindowsPlatform.isWindows) return
        val batch = DownloadBatch()
        container.downloads.tasks
            .map { tasks -> batch.look(tasks); batch.progress(tasks)?.let { (it * 100).toInt() } }
            .distinctUntilChanged()
            .conflate()
            .collect { percent ->
                withContext(Dispatchers.IO) {
                    WindowsTaskbarProgress.show(window, percent?.div(100f)).onFailure { log.debug("No progress on the taskbar", it) }
                }
                delay(PROGRESS_EVERY_MS)
            }
    }

    private const val PROGRESS_EVERY_MS = 500L
    private const val MAX_SOURCES = 10

    /** Drawn in a 24 x 24 square. Built once: a button is only sent again when its shape changes. */
    private object Shapes {
        val play: Shape = polygon(7.0, 4.0, 20.0, 12.0, 7.0, 20.0)
        val pause: Shape = union(Rectangle2D.Double(6.0, 4.5, 4.0, 15.0), Rectangle2D.Double(14.0, 4.5, 4.0, 15.0))
        val next: Shape = union(polygon(5.0, 5.0, 16.0, 12.0, 5.0, 19.0), Rectangle2D.Double(16.5, 5.0, 2.5, 14.0))
        val previous: Shape = union(polygon(19.0, 5.0, 8.0, 12.0, 19.0, 19.0), Rectangle2D.Double(5.0, 5.0, 2.5, 14.0))
        val heart: Shape = Path2D.Double().apply {
            moveTo(12.0, 20.5)
            curveTo(5.0, 15.0, 2.5, 12.0, 2.5, 8.5)
            curveTo(2.5, 3.0, 9.5, 2.0, 12.0, 7.0)
            curveTo(14.5, 2.0, 21.5, 3.0, 21.5, 8.5)
            curveTo(21.5, 12.0, 19.0, 15.0, 12.0, 20.5)
            closePath()
        }
        val heartOutline: Shape = BasicStroke(2f).createStrokedShape(heart)
        val repeat: Shape = union(
            BasicStroke(2f).createStrokedShape(RoundRectangle2D.Double(3.5, 6.5, 17.0, 11.0, 6.0, 6.0)),
            polygon(11.0, 2.5, 16.0, 6.5, 11.0, 10.5),
            polygon(13.0, 13.5, 8.0, 17.5, 13.0, 21.5),
        )
        val repeatAll: Shape = union(repeat, Ellipse2D.Double(10.0, 10.0, 4.0, 4.0))
        val repeatOne: Shape = union(repeat, Rectangle2D.Double(17.0, 14.0, 2.5, 9.0), polygon(17.5, 14.0, 14.5, 17.5, 17.5, 17.5))

        private fun polygon(vararg points: Double): Shape = Path2D.Double().apply {
            moveTo(points[0], points[1])
            for (i in 2 until points.size step 2) lineTo(points[i], points[i + 1])
            closePath()
        }

        private fun union(vararg parts: Shape): Shape = Area().apply { parts.forEach { add(Area(it)) } }
    }
}
