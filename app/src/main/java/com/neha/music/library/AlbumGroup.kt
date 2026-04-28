package com.neha.music.library

data class AlbumGroup(
    val albumArtist: String,
    val album: String,
    val chapterCount: Int,
    val totalDurationMs: Long,
    val coverChapterUri: String,
    /** Resolved on-disk path to the embedded art of [coverChapterUri], or null if missing. */
    val coverPath: String? = null,
)
