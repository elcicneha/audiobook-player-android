package com.neha.music.playback

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.neha.music.di.MainDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Coroutine-friendly handle to PlaybackService. Holds a single MediaController bound to
 * the service's MediaSession. Hilt @Singleton — same instance across ViewModels.
 *
 * All Player API calls must run on the application's "looper" thread (Main here, since
 * the controller is built with the application context). We bounce through @MainDispatcher
 * for every operation that touches the MediaController.
 *
 * Connection lifecycle:
 *  - connect() is idempotent; first call awaits the ListenableFuture; subsequent calls
 *    return the existing controller.
 *  - release() can be called on app process shutdown (Phase 4/5 will own this).
 */
@Singleton
class PlaybackController @Inject constructor(
    @ApplicationContext private val context: Context,
    @MainDispatcher private val mainDispatcher: CoroutineDispatcher
) {

    private val scope = CoroutineScope(SupervisorJob() + mainDispatcher)
    private val connectMutex = Mutex()
    private var controller: MediaController? = null

    private val _state = MutableStateFlow(PlaybackState.EMPTY)
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    suspend fun connect(): MediaController = connectMutex.withLock {
        controller?.let { return@withLock it }
        val token = SessionToken(
            context,
            ComponentName(context, PlaybackService::class.java)
        )
        val newController = withContext(mainDispatcher) {
            MediaController.Builder(context, token).buildAsync().await()
        }
        newController.addListener(StateBridge())
        controller = newController
        // Initial state push.
        _state.value = snapshot(newController, isConnected = true)
        newController
    }

    /** Set the playlist (one MediaItem per file/chapter), prepare, and start playback. */
    suspend fun play(items: List<MediaItem>, startIndex: Int = 0, startPositionMs: Long = 0L) {
        val c = connect()
        withContext(mainDispatcher) {
            c.setMediaItems(items, startIndex, startPositionMs)
            c.prepare()
            c.play()
        }
    }

    suspend fun pause() {
        val c = controller ?: return
        withContext(mainDispatcher) { c.pause() }
    }

    suspend fun resume() {
        val c = controller ?: return
        withContext(mainDispatcher) { c.play() }
    }

    /** PLY-11: cross-file seeking via (fileIndex, positionMs). */
    suspend fun seekTo(fileIndex: Int, positionMs: Long) {
        val c = controller ?: return
        withContext(mainDispatcher) { c.seekTo(fileIndex, positionMs) }
    }

    suspend fun setSpeed(speed: Float) {
        val c = controller ?: return
        withContext(mainDispatcher) {
            c.playbackParameters = c.playbackParameters.withSpeed(speed)
        }
    }

    fun release() {
        controller?.release()
        controller = null
        _state.value = PlaybackState.EMPTY
    }

    private fun snapshot(c: MediaController, isConnected: Boolean): PlaybackState =
        PlaybackState(
            isConnected = isConnected,
            isPlaying = c.isPlaying,
            fileIndex = c.currentMediaItemIndex,
            positionMs = c.currentPosition.coerceAtLeast(0L),
            durationMs = c.duration.coerceAtLeast(0L),
            playbackSpeed = c.playbackParameters.speed
        )

    private inner class StateBridge : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) { push() }
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { push() }
        override fun onPlaybackStateChanged(playbackState: Int) { push() }
        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) { push() }
        override fun onPlaybackParametersChanged(
            playbackParameters: androidx.media3.common.PlaybackParameters
        ) { push() }

        private fun push() {
            scope.launch {
                val c = controller ?: return@launch
                _state.value = snapshot(c, isConnected = true)
            }
        }
    }
}
