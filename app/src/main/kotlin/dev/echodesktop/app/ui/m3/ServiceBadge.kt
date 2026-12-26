package dev.echodesktop.app.ui.m3

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.isDark

/** How a music source is drawn: its own shape, tint and sign, in place of the logo of the service. */
internal enum class ServiceStyle(
    private val names: List<String>, private val outline: () -> RoundShape, val deep: Color, val pale: Color, val vivid: Color, private val picture: () -> ImageVector?,
) {
    Spotify(listOf("spotify"), { Shapes3.Cookie9 }, Color(0xFF0F5229), Color(0xFFA5F5BC), Color(0xFF4CD97B), { ServiceSigns.waves }),
    Deezer(listOf("deezer"), { Shapes3.Cookie4 }, Color(0xFF4B2A8C), Color(0xFFEBDDFF), Color(0xFFC39BFF), { ServiceSigns.heart }),
    YouTube(listOf("youtube", "ytmusic"), { Shapes3.Sunny }, Color(0xFF7E1A1C), Color(0xFFFFDAD6), Color(0xFFFF8A80), { ServiceSigns.play }),
    Radio(listOf("radio"), { Shapes3.Cookie7 }, Color(0xFF0B4A6E), Color(0xFFCBE6FF), Color(0xFF7CC8FF), { LineIcons.Radio }),
    Unified(listOf("unified"), { Shapes3.Clover4 }, Color(0xFF5F4100), Color(0xFFFFDEA8), Color(0xFFF7BD48), { ServiceSigns.joined }),
    Computer(listOf("offline"), { Shapes3.Cookie6 }, Color(0xFF004F57), Color(0xFF9FF0FB), Color(0xFF5FD9E8), { Signs.Storage }),

    /** No sign of its own: the first letter of its name. */
    Other(emptyList(), { Shapes3.Cookie12 }, Color(0xFF4A4458), Color(0xFFE8DEF8), Color(0xFFCCC2DC), { null });

    val shape: RoundShape get() = outline()
    val sign: ImageVector? get() = picture()

    companion object {
        fun of(name: String, id: String = ""): ServiceStyle =
            listOf(name.lowercase(), id.lowercase()).firstNotNullOfOrNull { text -> entries.firstOrNull { s -> s.names.any { it in text } } } ?: Other
    }
}

private object ServiceSigns {
    private fun sign(name: String, draw: ImageVector.Builder.() -> Unit) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply(draw).build()
    private fun nodes(path: String) = PathParser().parsePathString(path).toNodes()
    private fun dot(x: Float, y: Float, r: Float) = nodes("M${x - r} ${y}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0")
    private val ink = SolidColor(Color.Black)

    val heart by lazy { LineIcons.symbol("heart-filled") }
    val waves by lazy {
        sign("service-waves") {
            for (line in listOf("M4 8.6c5.2-2.1 10.8-2.1 16 0", "M5.9 13.2c4-1.5 8.2-1.5 12.2 0", "M7.9 17.6c2.7-.9 5.5-.9 8.2 0")) {
                addPath(nodes(line), stroke = ink, strokeLineWidth = 2.7f, strokeLineCap = StrokeCap.Round)
            }
        }
    }
    val play by lazy {
        sign("service-play") {
            addPath(dot(12f, 12f, 8.9f), stroke = ink, strokeLineWidth = 2.4f)
            addPath(nodes("M9.4 9.35c0-.9 1-1.4 1.7-.9l4 2.7c.6.4.6 1.3 0 1.7l-4 2.7c-.7.5-1.7 0-1.7-.9z"), fill = ink)
        }
    }
    val joined by lazy {
        sign("service-joined") {
            addPath(dot(12f, 7.3f, 4.7f), fill = ink)
            addPath(dot(7f, 15.9f, 4.7f), fill = ink, fillAlpha = 0.72f)
            addPath(dot(17f, 15.9f, 4.7f), fill = ink, fillAlpha = 0.45f)
        }
    }
}

private const val TURN = 22f
private const val FRONT = 0.82f
private val OnVivid = Color(0xFF15110A)

/** Part of the badge that the sign takes, in whole pixels that leave the same margin on both sides: half a pixel shows at this size. */
@Composable
private fun signSize(badge: Dp, part: Float): Dp = with(LocalDensity.current) {
    val whole = badge.roundToPx()
    val sign = (whole * part).toInt()
    (if ((whole - sign) % 2 == 0) sign else sign + 1).toDp()
}

/** A deep shape with a pale sign in dark themes; in light ones, a vivid shape over a second one that shows behind it. */
@Composable
internal fun ServiceBadge(name: String, id: String, size: Dp, modifier: Modifier = Modifier) {
    val style = ServiceStyle.of(name, id)
    val dark = MaterialTheme.colorScheme.isDark
    val ink = if (dark) style.pale else OnVivid
    Box(
        modifier.size(size).drawWithCache {
            val centre = androidx.compose.ui.geometry.Offset(this.size.width / 2, this.size.height / 2)
            val radius = this.size.minDimension / 2
            val back = if (dark) null else style.shape.path(centre, radius, TURN)
            val front = style.shape.path(centre, if (dark) radius else radius * FRONT)
            onDrawBehind {
                back?.let { drawPath(it, style.deep) }
                drawPath(front, if (dark) style.deep else style.vivid)
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        val sign = style.sign
        if (sign != null) Icon(sign, null, Modifier.size(signSize(size, if (dark) 0.62f else 0.54f)), tint = ink)
        else Text(name.trim().take(1).uppercase(), color = ink, fontWeight = FontWeight.ExtraBold, fontSize = with(LocalDensity.current) { (size * 0.42f).toSp() })
    }
}
