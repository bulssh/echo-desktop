package dev.echodesktop.app.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dev.echodesktop.app.MainActivity
import dev.echodesktop.core.playback.PlayerController
import dev.echodesktop.core.playback.RemoteCommand
import dev.echodesktop.core.playback.SystemMediaControls
import dev.echodesktop.core.playback.SystemMediaState
import org.slf4j.LoggerFactory

/** What the phone shows of the player: notification, lock screen, headset, watch and car. */
@OptIn(UnstableApi::class)
class PlaybackSession(private val context: Context, private val controller: PlayerController) : SystemMediaControls {
    private val log = LoggerFactory.getLogger(PlaybackSession::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val shown = ShownPlayer()
    @Volatile private var closed = false

    init {
        main.post {
            if (closed) return@post
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java).putExtra(MainActivity.OPEN_PLAYER, true), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            session = MediaSession.Builder(context, Buttons(shown)).setSessionActivity(open).build()
        }
    }

    override fun update(state: SystemMediaState?) {
        main.post {
            if (closed) return@post
            shown.show(state)
            if (state?.isPlaying == true && !PlaybackService.running) startService()
        }
    }

    /** The service keeps the music alive once Echo leaves the screen. */
    private fun startService() {
        runCatching { context.startService(Intent(context, PlaybackService::class.java)) }
            .onFailure { log.warn("The playback service cannot start from here: {}", it.toString()) }
    }

    override fun close() {
        closed = true
        main.post {
            context.stopService(Intent(context, PlaybackService::class.java))
            session?.release()
            session = null
        }
    }

    /** The queue belongs to Echo: Android only sees the song being played, and gives its buttons back. */
    private inner class ShownPlayer : SimpleBasePlayer(Looper.getMainLooper()) {
        private var state: SystemMediaState? = null
        private var since = 0L

        fun show(new: SystemMediaState?) {
            state = new
            since = System.nanoTime()
            invalidateState()
        }

        private fun position(now: SystemMediaState): Long {
            val passed = if (now.isPlaying && !now.isWaiting) (System.nanoTime() - since) / 1_000_000 else 0
            return (now.positionMs + passed).coerceIn(0, now.durationMs ?: Long.MAX_VALUE)
        }

        override fun getState(): State {
            val now = state
            val builder = State.Builder().setAvailableCommands(COMMANDS)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build())
            if (now == null) return builder.setPlaybackState(Player.STATE_IDLE).build()
            val metadata = MediaMetadata.Builder().setTitle(now.title).setArtist(now.artist).setArtworkUri(now.cover?.toUri()).build()
            val item = MediaItemData.Builder(now.title to now.artist)
                .setMediaItem(MediaItem.Builder().setMediaId("current").setMediaMetadata(metadata).build())
                .setMediaMetadata(metadata)
                .setDurationUs(now.durationMs?.let { it * 1000 } ?: C.TIME_UNSET)
                .setIsSeekable(now.durationMs != null).setIsDynamic(now.durationMs == null)
                .build()
            val position = position(now)
            return builder.setPlaylist(listOf(item)).setCurrentMediaItemIndex(0).setPlaybackState(if (now.isWaiting) Player.STATE_BUFFERING else Player.STATE_READY)
                .setPlayWhenReady(now.isPlaying, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setContentPositionMs(if (now.isPlaying && !now.isWaiting) PositionSupplier.getExtrapolating(position, 1f) else PositionSupplier.getConstant(position))
                .build()
        }

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> = done {
            controller.onRemoteCommand(if (playWhenReady) RemoteCommand.Play else RemoteCommand.Pause)
        }

        override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> = done {
            if (positionMs != C.TIME_UNSET) controller.seekTo(positionMs)
        }

        override fun handlePrepare(): ListenableFuture<*> = done {}
        override fun handleStop(): ListenableFuture<*> = done { controller.onRemoteCommand(RemoteCommand.Stop) }

        private fun done(action: () -> Unit): ListenableFuture<*> {
            action()
            // What Echo answers comes with the next state.
            return Futures.immediateVoidFuture()
        }
    }

    /** A list of one song has no next one: these buttons go straight to Echo. */
    private inner class Buttons(player: Player) : ForwardingPlayer(player) {
        override fun seekToNext() = controller.onRemoteCommand(RemoteCommand.Next)
        override fun seekToNextMediaItem() = controller.onRemoteCommand(RemoteCommand.Next)
        override fun seekToPrevious() = controller.onRemoteCommand(RemoteCommand.Previous)
        override fun seekToPreviousMediaItem() = controller.onRemoteCommand(RemoteCommand.Previous)
    }

    companion object {
        /** Null while nothing can be played. */
        @Volatile var session: MediaSession? = null
            private set

        private val COMMANDS = Player.Commands.Builder().addAll(
            Player.COMMAND_PLAY_PAUSE, Player.COMMAND_PREPARE, Player.COMMAND_STOP, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD,
            Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_METADATA, Player.COMMAND_GET_TIMELINE, Player.COMMAND_GET_AUDIO_ATTRIBUTES, Player.COMMAND_RELEASE,
        ).build()
    }
}
