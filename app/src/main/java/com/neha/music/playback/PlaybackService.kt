package com.neha.music.playback

import android.content.Intent
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.neha.music.R
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * MediaSessionService hosting the app's single ExoPlayer instance.
 *
 * Lifecycle:
 *  - onCreate: build MediaSession, attach DefaultMediaNotificationProvider configured
 *    to keep the notification visible while the player is paused (SYS-02).
 *  - onGetSession: hand the active session to MediaController clients (the in-app
 *    bridge in 02-03, plus system media controls / Bluetooth headsets via SYS-05/06).
 *  - onTaskRemoved: keep the service alive if the player still has media items so the
 *    user can resume from the notification (SYS-03 — only swipe dismisses the
 *    notification). If the player is empty/stopped, allow the service to stop.
 *  - onDestroy: release session and player.
 */
@AndroidEntryPoint
class PlaybackService : MediaSessionService() {

    @Inject lateinit var player: ExoPlayer

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()

        mediaSession = MediaSession.Builder(this, player).build()

        // SYS-02: notification must remain visible after pause. Media3 1.10's
        // DefaultMediaNotificationProvider keeps the notification while the
        // session is active; the service stays foreground while a media item
        // is loaded.
        val provider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(NOTIFICATION_CHANNEL_ID)
            .setChannelName(R.string.playback_notification_channel_name)
            .build()
            .apply { setSmallIcon(android.R.drawable.ic_media_play) }
        setMediaNotificationProvider(provider)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        // SYS-03: do NOT auto-dismiss while there is loaded media — the user
        // must be able to resume from the lock-screen / notification after
        // swiping the task away. Only stop the service if the player is empty
        // and not playing.
        val p = mediaSession?.player ?: return super.onTaskRemoved(rootIntent)
        if (p.playWhenReady.not() && p.mediaItemCount == 0) {
            stopSelf()
        }
        // Otherwise: do not call stopSelf — the service continues, the
        // notification remains, the user can swipe it to dismiss.
    }

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    companion object {
        const val NOTIFICATION_CHANNEL_ID = "music_playback"
    }
}
