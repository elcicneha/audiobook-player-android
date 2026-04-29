package com.neha.music.ui.screens.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RotateLeft
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neha.music.ui.components.CoverArt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    onBack: () -> Unit,
    viewModel: PlayerViewModel = hiltViewModel(),
) {
    // Playback + UI state.
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val positionMs by viewModel.positionMs.collectAsStateWithLifecycle()           // BLOCKER 1
    val speedPickerOpen by viewModel.speedPickerOpen.collectAsStateWithLifecycle()
    val chapterSheetOpen by viewModel.chapterSheetOpen.collectAsStateWithLifecycle()
    val currentChapters by viewModel.currentChapters.collectAsStateWithLifecycle()
    val playedChapterUris by viewModel.playedChapterUris.collectAsStateWithLifecycle()

    // Book metadata flows — BLOCKER 3 (replaces CurrentBook.sourceKey path mangling).
    val bookTitle by viewModel.bookTitle.collectAsStateWithLifecycle()
    val bookAuthorOpt by viewModel.bookAuthor.collectAsStateWithLifecycle()
    val coverPath by viewModel.coverPath.collectAsStateWithLifecycle()
    val coverOverrideUri by viewModel.coverOverrideUri.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    // Resume Snackbar: collect one-shot events from VM and present.
    LaunchedEffect(Unit) {
        viewModel.resumeSnackbarEvent.collect {
            val result = snackbarHostState.showSnackbar(
                message = "Starting playback from where you left off",
                actionLabel = "Start over",
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.onSnackbarStartOver()
            }
        }
    }

    val activeChapter = currentChapters.firstOrNull { it.uri == playbackState.activeChapterUri }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { /* PHASE 6 — settings/cover/sleep timer */ }) {
                        Icon(
                            imageVector = Icons.Outlined.MoreVert,
                            contentDescription = "More",
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(top = 32.dp, bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PlayerHeroCover(
                coverOverrideUri = coverOverrideUri,
                coverPath = coverPath,
                paletteSeed = bookTitle.hashCode(),
                fallbackInitial = bookTitle.firstOrNull()?.toString() ?: "?",
            )
            Spacer(Modifier.height(24.dp))

            PlayerMetadataBlock(
                title = bookTitle.ifEmpty { "—" },
                author = bookAuthorOpt ?: "—",
                currentChapter = activeChapter?.displayName ?: "—",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(24.dp))

            ChapterScrubber(
                positionMs = positionMs,                                  // BLOCKER 1
                durationMs = playbackState.durationMs,
                wholeBookRemainingMs = run {
                    val active = currentChapters.indexOfFirst { it.uri == playbackState.activeChapterUri }
                    if (active < 0) 0L else {
                        val tail = currentChapters.drop(active + 1).sumOf { it.durationMs }
                        val chapterRemaining = (playbackState.durationMs - positionMs)
                            .coerceAtLeast(0L)
                        tail + chapterRemaining
                    }
                },
                onScrubTo = { fraction ->
                    val target = (fraction * playbackState.durationMs).toLong()
                    viewModel.onScrubTo(target)
                },
            )
            Spacer(Modifier.height(24.dp))

            TransportRow(
                isPlaying = playbackState.isPlaying,
                onPlayPause = viewModel::onPlayPause,
                onSkipBack = viewModel::onSkipBack,
                onSkipForward = viewModel::onSkipForward,
                skipBackSeconds = 10,        // glyph label; actual delta read by VM from prefs
                skipForwardSeconds = 30,     // glyph label; actual delta read by VM from prefs
            )
            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SpeedPill(
                    speed = playbackState.playbackSpeed,
                    onClick = viewModel::onSpeedPickerOpen,
                )
                ChaptersAffordance(onClick = viewModel::onChapterSheetOpen)
            }
        }
    }

    if (speedPickerOpen) {
        SpeedPickerBottomSheet(
            currentSpeed = playbackState.playbackSpeed,
            onSpeedChange = viewModel::onSpeedChange,
            onDismiss = viewModel::onSpeedPickerDismiss,
        )
    }

    if (chapterSheetOpen) {
        ChapterBottomSheet(
            chapters = currentChapters,
            activeChapterUri = playbackState.activeChapterUri,
            playedChapterUris = playedChapterUris,
            onChapterTap = viewModel::onChapterTap,
            onDismiss = viewModel::onChapterSheetDismiss,
        )
    }
}

@Composable
private fun PlayerHeroCover(
    coverOverrideUri: String?,
    coverPath: String?,
    paletteSeed: Int,
    fallbackInitial: String,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val side = maxWidth.coerceAtMost(320.dp)
        Box(
            modifier = Modifier
                .size(side)
                .align(Alignment.Center)
                .shadow(elevation = 8.dp, shape = RoundedCornerShape(12.dp), clip = false),
        ) {
            CoverArt(
                coverOverrideUri = coverOverrideUri,
                coverPath = coverPath,
                paletteSeed = paletteSeed,
                fallbackInitial = fallbackInitial,
                modifier = Modifier.size(side),
                cornerRadius = 12.dp,
            )
        }
    }
}

@Composable
private fun PlayerMetadataBlock(
    title: String,
    author: String,
    currentChapter: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = author,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = currentChapter,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ChapterScrubber(
    positionMs: Long,
    durationMs: Long,
    wholeBookRemainingMs: Long,
    onScrubTo: (Float) -> Unit,
) {
    val fraction = if (durationMs > 0) {
        (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
    } else 0f
    Column(modifier = Modifier.fillMaxWidth()) {
        Slider(
            value = fraction,
            onValueChange = onScrubTo,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .semantics {
                    contentDescription = "Chapter scrubber"
                },
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatChapterTime(positionMs),
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { contentDescription = "Elapsed in chapter" },
            )
            Text(
                text = formatChapterTime((durationMs - positionMs).coerceAtLeast(0L)),
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { contentDescription = "Remaining in chapter" },
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = formatBookRemaining(wholeBookRemainingMs),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        )
    }
}

@Composable
private fun TransportRow(
    isPlaying: Boolean,
    onPlayPause: () -> Unit,
    onSkipBack: () -> Unit,
    onSkipForward: () -> Unit,
    skipBackSeconds: Int,
    skipForwardSeconds: Int,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SkipButton(durationSeconds = skipBackSeconds, forward = false, onClick = onSkipBack)
        Spacer(Modifier.width(24.dp))
        FilledIconButton(
            onClick = onPlayPause,
            modifier = Modifier.size(72.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                modifier = Modifier.size(36.dp),
            )
        }
        Spacer(Modifier.width(24.dp))
        SkipButton(durationSeconds = skipForwardSeconds, forward = true, onClick = onSkipForward)
    }
}

@Composable
private fun SkipButton(durationSeconds: Int, forward: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(56.dp).semantics {
            contentDescription = if (forward) "Skip forward $durationSeconds seconds"
                else "Skip back $durationSeconds seconds"
        },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = if (forward) Icons.Outlined.RotateRight else Icons.Outlined.RotateLeft,
                contentDescription = null,
                modifier = Modifier.size(32.dp),
                tint = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "$durationSeconds",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun SpeedPill(speed: Float, onClick: () -> Unit) {
    AssistChip(
        onClick = onClick,
        label = { Text(formatSpeed(speed)) },
        leadingIcon = {
            Icon(
                imageVector = Icons.Outlined.Speed,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
        },
        colors = AssistChipDefaults.assistChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        modifier = Modifier.semantics {
            contentDescription = "Playback speed ${formatSpeed(speed)}, tap to change"
        },
    )
}

@Composable
private fun ChaptersAffordance(onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.semantics { contentDescription = "Open chapter list" },
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.List,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text("Chapters")
    }
}
