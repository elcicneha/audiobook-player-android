package com.nehagupta.audiobook.prefs

enum class LibraryViewMode { GRID, LIST }

data class UserPrefs(
    val skipBackSeconds: Int = 10,
    val skipForwardSeconds: Int = 30,
    val lastBookId: Long? = null,
    val rootTreeUri: String? = null,
    val libraryViewMode: LibraryViewMode = LibraryViewMode.GRID,
    /**
     * Persisted folder navigation stack. First element is `null` (the SAF tree root);
     * subsequent elements are folder URIs the user drilled into. Restored on cold start so
     * reopening the app puts the user back at the same folder.
     */
    val folderPathStack: List<String?> = listOf(null),
    val smartRewindEnabled: Boolean = true,
) {
    companion object {
        val DEFAULT = UserPrefs()
    }
}
