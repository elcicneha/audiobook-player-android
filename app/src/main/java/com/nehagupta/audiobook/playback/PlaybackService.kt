package com.nehagupta.audiobook.playback

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.os.Bundle
import androidx.core.content.getSystemService
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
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
import com.nehagupta.audiobook.R
import com.nehagupta.audiobook.prefs.UserPrefsRepository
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
 * Notification customization: the custom layout has five buttons —
 * prev_chapter (player command, SLOT_BACK_SECONDARY), skip_back (custom session
 * command, SLOT_BACK), play/pause (central, framework default), skip_fwd
 * (session command, SLOT_FORWARD), next_chapter (player command,
 * SLOT_FORWARD_SECONDARY). The skip-back/forward seconds and seek delta both
 * track the user's prefs live — the layout is rebuilt and re-applied via
 * [MediaSession.setCustomLayout] when prefs change.
 *
 * Two collaborators make this work across single-file and multi-chapter books:
 *  - [ChaptersAlwaysAvailablePlayer] wraps the player and reports
 *    COMMAND_SEEK_TO_PREVIOUS/NEXT_MEDIA_ITEM as always available so the
 *    chapter buttons stay rendered on a single-file book; their seeks fall
 *    back to seekTo(0) / no-op when there is no adjacent item.
 *  - [OrderedNotificationProvider] subclasses DefaultMediaNotificationProvider
 *    and overrides getMediaButtons so the SECONDARY-slot chapter buttons
 *    aren't dropped from the notification action list (the stock provider
 *    only emits BACK/CENTRAL/FORWARD when those are filled).
 *
 * Channel pre-creation: the notification channel is created before
 * DefaultMediaNotificationProvider's ensureNotificationChannel runs so we can
 * apply setBypassDnd(true) and lockscreenVisibility=PUBLIC. bypassDnd only
 * takes effect if the user separately grants notification-policy access.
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

        // Pre-create the channel so we can set bypassDnd before
        // DefaultMediaNotificationProvider's ensureNotificationChannel runs.
        // bypassDnd only takes effect if the user grants notification-policy
        // access, but is harmless otherwise — and it's the only way the media
        // notification can stay visible / interactive while DND is on.
        ensurePlaybackChannel()

        // Wrap the player so the system Media Controls UI always renders the
        // chapter prev/next buttons. Without this, the system filters out any
        // SECONDARY-slot button bound to a player command that the player
        // currently reports unavailable — which on a single-file book means
        // the chapter buttons disappear entirely instead of grayed out.
        // ChaptersAlwaysAvailablePlayer claims COMMAND_SEEK_TO_PREVIOUS/NEXT_
        // MEDIA_ITEM are always available, then no-ops in the seek methods
        // when the underlying player has no adjacent item.
        mediaSession = MediaSession.Builder(this, ChaptersAlwaysAvailablePlayer(player))
            .setCallback(SkipCallback())
            .build()

        // SYS-02: notification must remain visible after pause. Media3 1.10's
        // DefaultMediaNotificationProvider keeps the notification while the
        // session is active; the service stays foreground while a media item
        // is loaded. The OrderedNotificationProvider override emits buttons
        // in the exact in-app order [prev, skip_back, play, skip_fwd, next];
        // the stock provider's getMediaButtons drops SECONDARY-slot buttons
        // when BACK/FORWARD slots are filled, which would hide our chapter
        // prev/next entirely.
        val provider = OrderedNotificationProvider().apply {
            setSmallIcon(android.R.drawable.ic_media_play)
        }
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
        // Five buttons mapped onto the OEM widget's main transport row by
        // slot. Prev/next are bound to player commands so the system maps
        // them to ACTION_SKIP_TO_PREVIOUS / NEXT in PlaybackState — that's
        // what the OEM widget renders in the SECONDARY slots.
        // ChaptersAlwaysAvailablePlayer keeps those commands reported as
        // available even on single-file books, so the chapter buttons don't
        // disappear when there is no adjacent item; taps become silent no-ops
        // in that case (we accept this — there's no reliable way to render
        // the next button as visually disabled across OEM widgets).
        //
        // Note: the actual left→right rendering is up to each OEM widget. On
        // Samsung One UI the order ends up [skip_back, prev_chapter, play,
        // next_chapter, skip_fwd] rather than the in-app [prev, skip_back,
        // play, skip_fwd, next] order. We've left the slot annotations on
        // their natural meaning.
        val prevChapter = CommandButton.Builder(CommandButton.ICON_PREVIOUS)
            .setDisplayName("Previous chapter")
            .setPlayerCommand(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            .setSlots(CommandButton.SLOT_BACK_SECONDARY)
            .build()
        val backBtn = CommandButton.Builder(iconForBack(backSec))
            .setDisplayName("Back ${backSec}s")
            .setSessionCommand(SessionCommand(CMD_SKIP_BACK, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_BACK)
            .build()
        val fwdBtn = CommandButton.Builder(iconForForward(fwdSec))
            .setDisplayName("Forward ${fwdSec}s")
            .setSessionCommand(SessionCommand(CMD_SKIP_FWD, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_FORWARD)
            .build()
        val nextChapter = CommandButton.Builder(CommandButton.ICON_NEXT)
            .setDisplayName("Next chapter")
            .setPlayerCommand(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            .setSlots(CommandButton.SLOT_FORWARD_SECONDARY)
            .build()
        return ImmutableList.of(prevChapter, backBtn, fwdBtn, nextChapter)
    }

    /**
     * Map the user's skip-back duration to Media3's built-in numbered icons so
     * the notification glyph matches the in-app transport. 60s falls back to
     * the 30 glyph (Media3 doesn't ship a 60-variant) — same fallback the
     * Player screen uses with Replay30.
     */
    private fun iconForBack(sec: Int): Int = when (sec) {
        5 -> CommandButton.ICON_SKIP_BACK_5
        10 -> CommandButton.ICON_SKIP_BACK_10
        15 -> CommandButton.ICON_SKIP_BACK_15
        30, 60 -> CommandButton.ICON_SKIP_BACK_30
        else -> CommandButton.ICON_SKIP_BACK
    }

    private fun iconForForward(sec: Int): Int = when (sec) {
        5 -> CommandButton.ICON_SKIP_FORWARD_5
        10 -> CommandButton.ICON_SKIP_FORWARD_10
        15 -> CommandButton.ICON_SKIP_FORWARD_15
        30, 60 -> CommandButton.ICON_SKIP_FORWARD_30
        else -> CommandButton.ICON_SKIP_FORWARD
    }

    private fun ensurePlaybackChannel() {
        val nm = getSystemService<NotificationManager>() ?: return
        if (nm.getNotificationChannel(NOTIFICATION_CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            getString(R.string.playback_notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setShowBadge(false)
            setBypassDnd(true)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(channel)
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

    /**
     * Subclass of DefaultMediaNotificationProvider that emits the buttons in
     * the exact in-app Player order:
     *   prev_chapter | skip_back | play/pause | skip_fwd | next_chapter
     *
     * Why this is needed: the stock provider's getMediaButtons treats SLOT_BACK
     * and SLOT_FORWARD as the only "main row" slots — when those are filled by
     * our custom skip buttons, the SECONDARY-slot prev/next chapter buttons
     * get demoted to the tail of the action list and OEM media widgets (like
     * Samsung One UI's notification) drop them from the visible row entirely.
     * By overriding getMediaButtons we emit all five in the order we want and
     * the system / notification renders them as direct Notification.Actions.
     */
    private inner class OrderedNotificationProvider : DefaultMediaNotificationProvider(
        this@PlaybackService,
        NotificationIdProvider { DEFAULT_NOTIFICATION_ID },
        NOTIFICATION_CHANNEL_ID,
        R.string.playback_notification_channel_name,
    ) {
        override fun getMediaButtons(
            mediaSession: MediaSession,
            playerCommands: Player.Commands,
            customLayout: ImmutableList<CommandButton>,
            showPauseButton: Boolean,
        ): ImmutableList<CommandButton> {
            val prev = customLayout.firstOrNull {
                it.playerCommand == Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
            }
            val skipBack = customLayout.firstOrNull {
                it.sessionCommand?.customAction == CMD_SKIP_BACK
            }
            val skipFwd = customLayout.firstOrNull {
                it.sessionCommand?.customAction == CMD_SKIP_FWD
            }
            val next = customLayout.firstOrNull {
                it.playerCommand == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM
            }
            val playPause = CommandButton.Builder(
                if (showPauseButton) CommandButton.ICON_PAUSE else CommandButton.ICON_PLAY
            )
                .setDisplayName(if (showPauseButton) "Pause" else "Play")
                .setPlayerCommand(Player.COMMAND_PLAY_PAUSE)
                .setSlots(CommandButton.SLOT_CENTRAL)
                .build()

            val builder = ImmutableList.builder<CommandButton>()
            prev?.let(builder::add)
            skipBack?.let(builder::add)
            builder.add(playPause)
            skipFwd?.let(builder::add)
            next?.let(builder::add)
            return builder.build()
        }
    }

    /**
     * A [ForwardingPlayer] that always reports COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
     * and COMMAND_SEEK_TO_NEXT_MEDIA_ITEM as available, regardless of what the
     * underlying player thinks. This is the only way to keep the chapter
     * prev/next buttons rendered in the system Media Controls UI on a
     * single-file book — Android's MediaSession layer maps player commands to
     * PlaybackState.ACTION_SKIP_TO_PREVIOUS / NEXT, and OEM media widgets only
     * render those positions when the corresponding action bit is set.
     *
     * Behavior when the underlying player has no adjacent media item:
     *  - prev: falls back to seekTo(0) so a single-file book still snaps to
     *    the start (matches the in-app smart-back behavior past the first
     *    few seconds).
     *  - next: silent no-op — button is visible but tap does nothing, which
     *    is the "disabled but still there" UX the design calls for.
     */
    private class ChaptersAlwaysAvailablePlayer(player: Player) : ForwardingPlayer(player) {
        override fun getAvailableCommands(): Player.Commands =
            super.getAvailableCommands().buildUpon()
                .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                .build()

        override fun isCommandAvailable(command: Int): Boolean =
            when (command) {
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> true
                else -> super.isCommandAvailable(command)
            }

        override fun seekToPreviousMediaItem() {
            if (super.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)) {
                super.seekToPreviousMediaItem()
            } else if (super.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)) {
                super.seekTo(0L)
            }
        }

        override fun seekToNextMediaItem() {
            if (super.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)) {
                super.seekToNextMediaItem()
            }
        }
    }

    companion object {
        const val NOTIFICATION_CHANNEL_ID = "music_playback"
        private const val CMD_SKIP_BACK = "com.nehagupta.audiobook.SKIP_BACK"
        private const val CMD_SKIP_FWD = "com.nehagupta.audiobook.SKIP_FORWARD"
    }
}
