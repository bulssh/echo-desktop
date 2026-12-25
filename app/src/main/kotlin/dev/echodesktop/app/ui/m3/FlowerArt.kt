package dev.echodesktop.app.ui.m3

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import dev.echodesktop.app.ui.components.DECOR_FRAME_MS
import dev.echodesktop.app.ui.components.LocalUiActive
import dev.echodesktop.app.ui.components.VinylSpin
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.geom.GeneralPath
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Icon of the Material 3 look: a flower of six petals in three flat blues, lighter towards the
 * centre. The petals turn while music plays and the triangle becomes a note, which stays upright.
 */
object FlowerArt {
    /** Drawn sizes of the taskbar icon. */
    val SIZES = listOf(16, 20, 24, 32, 40, 48, 64)

    /** Turning by this angle gives the same flower. */
    const val PERIOD = 60f

    /** Speed of the petals next to the vinyl of the other look. */
    const val SPEED = 0.2f
    private const val PETAL_AT = 0.51f
    private const val PETAL = 0.43f
    private const val HEART = 0.52f
    private const val TILT = -75f

    /** Colour and size of each layer, from the back. */
    private val layers = listOf(0xFF1677FF to 1.03f, 0xFF69BBFF to 0.82f, 0xFFDCF3FF to 0.63f)
    private const val SIGN = 0xFF00275C
    private val triangle by lazy { Shapes3.sign("triangle") }
    private val note by lazy { Shapes3.sign("note") }

    /** The sign [t] of the way from the triangle to the note, for an icon of this [size]. */
    private fun signPoint(i: Int, t: Float, size: Float, zoom: Float): Offset {
        val p = triangle[i] + (note[i] - triangle[i]) * t
        return Offset(0.5f + (p.x - 0.5f) * zoom, 0.5f + (p.y - 0.5f) * zoom) * size
    }

    @Composable
    fun Draw(modifier: Modifier, angle: Float, playing: Float) = Canvas(modifier) { flower(angle, playing) }

    private fun DrawScope.flower(angle: Float, playing: Float) {
        val s = min(size.width, size.height)
        val c = s / 2
        for ((colour, scale) in layers) {
            val r = c * scale
            drawCircle(Color(colour), HEART * r, Offset(c, c))
            for (k in 0 until 6) {
                val a = Math.toRadians((TILT + angle + 60 * k).toDouble())
                drawCircle(Color(colour), PETAL * r, Offset(c + (PETAL_AT * r * cos(a)).toFloat(), c + (PETAL_AT * r * sin(a)).toFloat()))
            }
        }
        drawPath(smoothPath(triangle.size) { signPoint(it, playing, s, 1f) }, Color(SIGN))
    }

    /** One picture of the taskbar icon, drawn four times larger then reduced, for smooth edges. */
    fun frame(size: Int, angle: Float, playing: Float): BufferedImage {
        val big = size * 4
        val img = BufferedImage(big, big, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        val c = big / 2.0
        fun disc(x: Double, y: Double, r: Double) = g.fill(Ellipse2D.Double(x - r, y - r, 2 * r, 2 * r))
        for ((colour, scale) in layers) {
            g.color = java.awt.Color(colour.toInt(), true)
            // At the smallest sizes the light heart is larger, or the sign would not show.
            val r = c * if (size <= 24 && scale < 0.7f) scale * 1.12 else scale.toDouble()
            disc(c, c, HEART * r)
            for (k in 0 until 6) {
                val a = Math.toRadians((TILT + angle + 60 * k).toDouble())
                disc(c + PETAL_AT * r * cos(a), c + PETAL_AT * r * sin(a), PETAL * r)
            }
        }
        g.color = java.awt.Color(SIGN.toInt(), true)
        val zoom = if (size <= 24) 1.15f else 1f
        val sign = GeneralPath()
        triangle.indices.forEach { i ->
            val p = signPoint(i, playing, big.toFloat(), zoom)
            if (i == 0) sign.moveTo(p.x, p.y) else sign.lineTo(p.x, p.y)
        }
        sign.closePath()
        g.fill(sign)
        g.dispose()
        return halved(halved(img))
    }

    private fun halved(src: BufferedImage): BufferedImage {
        val to = src.width / 2
        val out = BufferedImage(to, to, BufferedImage.TYPE_INT_ARGB)
        val g = out.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.drawImage(src, 0, 0, to, to, null)
        g.dispose()
        return out
    }

    /** The still icon as one picture, for the window and the notification area. */
    fun picture(size: Int = 256): ImageBitmap = ImageBitmap(size, size).also { image ->
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(image), Size(size.toFloat(), size.toFloat())) {
            flower(0f, 0f)
        }
    }

    /** The still icon as a Windows icon file, for the shortcuts. */
    fun iconFile(): ByteArray {
        val pictures = (SIZES + 256).map { size -> size to ByteArrayOutputStream().also { ImageIO.write(frame(size, 0f, 0f), "png", it) }.toByteArray() }
        val out = ByteBuffer.allocate(ICO_HEADER + pictures.sumOf { ICO_ENTRY + it.second.size }).order(ByteOrder.LITTLE_ENDIAN)
        out.putShort(0).putShort(1).putShort(pictures.size.toShort())
        var at = ICO_HEADER + ICO_ENTRY * pictures.size
        for ((size, png) in pictures) {
            // 256 is written as 0; then no palette, one plane, 32 bits.
            out.put(size.toByte()).put(size.toByte()).putShort(0).putShort(1).putShort(32).putInt(png.size).putInt(at)
            at += png.size
        }
        pictures.forEach { out.put(it.second) }
        return out.array()
    }

    private const val ICO_HEADER = 6
    private const val ICO_ENTRY = 16

    /** The still icon in the sizes Windows asks for. */
    fun icons(): List<BufferedImage> = SIZES.map { frame(it, 0f, 0f) }
}

/** The logo inside the window: petals that turn and triangle that becomes a note while music plays. */
@Composable
fun FlowerMark(modifier: Modifier = Modifier, playing: Boolean) {
    var angle by remember { mutableFloatStateOf(VinylSpin.angleAt() * FlowerArt.SPEED) }
    val active = LocalUiActive.current && !dev.echodesktop.app.energy.EnergySaver.active
    LaunchedEffect(playing, active) {
        while (playing && active) {
            kotlinx.coroutines.delay(DECOR_FRAME_MS)
            angle = VinylSpin.turned() * FlowerArt.SPEED % FlowerArt.PERIOD
        }
    }
    val sign by animateFloatAsState(if (playing) 1f else 0f, spring(0.8f, Spring.StiffnessMediumLow))
    FlowerArt.Draw(modifier, angle, sign)
}
