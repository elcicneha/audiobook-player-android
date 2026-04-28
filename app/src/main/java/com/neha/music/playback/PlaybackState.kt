package com.neha.music.playback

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
    val playbackSpeed: Float
) {
    companion object {
        val EMPTY = PlaybackState(
            isConnected = false,
            isPlaying = false,
            fileIndex = 0,
            positionMs = 0L,
            durationMs = 0L,
            playbackSpeed = 1.0f
        )
    }
}
