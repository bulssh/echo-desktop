package dev.echodesktop.app.web

import dev.echodesktop.app.ui.components.VinylArt
import dev.echodesktop.app.ui.components.icons
import dev.echodesktop.app.ui.m3.FlowerArt
import dev.echodesktop.app.ui.m3.icons
import dev.brahmkshatriya.echo.common.helpers.WebViewClient
import dev.brahmkshatriya.echo.common.helpers.WebViewRequest
import dev.brahmkshatriya.echo.common.models.NetworkRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.friwi.jcefmaven.CefAppBuilder
import me.friwi.jcefmaven.EnumProgress
import org.cef.CefApp
import org.cef.CefSettings
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.browser.CefMessageRouter
import org.cef.callback.CefQueryCallback
import org.cef.handler.CefDisplayHandlerAdapter
import org.cef.handler.CefLoadHandlerAdapter
import org.cef.handler.CefMessageRouterHandlerAdapter
import org.cef.handler.CefRequestHandlerAdapter
import org.cef.handler.CefResourceRequestHandler
import org.cef.handler.CefResourceRequestHandlerAdapter
import org.cef.misc.BoolRef
import org.cef.network.CefCookie
import org.cef.network.CefCookieManager
import org.cef.network.CefPostDataElement
import org.cef.network.CefRequest
import org.slf4j.LoggerFactory
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.io.File
import java.util.Base64
import java.util.Collections
import java.util.Vector
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.SwingUtilities

/**
 * Embedded Chromium (JCEF) used for web logins and for extensions that need a browser.
 * Chromium is downloaded on first use (about 100 MB) into the application data folder.
 */
class JcefWebView(private val installDir: File, private val cacheDir: File) : WebBrowser {
    private val log = LoggerFactory.getLogger(JcefWebView::class.java)
    private val initLock = Mutex()
    private val runLock = Mutex()
    private var app: CefApp? = null

    /** Progress of the first-time Chromium download, for the UI. */
    @Volatile override var status: String = ""
        private set

    private suspend fun app(): CefApp = initLock.withLock {
        app ?: withContext(Dispatchers.IO) {
            val builder = CefAppBuilder()
            builder.setInstallDir(installDir)
            builder.setProgressHandler { state: EnumProgress, percent: Float ->
                status = if (percent >= 0) "${state.name.lowercase()} ${percent.toInt()} %" else state.name.lowercase()
            }
            builder.cefSettings.windowless_rendering_enabled = false
            builder.cefSettings.root_cache_path = cacheDir.absolutePath
            builder.cefSettings.cache_path = File(cacheDir, "default").absolutePath
            builder.cefSettings.persist_session_cookies = false
            builder.cefSettings.log_severity = CefSettings.LogSeverity.LOGSEVERITY_DISABLE
            builder.build()
        }.also { app = it }
    }

    /** Runs [request] in a browser window (hidden unless [show]). Returns null when closed or timed out. */
    override suspend fun <T> run(title: String, show: Boolean, request: WebViewRequest<T>): T? = runLock.withLock {
        val cef = app()
        val result = CompletableDeferred<T?>()
        val intercepted = Collections.synchronizedList(mutableListOf<NetworkRequest>())
        val stopRegex = request.stopUrlRegex
        val client = cef.createClient()
        var stopped = false

        fun finish(url: String, browser: CefBrowser) {
            if (stopped) return
            stopped = true
            val net = NetworkRequest(url)
            when (request) {
                is WebViewRequest.Headers -> deliver(result) { request.onStop(intercepted.toList()) }
                is WebViewRequest.Cookie -> collectCookies(url) { cookie -> deliver(result) { request.onStop(net, cookie) } }
                is WebViewRequest.Evaluate -> browser.executeJavaScript(
                    "Promise.resolve((async () => { ${request.javascriptToEvaluate} })()).then(r => window.echoQuery({request: String(r ?? '')}), e => window.echoQuery({request: ''}));",
                    url, 0,
                )
            }
        }

        val routerConfig = CefMessageRouter.CefMessageRouterConfig("echoQuery", "echoQueryCancel")
        val router = CefMessageRouter.create(routerConfig, object : CefMessageRouterHandlerAdapter() {
            override fun onQuery(browser: CefBrowser, frame: CefFrame, id: Long, data: String, persistent: Boolean, callback: CefQueryCallback): Boolean {
                callback.success("")
                if (request is WebViewRequest.Evaluate) deliver(result) { request.onStop(NetworkRequest(browser.url), data.takeIf { it.isNotEmpty() }) }
                return true
            }
        })
        client.addMessageRouter(router)
        client.addRequestHandler(object : CefRequestHandlerAdapter() {
            override fun getResourceRequestHandler(
                browser: CefBrowser, frame: CefFrame, req: CefRequest, isNavigation: Boolean, isDownload: Boolean,
                initiator: String?, disable: BoolRef,
            ): CefResourceRequestHandler? {
                if (request !is WebViewRequest.Headers) return null
                return object : CefResourceRequestHandlerAdapter() {
                    override fun onBeforeResourceLoad(browser: CefBrowser, frame: CefFrame, r: CefRequest): Boolean {
                        if (request.interceptUrlRegex.containsMatchIn(r.url)) {
                            val headers = HashMap<String, String>().also { r.getHeaderMap(it) }
                            intercepted += NetworkRequest(r.url, headers, methodOf(r.method), bodyOf(r))
                        }
                        return false
                    }
                }
            }
        })
        client.addLoadHandler(object : CefLoadHandlerAdapter() {
            override fun onLoadStart(browser: CefBrowser, frame: CefFrame, type: CefRequest.TransitionType) {
                if (!frame.isMain) return
                (request as? WebViewRequest.Evaluate)?.javascriptToEvaluateOnPageStart?.let { browser.executeJavaScript(it, browser.url, 0) }
            }

            override fun onLoadEnd(browser: CefBrowser, frame: CefFrame, httpStatusCode: Int) {
                if (frame.isMain && stopRegex.containsMatchIn(browser.url)) finish(browser.url, browser)
            }
        })
        client.addDisplayHandler(object : CefDisplayHandlerAdapter() {
            override fun onAddressChange(browser: CefBrowser, frame: CefFrame, url: String) {
                if (frame.isMain && request !is WebViewRequest.Evaluate && stopRegex.containsMatchIn(url)) finish(url, browser)
            }
        })

        val initial = request.initialUrl
        require(initial.url.startsWith("https://") || initial.url.startsWith("http://")) { "Invalid login URL" }
        val browser = client.createBrowser(initial.url, false, false)
        dev.echodesktop.app.SystemLook.use()
        val frame = JFrame(title)
        withContext(Dispatchers.Main) {
            frame.defaultCloseOperation = JFrame.DISPOSE_ON_CLOSE
            val chosen = dev.echodesktop.app.platform.ChosenIcon.state.value
            frame.iconImages = if (chosen != null) FlowerArt.SIZES.map(chosen::picture) else if (dev.echodesktop.app.ui.m3.Look.material3) FlowerArt.icons() else VinylArt.icons()
            frame.layout = BorderLayout()
            if (show) frame.add(JLabel("  " + dev.echodesktop.app.i18n.tr("Sign in, the window closes by itself when done.")), BorderLayout.NORTH)
            frame.add(browser.uiComponent, BorderLayout.CENTER)
            frame.size = Dimension(900, 760)
            if (show) frame.setLocationRelativeTo(null) else { frame.isUndecorated = true; frame.setLocation(-20000, -20000); frame.type = java.awt.Window.Type.UTILITY }
            frame.addWindowListener(object : WindowAdapter() {
                override fun windowClosed(e: WindowEvent) { result.complete(null) }
            })
            frame.isVisible = true
        }
        try {
            if (show) result.await() else withTimeoutOrNull(request.maxTimeout.coerceIn(1_000, 120_000)) { result.await() }
        } finally {
            SwingUtilities.invokeLater {
                runCatching { browser.close(true) }
                frame.dispose()
                runCatching { client.removeMessageRouter(router); router.dispose(); client.dispose() }
            }
            if (request.dontCache) runCatching { CefCookieManager.getGlobalManager().deleteCookies("", "") }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Hands the browser result to the extension off the browser thread. */
    private fun <T> deliver(result: CompletableDeferred<T?>, block: suspend () -> T?) {
        scope.launch {
            runCatching { block() }.onSuccess { result.complete(it) }.onFailure { result.completeExceptionally(it) }
        }
    }

    private fun collectCookies(url: String, onDone: (String) -> Unit) {
        val cookies = mutableListOf<String>()
        val ok = CefCookieManager.getGlobalManager().visitUrlCookies(url, true) { cookie: CefCookie, count: Int, total: Int, _: BoolRef ->
            cookies += "${cookie.name}=${cookie.value}"
            if (count == total - 1) onDone(cookies.joinToString("; "))
            true
        }
        if (!ok) onDone("")
    }

    private fun methodOf(m: String?) = NetworkRequest.Method.entries.find { it.name.equals(m, true) } ?: NetworkRequest.Method.GET

    private fun bodyOf(r: CefRequest): String? = runCatching {
        val elements = Vector<CefPostDataElement>()
        r.postData?.getElements(elements) ?: return null
        val bytes = elements.flatMap { e -> ByteArray(e.bytesCount).also { e.getBytes(it.size, it) }.toList() }.toByteArray()
        Base64.getEncoder().encodeToString(bytes)
    }.getOrNull()

    override fun close() {
        runCatching { app?.dispose() }
        log.debug("JCEF closed")
    }

    /** [WebViewClient] given to extensions (hidden browser unless they ask to show it). */
    override fun clientFor(extensionName: String): WebViewClient = object : WebViewClient {
        override suspend fun await(showWebView: Boolean, reason: String, request: WebViewRequest<String>): Result<String?> =
            runCatching { run("$extensionName — $reason", showWebView, request) }
    }
}
