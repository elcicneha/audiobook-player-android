package com.nehagupta.audiobook.ui.screens.detail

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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
 * One chapter row used by both the DetailScreen and the Player chapter sheet. The row
 * surfaces three states keyed off [progressMs] / [durationMs]:
 *  - Not started (progress == 0): plain row, no extras.
 *  - In progress: thin LinearProgressIndicator under the duration line + "X min left".
 *  - Finished (progress >= 95% of duration): trailing CheckCircle, dim title.
 *
 * The leading 3dp accent bar still calls out [isCurrentlyPlaying] regardless of state.
 */
@Composable
fun ChapterRow(
    title: String,
    durationMs: Long,
    progressMs: Long,
    isFinished: Boolean,
    isCurrentlyPlaying: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val rowModifier = modifier
        .fillMaxWidth()
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }
        .padding(horizontal = 16.dp, vertical = 8.dp)

    val isInProgress = progressMs > 0L && !isFinished
    val titleColor = if (isFinished && !isCurrentlyPlaying) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onSurface
    }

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
                color = titleColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (isInProgress) {
                    "${formatDuration(durationMs)} · ${formatTimeLeft(durationMs - progressMs)}"
                } else formatDuration(durationMs),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (isInProgress) {
                Spacer(Modifier.height(4.dp))
                val fraction = if (durationMs > 0L) {
                    (progressMs.toFloat() / durationMs).coerceIn(0f, 1f)
                } else 0f
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                    color = MaterialTheme.colorScheme.secondary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
        }
        if (isFinished) {
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = "Finished",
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

/** "12 min left" / "45 sec left" — short form, used inline in ChapterRow. */
private fun formatTimeLeft(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    if (totalSec < 60L) return "$totalSec sec left"
    val totalMin = totalSec / 60L
    val h = totalMin / 60L
    val m = totalMin % 60L
    return if (h > 0) "${h}h ${m}m left" else "$m min left"
}

/** "Hh Mm" form used in detail subtitles ("3h 12m"). Shows just minutes when under 1h. */
internal fun formatHoursMinutes(ms: Long): String {
    val totalMin = (ms / 60_000L).coerceAtLeast(0L)
    val h = totalMin / 60L
    val m = totalMin % 60L
    return if (h > 0) "%dh %dm".format(h, m) else "%dm".format(m)
}
