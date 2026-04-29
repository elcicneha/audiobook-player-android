package com.neha.music.ui.screens.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Forward5
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Replay30
import androidx.compose.material.icons.rounded.Replay5
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.ui.graphics.vector.ImageVector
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
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neha.music.ui.components.CoverArt
import com.neha.music.ui.util.stripAudioExtension
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    onBack: () -> Unit,
    viewModel: PlayerViewModel = hiltViewModel(),
) {
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val positionMs by viewModel.positionMs.collectAsStateWithLifecycle()
    val speedPickerOpen by viewModel.speedPickerOpen.collectAsStateWithLifecycle()
    val chapterSheetOpen by viewModel.chapterSheetOpen.collectAsStateWithLifecycle()
    val currentChapters by viewModel.currentChapters.collectAsStateWithLifecycle()
    val chapterProgress by viewModel.chapterProgress.collectAsStateWithLifecycle()
    val finishedChapterUris by viewModel.finishedChapterUris.collectAsStateWithLifecycle()

    val bookTitle by viewModel.bookTitle.collectAsStateWithLifecycle()
    val bookAuthorOpt by viewModel.bookAuthor.collectAsStateWithLifecycle()
    val coverPath by viewModel.coverPath.collectAsStateWithLifecycle()
    val coverOverrideUri by viewModel.coverOverrideUri.collectAsStateWithLifecycle()
    val paletteSeed by viewModel.paletteSeed.collectAsStateWithLifecycle()

    val activeChapter = currentChapters.firstOrNull { it.uri == playbackState.activeChapterUri }
    val skipBackSeconds by viewModel.skipBackSeconds.collectAsStateWithLifecycle()
    val skipForwardSeconds by viewModel.skipForwardSeconds.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        viewModel.resumeToast.collect {
            snackbarHostState.showSnackbar(
                message = "Resuming where you left off",
                duration = SnackbarDuration.Short,
            )
        }
    }
    LaunchedEffect(Unit) {
        viewModel.playbackErrors.collect {
            snackbarHostState.showSnackbar(
                message = "Chapter file unavailable — file may have moved or been deleted",
                duration = SnackbarDuration.Long,
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Close player",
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
                .padding(top = 8.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val hasRealCover = coverOverrideUri != null || coverPath != null
            PlayerHeroCover(
                coverOverrideUri = coverOverrideUri,
                coverPath = coverPath,
                paletteSeed = paletteSeed,
                title = bookTitle.stripAudioExtension().ifEmpty { "—" },
                author = bookAuthorOpt,
            )
            Spacer(Modifier.height(16.dp))

            if (hasRealCover) {
                PlayerMetadataBlock(
                    title = bookTitle.stripAudioExtension().ifEmpty { "—" },
                    author = bookAuthorOpt ?: "—",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                )
            }
            Spacer(Modifier.weight(1f))

            ChapterTitleButton(
                chapterName = activeChapter?.displayName?.stripAudioExtension() ?: "—",
                onClick = viewModel::onChapterSheetOpen,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(28.dp))

            ChapterScrubber(
                positionMs = positionMs,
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
                onScrubStart = viewModel::onScrubStart,
                onScrubChange = { fraction ->
                    val target = (fraction * playbackState.durationMs).toLong()
                    viewModel.onScrubChange(target)
                },
                onScrubFinished = viewModel::onScrubFinished,
            )
            Spacer(Modifier.height(32.dp))

            TransportRow(
                isPlaying = playbackState.isPlaying,
                skipBackSeconds = skipBackSeconds,
                skipForwardSeconds = skipForwardSeconds,
                onPlayPause = viewModel::onPlayPause,
                onSkipBack = viewModel::onSkipBack,
                onSkipForward = viewModel::onSkipForward,
                onPreviousChapter = viewModel::onPreviousChapter,
                onNextChapter = viewModel::onNextChapter,
            )
            Spacer(Modifier.height(32.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SpeedPill(
                    speed = playbackState.playbackSpeed,
                    onClick = viewModel::onSpeedPickerOpen,
                )
            }
            Spacer(Modifier.height(16.dp))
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
            chapterProgressMs = chapterProgress,
            finishedChapterUris = finishedChapterUris,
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
    title: String,
    author: String?,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        // Cap a bit smaller so the speed/chapters row stays visible on 360x760.
        val side = maxWidth.coerceAtMost(280.dp)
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
                title = title,
                author = author,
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
    }
}

@Composable
private fun ChapterTitleButton(
    chapterName: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .semantics { contentDescription = "Chapter: $chapterName, tap to open chapter list" }
            .heightIn(min = 56.dp)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.List,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(10.dp))
        ScrollingChapterText(
            text = chapterName,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

@Composable
private fun ScrollingChapterText(
    text: String,
    modifier: Modifier = Modifier,
) {
    val style = MaterialTheme.typography.titleMedium
    val color = MaterialTheme.colorScheme.onSurface
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val fadeWidth = 16.dp

    val naturalWidthPx = remember(text, style) {
        measurer.measure(text = text, style = style, softWrap = false).size.width.toFloat()
    }

    val gapWidth = 48.dp

    BoxWithConstraints(modifier) {
        val maxPx = constraints.maxWidth.toFloat()
        val containerPx = naturalWidthPx.coerceAtMost(maxPx)
        val containerDp = with(density) { containerPx.toDp() }
        val overflow = naturalWidthPx > maxPx + 0.5f
        val gapPx = with(density) { gapWidth.toPx() }
        val cyclePx = naturalWidthPx + gapPx

        val anim = remember { Animatable(0f) }
        LaunchedEffect(text, overflow, cyclePx) {
            anim.snapTo(0f)
            if (!overflow) return@LaunchedEffect
            val pxPerSecond = with(density) { 30.dp.toPx() }
            while (true) {
                delay(2500L)
                val durationMs = ((cyclePx / pxPerSecond) * 1000f)
                    .toInt().coerceAtLeast(2000)
                anim.animateTo(cyclePx, tween(durationMs, easing = LinearEasing))
                anim.snapTo(0f)
            }
        }

        val showLeft = overflow && anim.value > 0.5f
        val showRight = overflow
        val fadePx = with(density) { fadeWidth.toPx() }

        Box(
            Modifier
                .width(containerDp)
                .clipToBounds()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    if (showLeft || showRight) {
                        val w = size.width
                        val f = fadePx.coerceAtMost(w / 2f)
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colorStops = arrayOf(
                                    0f to (if (showLeft) Color.Transparent else Color.Black),
                                    (f / w) to Color.Black,
                                    (1f - f / w) to Color.Black,
                                    1f to (if (showRight) Color.Transparent else Color.Black),
                                ),
                            ),
                            blendMode = BlendMode.DstIn,
                        )
                    }
                },
        ) {
            Row(
                modifier = Modifier
                    .wrapContentWidth(align = Alignment.Start, unbounded = true)
                    .graphicsLayer { translationX = -anim.value },
            ) {
                Text(
                    text = text,
                    style = style,
                    color = color,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Visible,
                )
                if (overflow) {
                    Spacer(Modifier.width(gapWidth))
                    Text(
                        text = text,
                        style = style,
                        color = color,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Visible,
                    )
                }
            }
        }
    }
}

@Composable
private fun ChapterScrubber(
    positionMs: Long,
    durationMs: Long,
    wholeBookRemainingMs: Long,
    onScrubStart: () -> Unit,
    onScrubChange: (Float) -> Unit,
    onScrubFinished: () -> Unit,
) {
    val fraction = if (durationMs > 0) {
        (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
    } else 0f
    Column(modifier = Modifier.fillMaxWidth()) {
        Slider(
            value = fraction,
            onValueChange = { f ->
                onScrubStart()
                onScrubChange(f)
            },
            onValueChangeFinished = onScrubFinished,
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
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = formatChapterTime(positionMs),
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .weight(1f)
                    .semantics { contentDescription = "Elapsed in chapter" },
            )
            Text(
                text = formatBookRemainingShort(wholeBookRemainingMs),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier
                    .weight(1f)
                    .semantics { contentDescription = "Remaining in book" },
            )
            Text(
                text = "–" + formatChapterTime((durationMs - positionMs).coerceAtLeast(0L)),
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                modifier = Modifier
                    .weight(1f)
                    .semantics { contentDescription = "Remaining in chapter" },
            )
        }
    }
}

@Composable
private fun TransportRow(
    isPlaying: Boolean,
    skipBackSeconds: Int,
    skipForwardSeconds: Int,
    onPlayPause: () -> Unit,
    onSkipBack: () -> Unit,
    onSkipForward: () -> Unit,
    onPreviousChapter: () -> Unit,
    onNextChapter: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChapterSkipButton(forward = false, onClick = onPreviousChapter)
        SkipSecondsButton(forward = false, seconds = skipBackSeconds, onClick = onSkipBack)
        FilledIconButton(
            onClick = onPlayPause,
            modifier = Modifier.size(72.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                modifier = Modifier.size(36.dp),
            )
        }
        SkipSecondsButton(forward = true, seconds = skipForwardSeconds, onClick = onSkipForward)
        ChapterSkipButton(forward = true, onClick = onNextChapter)
    }
}

@Composable
private fun SkipSecondsButton(forward: Boolean, seconds: Int, onClick: () -> Unit) {
    val icon: ImageVector = if (forward) forwardIconForSeconds(seconds)
    else replayIconForSeconds(seconds)
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(64.dp).semantics {
            contentDescription = if (forward) "Skip forward $seconds seconds"
            else "Skip back $seconds seconds"
        },
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(44.dp),
            tint = MaterialTheme.colorScheme.onSurface,
        )
    }
}

// Material Icons does not ship Replay60/Forward60 — fall back to the 30s glyph
// for the 60s preset; the seek action still uses the configured value, only the
// number drawn on the icon is approximate.
private fun replayIconForSeconds(seconds: Int): ImageVector = when (seconds) {
    5 -> Icons.Rounded.Replay5
    10 -> Icons.Rounded.Replay10
    else -> Icons.Rounded.Replay30
}

private fun forwardIconForSeconds(seconds: Int): ImageVector = when (seconds) {
    5 -> Icons.Rounded.Forward5
    10 -> Icons.Rounded.Forward10
    else -> Icons.Rounded.Forward30
}

@Composable
private fun ChapterSkipButton(forward: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(64.dp).semantics {
            contentDescription = if (forward) "Next chapter" else "Previous chapter"
        },
    ) {
        Icon(
            imageVector = if (forward) Icons.Rounded.SkipNext else Icons.Rounded.SkipPrevious,
            contentDescription = null,
            modifier = Modifier.size(44.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SpeedPill(speed: Float, onClick: () -> Unit) {
    AssistChip(
        onClick = onClick,
        label = { Text(formatSpeed(speed)) },
        leadingIcon = {
            Icon(
                imageVector = Icons.Rounded.Speed,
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

