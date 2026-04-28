package com.neha.music.ui.screens.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * One chapter row on the DetailScreen.
 *
 * - Leading 3dp accent bar in `secondary` when this row is the currently-playing
 *   chapter; otherwise a transparent spacer of identical width so non-current
 *   rows do not shift horizontally.
 * - Title dimmed to `onSurfaceVariant` when played (and not current).
 * - Trailing `tertiary`-tinted CheckCircle when played.
 *
 * `onClick` is **nullable** — container-folder mode renders chapter rows
 * non-tappable (the user reaches them via the parent leaf folder).
 */
@Composable
fun ChapterRow(
    title: String,
    durationMs: Long,
    isPlayed: Boolean,
    isCurrentlyPlaying: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val rowModifier = modifier
        .fillMaxWidth()
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }
        .padding(horizontal = 16.dp, vertical = 8.dp)

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(40.dp)
                .background(
                    if (isCurrentlyPlaying) MaterialTheme.colorScheme.secondary
                    else Color.Transparent
                )
                .semantics {
                    if (isCurrentlyPlaying) contentDescription = "Now playing"
                }
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isPlayed && !isCurrentlyPlaying) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = formatDuration(durationMs),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (isPlayed) {
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Outlined.CheckCircle,
                contentDescription = "Played",
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

internal fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) "%dh %02dm".format(h, m) else "%d:%02d".format(m, s)
}

/** "Hh Mm" form used in detail subtitles ("3h 12m"). Shows just minutes when under 1h. */
internal fun formatHoursMinutes(ms: Long): String {
    val totalMin = (ms / 60_000L).coerceAtLeast(0L)
    val h = totalMin / 60L
    val m = totalMin % 60L
    return if (h > 0) "%dh %dm".format(h, m) else "%dm".format(m)
}
