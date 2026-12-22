package dev.echodesktop.app.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeDialog
import androidx.compose.ui.awt.SwingDialog
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.WindowScope
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.Tones
import dev.echodesktop.app.ui.WindowsTitleBar
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.components.sliderKeys
import java.awt.Dialog
import java.awt.Dimension
import java.awt.Point
import java.awt.Rectangle
import java.awt.Window
import java.awt.event.WindowEvent
import java.awt.event.WindowFocusListener
import kotlin.math.max
import kotlin.math.round
import kotlin.math.roundToInt

/** Size of the volume pop-up, in dp (the same as AWT units). */
private val VolumePopupSize = Dimension(44, 168)
private const val POPUP_GAP = 6

/** The click that closes the pop-up by taking its focus must not open it again. */
private const val REOPEN_GUARD_NANOS = 300_000_000L

/**
 * Volume button of the mini player: opens a vertical slider in a small window of its own, because
 * the mini player is too low to hold it. The wheel over the button also changes the volume.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun WindowScope.MiniVolumeButton(volume: Int, onVolume: (Int) -> Unit, glass: Boolean) {
    var open by remember { mutableStateOf(false) }
    var closedAt by remember { mutableLongStateOf(System.nanoTime() - REOPEN_GUARD_NANOS) }
    var button by remember { mutableStateOf(Rect.Zero) }
    val density = LocalDensity.current.density
    val close = {
        if (open) {
            open = false
            closedAt = System.nanoTime()
        }
    }
    Box(
        Modifier.onGloballyPositioned { button = it.boundsInWindow() }
            .onPointerEvent(PointerEventType.Scroll) { onVolume(wheelVolume(volume, it.changes.first().scrollDelta.y)) },
    ) {
        BarButton(
            if (volume == 0) LineIcons.Mute else LineIcons.Volume, tr("Volume"),
            active = open, size = 28.dp, iconSize = 16.dp,
        ) {
            if (open) close() else if (System.nanoTime() - closedAt > REOPEN_GUARD_NANOS) open = true
        }
    }
    if (open) {
        val anchor = Rectangle(
            (button.left / density).roundToInt(), (button.top / density).roundToInt(),
            (button.width / density).roundToInt(), (button.height / density).roundToInt(),
        )
        VolumePopup(window, anchor, volume, onVolume, glass, close)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun VolumePopup(owner: Window, anchor: Rectangle, volume: Int, onVolume: (Int) -> Unit, glass: Boolean, onClose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val surface = if (glass) Tones.Background else colors.surfaceContainerHigh
    val edge = if (glass) Color(0xFF3A3D44) else colors.outlineVariant
    val latestClose by rememberUpdatedState(onClose)
    SwingDialog(
        create = {
            ComposeDialog(owner, Dialog.ModalityType.MODELESS).apply {
                title = tr("Volume")
                isUndecorated = true
                isResizable = false
                isAlwaysOnTop = true
                background = java.awt.Color(surface.copy(alpha = 1f).toArgb())
                size = VolumePopupSize
                location = popupLocation(owner, anchor)
                // A click anywhere else closes it, like a menu.
                addWindowFocusListener(object : WindowFocusListener {
                    override fun windowGainedFocus(e: WindowEvent) = Unit
                    override fun windowLostFocus(e: WindowEvent) = latestClose()
                })
            }
        },
        dispose = ComposeDialog::dispose,
        onKeyEvent = { e ->
            if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { onClose(); true } else false
        },
    ) {
        LaunchedEffect(edge) { WindowsTitleBar.roundFrameless(window, edge) }
        VolumePanel(volume, onVolume, Modifier.fillMaxSize().background(surface))
    }
}

/** Centred above the button, or below it when the mini player is at the top of the screen. */
private fun popupLocation(owner: Window, anchor: Rectangle): Point {
    val screen = owner.graphicsConfiguration.bounds
    val button = Rectangle(owner.x + anchor.x, owner.y + anchor.y, anchor.width, anchor.height)
    return popupLocation(screen, button, VolumePopupSize)
}

internal fun popupLocation(screen: Rectangle, button: Rectangle, size: Dimension): Point {
    val above = button.y - POPUP_GAP - size.height
    val y = if (above >= screen.y) above else button.y + button.height + POPUP_GAP
    val x = (button.x + (button.width - size.width) / 2)
        .coerceIn(screen.x, max(screen.x, screen.x + screen.width - size.width))
    return Point(x, y)
}

internal fun wheelVolume(volume: Int, scroll: Float): Int = (volume - (scroll * 5).toInt()).coerceIn(0, 100)

/** Percentage, vertical slider and mute button. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun VolumePanel(volume: Int, onVolume: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.onPointerEvent(PointerEventType.Scroll) { onVolume(wheelVolume(volume, it.changes.first().scrollDelta.y)) }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("$volume", fontSize = 11.sp, color = colors.onSurface, maxLines = 1)
        VerticalSlider(volume / 100f, { onVolume((it * 100).roundToInt()) }, Modifier.weight(1f).width(24.dp))
        BarButton(if (volume == 0) LineIcons.Mute else LineIcons.Volume, tr("Volume"), size = 26.dp, iconSize = 15.dp) {
            onVolume(if (volume == 0) 70 else 0)
        }
    }
}

/** [ThinSlider] standing up: 0 at the bottom, 1 at the top. Click, drag or arrow keys. */
@Composable
private fun VerticalSlider(value: Float, onValueChange: (Float) -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val latestChange by rememberUpdatedState(onValueChange)
    Canvas(
        modifier.sliderKeys(value, 0f..1f, 0.05f, { latestChange(it) }).pointerInput(Unit) {
            val radius = 6.dp.toPx()
            fun at(y: Float) = (1f - (y - radius) / (size.height - 2 * radius)).coerceIn(0f, 1f)
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                latestChange(at(down.position.y))
                while (true) {
                    val change = awaitPointerEvent().changes.first()
                    if (!change.pressed) break
                    change.consume()
                    latestChange(at(change.position.y))
                }
            }
        },
    ) {
        // Whole pixels for the line, as in ThinSlider.
        val line = max(2f, round(3.dp.toPx()))
        val left = round(size.width / 2 - line / 2)
        val radius = 6.dp.toPx()
        val y = radius + (1f - value.coerceIn(0f, 1f)) * (size.height - 2 * radius)
        val corner = CornerRadius(line / 2, line / 2)
        drawRoundRect(colors.outline, Offset(left, 0f), Size(line, size.height), corner)
        drawRoundRect(colors.secondary, Offset(left, y), Size(line, size.height - y), corner)
        drawCircle(colors.secondary, radius, Offset(left + line / 2, y))
    }
}
