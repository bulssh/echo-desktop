package dev.echodesktop.app.ui.m3

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import java.awt.RenderingHints
import java.awt.geom.GeneralPath
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO

// The logo as the pictures and the icon files that Windows asks for.

private const val SMALL = 24
private const val SMALL_ZOOM = 1.17f

/** One picture of the taskbar icon, drawn four times larger then reduced, for smooth edges. */
fun FlowerArt.frame(size: Int, playing: Float, colours: FlowerColours = FlowerColours.Echo): BufferedImage {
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

/** A still icon as a Windows icon file, for the shortcuts; by default the logo in the blue of Echo. */
fun FlowerArt.iconFile(picture: (Int) -> BufferedImage = { frame(it, 0f) }): ByteArray {
    val pictures = (SIZES + 256).map { size -> size to ByteArrayOutputStream().also { ImageIO.write(picture(size), "png", it) }.toByteArray() }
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
fun FlowerArt.icons(): List<BufferedImage> = SIZES.map { frame(it, 0f) }
