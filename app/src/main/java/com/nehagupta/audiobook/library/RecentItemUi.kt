package com.nehagupta.audiobook.library

import com.nehagupta.audiobook.data.entity.LibraryItemEntity

/**
 * UI-shaped projection for a Continue Listening carousel card.
 *
 * Composed in [LibraryRepository.observeRecentPlayed] by joining
 * [LibraryItemEntity] + the item's chapter list + the most-recent
 * [com.nehagupta.audiobook.data.entity.ProgressEntity] for any of those chapters.
 *
 * Decoupled from any single Room entity so the UI layer can render a
 * carousel card without knowing about ProgressEntity / ChapterEntity.
 */
data class RecentItemUi(
    val item: LibraryItemEntity,
    val resumeChapterUri: String,
    val resumeChapterDisplayName: String,
    val resumePositionMs: Long,
    /** Sum of preceding chapter durations + [resumePositionMs]. */
    val bookPositionMs: Long,
    /** Sum of all chapter durations for this LibraryItem. */
    val bookDurationMs: Long,
    /** Disk path from CoverCache; `null` falls back to palette+initials. */
    val coverPath: String?,
    /** User-picked override URI; takes precedence over [coverPath] when set. */
    val coverOverrideUri: String?,
    /** True if this is the book the player is currently bound to. */
    val isCurrentlyPlaying: Boolean = false,
)
