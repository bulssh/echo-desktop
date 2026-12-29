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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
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

    internal val triangle by lazy { Shapes3.sign("triangle") }
    private val note by lazy { Shapes3.sign("note") }

    /** The sign [t] of the way from the triangle to the note, around [centre]; [size] is the one of the whole icon. */
    internal fun signPoint(i: Int, t: Float, size: Float, centre: Offset): Offset {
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

    /** The still icon as one picture, for the window and the notification area. */
    fun picture(size: Int = 256): ImageBitmap = ImageBitmap(size, size).also { image ->
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(image), Size(size.toFloat(), size.toFloat())) {
            flower(FlowerColours.Echo, FlowerPose.Rest, FlowerShake.None, 0f)
        }
    }
}
