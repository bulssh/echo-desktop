package dev.echodesktop.app.ui.m3

import androidx.compose.ui.graphics.Color

/**
 * Colours the icon of Echo can take. On a phone it is a white flower on a gradient from [top] to [bottom] with a sign
 * in [ink] (the same values are in android/app/src/main/res/drawable); on a computer, the flat flower in [flower].
 */
enum class IconShade(val top: Color, val bottom: Color, val ink: Color, val flower: FlowerColours) {
    Blue(Color(0xFF4AA8FF), Color(0xFF1B62D6), Color(0xFF1F6FE4), FlowerColours.Echo),
    Indigo(Color(0xFF8A8DFF), Color(0xFF4A3FD0), Color(0xFF5A50DC), FlowerColours(Color(0xFF9496FF), Color(0xFF16105A))),
    Purple(Color(0xFFC184FF), Color(0xFF7A34CF), Color(0xFF8A42DC), FlowerColours(Color(0xFFC48CFF), Color(0xFF33095F))),
    Pink(Color(0xFFFF8CC0), Color(0xFFDC3A86), Color(0xFFDD3F8A), FlowerColours(Color(0xFFFF92C4), Color(0xFF560029))),
    Red(Color(0xFFFF7D75), Color(0xFFD42F38), Color(0xFFD83A41), FlowerColours(Color(0xFFFF8880), Color(0xFF520309))),
    Orange(Color(0xFFFFA45C), Color(0xFFE85D12), Color(0xFFE4600F), FlowerColours(Color(0xFFFFA35A), Color(0xFF4A1A00))),
    Amber(Color(0xFFFFD057), Color(0xFFF09A00), Color(0xFFD98600), FlowerColours(Color(0xFFFFCB45), Color(0xFF432C00))),
    Green(Color(0xFF6FD98A), Color(0xFF1F9A52), Color(0xFF1F9650), FlowerColours(Color(0xFF6FD98A), Color(0xFF00310F))),
    Teal(Color(0xFF4FDCD2), Color(0xFF0B8F98), Color(0xFF0C8D96), FlowerColours(Color(0xFF4FD8CF), Color(0xFF003236))),
    Graphite(Color(0xFF6B7280), Color(0xFF262B36), Color(0xFF333A48), FlowerColours(Color(0xFFAEB6C4), Color(0xFF1B2029)));

    val key = name.lowercase()

    companion object {
        fun of(key: String?): IconShade? = entries.find { it.key == key }
    }
}

/** The icon chosen in the settings: the [IconShade.key] of a shade, or one of these. */
object IconChoice {
    const val KEY = "app_icon"

    /** The icon of the look, which follows the player (computer only). */
    const val AUTO = "auto"

    /** A picture of the user. */
    const val OWN = "own"
}
