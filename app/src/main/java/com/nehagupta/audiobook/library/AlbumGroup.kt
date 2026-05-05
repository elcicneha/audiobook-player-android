package com.nehagupta.audiobook.library

data class AlbumGroup(
    val albumArtist: String,
    val album: String,
    val chapterCount: Int,
    val totalDurationMs: Long,
    val coverChapterUri: String,
    /** User-set cover (file:// URI). Takes precedence over [coverPath]. */
    val coverOverrideUri: String? = null,
    /** Resolved on-disk path to the embedded art of [coverChapterUri], or null if missing. */
    val coverPath: String? = null,
)
