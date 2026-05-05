package com.nehagupta.audiobook.ui.screens.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nehagupta.audiobook.library.AlbumGroup

/**
 * Adaptive album grid (UI-SPEC §Spacing exceptions: 160dp minimum cell width →
 * 2 columns on 360dp phones, 3 on wider). Used by the Albums tab when view mode
 * is [com.nehagupta.audiobook.prefs.LibraryViewMode.GRID].
 */
@Composable
fun LibraryAlbumsGrid(
    albums: List<AlbumGroup>,
    onAlbumClick: (AlbumGroup) -> Unit,
    onPickAlbumCover: (AlbumGroup) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 160.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        items(items = albums, key = { it.albumArtist + "::" + it.album }) { album ->
            AlbumGridCard(
                album = album,
                onClick = { onAlbumClick(album) },
                onPickCover = { onPickAlbumCover(album) },
            )
        }
    }
}
