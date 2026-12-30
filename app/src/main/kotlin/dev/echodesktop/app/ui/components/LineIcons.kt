package dev.echodesktop.app.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Thin line icons (24 × 24 grid, 1.75 stroke, round caps) used across the interface.
 * Tinted like any other icon by [androidx.compose.material3.Icon].
 */
object LineIcons {
    /** First, since the icons below are built from it. The same icons drawn by Material Symbols (rounded), for the Material 3 look; the names starting with "m3-" are for [dev.echodesktop.app.ui.m3.Signs]. */
    private val symbols: Map<String, String> by lazy {
        LineIcons::class.java.getResourceAsStream("/material3/symbols.txt")!!.bufferedReader().useLines { lines ->
            lines.filter { it.isNotBlank() }.associate { it.substringBefore(' ') to it.substringAfter(' ') }
        }
    }

    val Home = icon("home", "m3 10 9-7 9 7v10h-6v-6H9v6H3z")
    val Search = icon("search", circle(11f, 11f, 7f), "m16 16 4 4")
    val Refresh = icon("refresh", "M20 12a8 8 0 1 1-2.5-5.8L20 8.5M20 4v4.5h-4.5")
    val Heart = icon("heart", "M20.8 8.6c0 4.1-8.8 9.5-8.8 9.5S3.2 12.7 3.2 8.6c0-5.3 6.5-6 8.8-1.6 2.3-4.4 8.8-3.7 8.8 1.6Z")
    val HeartFilled = icon("heart-filled", "M20.8 8.6c0 4.1-8.8 9.5-8.8 9.5S3.2 12.7 3.2 8.6c0-5.3 6.5-6 8.8-1.6 2.3-4.4 8.8-3.7 8.8 1.6Z", filled = true)
    val List = icon("list", "M4 5h16M4 10h16M4 15h12M4 20h8")
    val Disc = icon("disc", circle(12f, 12f, 9f), circle(12f, 12f, 2f))
    val User = icon("user", circle(12f, 8f, 3f), "M5 20v-2a7 7 0 0 1 14 0v2")
    val Clock = icon("clock", circle(12f, 12f, 9f), "M12 7v5l3 2")
    val Plus = icon("plus", "M12 5v14M5 12h14")
    val Left = icon("left", "m15 6-6 6 6 6", autoMirror = true)
    val Right = icon("right", "m9 6 6 6-6 6", autoMirror = true)
    // Triangle placed so that its visual centre (between centroid and box centre) is the icon centre.
    val Play = icon("play", "M7.5 5.5 18.5 12l-11 6.5z", filled = true)
    val Pause = icon("pause", "M8 5h2v14H8zM15 5h2v14h-2z", filled = true)
    val Next = icon("next", "m5 5 10 7-10 7zM18 5v14")
    val Previous = icon("prev", "m19 5-10 7 10 7zM6 5v14")
    val Shuffle = icon("shuffle", "M3 6h3c4 0 8 12 12 12h3m-4-4 4 4-4 3M3 18h3c1 0 3-2 4-4m4-4c1-2 3-4 4-4h3m-4-3 4 3-4 4")
    val Repeat = icon("repeat", "m17 3 4 4-4 4M3 11V9a2 2 0 0 1 2-2h16M7 21l-4-4 4-4m14 0v2a2 2 0 0 1-2 2H3")
    /** TrackMix: a sound wave with a spark (endless mix from a track). */
    val TrackMix = icon("trackmix", "M2 13h3l2.5-5 3 10 3-13 2.5 8h1.5", "M19 3v4m-2-2h4")
    val Volume = icon("volume", "M3 9h4l5-4v14l-5-4H3zM16 9a4 4 0 0 1 0 6m3-9a8 8 0 0 1 0 12")
    val Mute = icon("mute", "M3 9h4l5-4v14l-5-4H3zm13 1 5 5m0-5-5 5")
    val Lyrics = icon("lyrics", "M5 4h14v16H5zM8 8h8M8 12h8M8 16h4")
    val Check = icon("check", "m5 12 4 4L19 6")
    val Download = icon("download", "M6 17a4 4 0 0 1-1-8 7 7 0 0 1 13-1 5 5 0 0 1 0 9h-3M12 11v9m-3-3 3 3 3-3")
    val More = icon("more", circle(5f, 12f, 1f), circle(12f, 12f, 1f), circle(19f, 12f, 1f))
    val Close = icon("close", "m6 6 12 12M18 6 6 18")
    val Menu = icon("menu", "M4 7h16M4 12h16M4 17h16")
    val Music = icon("music", "M9 18V5l11-2v13M9 18a3 3 0 1 1-3-3c2 0 3 1 3 3Zm11-2a3 3 0 1 1-3-3c2 0 3 1 3 3Z")
    val Activity = icon("activity", "M3 12h4l3-8 4 16 3-8h4")
    val Alert = icon("alert", circle(12f, 12f, 9f), "M12 7v6m0 3v.1")
    val Settings = icon("settings", "M4 7h16M4 17h16", circle(9f, 7f, 2f), circle(15f, 17f, 2f))
    val Puzzle = icon("extensions", "M5 8h3a2 2 0 1 1 4 0h3v3a2 2 0 1 1 0 4v3h-3a2 2 0 1 0-4 0H5v-3a2 2 0 1 0 0-4z")
    val Expand = icon("expand", "M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5")
    val FullScreen = icon("full_screen", "M14 4h6v6M20 4l-7 7M10 20H4v-6M4 20l7-7")
    val ExitFullScreen = icon("exit_full_screen", "M20 10h-6V4M14 10l6-6M4 14h6v6M10 14l-6 6")
    val Down = icon("down", "m6 9 6 6 6-6")
    val Rewind = icon("rewind", "M19 6v12l-9-6zM10 6v12l-9-6z", filled = true)
    val Forward = icon("forward", "M5 6v12l9-6zM14 6v12l9-6z", filled = true)
    val Grip = icon("grip", "M5 9h14M5 15h14")
    val MiniPlayer = icon("mini", "M3 5h18v14H3zM12 12h7v5h-7z")
    val OpenWindow = icon("open_window", "M3 5h18v14H3zM3 9h18M10 16l5-5m-4 0h4v4")
    val ArrowDown = icon("arrow_down", "M12 4v13m-6-6 6 6 6-6M5 20h14")
    val Bell = icon("bell", "M6 16v-5a6 6 0 0 1 12 0v5l1.5 2h-15zM10 21a2 2 0 0 0 4 0")
    val PlayNext = icon("play_next", "M4 6h11M4 12h11M4 18h7m6-4 4 3-4 3z")
    val Queue = icon("queue", "M4 6h16M4 12h16M4 18h10")
    val QueueAdd = icon("queue_add", "M4 6h12M4 12h12M4 18h8m8-3v6m-3-3h6")
    val Radio = icon("radio", "M4 9h16v11H4zM7 9l10-5M14 13h3M14 16h3", circle(9f, 14.5f, 2.5f))
    val Link = icon("link", "M10 14a4 4 0 0 0 6 0l3-3a4 4 0 0 0-6-6l-1 1m2 4a4 4 0 0 0-6 0l-3 3a4 4 0 0 0 6 6l1-1")
    val Library = icon("library", "M4 4v16M9 4v16M14 4l5 16")
    val Edit = icon("edit", "M4 20h4L19 9l-4-4L4 16zM13 7l4 4")
    val Image = icon("image", "M4 5h16v14H4zm0 11 5-5 4 4 2-2 5 5", circle(15.5f, 9.5f, 1.5f))
    val Trash = icon("trash", "M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13M10 11v6m4-6v6")
    val Pin = icon("pin", "M12 17v5M9 10.8a2 2 0 0 1-1.1 1.7l-1.8 1A2 2 0 0 0 5 15.2V16a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1v-.8a2 2 0 0 0-1.1-1.7l-1.8-1A2 2 0 0 1 15 10.8V7a1 1 0 0 1 1-1 2 2 0 0 0 0-4H8a2 2 0 0 0 0 4 1 1 0 0 1 1 1z")
    val PinFilled = icon("pin-filled", "M12 17v5M9 10.8a2 2 0 0 1-1.1 1.7l-1.8 1A2 2 0 0 0 5 15.2V16a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1v-.8a2 2 0 0 0-1.1-1.7l-1.8-1A2 2 0 0 1 15 10.8V7a1 1 0 0 1 1-1 2 2 0 0 0 0-4H8a2 2 0 0 0 0 4 1 1 0 0 1 1 1z", filled = true)
    val Cloud = icon("cloud", "M7 18a5 5 0 0 1-1-9.9 7 7 0 0 1 13 1.4A4.5 4.5 0 0 1 18 18z")

    /** Path data of a circle, for the icons drawn with circles. */
    private fun circle(cx: Float, cy: Float, r: Float) =
        "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0"

    fun symbol(name: String, autoMirror: Boolean = false): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = autoMirror)
            .apply { addPath(PathParser().parsePathString(symbols.getValue(name)).toNodes(), fill = SolidColor(Color.Black)) }.build()

    private fun icon(name: String, vararg paths: String, filled: Boolean = false, autoMirror: Boolean = false): ImageVector =
        if (dev.echodesktop.app.ui.m3.Look.material3 && name in symbols) symbol(name, autoMirror) else ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = autoMirror).apply {
            paths.forEach { d ->
                addPath(
                    PathParser().parsePathString(d).toNodes(),
                    fill = if (filled) SolidColor(Color.Black) else null,
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = if (filled) 1.4f else 1.75f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()
}
