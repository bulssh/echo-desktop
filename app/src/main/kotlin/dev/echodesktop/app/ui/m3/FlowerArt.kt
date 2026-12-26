package dev.echodesktop.app.ui.m3

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import java.awt.RenderingHints
import java.awt.geom.GeneralPath
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO
import kotlin.math.min

/** The two flat colours of the logo. */
data class FlowerColours(val petals: Color, val sign: Color) {
    companion object {
        /** Echo's own blue, where the colours of the player do not reach: shortcuts, notification area, style cards. */
        val Echo = FlowerColours(Color(0xFF48A5FF), Color(0xFF002442))
    }
}

/**
 * Logo of the Material 3 look: a flat flower of six petals that holds a triangle, or a note while
 * music plays. [FlowerMotion] says how it moves.
 */
object FlowerArt {
    /** Drawn sizes of the taskbar icon. */
    val SIZES = listOf(16, 20, 24, 32, 40, 48, 64)

    private const val SMALL = 24
    private const val SMALL_ZOOM = 1.17f

    private val triangle by lazy { Shapes3.sign("triangle") }
    private val note by lazy { Shapes3.sign("note") }

    /** The sign [t] of the way from the triangle to the note, around [centre]; [size] is the one of the whole icon. */
    private fun signPoint(i: Int, t: Float, size: Float, centre: Offset): Offset {
        val p = triangle[i] + (note[i] - triangle[i]) * t
        return centre + Offset(p.x - 0.5f, p.y - 0.5f) * size
    }

    /** Outline of the triangle around [centre], without Compose's drawing (start-up picture). */
    internal fun trianglePoints(size: Float, centre: Offset): List<Offset> = triangle.indices.map { signPoint(it, 0f, size, centre) }

    /** The logo at rest. */
    @Composable
    fun Draw(modifier: Modifier, colours: FlowerColours, playing: Float) = Canvas(modifier) { flower(colours, FlowerPose.Rest, FlowerShake.None, playing) }

    /** One moment of the logo, waves included. */
    internal fun DrawScope.flower(colours: FlowerColours, pose: FlowerPose, shake: FlowerShake, playing: Float) {
        val s = min(size.width, size.height)
        val c = s / 2
        withTransform({
            translate(shake.shift * c, 0f)
            rotate(shake.degrees, Offset(center.x, center.y + c / 2))
        }) {
            for (wave in pose.waves) drawPath(wave.shape.path(center, c), colours.petals, style = Stroke(wave.width * c, join = StrokeJoin.Round))
            if (pose.radius > 0f) drawPath(Shapes3.Circle.towards(Shapes3.Flower, pose.opening).path(center, pose.radius * c, pose.degrees), colours.petals)
            if (pose.sign > 0f) drawPath(smoothPath(triangle.size) { signPoint(it, playing, s * pose.sign, center) }, colours.sign)
        }
    }

    /** One picture of the taskbar icon, drawn four times larger then reduced, for smooth edges. */
    fun frame(size: Int, playing: Float, colours: FlowerColours = FlowerColours.Echo): BufferedImage {
        val big = size * 4
        val img = BufferedImage(big, big, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        val centre = Offset(big / 2f, big / 2f)
        fun fill(points: List<Offset>, colour: Color) {
            g.color = java.awt.Color(colour.toArgb(), true)
            g.fill(GeneralPath().apply {
                points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
                closePath()
            })
        }
        // The smallest sizes have no pixel to lose around the flower, and need a larger sign.
        val small = size <= SMALL
        fill(Shapes3.Flower.points(centre, centre.x * if (small) 1f else FlowerPose.FULL), colours.petals)
        fill(triangle.indices.map { signPoint(it, playing, big * if (small) SMALL_ZOOM else 1f, centre) }, colours.sign)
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
            flower(FlowerColours.Echo, FlowerPose.Rest, FlowerShake.None, 0f)
        }
    }

    /** The still icon as a Windows icon file, for the shortcuts. */
    fun iconFile(): ByteArray {
        val pictures = (SIZES + 256).map { size -> size to ByteArrayOutputStream().also { ImageIO.write(frame(size, 0f), "png", it) }.toByteArray() }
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
    fun icons(): List<BufferedImage> = SIZES.map { frame(it, 0f) }
}
