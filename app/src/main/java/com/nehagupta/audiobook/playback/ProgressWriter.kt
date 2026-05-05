package com.nehagupta.audiobook.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.nehagupta.audiobook.data.dao.ProgressDao
import com.nehagupta.audiobook.data.entity.ProgressEntity
import com.nehagupta.audiobook.di.IoDispatcher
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
 * Persists `(chapterUri, positionMs, lastSourceType, lastSourceKey)` to the Room `progress`
 * table. PLY-08 SLA: at most ~5s of progress lost on Force Stop / process kill.
 *
 * Trigger model unchanged from Phase 2: 5s ticker while playing; immediate flush on
 * state-change / item transition; synchronous runBlocking flush on service destroy.
 */
@Singleton
class ProgressWriter @Inject constructor(
    private val progressDao: ProgressDao,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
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

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) startTicker()
        else { stopTicker(); scheduleImmediateWrite() }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        scheduleImmediateWrite()
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED) {
            stopTicker()
            scheduleImmediateWrite()
        }
    }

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

    suspend fun writeOnce() {
        val p = player ?: return
        val ctx = CurrentBook.get() ?: return
        val sample = withContext(Dispatchers.Main) {
            val mi = p.currentMediaItem
            val uri = mi?.localConfiguration?.uri?.toString() ?: mi?.mediaId
            uri to p.currentPosition.coerceAtLeast(0L)
        }
        val (chapterUri, positionMs) = sample
        if (chapterUri.isNullOrBlank()) return
        progressDao.upsert(
            ProgressEntity(
                chapterUri = chapterUri,
                positionMs = positionMs,
                lastSourceType = ctx.sourceType,
                lastSourceKey = ctx.sourceKey,
                updatedAt = System.currentTimeMillis(),
            )
        )
    }

    /**
     * Synchronous final flush. Called from PlaybackService.onDestroy. Blocks the current
     * thread until the row is written — load-bearing for PLY-08.
     */
    fun flush() {
        val p = player ?: return
        val ctx = CurrentBook.get() ?: return
        runBlocking {
            val sample = withContext(Dispatchers.Main) {
                val mi = p.currentMediaItem
                val uri = mi?.localConfiguration?.uri?.toString() ?: mi?.mediaId
                uri to p.currentPosition.coerceAtLeast(0L)
            }
            val (chapterUri, positionMs) = sample
            if (chapterUri.isNullOrBlank()) return@runBlocking
            withContext(ioDispatcher) {
                progressDao.upsert(
                    ProgressEntity(
                        chapterUri = chapterUri,
                        positionMs = positionMs,
                        lastSourceType = ctx.sourceType,
                        lastSourceKey = ctx.sourceKey,
                        updatedAt = System.currentTimeMillis(),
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
