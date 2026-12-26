package dev.echodesktop.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import com.sun.jna.Pointer
import dev.echodesktop.app.ui.m3.FlowerArt
import dev.echodesktop.app.ui.m3.FlowerColours
import dev.echodesktop.app.ui.m3.FlowerMotion
import dev.echodesktop.app.ui.m3.FlowerPose
import dev.echodesktop.app.ui.m3.Shapes3
import org.slf4j.LoggerFactory
import java.util.concurrent.CompletableFuture
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The start-up picture: the logo comes to life on a pane of frosted glass over the desktop. The launcher
 * shows its point (splash.png, tools/splash.py) before Java has loaded anything; this takes over as
 * soon as Echo runs, and Java closes the picture when the window appears. Nothing waits for it: when
 * anything fails, the point just stays until then.
 */
internal object StartupSplash {
    /** Side of the launcher's picture; tools/splash.py draws it. */
    const val PICTURE = 288
    private const val LOGO = 144f
    private const val SWITCH = "echo.splash"

    /** Radius of its point. */
    const val POINT = LOGO / 2 * FlowerMotion.POINT_AT_BURST

    private const val CARD = 232f
    private const val CORNER = 44f
    private const val SHADOW_REACH = 20
    private const val SHADOW_DROP = 6f
    private const val SHADOW_STEP = 0x05000000
    private const val RIM = 0x38FFFFFF
    private const val FROST_S = 0.2f
    private const val FRAME_MS = 15L

    /** Whether the look is Material 3: read from the settings meanwhile. */
    val look = CompletableFuture<Boolean>()

    /** [SWITCH] set to false leaves the point as it is, to compare start-up times. */
    fun start() {
        if (System.getProperty(SWITCH) == "false") return
        thread(isDaemon = true, name = "splash") {
            runCatching { SplashCanvas.open()?.use(::play) }
                .onFailure { LoggerFactory.getLogger(StartupSplash::class.java).warn("Start-up picture not animated", it) }
        }
    }

    private fun play(canvas: SplashCanvas) {
        StartupTimer.step("start-up picture found", "splash_window")
        val scale = canvas.size / PICTURE.toFloat()
        val frosted = SplashGlass.frost(canvas.behind(SplashGlass.SIDE))
        val glass = canvas.layer { glass(canvas.size / 2f, scale, frosted) }
        StartupTimer.step("start-up picture ready", "splash_glass")
        val material3 = look.get()
        val start = System.nanoTime()
        var seconds = 0f
        while (show(canvas, glass, scale, seconds, material3)) {
            if (seconds == 0f) StartupTimer.step("start-up picture", "splash")
            Thread.sleep(FRAME_MS)
            seconds = (System.nanoTime() - start) / 1e9f
        }
    }

    private fun show(canvas: SplashCanvas, glass: Pointer, scale: Float, seconds: Float, material3: Boolean) =
        canvas.show(glass, min(1f, seconds / FROST_S)) {
            val centre = canvas.size / 2f
            if (material3) flower(centre, LOGO / 2 * scale, FlowerMotion.startUp(seconds)) else vinyl(centre, LOGO / 2 * scale, seconds)
        }

    private fun SplashCanvas.Brushes.glass(centre: Float, scale: Float, frosted: IntArray) {
        // A soft shadow: many faint squares, each a little smaller than the one before.
        for (reach in SHADOW_REACH downTo 1) {
            fill(card(centre, centre + SHADOW_DROP * scale, (CARD / 2 + reach) * scale, (CORNER + reach) * scale), SHADOW_STEP)
        }
        fillWithPicture(card(centre, centre, CARD / 2 * scale, CORNER * scale), frosted, SplashGlass.SIDE)
        line(card(centre, centre, (CARD / 2 - 0.5f) * scale, (CORNER - 0.5f) * scale), RIM, scale)
    }

    /** Outline of a square with round corners. */
    private fun card(x: Float, y: Float, half: Float, corner: Float): List<Offset> = List(4 * ARC) { i ->
        val quarter = i / ARC
        val a = (quarter + (i % ARC) / (ARC - 1f)) * PI.toFloat() / 2
        val right = if (quarter == 0 || quarter == 3) 1 else -1
        val low = if (quarter < 2) 1 else -1
        Offset(x + right * (half - corner) + corner * cos(a), y + low * (half - corner) + corner * sin(a))
    }

    private const val ARC = 24

    /** The same drawing as [FlowerArt], with the point still there at the start. */
    private fun SplashCanvas.Brushes.flower(centre: Float, half: Float, pose: FlowerPose) {
        val middle = Offset(centre, centre)
        val petals = FlowerColours.Echo.petals.toArgb()
        for (wave in pose.waves) line(wave.shape.points(middle, half), petals, wave.width * half)
        if (pose.radius > 0f) fill(Shapes3.Circle.towards(Shapes3.Flower, pose.opening).points(middle, pose.radius * half, pose.degrees), petals)
        if (pose.sign > 0f) fill(FlowerArt.trianglePoints(2 * half * pose.sign, middle), FlowerColours.Echo.sign.toArgb())
    }

    /** The Light look keeps its vinyl, which turns: the proportions of VinylArt. */
    private fun SplashCanvas.Brushes.vinyl(c: Float, half: Float, seconds: Float) {
        val r = half * min(1f, 0.15f + seconds / FROST_S)
        val turned = seconds * dev.echodesktop.app.ui.components.VinylArt.DEGREES_PER_SECOND
        disc(c, c, 0.96f * r, 0xFF0E0F11.toInt())
        ring(c, c, 0.96f * r, 0xFF737985.toInt(), 0.03f * r)
        for (groove in 0..8) ring(c, c, (0.42f + groove * 0.06f) * r, 0xFF2A2C31.toInt(), 0.012f * r)
        slice(c, c, 0.93f * r, turned - 60f, 35f, 0x29C8D2E1)
        disc(c, c, 0.34f * r, 0xFF141518.toInt())
        ring(c, c, 0.34f * r, 0xFF42464E.toInt(), 0.02f * r)
        arc(c, c, 0.25f * r, turned - 160f, 90f, 0xFFA7CBFF.toInt(), 0.05f * r)
        disc(c, c, 0.07f * r, 0xFFF1F2F4.toInt())
    }
}
