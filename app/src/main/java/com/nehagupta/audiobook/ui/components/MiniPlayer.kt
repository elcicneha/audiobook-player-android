package com.nehagupta.audiobook.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Replay30
import androidx.compose.material.icons.rounded.Replay5
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.nehagupta.audiobook.ui.util.stripAudioExtension

/**
 * Persistent mini-player bar. Renders nothing while no book is loaded, so callers can
 * place it unconditionally above the NavigationBar — height collapses to zero when
 * idle.
 */
@Composable
fun MiniPlayer(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MiniPlayerViewModel = hiltViewModel(),
) {
    val visible by viewModel.visible.collectAsState()
    if (!visible) return

    val state by viewModel.playbackState.collectAsState()
    val title by viewModel.title.collectAsState()
    val cleanTitle = title.stripAudioExtension()
    val coverPath by viewModel.coverPath.collectAsState()
    val coverOverrideUri by viewModel.coverOverrideUri.collectAsState()
    val skipBackSeconds by viewModel.skipBackSeconds.collectAsState()
    val paletteSeed by viewModel.paletteSeed.collectAsState()
    val positionMs by viewModel.positionMs.collectAsState()

    val progress = if (state.durationMs > 0L) {
        (positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 3.dp,
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onClick)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverArt(
                    coverOverrideUri = coverOverrideUri,
                    coverPath = coverPath,
                    paletteSeed = paletteSeed,
                    title = cleanTitle,
                    modifier = Modifier.size(44.dp),
                    cornerRadius = 6.dp,
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = cleanTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val remainingMs = (state.durationMs - positionMs).coerceAtLeast(0L)
                    Text(
                        text = "${formatRemainingHm(remainingMs)} left",
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = viewModel::onSkipBack) {
                    Icon(
                        imageVector = replayIconForSeconds(skipBackSeconds),
                        contentDescription = "Skip back",
                    )
                }
                IconButton(onClick = viewModel::onPlayPause) {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (state.isPlaying) "Pause" else "Play",
                    )
                }
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                drawStopIndicator = {},
            )
        }
    }
}

/**
 * Compact remaining-time label for the mini player. Renders "14h 4m" when ≥ 1h,
 * "4m" when ≥ 1m, and "<1m" under a minute. Coarser than the full Player's
 * h:mm:ss format — the mini bar only needs an at-a-glance read.
 */
private fun replayIconForSeconds(seconds: Int) = when (seconds) {
    5 -> Icons.Rounded.Replay5
    10 -> Icons.Rounded.Replay10
    30 -> Icons.Rounded.Replay30
    else -> Icons.Rounded.Replay
}

private fun formatRemainingHm(ms: Long): String {
    val totalMin = (ms / 60_000L).coerceAtLeast(0L)
    if (totalMin == 0L) return "<1m"
    val h = totalMin / 60L
    val m = totalMin % 60L
    return if (h > 0) "${h}h ${m}m" else "${m}m"
}
