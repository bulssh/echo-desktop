package dev.echodesktop.app.web

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import com.acsbendi.requestinspectorwebview.RequestInspectorWebViewClient
import dev.brahmkshatriya.echo.common.helpers.WebViewClient
import dev.brahmkshatriya.echo.common.helpers.WebViewRequest
import dev.brahmkshatriya.echo.common.models.NetworkRequest
import dev.echodesktop.app.EchoApplication
import dev.echodesktop.app.EchoActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.slf4j.LoggerFactory
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import com.acsbendi.requestinspectorwebview.WebViewRequest as PageRequest

/** Android's own browser, for the sign-in pages of the extensions and the scripts of their websites. */
object AndroidBrowser : WebBrowser {
    /** A page shown over Echo until its request is over, or until [close]. */
    class Shown(val title: String, val view: WebView, val close: () -> Unit)

    private val log = LoggerFactory.getLogger(AndroidBrowser::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val _shown = MutableStateFlow<Shown?>(null)
    val shown: StateFlow<Shown?> = _shown

    override val status: String get() = ""

    override suspend fun <T> run(title: String, show: Boolean, request: WebViewRequest<T>): T? = lock.withLock {
        val address = request.initialUrl
        require(address.url.startsWith("https://") || address.url.startsWith("http://")) { "Invalid login URL" }
        val result = CompletableDeferred<T?>()
        var view: WebView? = null
        try {
            withContext(Dispatchers.Main) {
                forget()
                val page = create(show, request, result).also { view = it }
                if (show) _shown.value = Shown(title, page) { result.complete(null) }
                val headers = address.headers.toMutableMap()
                headers.keys.firstOrNull { it.equals("user-agent", true) }?.let { page.settings.userAgentString = headers.remove(it) }
                page.loadUrl(address.url, headers)
            }
            if (show) result.await() else withTimeoutOrNull(request.maxTimeout.coerceIn(MIN_WAIT_MS, MAX_WAIT_MS)) { result.await() }
        } finally {
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) {
                _shown.value = null
                view?.apply { stopLoading(); destroy() }
            }
        }
    }

    /** Nothing of a sign-in stays for the next one, which may be of another account. */
    private fun forget() {
        WebStorage.getInstance().deleteAllData()
        CookieManager.getInstance().run { removeAllCookies(null); flush() }
    }

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    private fun <T> create(show: Boolean, request: WebViewRequest<T>, result: CompletableDeferred<T?>): WebView {
        val view = WebView(EchoActivity.current?.takeIf { show } ?: EchoApplication.instance)
        val bridge = Bridge()
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            // Several services refuse to sign in from a page that says it is inside an application.
            userAgentString = userAgentString.replace("; wv)", ")").replace(Regex("Version/[0-9.]+ "), "")
            cacheMode = if (request.dontCache) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
        view.addJavascriptInterface(bridge, "bridge")
        view.webViewClient = Follower(view, request, bridge, result)
        if (!show) {
            // Never on screen, but a page without a size does not run as it should.
            view.measure(View.MeasureSpec.makeMeasureSpec(HIDDEN_WIDTH, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(HIDDEN_HEIGHT, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, HIDDEN_WIDTH, HIDDEN_HEIGHT)
        }
        return view
    }

    /** Looks at each request of the page, until the one that means it is over. */
    private class Follower<T>(
        private val view: WebView, private val request: WebViewRequest<T>, private val bridge: Bridge, private val result: CompletableDeferred<T?>,
    ) : RequestInspectorWebViewClient(view) {
        private val seen = Collections.synchronizedList(mutableListOf<NetworkRequest>())
        private val over = AtomicBoolean(false)

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            super.onPageStarted(view, url, favicon)
            val script = (request as? WebViewRequest.Evaluate)?.javascriptToEvaluateOnPageStart ?: return
            if (!over.get()) scope.launch { runCatching { view.run(null, script) }.onFailure { result.completeExceptionally(it) } }
        }

        override fun shouldInterceptRequest(view: WebView, webViewRequest: PageRequest): WebResourceResponse? {
            look(NetworkRequest(method(webViewRequest.method), webViewRequest.url, webViewRequest.headers, webViewRequest.body.takeIf { it.isNotEmpty() }?.encodeToByteArray()))
            return null
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            val cookie = CookieManager.getInstance().getCookie(url)
            look(NetworkRequest(url, request.requestHeaders.orEmpty() + listOfNotNull(cookie?.let { "Cookie" to it })))
            // Links to other applications ("intent:") would only show an error page.
            return request.url.scheme !in setOf("http", "https")
        }

        private fun look(found: NetworkRequest) {
            if (request is WebViewRequest.Headers && request.interceptUrlRegex.matches(found.url)) seen += found
            if (!request.stopUrlRegex.containsMatchIn(found.url) || !over.compareAndSet(false, true)) return
            _shown.value = null
            scope.launch {
                runCatching {
                    // A request may ask for all three, in this order (see WebViewRequest).
                    var answer: T? = null
                    if (request is WebViewRequest.Headers) answer = request.onStop(seen.toList())
                    if (request is WebViewRequest.Cookie) answer = request.onStop(found, CookieManager.getInstance().getCookie(found.url).orEmpty()) ?: answer
                    if (request is WebViewRequest.Evaluate) answer = request.onStop(found, view.run(bridge, request.javascriptToEvaluate)) ?: answer
                    answer
                }.onSuccess { result.complete(it) }.onFailure { log.debug("The page could not be read", it); result.completeExceptionally(it) }
            }
        }

        private fun method(name: String) = NetworkRequest.Method.entries.find { it.name.equals(name, true) } ?: NetworkRequest.Method.GET
    }

    /** Runs the function written in [script]; its result comes back through [bridge], or is not waited for. */
    private suspend fun WebView.run(bridge: Bridge?, script: String): String? {
        val function = script.trim().let { if (it.startsWith("function")) "async $it" else it }
        require(function.startsWith("async") || function.startsWith("(")) { "Invalid JS function, must start with async or function" }
        return withContext(Dispatchers.Main) {
            if (bridge == null) {
                evaluateJavascript("(function() { const fun = $function; fun().catch(e => console.error(e)); })()", null)
                return@withContext null
            }
            suspendCancellableCoroutine { waiting ->
                bridge.onResult = { if (waiting.isActive) waiting.resume(it) }
                evaluateJavascript(
                    """
                    (function() {
                        const fail = (e) => bridge.putJsError(String((e && e.message) || e));
                        try {
                            const fun = $function;
                            fun().then((r) => bridge.putJsResult(r === null || r === undefined ? null : (typeof r === "string" ? r : JSON.stringify(r)))).catch(fail);
                        } catch (e) { fail(e); }
                    })()
                    """.trimIndent(), null,
                )
            }.getOrThrow()
        }
    }

    /** Called by the pages, from a thread of the browser. */
    private class Bridge {
        @Volatile var onResult: ((Result<String?>) -> Unit)? = null

        @JavascriptInterface
        fun putJsResult(result: String?) { onResult?.invoke(Result.success(result)) }

        @JavascriptInterface
        fun putJsError(error: String?) { onResult?.invoke(Result.failure(Exception(error ?: "Unknown JavaScript error"))) }
    }

    override fun close() { _shown.value?.close?.invoke() }

    override fun clientFor(extensionName: String): WebViewClient = object : WebViewClient {
        override suspend fun await(showWebView: Boolean, reason: String, request: WebViewRequest<String>): Result<String?> =
            runCatching { run("$extensionName — $reason", showWebView, request) }
    }

    private const val MIN_WAIT_MS = 1_000L
    private const val MAX_WAIT_MS = 120_000L
    private const val HIDDEN_WIDTH = 1080
    private const val HIDDEN_HEIGHT = 1920
}
