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
import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.RenderingHints
import java.awt.geom.Arc2D
import java.awt.geom.Ellipse2D
import java.awt.image.BufferedImage

/**
 * The vinyl logo, shared by the sidebar mark and the animated taskbar icon. Same geometry as
 * tools/vinyl_icon.py (static icon files). Radii are fractions of the half size.
 */
object VinylArt {
    /** 33⅓ rpm: one turn in 1.8 s. */
    const val DEGREES_PER_SECOND = 200f
    private const val DISC = 0.96f
    private const val LABEL = 0.34f
    /** Largest size, in pixels, drawn with [drawSmall]. */
    private const val SMALL = 64
    private const val HOLE = 0.07f
    private const val ACCENT_ARC = 0.25f
    private val grooves = generateSequence(0.42f) { it + 0.06f }.takeWhile { it < 0.91f }.toList()

    private val disc = java.awt.Color(14, 15, 17)
    private val rim = java.awt.Color(74, 78, 87)
    private val groove = java.awt.Color(36, 38, 43)
    private val label = java.awt.Color(20, 21, 24)
    private val labelRim = java.awt.Color(66, 70, 78)
    private val smallRim = java.awt.Color(176, 184, 198)
    private val smallSheen = java.awt.Color(70, 74, 82)
    private val hole = java.awt.Color(241, 242, 244)

    /**
     * One frame of the icon at [size] px, turned by [angle] degrees. It is drawn at four times the
     * size with anti-aliasing, then halved twice with bilinear filtering: thin grooves stay smooth
     * at 16–48 px instead of turning into jagged pixels.
     */
    fun frame(size: Int, angle: Float, accent: Int = 0xFFA7CBFF.toInt()): BufferedImage {
        val colour = java.awt.Color(accent, true)
        var img = if (size <= SMALL) drawSmall(size * 4, angle, colour) else draw(size * 4, angle, colour)
        while (img.width > size) img = halve(img, maxOf(size, img.width / 2))
        return img
    }

    private fun draw(px: Int, angle: Float, accent: java.awt.Color): BufferedImage {
        val img = BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        val c = px / 2.0
        fun ring(r: Float) = Ellipse2D.Double(c - r * c, c - r * c, 2 * r * c, 2 * r * c)
        g.rotate(Math.toRadians(angle.toDouble()), c, c)
        g.color = disc; g.fill(ring(DISC))
        g.color = rim; g.stroke = BasicStroke((0.03 * c).toFloat()); g.draw(ring(DISC))
        g.color = groove; g.stroke = BasicStroke((0.012 * c).toFloat())
        grooves.forEach { g.draw(ring(it)) }
        // A light sheen on one side of the grooves shows the rotation.
        g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.16f)
        g.color = java.awt.Color(200, 210, 225)
        g.fill(Arc2D.Double(c - 0.93 * c, c - 0.93 * c, 1.86 * c, 1.86 * c, 25.0, 35.0, Arc2D.PIE))
        g.composite = AlphaComposite.SrcOver
        g.color = label; g.fill(ring(LABEL))
        g.color = labelRim; g.stroke = BasicStroke((0.02 * c).toFloat()); g.draw(ring(LABEL))
        g.color = accent
        g.stroke = BasicStroke((0.05 * c).toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        val a = ACCENT_ARC * c
        g.draw(Arc2D.Double(c - a, c - a, 2 * a, 2 * a, 70.0, 90.0, Arc2D.OPEN))
        g.color = hole; g.fill(ring(HOLE))
        g.dispose()
        return img
    }

    /** On a black title bar the disc itself disappears: a light rim and a filled label are left to see. */
    private fun drawSmall(px: Int, angle: Float, accent: java.awt.Color): BufferedImage {
        val img = BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        val c = px / 2.0
        fun fill(r: Double, colour: java.awt.Color) { g.color = colour; g.fill(Ellipse2D.Double(c - r * c, c - r * c, 2 * r * c, 2 * r * c)) }
        g.rotate(Math.toRadians(angle.toDouble()), c, c)
        fill(0.98, smallRim)
        fill(0.86, disc)
        g.color = smallSheen
        for (start in listOf(25.0, 205.0)) g.fill(Arc2D.Double(c - 0.86 * c, c - 0.86 * c, 1.72 * c, 1.72 * c, start, 35.0, Arc2D.PIE))
        fill(0.42, accent)
        fill(0.12, disc)
        g.dispose()
        return img
    }

    private fun halve(src: BufferedImage, to: Int): BufferedImage {
        val out = BufferedImage(to, to, BufferedImage.TYPE_INT_ARGB)
        val g = out.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.drawImage(src, 0, 0, to, to, null)
        g.dispose()
        return out
    }

    /** The still icon in the sizes Windows asks for. */
    fun icons(): List<BufferedImage> = SIZES.map { frame(it, 0f) }

    val SIZES = listOf(16, 20, 24, 32, 40, 48, 64)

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
    if (dev.echodesktop.app.ui.m3.Look.material3) return dev.echodesktop.app.ui.m3.FlowerMark(modifier, spinning)
    var angle by remember { mutableFloatStateOf(VinylSpin.angleAt()) }
    // Stopped in energy saver mode, as when the window is minimized or in the tray.
    val active = LocalUiActive.current && !dev.echodesktop.app.energy.EnergySaver.active
    // 30 fps, not every display frame: each frame repaints the whole window (costly on 120/144 Hz
    // screens and on battery). Stopped while the window is minimized or in the tray.
    LaunchedEffect(spinning, active) {
        angle = VinylSpin.angleAt()
        while (spinning && active) {
            kotlinx.coroutines.delay(DECOR_FRAME_MS)
            angle = VinylSpin.angleAt()
        }
    }
    VinylArt.Draw(modifier, angle, accent)
}
