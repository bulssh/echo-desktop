package dev.echodesktop.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate

/**
 * The vinyl logo, shared by the sidebar mark and the animated taskbar icon. Same geometry as
 * tools/vinyl_icon.py (static icon files). Radii are fractions of the half size.
 */
object VinylArt {
    /** 33⅓ rpm: one turn in 1.8 s. */
    const val DEGREES_PER_SECOND = 200f
    internal const val DISC = 0.96f
    internal const val LABEL = 0.34f
    internal const val HOLE = 0.07f
    internal const val ACCENT_ARC = 0.25f
    internal val grooves = generateSequence(0.42f) { it + 0.06f }.takeWhile { it < 0.91f }.toList()

    /** Compose version, for the sidebar. */
    @Composable
    fun Draw(modifier: Modifier, angle: Float, accent: Color) {
        Canvas(modifier) {
            val c = size.minDimension / 2
            val centre = Offset(size.width / 2, size.height / 2)
            rotate(angle, centre) {
                drawCircle(Color(0xFF0E0F11), DISC * c, centre)
                drawCircle(Color(0xFF737985), DISC * c, centre, style = Stroke(0.05f * c))
                grooves.forEach { drawCircle(Color(0xFF2A2C31), it * c, centre, style = Stroke(maxOf(0.5f, 0.012f * c))) }
                drawArc(
                    Color(0xFFC8D2E1).copy(alpha = 0.16f), -60f, 35f, useCenter = true,
                    topLeft = Offset(centre.x - 0.93f * c, centre.y - 0.93f * c), size = Size(1.86f * c, 1.86f * c),
                )
                drawCircle(Color(0xFF141518), LABEL * c, centre)
                drawCircle(Color(0xFF42464E), LABEL * c, centre, style = Stroke(0.02f * c))
                val a = ACCENT_ARC * c
                drawArc(
                    accent, -160f, 90f, useCenter = false, topLeft = Offset(centre.x - a, centre.y - a), size = Size(2 * a, 2 * a),
                    style = Stroke(0.05f * c, cap = StrokeCap.Round),
                )
                drawCircle(Color(0xFFF1F2F4), HOLE * c, centre)
            }
        }
    }
}

/**
 * Shared turning angle, a function of time: the sidebar mark (every frame) and the taskbar icon
 * (a few times per second, also while the window is minimised) always show the same position.
 */
object VinylSpin {
    private var base = 0f
    private var since: Long? = null

    @Synchronized
    fun setPlaying(playing: Boolean, now: Long = System.nanoTime()) {
        if (playing && since == null) {
            since = now
        } else if (!playing && since != null) {
            base = turned(now)
            since = null
        }
    }

    fun angleAt(now: Long = System.nanoTime()): Float = turned(now) % 360f

    /** Degrees turned since Echo started. */
    @Synchronized
    fun turned(now: Long = System.nanoTime()): Float = base + (since?.let { (now - it) / 1e9f * VinylArt.DEGREES_PER_SECOND } ?: 0f)
}

/** Sidebar logo: a vinyl that turns at 33⅓ rpm while music plays and stops where it is on pause. */
@Composable
fun VinylMark(modifier: Modifier = Modifier, spinning: Boolean, accent: Color = dev.echodesktop.app.ui.LocalAccent.current) {
    var angle by remember { mutableFloatStateOf(VinylSpin.angleAt()) }
    // Stopped in energy saver mode, as when the window is minimized or in the tray.
    val active = LocalUiActive.current && !dev.echodesktop.app.energy.EnergySaver.active
    // 30 fps, not every display frame: each frame repaints the whole window (costly on 120/144 Hz
    // screens and on battery). Stopped while the window is minimized or in the tray.
    LaunchedEffect(spinning, active) {
        angle = VinylSpin.angleAt()
        while (spinning && active) {
            nextBeat()
            angle = VinylSpin.angleAt()
        }
    }
    VinylArt.Draw(modifier, angle, accent)
}
