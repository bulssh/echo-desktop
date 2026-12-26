package dev.echodesktop.app.ui

import androidx.compose.runtime.staticCompositionLocalOf

/** Looks for a song heard on the radio in the music service named [source]. */
class SongSearch(val source: String, val run: (query: String) -> Unit)

/** Null when no music service is installed. */
val LocalSongSearch = staticCompositionLocalOf<SongSearch?> { null }
