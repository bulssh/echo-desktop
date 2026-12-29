package dev.echodesktop.app.web

import dev.brahmkshatriya.echo.common.helpers.WebViewClient
import dev.brahmkshatriya.echo.common.helpers.WebViewRequest

/** The browser that extensions use to sign in, and to run the scripts of their website. */
interface WebBrowser : AutoCloseable {
    /** What it is getting ready, to be shown while the user waits; empty when nothing. */
    val status: String

    /** Runs [request] in a page, seen by the user when [show]. Null when it is closed or takes too long. */
    suspend fun <T> run(title: String, show: Boolean, request: WebViewRequest<T>): T?

    /** The browser as given to the extension [extensionName]. */
    fun clientFor(extensionName: String): WebViewClient
}
