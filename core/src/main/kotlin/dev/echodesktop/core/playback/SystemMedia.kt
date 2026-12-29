package dev.echodesktop.core.playback

import dev.brahmkshatriya.echo.common.models.ImageHolder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy

/** Buttons of the operating system media controls: keyboard media keys, headset buttons, media overlay. */
enum class RemoteCommand { Play, Pause, Stop, Next, Previous }

/** What the operating system shows about the player. */
data class SystemMediaState(
    val title: String,
    val artist: String?,
    /** `http(s):` address or `file:` URI of the cover. */
    val cover: String?,
    val isPlaying: Boolean,
    val positionMs: Long,
    val durationMs: Long?,
    /** Nothing is heard yet, or no more, until the sound arrives: the position does not move. */
    val isWaiting: Boolean = false,
)

/** Media session of the operating system (SMTC on Windows). Implementations must be thread-safe. */
interface SystemMediaControls : AutoCloseable {
    /** Publishes [state]; null means there is nothing to play, so the media keys go to other applications. */
    fun update(state: SystemMediaState?)
}

/** The system extrapolates the position by itself: refreshing it every few seconds is enough. */
private const val POSITION_REFRESH_MS = 5_000L

/** State for [SystemMediaControls], emitted only when something the system shows has changed. */
fun PlayerController.systemMedia(): Flow<SystemMediaState?> = combine(state, engineState) { player, engine ->
    val item = player.current ?: return@combine null
    val track = player.shown ?: item.track
    SystemMediaState(
        title = track.title,
        artist = player.byline?.ifEmpty { null },
        cover = when (val cover = track.cover ?: item.track.cover) {
            is ImageHolder.NetworkRequestImageHolder -> cover.request.url
            is ImageHolder.ResourceUriImageHolder -> cover.uri
            else -> null
        },
        isPlaying = !engine.isPaused,
        positionMs = engine.positionMs,
        durationMs = if (player.isLive) null else engine.durationMs ?: track.duration,
        isWaiting = !engine.isPaused && (player.isLoading || engine.isBuffering),
    )
}.distinctUntilChangedBy { it?.copy(positionMs = it.positionMs / POSITION_REFRESH_MS) }
