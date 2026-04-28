package com.neha.music.library

sealed interface TreeNode {
    data class Folder(
        val folderUri: String,
        val displayName: String,
        val hasDirectAudio: Boolean,
    ) : TreeNode

    data class Chapter(
        val chapterUri: String,
        val displayName: String,
        val durationMs: Long,
    ) : TreeNode
}
