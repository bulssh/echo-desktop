package dev.echodesktop.app.playback

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import dev.echodesktop.app.EchoApplication
import dev.echodesktop.app.R

/** Keeps Echo playing when it is not on screen, with its notification. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    override fun onCreate() {
        super.onCreate()
        running = true
        setMediaNotificationProvider(DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_notification) })
        PlaybackSession.session?.let(::addSession)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = PlaybackSession.session

    override fun onDestroy() {
        running = false
        EchoApplication.instance.saveQueue()
        // The session belongs to the application, not to this service.
        PlaybackSession.session?.let { if (isSessionAdded(it)) removeSession(it) }
        super.onDestroy()
    }

    companion object {
        @Volatile var running = false
            private set
    }
}
