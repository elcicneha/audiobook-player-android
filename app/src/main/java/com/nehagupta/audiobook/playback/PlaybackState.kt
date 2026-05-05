package com.nehagupta.audiobook.playback

/**
 * Plain immutable snapshot of player state for UI consumption.
 * Exposed as Flow<PlaybackState> by PlaybackController.
 */
data class PlaybackState(
    val isConnected: Boolean,
    val isPlaying: Boolean,
    val fileIndex: Int,
    val positionMs: Long,
    val durationMs: Long,
    val playbackSpeed: Float,
    /**
     * URI of the currently-active chapter, derived from the chapter list cached
     * inside PlaybackController at the most recent `playFromChapter(...)` call.
     * Null until `playFromChapter` has been invoked at least once, or if the
     * current `fileIndex` falls outside the cached chapter list.
     *
     * Used by DetailScreen's leading-bar pulse to highlight the active row.
     */
    val activeChapterUri: String? = null,
) {
    companion object {
        val EMPTY = PlaybackState(
            isConnected = false,
            isPlaying = false,
            fileIndex = 0,
            positionMs = 0L,
            durationMs = 0L,
            playbackSpeed = 1.0f,
            activeChapterUri = null,
        )
    }
}
