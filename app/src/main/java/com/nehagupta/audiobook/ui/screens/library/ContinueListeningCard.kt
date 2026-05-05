package com.nehagupta.audiobook.ui.screens.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nehagupta.audiobook.library.RecentItemUi
import com.nehagupta.audiobook.ui.components.CoverArt
import com.nehagupta.audiobook.ui.util.stripAudioExtension

/**
 * 200dp-wide carousel card for the Continue Listening rail (UI-SPEC §Spacing
 * exceptions). 120dp square cover with a circular play overlay, title +
 * chapter name (1 line each), 3dp progress bar, and time-remaining text.
 *
 * **Expressive shape note:** UI-SPEC asks for `MaterialShapes.Cookie` on the
 * play-overlay. That symbol is internal in BOM 2026.04.01 (same family as
 * MaterialExpressiveTheme — see Theme.kt deviation note); we fall back to
 * `CircleShape`, which UI-SPEC explicitly green-lights as a fallback.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContinueListeningCard(
    item: RecentItemUi,
    onClick: () -> Unit,
    onRemove: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .width(200.dp)
            .combinedClickable(
                onClick = onClick,
                onLongClick = { menuExpanded = true },
            ),
    ) {
        Column(Modifier.padding(12.dp)) {
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
            ) {
                DropdownMenuItem(
                    text = { Text("Remove from Continue Listening") },
                    onClick = {
                        menuExpanded = false
                        onRemove()
                    },
                )
            }
            Box(
                modifier = Modifier
                    .size(120.dp)
                    .align(Alignment.CenterHorizontally),
                contentAlignment = Alignment.Center,
            ) {
                CoverArt(
                    coverOverrideUri = item.coverOverrideUri,
                    coverPath = item.coverPath,
                    paletteSeed = item.item.coverPaletteSeed,
                    title = item.item.title.stripAudioExtension(),
                    author = item.item.author,
                    modifier = Modifier.matchParentSize(),
                    cornerRadius = 8.dp,
                )
                // 48dp circular overlay; switches to a "now playing" glyph when the
                // book is the one currently bound to the player.
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (item.isCurrentlyPlaying) Icons.Rounded.GraphicEq
                            else Icons.Rounded.PlayArrow,
                        contentDescription = if (item.isCurrentlyPlaying) "Now playing"
                            else "Resume ${item.item.title.stripAudioExtension()}",
                        tint = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = item.item.title.stripAudioExtension(),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = item.resumeChapterDisplayName.stripAudioExtension(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = {
                    if (item.bookDurationMs <= 0L) 0f
                    else (item.bookPositionMs.toFloat() / item.bookDurationMs).coerceIn(0f, 1f)
                },
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = formatTimeRemaining(item.bookDurationMs - item.bookPositionMs),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun formatTimeRemaining(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSec / 3600L
    val minutes = (totalSec % 3600L) / 60L
    return when {
        totalSec < 60L -> "Less than a minute left"
        hours == 0L -> "${minutes}m left"
        else -> "${hours}h ${minutes}m left"
    }
}
