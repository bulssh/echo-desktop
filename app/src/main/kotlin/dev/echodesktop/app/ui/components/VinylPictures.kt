package dev.echodesktop.app.ui.components

import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.RenderingHints
import java.awt.geom.Arc2D
import java.awt.geom.Ellipse2D
import java.awt.image.BufferedImage

// The vinyl as the pictures that Windows asks for.

/** Largest size, in pixels, drawn with [drawSmall]. */
private const val SMALL = 64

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
fun VinylArt.frame(size: Int, angle: Float, accent: Int = 0xFFA7CBFF.toInt()): BufferedImage {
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
    g.color = disc; g.fill(ring(VinylArt.DISC))
    g.color = rim; g.stroke = BasicStroke((0.03 * c).toFloat()); g.draw(ring(VinylArt.DISC))
    g.color = groove; g.stroke = BasicStroke((0.012 * c).toFloat())
    VinylArt.grooves.forEach { g.draw(ring(it)) }
    // A light sheen on one side of the grooves shows the rotation.
    g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.16f)
    g.color = java.awt.Color(200, 210, 225)
    g.fill(Arc2D.Double(c - 0.93 * c, c - 0.93 * c, 1.86 * c, 1.86 * c, 25.0, 35.0, Arc2D.PIE))
    g.composite = AlphaComposite.SrcOver
    g.color = label; g.fill(ring(VinylArt.LABEL))
    g.color = labelRim; g.stroke = BasicStroke((0.02 * c).toFloat()); g.draw(ring(VinylArt.LABEL))
    g.color = accent
    g.stroke = BasicStroke((0.05 * c).toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    val a = VinylArt.ACCENT_ARC * c
    g.draw(Arc2D.Double(c - a, c - a, 2 * a, 2 * a, 70.0, 90.0, Arc2D.OPEN))
    g.color = hole; g.fill(ring(VinylArt.HOLE))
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
fun VinylArt.icons(): List<BufferedImage> = SIZES.map { frame(it, 0f) }

val VinylArt.SIZES get() = listOf(16, 20, 24, 32, 40, 48, 64)
