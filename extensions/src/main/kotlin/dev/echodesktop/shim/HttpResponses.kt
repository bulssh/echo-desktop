package dev.echodesktop.shim

import okhttp3.Headers
import okhttp3.Response

/** Target of the calls rewritten by [dev.echodesktop.extensions.dex.UnclosedResponseFixer]. */
object HttpResponses {
    /** The headers of a response whose body is never read: closing it gives its connection back. */
    @JvmStatic
    fun headersOnly(response: Response): Headers = response.headers.also { response.close() }
}
