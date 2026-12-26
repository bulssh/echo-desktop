package dev.echodesktop.app.ui.m3

import dev.echodesktop.app.ui.components.LineIcons

/** Icons that only the Material 3 look draws. */
object Signs {
    private fun sign(name: String, autoMirror: Boolean = false) = lazy { LineIcons.symbol("m3-$name", autoMirror) }

    val MenuOpen by sign("menu-open", autoMirror = true)
    val Equalizer by sign("mix")
    val Lyrics by sign("lyrics")
    val Queue by sign("queue", autoMirror = true)
    val Offline by sign("offline")
    val Palette by sign("palette")
    val Bolt by sign("bolt")
    val Play by sign("play")
    val Tune by sign("tune")
    val Storage by sign("storage")
    val Info by sign("info")
    val Code by sign("code")
    val Restart by sign("restart")
    val Moon by sign("moon")
    val MoonFilled by sign("moon-filled")
    val Playing by sign("playing")
}
