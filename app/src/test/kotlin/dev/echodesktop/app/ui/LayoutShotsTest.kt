@file:Suppress("DEPRECATION")

package dev.echodesktop.app.ui

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import dev.echodesktop.app.AppContainer
import dev.echodesktop.core.AppPaths
import dev.echodesktop.core.security.KeyFileCipher
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import java.io.File
import java.nio.file.Files

/**
 * Renders the real interface at many window sizes (very narrow, very low, small, ultra-wide…)
 * and saves one picture per screen and size, to check the layout without a Windows PC.
 * Run with `./gradlew :app:test --tests '*LayoutShotsTest*' -Pecho.layoutShots=<folder>`;
 * skipped in the normal test run.
 */
@EnabledIfSystemProperty(named = "echo.layoutShots", matches = ".+")
class LayoutShotsTest {
    private val sizes = listOf(
        360 to 640, // very narrow
        480 to 360, // small
        640 to 420,
        800 to 560,
        1024 to 300, // very low
        1280 to 800, // default
        1920 to 1080,
        3440 to 1440, // ultra-wide
        700 to 1400, // portrait
    )

    private val screens = listOf(
        Screen.Home, Screen.Search, Screen.Library, Screen.Offline, Screen.Downloads,
        Screen.History, Screen.Extensions, Screen.Settings,
    )

    @Test
    fun renderEverySize() {
        val out = File(System.getProperty("echo.layoutShots")).apply { mkdirs() }
        val root = Files.createTempDirectory("echo-layout").toFile()
        val music = File(root, "music").apply { mkdirs() }
        val paths = AppPaths(File(root, "data"), music).create()
        val container = AppContainer(paths, KeyFileCipher(File(paths.settings, "data.key")))
        container.start()
        Thread.sleep(3_000)
        val navigator = Navigator()
        val actions = AppActions(container, navigator)
        val themeStore = ThemeStore(container.settings.app)
        val history = SearchHistory(container.settings.app)
        val failures = mutableListOf<String>()
        for ((w, h) in sizes) {
            for (screen in screens) {
                Snapshot.withMutableSnapshot { navigator.root(screen) }
                val name = "${w}x$h-${screen::class.simpleName ?: screen.toString()}"
                runCatching {
                    val scene = ImageComposeScene(w, h, Density(1f)) {
                        EchoTheme(themeStore.settings.value, true) { App(container, navigator, actions, themeStore, history) }
                    }
                    try {
                        val start = System.nanoTime()
                        var image: Image = scene.render(start)
                        repeat(FRAMES) {
                            Thread.sleep(FRAME_GAP_MS)
                            image = scene.render(System.nanoTime() - start)
                        }
                        File(out, "$name.jpg").writeBytes(encode(image))
                    } finally {
                        scene.close()
                    }
                }.onFailure { failures += "$name: $it" }
            }
        }
        // NowPlaying needs a track; the shell's own layout is what is checked here.
        container.close()
        check(failures.isEmpty()) { "Layout rendering failed:\n" + failures.joinToString("\n") }
    }

    /** JPEG, scaled down to at most [MAX_WIDTH] pixels wide (enough to judge a layout). */
    private fun encode(image: Image): ByteArray {
        val scale = minOf(1f, MAX_WIDTH.toFloat() / image.width)
        val shown = if (scale < 1f) {
            val surface = Surface.makeRasterN32Premul((image.width * scale).toInt(), (image.height * scale).toInt())
            surface.canvas.drawImageRect(image, Rect.makeWH(surface.width.toFloat(), surface.height.toFloat()))
            surface.makeImageSnapshot()
        } else image
        return requireNotNull(shown.encodeToData(EncodedImageFormat.JPEG, 72)).bytes
    }

    private companion object {
        const val FRAMES = 8
        const val FRAME_GAP_MS = 150L
        const val MAX_WIDTH = 1400
    }
}
