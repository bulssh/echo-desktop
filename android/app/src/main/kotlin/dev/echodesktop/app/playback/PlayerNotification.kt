package dev.echodesktop.app.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.widget.RemoteViews
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaStyleNotificationHelper
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.ListenableFuture
import dev.echodesktop.app.R
import dev.echodesktop.app.i18n.tr

/**
 * The song and its buttons on one line, in the notifications and on the locked screen. Without the media style on purpose:
 * since Android 13 the system draws the ones that have it by itself, in a large card that cannot be made smaller.
 * The phones of Samsung are the exception since One UI 7: that style is what puts the song in the small "Now bar"
 * at the bottom of the locked screen.
 */
@OptIn(UnstableApi::class)
internal class PlayerNotification(private val context: Context) : MediaNotification.Provider {
    private val main = Handler(Looper.getMainLooper())
    private val power = context.getSystemService(PowerManager::class.java)
    private var cover: Pair<Any, Bitmap?>? = null
    private var tick: Runnable? = null
    private val nowBar = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM && Build.MANUFACTURER.equals("samsung", ignoreCase = true)

    init {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            // Android hides from the locked screen what is of low importance: this one is higher, but makes no sound.
            NotificationChannel(CHANNEL, tr("Playback"), NotificationManager.IMPORTANCE_DEFAULT).apply {
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
    }

    override fun createNotification(
        session: MediaSession, buttons: ImmutableList<CommandButton>, actions: MediaNotification.ActionFactory, onChanged: MediaNotification.Provider.Callback,
    ): MediaNotification {
        val again = { onChanged.onNotificationChanged(build(session, actions)) }
        val metadata = session.player.mediaMetadata
        val uri = metadata.artworkUri
        if (cover?.first != (uri ?: NONE)) {
            cover = (uri ?: NONE) to null
            session.bitmapLoader.loadBitmapFromMetadata(metadata)?.let { loading ->
                loading.addListener({ picture(loading)?.let { if (cover?.first == uri) { cover = (uri ?: NONE) to it; again() } } }, main::post)
            }
        }
        follow(session, again)
        return build(session, actions)
    }

    /** The line that shows how far the song is moves on by itself, while someone may see it. */
    private fun follow(session: MediaSession, again: () -> Unit) {
        tick?.let(main::removeCallbacks)
        tick = null
        if (nowBar || !session.player.isPlaying) return // The system moves its own line.
        tick = object : Runnable {
            override fun run() {
                if (!PlaybackService.running || !session.player.isPlaying) return
                if (power.isInteractive) again()
                main.postDelayed(this, EVERY)
            }
        }.also { main.postDelayed(it, EVERY) }
    }

    private fun build(session: MediaSession, actions: MediaNotification.ActionFactory): MediaNotification {
        val player = session.player
        val song = player.mediaMetadata
        val playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED && player.playbackState != Player.STATE_IDLE
        if (nowBar) return MediaNotification(ID, mediaStyle(session, actions, playing))
        val view = RemoteViews(context.packageName, R.layout.notification_player).apply {
            // Before Android 12 the line goes from one edge of the notification to the other.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) (16 * context.resources.displayMetrics.density).toInt().let { setViewPadding(R.id.player, it, 0, it / 2, 0) }
            setTextViewText(R.id.title, song.title ?: "Echo")
            setTextViewText(R.id.artist, song.artist ?: "")
            cover?.second?.let { setImageViewBitmap(R.id.cover, it) } ?: setImageViewResource(R.id.cover, R.drawable.ic_launcher_foreground)
            setImageViewResource(R.id.play, if (playing) R.drawable.ic_pause else R.drawable.ic_play)
            setContentDescription(R.id.play, tr(if (playing) "Pause" else "Play"))
            setContentDescription(R.id.previous, tr("Previous"))
            setContentDescription(R.id.next, tr("Next"))
            val duration = player.duration
            setProgressBar(R.id.progress, 1000, if (duration == C.TIME_UNSET || duration <= 0) 0 else (player.currentPosition * 1000 / duration).toInt().coerceIn(0, 1000), false)
            mapOf(R.id.previous to Player.COMMAND_SEEK_TO_PREVIOUS, R.id.play to Player.COMMAND_PLAY_PAUSE, R.id.next to Player.COMMAND_SEEK_TO_NEXT).forEach { (button, command) ->
                setOnClickPendingIntent(button, actions.createMediaActionPendingIntent(session, command.toLong()))
            }
        }
        return MediaNotification(ID, base(session, playing).setCustomContentView(view).setCustomBigContentView(view).build())
    }

    private fun base(session: MediaSession, playing: Boolean) = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(session.player.mediaMetadata.title).setContentText(session.player.mediaMetadata.artist)
        .setContentIntent(session.sessionActivity).setVisibility(NotificationCompat.VISIBILITY_PUBLIC).setCategory(NotificationCompat.CATEGORY_TRANSPORT)
        .setOngoing(playing).setOnlyAlertOnce(true).setShowWhen(false)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

    private fun mediaStyle(session: MediaSession, actions: MediaNotification.ActionFactory, playing: Boolean): Notification {
        fun action(icon: Int, label: String, command: Int) = NotificationCompat.Action(icon, tr(label), actions.createMediaActionPendingIntent(session, command.toLong()))
        return base(session, playing).setLargeIcon(cover?.second)
            .addAction(action(R.drawable.ic_previous, "Previous", Player.COMMAND_SEEK_TO_PREVIOUS))
            .addAction(action(if (playing) R.drawable.ic_pause else R.drawable.ic_play, if (playing) "Pause" else "Play", Player.COMMAND_PLAY_PAUSE))
            .addAction(action(R.drawable.ic_next, "Next", Player.COMMAND_SEEK_TO_NEXT))
            .setStyle(MediaStyleNotificationHelper.MediaStyle(session).setShowActionsInCompactView(0, 1, 2)).build()
    }

    override fun handleCustomCommand(session: MediaSession, action: String, extras: Bundle): Boolean = false

    private fun picture(loading: ListenableFuture<Bitmap>): Bitmap? = runCatching { loading.get().let { if (nowBar) it else it.rounded() } }.getOrNull()

    /** Small, because a notification may not carry much, and with the corners of the covers of Echo. */
    private fun Bitmap.rounded(): Bitmap {
        val side = minOf(width, height)
        // A picture kept by the graphics chip cannot be drawn here.
        val own = if (config == Bitmap.Config.HARDWARE) copy(Bitmap.Config.ARGB_8888, false) else this
        val square = Bitmap.createBitmap(own, (width - side) / 2, (height - side) / 2, side, side).scale(SIDE, SIDE)
        val out = createBitmap(SIDE, SIDE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(square, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        Canvas(out).drawRoundRect(0f, 0f, SIDE.toFloat(), SIDE.toFloat(), SIDE * 0.27f, SIDE * 0.27f, paint)
        return out
    }

    private companion object {
        const val CHANNEL = "player"
        const val ID = 1001
        const val EVERY = 5_000L
        const val SIDE = 160
        val NONE = Any()
    }
}
