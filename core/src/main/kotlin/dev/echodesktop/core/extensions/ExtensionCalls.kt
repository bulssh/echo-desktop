package dev.echodesktop.core.extensions

import dev.brahmkshatriya.echo.common.Extension
import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.echodesktop.core.extensions.AppException.Companion.toAppException
import dev.echodesktop.core.telemetry.Telemetry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.slf4j.LoggerFactory

/**
 * Safe calls into extension code. Every call runs off the UI thread, is bounded by a
 * timeout, and converts any failure (including `Error`s such as `NoClassDefFoundError`
 * from incompatible extensions) into a [Result] carrying an [AppException].
 */
object ExtensionCalls {
    private val log = LoggerFactory.getLogger(ExtensionCalls::class.java)

    /** Default upper bound for one extension call. */
    @Volatile
    var callTimeoutMs: Long = 120_000

    suspend fun <R> Extension<*>.get(operation: String = "call", block: suspend ExtensionClient.() -> R): Result<R> {
        val started = System.nanoTime()
        fun elapsed() = (System.nanoTime() - started) / 1_000_000
        return try {
            val value = withContext(Dispatchers.IO) {
                withTimeout(callTimeoutMs) { instance.value().getOrThrow().block() }
            }
            log.debug("Extension call {} ok in {} ms", metadata.id, elapsed())
            note(operation, elapsed(), value = value)
            Result.success(value)
        } catch (e: TimeoutCancellationException) {
            log.warn("Extension call {} timed out after {} ms", metadata.id, elapsed())
            note(operation, elapsed(), e, result = "timeout")
            Result.failure(Exception("${metadata.name} did not answer in time", e).toAppException(this))
        } catch (e: CancellationException) {
            log.debug("Extension call {} cancelled after {} ms", metadata.id, elapsed())
            note(operation, elapsed(), result = "cancelled")
            throw e
        } catch (e: Throwable) {
            if (e is VirtualMachineError && e !is OutOfMemoryError && e !is StackOverflowError) throw e
            log.debug("Extension call {} failed in {} ms: {}: {}", metadata.id, elapsed(), e.javaClass.simpleName, e.message)
            note(operation, elapsed(), e)
            Result.failure(e.toAppException(this))
        }
    }

    /** Records the call: which extension, what was asked, how long it took and how many results came back. */
    private fun Extension<*>.note(operation: String, ms: Long, error: Throwable? = null, value: Any? = null, result: String? = null) =
        Telemetry.event("extension.call") {
            extensionOpId = java.util.UUID.randomUUID().toString()
            durationMs = ms
            ok = if (result == "cancelled") null else error == null
            this.error = error
            this["extension"] = metadata.id
            this["type"] = metadata.type.name
            this["operation"] = operation
            this["results"] = (value as? Collection<*>)?.size
            this["result"] = result ?: if (error == null) "ok" else "failed"
        }

    suspend inline fun <reified C, R> Extension<*>.getAs(crossinline block: suspend C.() -> R): Result<R> = get(C::class.simpleName ?: "call") {
        val client = this as? C ?: throw ClientException.NotSupported(C::class.simpleName ?: "Unknown")
        block(client)
    }

    suspend inline fun <reified C, R> Extension<*>.getIf(crossinline block: suspend C.() -> R): Result<R?> = get(C::class.simpleName ?: "call") {
        (this as? C)?.let { block(it) }
    }

    suspend fun <T> Result<T>.getOrEmit(errors: MutableSharedFlow<Throwable>): T? = getOrElse {
        log.warn("Extension call failed", it)
        errors.emit(it)
        null
    }

    suspend inline fun <reified C> Extension<*>.runIf(errors: MutableSharedFlow<Throwable>, crossinline block: suspend C.() -> Unit) {
        getIf<C, Unit>(block).getOrEmit(errors)
    }

    suspend fun Extension<*>.inject(id: String, errors: MutableSharedFlow<Throwable>, block: suspend ExtensionClient.() -> Unit) {
        try {
            instance.injectOrRun(id) { withContext(Dispatchers.IO) { block() } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log.warn("Injection '{}' failed for {}", id, metadata.id, e)
            errors.emit(e.toAppException(this))
        }
    }

    suspend inline fun <reified T> Extension<*>.isClient(): Boolean = instance.value().getOrNull() is T

    suspend fun <T : Extension<*>> Flow<List<T>>.getExtension(id: String?): T? = first().find { it.id == id }

    suspend fun <T : Extension<*>> Flow<List<T>>.getExtensionOrThrow(id: String?): T =
        getExtension(id) ?: throw ExtensionNotFoundException(id)

    fun <T : Extension<*>> Flow<List<T>>.getExtensionFlow(id: String?): Flow<T?> = map { list -> list.find { it.id == id } }
}
