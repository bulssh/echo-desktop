package dev.echodesktop.app.platform

import dev.echodesktop.app.web.JcefWebView
import dev.echodesktop.app.web.WebBrowser
import dev.echodesktop.core.AppConfig
import dev.echodesktop.core.AppPaths
import dev.echodesktop.core.playback.AudioEngine
import dev.echodesktop.core.playback.LiveSound
import dev.echodesktop.core.playback.PlayerController
import dev.echodesktop.core.playback.SystemMediaControls
import dev.echodesktop.platformwindows.OutputLoss
import dev.echodesktop.platformwindows.WindowsAudioOutput
import dev.echodesktop.platformwindows.WindowsMediaControls
import dev.echodesktop.platformwindows.WindowsNetwork
import dev.echodesktop.platformwindows.WindowsPlatform
import dev.echodesktop.playback.StreamProxy
import dev.echodesktop.playback.mpv.MpvEngine
import dev.echodesktop.playback.mpv.MpvLiveSound
import dev.echodesktop.playback.mpv.SoundDecoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import java.io.File
import java.util.concurrent.Executors

/** True in the desktop application: windows, tray, keyboard and mouse. */
const val IS_DESKTOP = true

/** Processors of a phone, which has its own build of some extensions; null on the desktop. */
fun deviceAbis(): List<String>? = null

/** [audioOutput] is an mpv audio output driver; null lets mpv choose. Fails when libmpv cannot be loaded. */
fun createEngine(paths: AppPaths, config: AppConfig, audioOutput: String?): AudioEngine = MpvEngine(
    File(paths.cache, "mpv"), audioOutput = audioOutput,
    bufferMb = config.playback.bufferMb, networkTimeoutSeconds = config.playback.networkTimeoutSeconds,
)

/** Keyboard media keys, headset buttons and the Windows media overlay; null where there are none. */
fun createMediaControls(player: PlayerController): SystemMediaControls? =
    if (WindowsPlatform.isWindows) WindowsMediaControls(onCommand = player::onRemoteCommand, onSeek = player::seekTo) else null

/** Embedded browser, created lazily (Chromium is downloaded on first use). */
fun createBrowser(paths: AppPaths): WebBrowser = JcefWebView(File(paths.root, "chromium"), File(paths.cache, "web"))

/** Whether the connection is limited (phone hotspot…); null when the system does not say. */
fun isMetered(): Boolean? = if (WindowsPlatform.isWindows) WindowsNetwork.isMetered() else null

/** Folder of the models that hear the words of a song; they come with the installer. */
fun voiceModels(): File = File(System.getProperty("compose.application.resources.dir").orEmpty(), "voice")

/** Sound of [source] as the models want it, written to [target]. */
fun decodeSound(source: String, target: File, stopped: () -> Boolean) = SoundDecoder.decode(source, target, stopped)

/** The sound of the stations that [engine] plays, for what listens to it; null where it cannot be had. */
fun liveSound(proxy: StreamProxy, folder: File, scope: CoroutineScope, engine: AudioEngine): LiveSound? = MpvLiveSound(proxy, folder, scope, engine::streamStart)

/** Pauses when the headphones being used go away, rather than playing on the speakers. */
fun watchOutput(scope: CoroutineScope, engine: AudioEngine, player: PlayerController, wanted: () -> Boolean) {
    if (!WindowsPlatform.isWindows) return
    val log = LoggerFactory.getLogger("dev.echodesktop.app.AudioOutput")
    // Windows wants its audio objects used from the thread that opened them.
    val thread = Executors.newSingleThreadExecutor { r -> Thread(r, "audio-output").apply { isDaemon = true } }.asCoroutineDispatcher()
    scope.launch(thread) {
        engine.state.map { !it.isPaused && !it.isIdle }.distinctUntilChanged().collectLatest { playing ->
            if (!playing) return@collectLatest
            try {
                WindowsAudioOutput().use { output ->
                    val loss = OutputLoss(output::isActive)
                    while (true) {
                        if (loss.look(output.defaultId()) && wanted()) {
                            log.info("The audio output in use is gone: paused")
                            player.pause()
                        }
                        delay(500)
                    }
                }
            } catch (e: IllegalStateException) {
                if (e is CancellationException) throw e
                log.warn("The audio output cannot be watched", e)
            }
        }
    }
}

/** Opens Echo, hidden, with the session of the user. */
fun setStartsWithSystem(enabled: Boolean) = dev.echodesktop.platformwindows.AutoStart.set(dev.echodesktop.platformwindows.ProtocolRegistration.launcher(), enabled)
