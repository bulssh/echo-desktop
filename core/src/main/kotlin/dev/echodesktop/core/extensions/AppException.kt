package dev.echodesktop.core.extensions

import dev.brahmkshatriya.echo.common.Extension
import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.models.Metadata

/** An error raised by an extension, enriched with the extension it comes from. */
sealed class AppException : Exception() {
    abstract val extension: Metadata

    open class LoginRequired(override val extension: Metadata) : AppException() {
        override val message: String get() = "Login required in ${extension.name}"
    }

    class Unauthorized(override val extension: Metadata, val userId: String) : LoginRequired(extension) {
        override val message: String get() = "Session expired in ${extension.name}"
    }

    class NotSupported(
        override val cause: Throwable,
        override val extension: Metadata,
        val operation: String,
    ) : AppException() {
        // Some extensions put a full sentence in "operation" instead of an operation name.
        override val message: String get() =
            if (operation.contains(':') || operation.trim().split(' ').size > 4) "$operation (${extension.name})"
            else "$operation is not supported in ${extension.name}"
    }

    class Other(override val cause: Throwable, override val extension: Metadata) : AppException() {
        override val message: String get() = "${cause.message ?: cause.javaClass.simpleName} (in ${extension.name})"
    }

    companion object {
        fun Throwable.toAppException(extension: Extension<*>) = toAppException(extension.metadata)
        fun Throwable.toAppException(extension: Metadata): AppException = when (this) {
            is AppException -> this
            is ClientException.Unauthorized -> Unauthorized(extension, userId)
            is ClientException.LoginRequired -> LoginRequired(extension)
            is ClientException.NotSupported -> NotSupported(this, extension, operation)
            else -> Other(this, extension)
        }
    }
}

class ExtensionNotFoundException(val id: String?) : Exception("Extension not found: $id")

class RequiredExtensionsMissingException(val required: List<String>) :
    Exception("Required extensions are missing: ${required.joinToString()}")
