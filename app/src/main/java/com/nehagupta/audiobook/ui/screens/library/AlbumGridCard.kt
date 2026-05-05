package com.nehagupta.audiobook.ui.screens.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nehagupta.audiobook.library.AlbumGroup
import com.nehagupta.audiobook.ui.components.CoverArt
import com.nehagupta.audiobook.ui.util.stripAudioExtension

@Composable
fun AlbumGridCard(
    album: AlbumGroup,
    onClick: () -> Unit,
    onPickCover: () -> Unit,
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
                coverOverrideUri = album.coverOverrideUri,
                coverPath = album.coverPath,
                paletteSeed = (album.albumArtist + "::" + album.album).hashCode(),
                title = album.album.stripAudioExtension(),
                author = album.albumArtist,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f),
                cornerRadius = 8.dp,
            )
            Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                Text(
                    text = album.album.stripAudioExtension(),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = album.albumArtist,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onPickCover,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) { Text("Cover", style = MaterialTheme.typography.labelSmall) }
                }
            }
        }
    }
}
