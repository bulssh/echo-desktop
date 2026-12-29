package dev.echodesktop.app.platform

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import coil3.PlatformContext
import dev.echodesktop.app.EchoApplication
import dev.echodesktop.core.util.BoxBlur
import java.io.ByteArrayOutputStream
import java.io.File

/** A picture read in memory. */
class DecodedPicture(val bitmap: Bitmap) {
    val width: Int get() = bitmap.width
    val height: Int get() = bitmap.height
    fun getRGB(x: Int, y: Int): Int = bitmap[x, y]
}

/** Larger pictures are read smaller: nothing on a phone shows them whole. */
private const val MAX_SIDE = 1600

private fun options(read: (BitmapFactory.Options) -> Unit): BitmapFactory.Options {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also(read)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE) sample *= 2
    return BitmapFactory.Options().apply { inSampleSize = sample }
}

fun decodePicture(bytes: ByteArray): DecodedPicture? =
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, it) })?.let(::DecodedPicture)

fun decodePicture(file: File): DecodedPicture? = BitmapFactory.decodeFile(file.path, options { BitmapFactory.decodeFile(file.path, it) })?.let(::DecodedPicture)

private val smooth get() = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

private fun centreSquare(source: Bitmap): Rect {
    val edge = minOf(source.width, source.height)
    val x = (source.width - edge) / 2
    val y = (source.height - edge) / 2
    return Rect(x, y, x + edge, y + edge)
}

private fun blur(source: Bitmap, radius: Int): Bitmap {
    val w = source.width
    val h = source.height
    val pixels = IntArray(w * h).also { source.getPixels(it, 0, w, 0, 0, w, h) }
    return createBitmap(w, h).apply { setPixels(BoxBlur.blur(pixels, w, h, radius), 0, w, 0, 0, w, h) }
}

fun blurredSquare(source: DecodedPicture, side: Int, radius: Int): DecodedPicture {
    // Halved down to the size wanted, as each step only mixes the pixels next to each other.
    var small = Bitmap.createBitmap(source.bitmap, centreSquare(source.bitmap).left, centreSquare(source.bitmap).top, minOf(source.width, source.height), minOf(source.width, source.height))
    while (small.width >= side * 2) small = Bitmap.createScaledBitmap(small, small.width / 2, small.width / 2, true)
    return DecodedPicture(blur(Bitmap.createScaledBitmap(small, side, side, true).readable(), radius))
}

fun DecodedPicture.toImageBitmap(): ImageBitmap = bitmap.asImageBitmap()

fun blurredShapes(source: ImageBitmap, radius: Int): ImageBitmap {
    val bitmap = source.asAndroidBitmap().readable()
    val w = bitmap.width
    val h = bitmap.height
    val pixels = IntArray(w * h).also { bitmap.getPixels(it, 0, w, 0, 0, w, h) }
    for (i in pixels.indices) pixels[i] = pixels[i] or 0x00FFFFFF
    return createBitmap(w, h).apply { setPixels(BoxBlur.blur(pixels, w, h, radius), 0, w, 0, 0, w, h) }.asImageBitmap()
}

fun cleanJpeg(source: File, maxSide: Int): File {
    val image = decodePicture(source)?.bitmap ?: error("This file is not a readable image")
    val scale = minOf(1.0, maxSide.toDouble() / maxOf(image.width, image.height))
    val out = createBitmap((image.width * scale).toInt().coerceAtLeast(1), (image.height * scale).toInt().coerceAtLeast(1))
    Canvas(out).apply {
        drawColor(Color.BLACK)
        drawBitmap(image, null, Rect(0, 0, out.width, out.height), smooth)
    }
    val file = File.createTempFile("echo-cover-", ".jpg", EchoApplication.instance.cacheDir)
    file.outputStream().use { check(out.compress(Bitmap.CompressFormat.JPEG, QUALITY, it)) { "Cannot encode the image" } }
    return file
}

private const val QUALITY = 90

val imageContext: PlatformContext get() = EchoApplication.instance

/** Pictures shown on screen are kept in the memory of the graphics chip, where they cannot be read. */
fun Bitmap.readable(): Bitmap = if (config == Bitmap.Config.HARDWARE || config == null) copy(Bitmap.Config.ARGB_8888, false) else this

fun Bitmap.colorAt(x: Int, y: Int): Int = this[x, y]

fun mosaicJpeg(pictures: List<Bitmap>, size: Int): ByteArray {
    val out = createBitmap(size, size)
    val canvas = Canvas(out)
    val across = if (pictures.size < 4) 1 else 2
    val side = size / across
    pictures.take(across * across).forEachIndexed { i, bitmap ->
        val x = i % across * side
        val y = i / across * side
        canvas.drawBitmap(bitmap.readable(), centreSquare(bitmap), Rect(x, y, x + side, y + side), smooth)
    }
    return ByteArrayOutputStream().also { check(out.compress(Bitmap.CompressFormat.JPEG, QUALITY, it)) { "not encoded" } }.toByteArray()
}
