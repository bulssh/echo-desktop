package dev.echodesktop.core

import dev.brahmkshatriya.echo.common.models.Message
import dev.brahmkshatriya.echo.common.models.NetworkConnection
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/** Application-wide event channels shared by the UI and the services. */
class AppEvents {
    /** Errors to show to the user (never swallowed silently). */
    val errors = MutableSharedFlow<Throwable>(extraBufferCapacity = 64)

    /** Informational messages (snackbars); extensions also emit here. */
    val messages = MutableSharedFlow<Message>(extraBufferCapacity = 64)

    /** Current network state. */
    val network = MutableStateFlow(NetworkConnection.Unmetered)
}
