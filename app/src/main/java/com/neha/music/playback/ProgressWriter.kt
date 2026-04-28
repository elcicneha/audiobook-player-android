package com.neha.music.playback

import androidx.media3.common.Player
import com.neha.music.data.dao.ProgressDao
import com.neha.music.di.IoDispatcher
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher

// STUB — fully rewritten in Task 3 of plan 03.1-01 (chapterUri-keyed progress, PLY-08 SLA preserved).
// This stub exists so KSP can resolve the Hilt graph for AppDatabase/3.json emission.
@Singleton
class ProgressWriter @Inject constructor(
    private val progressDao: ProgressDao,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : Player.Listener {
    fun attach(p: Player): Unit = error("rewritten in plan 03.1-01 Task 3")
    fun detach(): Unit = error("rewritten in plan 03.1-01 Task 3")
    suspend fun writeOnce(): Unit = error("rewritten in plan 03.1-01 Task 3")
    fun flush(): Unit = error("rewritten in plan 03.1-01 Task 3")
    fun shutdown(): Unit = error("rewritten in plan 03.1-01 Task 3")

    companion object {
        const val PERIODIC_FLUSH_MS: Long = 5_000L
    }
}
