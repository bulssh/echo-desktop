package dev.echodesktop.app

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import dev.echodesktop.app.platform.FileChooser
import dev.echodesktop.app.ui.App
import dev.echodesktop.app.ui.EchoTheme
import dev.echodesktop.app.ui.components.LocalUiActive
import dev.echodesktop.app.ui.withCoverColours
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import kotlin.system.exitProcess

/** The one screen of Echo. What it shows is kept by [EchoApplication], so that it can close while music plays. */
class EchoActivity : ComponentActivity() {
    private val log = LoggerFactory.getLogger(EchoActivity::class.java)
    private val echo get() = application as EchoApplication
    private val visible = MutableStateFlow(true)

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        // The music of the phone can be read from now on.
        if (answers.any { (name, granted) -> granted && name != Manifest.permission.POST_NOTIFICATIONS }) echo.session.value?.actions?.refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this
        enableEdgeToEdge()
        FileChooser.attach(this)
        setContent { Root() }
        if (savedInstanceState == null) {
            handle(intent)
            askPermissions()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onStart() { super.onStart(); visible.value = true }
    override fun onStop() { visible.value = false; echo.saveQueue(); super.onStop() }
    override fun onDestroy() { if (current === this) current = null; super.onDestroy() }

    @Composable
    private fun Root() {
        val session = echo.session.collectAsState().value
        val failure by echo.failure.collectAsState()
        if (session == null) {
            // The same colours as the first picture of Android, until the services are ready.
            Box(Modifier.fillMaxSize().background(if (isSystemInDarkTheme()) Color(0xFF0E0E0D) else Color(0xFFE3E3E0)).padding(24.dp), contentAlignment = Alignment.Center) {
                failure?.let { Text("Echo could not start: ${it.message ?: it::class.simpleName}", color = MaterialTheme.colorScheme.error) }
            }
            return
        }
        val container = session.container
        SideEffect { session.actions.restart = ::restart }
        LaunchedEffect(session) {
            withFrameNanos { }
            echo.startServices()
        }
        LaunchedEffect(session) {
            container.launchRequests.collect { requests -> requests.forEach { LaunchHandler.handle(it, container, session.navigator, session.actions) } }
        }
        val theme by session.themeStore.settings.collectAsState()
        val shown by visible.collectAsState()
        val whole by session.actions.fullScreen.collectAsState()
        CompositionLocalProvider(LocalUiActive provides shown) {
            EchoTheme(withCoverColours(theme, container), isSystemInDarkTheme()) {
                Bars(MaterialTheme.colorScheme.onSurface.luminance() < 0.5f, whole)
                App(container, session.navigator, session.actions, session.themeStore, session.history)
            }
        }
    }

    /** The clock and the buttons of the phone in dark or in light, or nothing at all when the player takes the [whole] screen. */
    @Composable
    private fun Bars(light: Boolean, whole: Boolean) {
        LaunchedEffect(light) {
            val clear = Color.Transparent.toArgb()
            val style = if (light) SystemBarStyle.light(clear, clear) else SystemBarStyle.dark(clear)
            enableEdgeToEdge(style, style)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
        }
        LaunchedEffect(whole) {
            WindowCompat.getInsetsController(window, window.decorView).run {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (whole) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    /** Links and files that other applications open with Echo. */
    private fun handle(intent: Intent) {
        val openPlayer = intent.getBooleanExtra(OPEN_PLAYER, false)
        val uri = intent.data?.takeIf { intent.action == Intent.ACTION_VIEW }
        if (uri == null && !openPlayer) return
        lifecycleScope.launch {
            val session = echo.session.filterNotNull().first()
            if (openPlayer && session.container.player?.state?.value?.current != null) session.actions.nowPlayingOpen.value = true
            if (uri == null) return@launch
            runCatching {
                val argument = if (uri.scheme == "echo") uri.toString() else withContext(Dispatchers.IO) { FileChooser.copy(uri).path }
                session.container.launchRequests.emit(DeepLinks.parse(listOf(argument)))
            }.onFailure { log.warn("What was opened cannot be read", it); session.container.events.errors.tryEmit(it) }
        }
    }

    /** Asked together at the first launch: the music of the phone, and the notification of the player. */
    private fun askPermissions() {
        val wanted = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.READ_MEDIA_AUDIO)
                add(Manifest.permission.POST_NOTIFICATIONS)
            } else add(Manifest.permission.READ_EXTERNAL_STORAGE)
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        val asked = getPreferences(MODE_PRIVATE)
        if (wanted.isEmpty() || asked.getBoolean(ASKED, false)) return
        asked.edit().putBoolean(ASKED, true).apply()
        permissions.launch(wanted.toTypedArray())
    }

    /** The queue and the position are saved by the close; Android then opens a new Echo. */
    private fun restart() {
        val next = Intent.makeRestartActivityTask(ComponentName(this, EchoActivity::class.java))
        lifecycleScope.launch(Dispatchers.IO) {
            echo.session.value?.container?.close()
            withContext(Dispatchers.Main) {
                startActivity(next)
                exitProcess(0)
            }
        }
    }

    companion object {
        /** Asks for the player to be open: the touch of the notification. */
        const val OPEN_PLAYER = "open_player"
        private const val ASKED = "permissions_asked"

        /** The activity on screen, for the pages of the browser. */
        @Volatile var current: EchoActivity? = null
            private set
    }
}
