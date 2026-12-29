package dev.echodesktop.app.ui

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp

/** Android blurs what a layer draws from version 12 on. */
private val BLURS = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
private val BLUR = 24.dp

/** The page, kept as it is drawn, so that the bars over it can show it blurred. */
class Glass(internal val page: GraphicsLayer) {
    internal var origin by mutableStateOf(Offset.Zero)
    internal var frame by mutableIntStateOf(0)

    /** The page moved: the bars draw it again. */
    fun moved() { frame++ }
}

@Composable
fun rememberGlass(): Glass {
    val layer = rememberGraphicsLayer()
    return remember(layer) { Glass(layer) }
}

/** What the glass shows: the whole page, opaque. */
fun Modifier.behind(glass: Glass, back: Color): Modifier = onGloballyPositioned { glass.origin = it.positionInRoot() }.drawWithContent {
    if (!BLURS) return@drawWithContent drawContent()
    val content = this
    glass.page.record { drawRect(back); content.drawContent() }
    drawLayer(glass.page)
    glass.moved()
}

/** A pane of frosted glass in [shape], under the content; [visible] from 0 (nothing) to 1. Without blur, it is only less clear. */
@Composable
fun Modifier.glass(glass: Glass, shape: Shape, tint: Color, clear: Float = 0.62f, visible: () -> Float = { 1f }): Modifier {
    val pane = rememberGraphicsLayer()
    val path = remember { Path() }
    val place = remember { mutableStateOf(Offset.Zero) }
    return onGloballyPositioned { place.value = it.positionInRoot() }.drawWithContent {
        val shown = visible().coerceIn(0f, 1f)
        if (shown > 0.01f) {
            path.reset()
            path.addOutline(shape.createOutline(size, layoutDirection, this))
            if (BLURS) {
                glass.frame
                val shift = glass.origin - place.value
                pane.renderEffect = BlurEffect(BLUR.toPx(), BLUR.toPx(), TileMode.Clamp)
                pane.alpha = shown
                pane.record { translate(shift.x, shift.y) { drawLayer(glass.page) } }
                clipPath(path) { drawLayer(pane) }
            }
            drawPath(path, tint, alpha = shown * if (BLURS) clear else 0.94f)
        }
        drawContent()
    }
}
