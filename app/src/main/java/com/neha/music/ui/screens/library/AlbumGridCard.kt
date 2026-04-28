package com.neha.music.ui.screens.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.neha.music.library.AlbumGroup
import com.neha.music.ui.components.CoverArt

/**
 * Square cover + 2-line title + 1-line subtitle. Used inside [LibraryAlbumsGrid].
 */
@Composable
fun AlbumGridCard(
    album: AlbumGroup,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier,
    ) {
        Column {
            CoverArt(
                coverOverrideUri = null,
                coverPath = album.coverPath,
                paletteSeed = (album.albumArtist + "::" + album.album).hashCode(),
                fallbackInitial = album.album.firstOrNull()?.toString() ?: "?",
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f),
                cornerRadius = 8.dp,
            )
            Column(Modifier.padding(8.dp)) {
                Text(
                    text = album.album,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = album.albumArtist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
