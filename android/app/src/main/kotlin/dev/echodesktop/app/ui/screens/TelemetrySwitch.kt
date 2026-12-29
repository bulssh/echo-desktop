package dev.echodesktop.app.ui.screens

import androidx.compose.runtime.Composable
import dev.echodesktop.core.telemetry.TelemetryConsole

/** The debug journal stays on the desktop: there is nothing to switch here. */
@Composable
internal fun TelemetrySwitch(@Suppress("UNUSED_PARAMETER") console: TelemetryConsole) = Unit
