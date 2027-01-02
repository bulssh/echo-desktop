package dev.echodesktop.app.platform

import androidx.compose.runtime.Composable
import dev.echodesktop.app.AppContainer
import dev.echodesktop.app.energy.EnergySaver
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Whether songs may be listened to now, to place their words: about ten seconds of work, not on a computer that saves its energy. */
fun listeningAllowed(): Flow<Boolean> = flow { emit(!EnergySaver.active) }

/** Only phones make the listening wait. */
fun listeningPaused(): Boolean = false

/** The installer brings what listens (Main.kt says where). */
fun prepareListening() = Unit

/** Only phones have a setting for it. */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun ListeningSetting(container: AppContainer) = Unit
