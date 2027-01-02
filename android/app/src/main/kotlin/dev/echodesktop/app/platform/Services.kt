package dev.echodesktop.app.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.ConnectivityManager
import androidx.core.content.ContextCompat
import dev.echodesktop.app.EchoApplication
import dev.echodesktop.app.playback.Media3Engine
import dev.echodesktop.app.playback.PlaybackSession
import dev.echodesktop.app.web.AndroidBrowser
import dev.echodesktop.app.web.WebBrowser
import dev.echodesktop.core.AppConfig
import dev.echodesktop.core.AppPaths
import dev.echodesktop.core.playback.AudioEngine
import dev.echodesktop.core.playback.PlayerController
import dev.echodesktop.core.playback.SystemMediaControls
import kotlinx.coroutines.CoroutineScope
import java.io.File

const val IS_DESKTOP = false

/** Processors of this phone, best first: some extensions have one build for each. */
fun deviceAbis(): List<String>? = android.os.Build.SUPPORTED_ABIS.toList()

@Suppress("UNUSED_PARAMETER")
fun createEngine(paths: AppPaths, config: AppConfig, audioOutput: String?): AudioEngine = Media3Engine(EchoApplication.instance, config)

/** Notification, lock screen, headset buttons and watches. */
fun createMediaControls(player: PlayerController): SystemMediaControls? = PlaybackSession(EchoApplication.instance, player)

@Suppress("UNUSED_PARAMETER")
fun createBrowser(paths: AppPaths): WebBrowser = AndroidBrowser

fun isMetered(): Boolean? = EchoApplication.instance.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered

/** What hears the words of a song, once the person wants it (voice/SongListening.kt). */
fun voiceModels(): File = File(EchoApplication.instance.filesDir, "voice")

fun decodeSound(source: String, target: File, stopped: () -> Boolean): Boolean = SongDecoder.decode(source, target, stopped)

/** Android warns before the sound moves from the headphones to the speaker. */
@Suppress("UNUSED_PARAMETER")
fun watchOutput(scope: CoroutineScope, engine: AudioEngine, player: PlayerController, wanted: () -> Boolean) {
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { if (wanted()) player.pause() }
    }
    ContextCompat.registerReceiver(EchoApplication.instance, receiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
}

@Suppress("UNUSED_PARAMETER")
fun setStartsWithSystem(enabled: Boolean) = Unit

/** Not on phones yet: no subtitles for the stations there. */
@Suppress("UNUSED_PARAMETER")
fun liveSound(proxy: dev.echodesktop.playback.StreamProxy, folder: File, scope: kotlinx.coroutines.CoroutineScope, engine: AudioEngine): dev.echodesktop.core.playback.LiveSound? = null
