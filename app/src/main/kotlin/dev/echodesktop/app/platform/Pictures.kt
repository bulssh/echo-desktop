package dev.echodesktop.app.platform

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toComposeImageBitmap
import coil3.Bitmap
import coil3.PlatformContext
import dev.echodesktop.core.util.BoxBlur
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** A picture read in memory. */
typealias DecodedPicture = BufferedImage

/** Null when it is in no known format. */
fun decodePicture(bytes: ByteArray): DecodedPicture? = ImageIO.read(bytes.inputStream())

fun decodePicture(file: File): DecodedPicture? = ImageIO.read(file)

/** Centre square of [source] shrunk to [side] pixels, then box-blurred. */
fun blurredSquare(source: DecodedPicture, side: Int, radius: Int): BufferedImage {
    val edge = minOf(source.width, source.height)
    val small = BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB)
    small.createGraphics().apply {
        setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        val x = (source.width - edge) / 2
        val y = (source.height - edge) / 2
        drawImage(source, 0, 0, side, side, x, y, x + edge, y + edge, null)
        dispose()
    }
    val pixels = small.getRGB(0, 0, side, side, null, 0, side)
    small.setRGB(0, 0, side, side, BoxBlur.blur(pixels, side, side, radius), 0, side)
    return small
}

fun DecodedPicture.toImageBitmap(): ImageBitmap = toComposeImageBitmap()

/** The shapes of [source] in white, blurred: only the transparency differs from one pixel to the other. */
fun blurredShapes(source: ImageBitmap, radius: Int): ImageBitmap {
    val awt = source.toAwtImage()
    val w = awt.width
    val h = awt.height
    val pixels = awt.getRGB(0, 0, w, h, null, 0, w)
    // White everywhere, only the alpha differs: blurring all channels then blurs the alpha
    // alone, with no dark fringe from transparent (black) pixels.
    for (i in pixels.indices) pixels[i] = pixels[i] or 0x00FFFFFF
    val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
    out.setRGB(0, 0, w, h, BoxBlur.blur(pixels, w, h, radius), 0, w)
    return out.toComposeImageBitmap()
}

/** Writes [source] again as a JPEG no larger than [maxSide], without what else the file held. */
fun cleanJpeg(source: File, maxSide: Int): File {
    val image = ImageIO.read(source) ?: error("This file is not a readable image")
    val scale = minOf(1.0, maxSide.toDouble() / maxOf(image.width, image.height))
    val w = (image.width * scale).toInt().coerceAtLeast(1)
    val h = (image.height * scale).toInt().coerceAtLeast(1)
    val rgb = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
    val g = rgb.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
    g.color = java.awt.Color.BLACK
    g.fillRect(0, 0, w, h)
    g.drawImage(image, 0, 0, w, h, null)
    g.dispose()
    val out = File.createTempFile("echo-cover-", ".jpg").apply { deleteOnExit() }
    check(ImageIO.write(rgb, "jpg", out)) { "Cannot encode the image" }
    return out
}

// Pictures loaded by Coil.

val imageContext: PlatformContext get() = PlatformContext.INSTANCE

/** The picture with its pixels in memory, for [colorAt]. */
fun Bitmap.readable(): Bitmap = this

fun Bitmap.colorAt(x: Int, y: Int): Int = getColor(x, y)

/** One picture, or four in a square, as a JPEG of [size] pixels. */
fun mosaicJpeg(pictures: List<Bitmap>, size: Int): ByteArray {
    val surface = Surface.makeRasterN32Premul(size, size)
    val across = if (pictures.size < 4) 1 else 2
    val side = size.toFloat() / across
    pictures.take(across * across).forEachIndexed { i, bitmap ->
        val edge = minOf(bitmap.width, bitmap.height).toFloat()
        val from = Rect.makeXYWH((bitmap.width - edge) / 2, (bitmap.height - edge) / 2, edge, edge)
        surface.canvas.drawImageRect(Image.makeFromBitmap(bitmap), from, Rect.makeXYWH(i % across * side, i / across * side, side, side), SamplingMode.MITCHELL, null, true)
    }
    return checkNotNull(surface.makeImageSnapshot().encodeToData(EncodedImageFormat.JPEG, 90)) { "not encoded" }.bytes
}
