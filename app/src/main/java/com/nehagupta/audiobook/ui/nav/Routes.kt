package com.nehagupta.audiobook.ui.nav

import androidx.navigation3.runtime.NavKey

sealed interface Routes : NavKey {
    data object Library : Routes
    data object Player : Routes
    data object Settings : Routes

    /**
     * DetailScreen entry — Spotify-style content view for any LibraryItem.
     *
     * @param sourceType either "FOLDER" (folderUri-keyed) or "ALBUM" (albumArtist::album-keyed).
     * @param sourceKey  the folder URI string when [sourceType] = "FOLDER", or "albumArtist::album"
     *                   composite string when [sourceType] = "ALBUM". Matches the shape of
     *                   `LibraryRepository.getOrCreateLibraryItem(sourceType, sourceKey, …)`.
     *
     * Each pushed instance receives its own ViewModelStoreOwner via the
     * `rememberViewModelStoreNavEntryDecorator()` installed on `NavDisplay` — stacking two
     * LibraryItemDetail entries does NOT share VM state.
     */
    data class LibraryItemDetail(val sourceType: String, val sourceKey: String) : Routes
}
