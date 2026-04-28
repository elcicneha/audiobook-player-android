package com.neha.music.library.scan

import android.net.Uri

/** A single chapter file discovered on disk; metadata not yet extracted. */
data class ScannedChapter(
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
)

/** A book discovered on disk: either a single file at root, or a folder of audio files. */
data class ScannedBook(
    val folderUri: Uri,
    val displayName: String,
    val isSingleFile: Boolean,
    val chapters: List<ScannedChapter>,
)

sealed interface ScanProgress {
    /** Emitted once at start with total candidate count (best-effort upper-bound estimate). */
    data class Started(val candidateBookCount: Int) : ScanProgress

    /** Emitted when a book has been fully enumerated (before metadata extraction). */
    data class BookFound(val book: ScannedBook, val index: Int, val total: Int) : ScanProgress

    /** Emitted exactly once at end. */
    data class Completed(val booksFound: Int) : ScanProgress
}
