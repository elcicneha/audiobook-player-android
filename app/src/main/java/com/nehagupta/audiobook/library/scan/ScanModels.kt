package com.nehagupta.audiobook.library.scan

import android.net.Uri

/** A single audio file discovered on disk. parentFolderUri is the URI of its containing folder. */
data class ScannedChapter(
    val uri: Uri,
    val parentFolderUri: Uri,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
)

/** A folder discovered on disk. parentFolderUri is null only for the SAF root. */
data class ScannedFolder(
    val folderUri: Uri,
    val parentFolderUri: Uri?,
    val displayName: String,
)

sealed interface ScanProgress {
    data object Started : ScanProgress
    data class FolderFound(val folder: ScannedFolder) : ScanProgress
    data class ChapterFound(val chapter: ScannedChapter, val totalSoFar: Int) : ScanProgress
    /** Emitted when a folder contains a sidecar image file (cover.jpg / folder.png / etc). */
    data class FolderCoverFound(val folderUri: Uri, val sidecarUri: Uri) : ScanProgress
    data class Completed(val chaptersFound: Int, val foldersFound: Int) : ScanProgress
}
