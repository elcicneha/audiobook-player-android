package com.neha.music.library

data class AlbumGroup(
    val albumArtist: String,
    val album: String,
    val chapterCount: Int,
    val totalDurationMs: Long,
    val coverChapterUri: String,
)
