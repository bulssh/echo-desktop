package dev.echodesktop.core

import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.Message
import dev.brahmkshatriya.echo.common.models.NetworkConnection
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.Collections
import java.util.WeakHashMap

/** Application-wide event channels shared by the UI and the services. */
class AppEvents {
    /** Errors to show to the user (never swallowed silently). */
    val errors = MutableSharedFlow<Throwable>(extraBufferCapacity = 64)

    /** Informational messages (snackbars); extensions also emit here. */
    val messages = MutableSharedFlow<Message>(extraBufferCapacity = 64)

    private val subjects = Collections.synchronizedMap(WeakHashMap<Any, Subject>())

    /** What an error or a message is about, so that the interface can lead there. */
    sealed interface Subject {
        data class Item(val extensionId: String, val item: EchoMediaItem) : Subject
        data class OneExtension(val type: ExtensionType, val id: String) : Subject
        data object Extensions : Subject
    }

    fun subjectOf(report: Any): Subject? = subjects[report]

    suspend fun fail(error: Throwable, about: Subject) {
        subjects[error] = about
        errors.emit(error)
    }

    suspend fun tell(message: Message, about: Subject) {
        subjects[message] = about
        messages.emit(message)
    }

    /** Current network state. */
    val network = MutableStateFlow(NetworkConnection.Unmetered)
}
