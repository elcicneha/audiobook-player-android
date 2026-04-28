package com.neha.music.prefs

enum class LibraryViewMode { GRID, LIST }

data class UserPrefs(
    val skipBackSeconds: Int = 10,
    val skipForwardSeconds: Int = 30,
    val lastBookId: Long? = null,
    val rootTreeUri: String? = null,
    val libraryViewMode: LibraryViewMode = LibraryViewMode.GRID
) {
    companion object {
        val DEFAULT = UserPrefs()
    }
}
