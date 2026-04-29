package com.neha.music.playback

import android.content.Intent
import android.os.Bundle
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.MediaSessionService
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.neha.music.R
import com.neha.music.prefs.UserPrefsRepository
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * MediaSessionService hosting the app's single ExoPlayer instance.
 *
 * Lifecycle:
 *  - onCreate: build MediaSession, attach DefaultMediaNotificationProvider configured
 *    to keep the notification visible while the player is paused (SYS-02), and attach
 *    the ProgressWriter to the player.
 *  - onGetSession: hand the active session to MediaController clients (the in-app
 *    bridge in 02-03, plus system media controls / Bluetooth headsets via SYS-05/06).
 *  - onTaskRemoved: keep the service alive if the player still has media items so the
 *    user can resume from the notification (SYS-03 — only swipe dismisses the
 *    notification). Fire a non-blocking ProgressWriter.writeOnce() so OEMs that kill
 *    the process on task swipe (without onDestroy) still bound progress loss.
 *  - onDestroy: synchronously flush ProgressWriter (PLY-08), then release session and
 *    player.
 *
 * Notification customization: a [SkipCallback] declares two custom session commands
 * (skip-back / skip-forward) that the system notification + lock-screen surface as
 * primary back/forward buttons. The displayed seconds and the actual seek delta both
 * track the user's skip-duration preferences live — when the prefs change the layout
 * is rebuilt and re-applied via [MediaSession.setCustomLayout].
 */
@AndroidEntryPoint
class PlaybackService : MediaSessionService() {

    @Inject lateinit var player: ExoPlayer
    @Inject lateinit var progressWriter: ProgressWriter
    @Inject lateinit var userPrefsRepository: UserPrefsRepository

    private var mediaSession: MediaSession? = null

    @Volatile private var skipBackMs: Long = 30_000L
    @Volatile private var skipForwardMs: Long = 30_000L

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()

        mediaSession = MediaSession.Builder(this, player)
            .setCallback(SkipCallback())
            .build()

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

        // PLY-08 / PLY-11: persist position on play/pause/transition/destroy.
        progressWriter.attach(player)

        // Track skip-duration prefs and rebuild the notification's custom layout each
        // time they change. Audible/Spotify-style: the back/forward buttons reflect
        // the user's configured ±10/30/60s.
        serviceScope.launch {
            userPrefsRepository.flow
                .map { it.skipBackSeconds to it.skipForwardSeconds }
                .distinctUntilChanged()
                .collect { (back, fwd) ->
                    skipBackMs = back * 1000L
                    skipForwardMs = fwd * 1000L
                    mediaSession?.setCustomLayout(buildCustomLayout(back, fwd))
                }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Task-swipe code path: on some OEMs the process is killed without onDestroy,
        // so the synchronous flush() in onDestroy may never run. Fire a single
        // non-blocking writeOnce() to bound progress loss on this path. Use launch
        // (not runBlocking) — onTaskRemoved must not block, or the system ANRs the
        // service. Worst case: process is killed before the write lands, and we fall
        // back to whatever the 5s ticker last persisted (still inside the 10s SLA).
        if (CurrentBook.get() != null) {
            serviceScope.launch { progressWriter.writeOnce() }
        }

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
        // PLY-08: synchronously persist final position BEFORE releasing the player.
        progressWriter.flush()
        progressWriter.shutdown()
        serviceScope.cancel()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    private fun buildCustomLayout(backSec: Int, fwdSec: Int): ImmutableList<CommandButton> {
        val backBtn = CommandButton.Builder(iconForBack(backSec))
            .setDisplayName("Back ${backSec}s")
            .setCustomIconResId(R.drawable.ic_skip_back)
            .setSessionCommand(SessionCommand(CMD_SKIP_BACK, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_BACK)
            .build()
        val fwdBtn = CommandButton.Builder(iconForForward(fwdSec))
            .setDisplayName("Forward ${fwdSec}s")
            .setCustomIconResId(R.drawable.ic_skip_forward)
            .setSessionCommand(SessionCommand(CMD_SKIP_FWD, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_FORWARD)
            .build()
        return ImmutableList.of(backBtn, fwdBtn)
    }

    /** Map the user's skip-back duration to Media3's built-in numbered icons. */
    private fun iconForBack(sec: Int): Int = when (sec) {
        10 -> CommandButton.ICON_SKIP_BACK_10
        30 -> CommandButton.ICON_SKIP_BACK_30
        else -> CommandButton.ICON_SKIP_BACK
    }

    private fun iconForForward(sec: Int): Int = when (sec) {
        10 -> CommandButton.ICON_SKIP_FORWARD_10
        30 -> CommandButton.ICON_SKIP_FORWARD_30
        else -> CommandButton.ICON_SKIP_FORWARD
    }

    private fun seekRelative(deltaMs: Long) {
        val current = player.currentPosition.coerceAtLeast(0L)
        val duration = player.duration.coerceAtLeast(0L)
        val target = (current + deltaMs).coerceIn(
            0L,
            if (duration > 0) duration else Long.MAX_VALUE,
        )
        player.seekTo(player.currentMediaItemIndex, target.coerceAtLeast(0L))
    }

    /**
     * Augments the default session callback with two custom commands. The standard
     * play/pause and timeline behavior is unchanged — we only add the skip buttons,
     * mirror them onto every connecting controller, and translate them back into a
     * relative seek when the user taps them from the notification or lock screen.
     */
    private inner class SkipCallback : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val available = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
                .buildUpon()
                .add(SessionCommand(CMD_SKIP_BACK, Bundle.EMPTY))
                .add(SessionCommand(CMD_SKIP_FWD, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(available)
                .setCustomLayout(
                    buildCustomLayout(
                        (skipBackMs / 1000L).toInt(),
                        (skipForwardMs / 1000L).toInt(),
                    )
                )
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                CMD_SKIP_BACK -> {
                    seekRelative(-skipBackMs)
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                CMD_SKIP_FWD -> {
                    seekRelative(+skipForwardMs)
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
        }
    }

    companion object {
        const val NOTIFICATION_CHANNEL_ID = "music_playback"
        private const val CMD_SKIP_BACK = "com.neha.music.SKIP_BACK"
        private const val CMD_SKIP_FWD = "com.neha.music.SKIP_FORWARD"
    }
}
