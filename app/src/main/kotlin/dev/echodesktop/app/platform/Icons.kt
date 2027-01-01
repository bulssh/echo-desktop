package dev.echodesktop.app.platform

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import dev.echodesktop.app.AppContainer
import dev.echodesktop.app.ui.m3.FlowerArt
import dev.echodesktop.app.ui.m3.IconChoice
import dev.echodesktop.app.ui.m3.IconShade
import dev.echodesktop.app.ui.m3.TaskbarFlower
import dev.echodesktop.app.ui.m3.frame
import dev.echodesktop.core.settings.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect
import org.slf4j.LoggerFactory
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.Executors
import javax.imageio.ImageIO

/** What the window, the taskbar, the notification area and the shortcuts show in place of the icon of the look. */
internal sealed interface ChosenIcon {
    /** Name of its icon file: another one for each picture, as Windows keeps the picture of a file it already knows. */
    val file: String

    fun picture(size: Int): BufferedImage

    data class Shade(val shade: IconShade) : ChosenIcon {
        override val file get() = "$ICON_PREFIX${shade.key}.ico"
        override fun picture(size: Int) = FlowerArt.frame(size, 0f, shade.flower)
    }

    class Own(private val image: Image, id: String) : ChosenIcon {
        override val file = "$ICON_PREFIX${IconChoice.OWN}-$id.ico"
        val taskbar by lazy { FlowerArt.SIZES.map(::picture) }
        override fun picture(size: Int) = drawn(image, size)
    }

    companion object {
        const val ICON_PREFIX = "Echo-"
        private const val OWN_FILE = "icon-own.png"
        private const val OWN_SIDE = 256

        /** Corners of a picture that fills its square, as those of the icons of Windows. */
        private const val CORNER = 0.18f
        private val log = LoggerFactory.getLogger(ChosenIcon::class.java)
        private val SAVED = Regex("\"${IconChoice.KEY}\"\\s*:\\s*\"([a-z]+)\"")

        /** The shell takes its time to change the shortcuts: one change after the other, away from the interface. */
        private val shell = Executors.newSingleThreadExecutor { Thread(it, "icon").apply { isDaemon = true } }
        private val current = MutableStateFlow<ChosenIcon?>(null)

        /** Null for the icon of the look. */
        val state: StateFlow<ChosenIcon?> = current

        private fun ownFile(folder: File) = File(folder, OWN_FILE)

        private fun own(folder: File): Own? = runCatching {
            val bytes = ownFile(folder).takeIf { it.isFile }?.readBytes() ?: return null
            Own(Image.makeFromEncoded(bytes), "%08x".format(bytes.contentHashCode()))
        }.onFailure { log.warn("The icon of the user cannot be read", it) }.getOrNull()

        private fun named(key: String?, folder: File): ChosenIcon? = if (key == IconChoice.OWN) own(folder) else IconShade.of(key)?.let(::Shade)

        /** Reads the choice from the settings [file] itself: the window and its icon come before the settings are loaded. */
        fun peek(file: File) {
            current.value = runCatching { SAVED.find(file.readText())?.groupValues?.get(1) }.getOrNull().let { named(it, file.parentFile) }
        }

        fun choose(store: KeyValueStore, folder: File, key: String) {
            current.value = named(key, folder)
            store.putString(IconChoice.KEY, if (current.value == null) IconChoice.AUTO else key)
            val wanted = current.value
            shell.execute {
                // Passed by another choice meanwhile.
                if (wanted !== current.value) return@execute
                runCatching { TaskbarFlower.updateShortcuts(folder) }.onFailure { log.warn("The icon of the shortcuts was not updated", it) }
            }
        }

        /** Keeps the centre square of the picture [source], in any format, then uses it. */
        fun chooseOwn(store: KeyValueStore, folder: File, source: File) {
            require(source.length() in 1..MAX_BYTES) { "The image must be smaller than 15 MB" }
            val image = runCatching { Image.makeFromEncoded(source.readBytes()) }.getOrElse { error("This file is not a readable image") }
            val target = ownFile(folder)
            val fresh = File(folder, "$OWN_FILE.new")
            check(ImageIO.write(drawn(image, OWN_SIDE, rounded = true), "png", fresh)) { "Cannot encode the image" }
            java.nio.file.Files.move(fresh.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            choose(store, folder, IconChoice.OWN)
        }

        fun ownPicture(folder: File): BufferedImage? = own(folder)?.picture(OWN_SIDE)

        private const val MAX_BYTES = 15L * 1024 * 1024

        private fun drawn(image: Image, side: Int, rounded: Boolean = false): BufferedImage {
            val edge = minOf(image.width, image.height).toFloat()
            val from = Rect.makeXYWH((image.width - edge) / 2, (image.height - edge) / 2, edge, edge)
            val whole = Rect.makeWH(side.toFloat(), side.toFloat())
            val bitmap = Bitmap().apply { allocPixels(ImageInfo.makeN32(side, side, ColorAlphaType.PREMUL)) }
            val canvas = Canvas(bitmap)
            // A logo with a transparent background has a shape of its own.
            if (rounded && image.imageInfo.colorAlphaType == ColorAlphaType.OPAQUE) canvas.clipRRect(RRect.makeXYWH(0f, 0f, whole.width, whole.height, side * CORNER), true)
            canvas.drawImageRect(image, from, whole, FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), null, true)
            val out = BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB)
            for (y in 0 until side) for (x in 0 until side) out.setRGB(x, y, bitmap.getColor(x, y))
            return out
        }
    }
}

// For the settings, which are the same on a phone.

/** The pictures that can become the icon. */
val ICON_FORMATS = setOf("png", "jpg", "jpeg", "webp", "bmp", "gif", "ico")

fun iconChoice(container: AppContainer): String = when (val icon = ChosenIcon.state.value) {
    null -> IconChoice.AUTO
    is ChosenIcon.Shade -> icon.shade.key
    is ChosenIcon.Own -> IconChoice.OWN
}

fun chooseIcon(container: AppContainer, key: String) = ChosenIcon.choose(container.settings.app, container.paths.settings, key)

fun chooseOwnIcon(container: AppContainer, source: File) = ChosenIcon.chooseOwn(container.settings.app, container.paths.settings, source)

/** The last picture given by the user, in use or not. */
fun ownIcon(container: AppContainer): ImageBitmap? = ChosenIcon.ownPicture(container.paths.settings)?.toComposeImageBitmap()

val canUseOwnIcon: Boolean get() = true
