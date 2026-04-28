package com.neha.music.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.neha.music.data.dao.ProgressDao
import com.neha.music.data.entity.ProgressEntity
import com.neha.music.di.IoDispatcher
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * Persists `(fileIndex, positionMs)` to the Room `progress` table for whatever bookId
 * is currently set in [CurrentBook]. Designed so that on Force Stop / process kill, no
 * more than ~5 seconds of progress is lost (well inside PLY-08's 10s SLA).
 *
 * Trigger model:
 *  - While `isPlaying`: a periodic ticker writes every PERIODIC_FLUSH_MS (5s).
 *  - On any state change (`onIsPlayingChanged(false)`, `onPlaybackStateChanged(IDLE/ENDED)`,
 *    `onMediaItemTransition`): immediate flush (cancels and replaces the periodic job).
 *  - On service destroy: synchronous `flush()` blocks briefly to guarantee the last
 *    position is on disk before the player is released.
 *
 * The synchronous flush in onDestroy is the load-bearing piece for PLY-08:
 * `runBlocking` is used deliberately because Service.onDestroy returns to the system
 * after this call and there is no second chance.
 */
@Singleton
class ProgressWriter @Inject constructor(
    private val progressDao: ProgressDao,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : Player.Listener {

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private var player: Player? = null
    private var tickerJob: Job? = null

    fun attach(p: Player) {
        if (player === p) return
        detach()
        player = p
        p.addListener(this)
    }

    fun detach() {
        tickerJob?.cancel()
        tickerJob = null
        player?.removeListener(this)
        player = null
    }

    // --- Player.Listener -------------------------------------------------

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) {
            startTicker()
        } else {
            stopTicker()
            scheduleImmediateWrite()
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        // PLY-11: file boundary crossed — record the new fileIndex immediately.
        scheduleImmediateWrite()
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED) {
            stopTicker()
            scheduleImmediateWrite()
        }
    }

    // --- Internals -------------------------------------------------------

    private fun startTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            while (true) {
                delay(PERIODIC_FLUSH_MS)
                writeOnce()
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun scheduleImmediateWrite() {
        scope.launch { writeOnce() }
    }

    /**
     * Sample the player on Main and upsert on IO. Public so PlaybackService.onTaskRemoved
     * can launch a single non-blocking write on its own scope.
     */
    suspend fun writeOnce() {
        val p = player ?: return
        val bookId = CurrentBook.get() ?: return
        // Player property reads must happen on the application thread Media3 uses
        // (the main thread, where ExoPlayer was built).
        val sample = withContext(Dispatchers.Main) {
            p.currentMediaItemIndex to p.currentPosition.coerceAtLeast(0L)
        }
        val (fileIndex, positionMs) = sample
        progressDao.upsert(
            ProgressEntity(
                bookId = bookId,
                fileIndex = fileIndex,
                positionMs = positionMs,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    /**
     * Synchronous final flush. Called from PlaybackService.onDestroy. Blocks the
     * current thread until the row is written, so the player can be released
     * immediately after without losing the last position.
     */
    fun flush() {
        val p = player ?: return
        val bookId = CurrentBook.get() ?: return
        runBlocking {
            val sample = withContext(Dispatchers.Main) {
                p.currentMediaItemIndex to p.currentPosition.coerceAtLeast(0L)
            }
            val (fileIndex, positionMs) = sample
            withContext(ioDispatcher) {
                progressDao.upsert(
                    ProgressEntity(
                        bookId = bookId,
                        fileIndex = fileIndex,
                        positionMs = positionMs,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    fun shutdown() {
        detach()
        scope.cancel()
    }

    companion object {
        const val PERIODIC_FLUSH_MS: Long = 5_000L
    }
}
