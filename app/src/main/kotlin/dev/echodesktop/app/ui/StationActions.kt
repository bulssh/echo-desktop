package dev.echodesktop.app.ui

import androidx.compose.runtime.staticCompositionLocalOf

/** What the player offers around a station: its favourites, and the page of its source to find another one. */
class StationActions(val actions: AppActions, val find: (extensionId: String) -> Unit)

/** Null where the player is drawn alone. */
val LocalStationActions = staticCompositionLocalOf<StationActions?> { null }
