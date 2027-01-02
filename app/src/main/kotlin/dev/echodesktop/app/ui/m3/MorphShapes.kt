package dev.echodesktop.app.ui.m3

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Shapes of Material 3 Expressive, each given by the distance from its centre to its edge in the same
 * directions: any of them turns into any other by mixing the distances.
 */
class RoundShape internal constructor(private val radii: FloatArray) : Shape {
    /** [t] of the way to [other]; a spring may go a little past it. */
    fun towards(other: RoundShape, t: Float): RoundShape =
        if (t == 0f) this else if (t == 1f) other else RoundShape(FloatArray(radii.size) { radii[it] + (other.radii[it] - radii[it]) * t })

    /** The shape drawn at [scale], kept inside a circle of radius [limit]: a wave that has met only a part of the edge. */
    internal fun within(limit: Float, scale: Float): RoundShape = RoundShape(FloatArray(radii.size) { min(limit, radii[it] * scale) })

    /** Points of the outline of the shape of this [radius] around [centre], turned by [degrees]. */
    internal fun points(centre: Offset, radius: Float, degrees: Float = 0f): List<Offset> {
        val n = radii.size
        val start = -PI / 2 + degrees * PI / 180
        return List(n) { i ->
            val a = start + 2 * PI * i / n
            val r = radii[i] * radius
            Offset(centre.x + (r * cos(a)).toFloat(), centre.y + (r * sin(a)).toFloat())
        }
    }

    /** Outline of the shape of this [radius] around [centre], turned by [degrees]. */
    fun path(centre: Offset, radius: Float, degrees: Float = 0f): Path = points(centre, radius, degrees).let { p -> smoothPath(p.size) { p[it] } }

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(path(Offset(size.width / 2, size.height / 2), min(size.width, size.height) / 2))
}

/** Closed curve through the middles of the sides of a polygon: no corner is left to see. */
internal fun smoothPath(count: Int, point: (Int) -> Offset): Path = Path().apply {
    val first = (point(count - 1) + point(0)) / 2f
    moveTo(first.x, first.y)
    for (i in 0 until count) {
        val p = point(i)
        val middle = (p + point((i + 1) % count)) / 2f
        quadraticTo(p.x, p.y, middle.x, middle.y)
    }
    close()
}

object Shapes3 {
    private val lines: Map<String, List<String>> by lazy {
        Shapes3::class.java.getResourceAsStream("/material3/shapes.txt")!!.bufferedReader().useLines { all ->
            all.filter { it.isNotBlank() }.map { it.split(' ') }.associate { it.first() to it.drop(1) }
        }
    }

    private fun shape(name: String) = RoundShape(lines.getValue(name).map { it.toInt() / 1000f }.toFloatArray())

    val Cookie4 by lazy { shape("cookie4") }
    val Cookie6 by lazy { shape("cookie6") }
    val Cookie7 by lazy { shape("cookie7") }
    val Cookie9 by lazy { shape("cookie9") }
    val Cookie12 by lazy { shape("cookie12") }
    val Clover4 by lazy { shape("clover4") }
    val Sunny by lazy { shape("sunny") }
    val SoftBurst by lazy { shape("softburst") }
    val Square by lazy { shape("square") }
    val Circle by lazy { shape("circle") }

    /** The six petals of the logo. */
    val Flower by lazy { shape("flower") }

    /** Outline of a sign of the logo, in thousandths of its size. */
    internal fun sign(name: String): List<Offset> = lines.getValue(name).map { p ->
        val (x, y) = p.split(',')
        Offset(x.toInt() / 1000f, y.toInt() / 1000f)
    }
}
