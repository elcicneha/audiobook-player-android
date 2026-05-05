package com.nehagupta.audiobook.library

sealed interface TreeNode {
    data class Folder(
        val folderUri: String,
        val displayName: String,
        val hasDirectAudio: Boolean,
        /** Override path (file:// URI) takes precedence; falls back to embedded-art file path. */
        val coverOverrideUri: String? = null,
        val coverPath: String? = null,
    ) : TreeNode

    data class Chapter(
        val chapterUri: String,
        val displayName: String,
        val durationMs: Long,
        val coverOverrideUri: String? = null,
        val coverPath: String? = null,
    ) : TreeNode
}
