package com.nehagupta.audiobook.ui.screens.detail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.nehagupta.audiobook.library.TreeNode
import com.nehagupta.audiobook.ui.components.EmptyState
import com.nehagupta.audiobook.ui.util.stripAudioExtension

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryItemDetailScreen(
    sourceType: String,
    sourceKey: String,
    onOpenChild: (sourceType: String, sourceKey: String) -> Unit,
    onPlaybackStarted: () -> Unit,
    onBack: () -> Unit,
    viewModel: LibraryItemDetailViewModel = hiltViewModel(),
) {
    LaunchedEffect(sourceType, sourceKey) {
        viewModel.start(sourceType, sourceKey)
    }
    val mode by viewModel.mode.collectAsState()
    val nowPlayingUri by viewModel.currentlyPlayingChapterUri.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
            )
        },
    ) { padding ->
        when (val m = mode) {
            LibraryItemDetailViewModel.Mode.Loading -> Box(
                modifier = Modifier.padding(padding).fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }

            LibraryItemDetailViewModel.Mode.Empty -> EmptyState(
                icon = Icons.Rounded.FolderOpen,
                heading = "Nothing here",
                body = "This folder is empty.",
                modifier = Modifier.padding(padding),
            )

            is LibraryItemDetailViewModel.Mode.LeafItem -> LazyColumn(
                modifier = Modifier.padding(padding).fillMaxSize(),
            ) {
                item {
                    DetailHeader(
                        title = m.title.stripAudioExtension(),
                        subtitle = buildLeafSubtitle(m),
                        coverPath = m.coverPath,
                        coverOverrideUri = m.coverOverrideUri,
                        paletteSeed = m.paletteSeed,
                        primaryCta = PrimaryCta(
                            label = if (m.resumeChapterUri != null) "Resume" else "Play",
                            onClick = { viewModel.resumeOrPlay(onStarted = onPlaybackStarted) },
                        ),
                    )
                }
                items(items = m.chapters, key = { it.uri }) { c ->
                    ChapterRow(
                        title = c.displayName.stripAudioExtension(),
                        durationMs = c.durationMs,
                        progressMs = m.chapterProgressMs[c.uri] ?: 0L,
                        isFinished = c.uri in m.finishedChapterUris,
                        isCurrentlyPlaying = c.uri == nowPlayingUri,
                        onClick = {
                            viewModel.playChapter(c.uri, onStarted = onPlaybackStarted)
                        },
                    )
                }
            }

            is LibraryItemDetailViewModel.Mode.ContainerFolder -> LazyColumn(
                modifier = Modifier.padding(padding).fillMaxSize(),
            ) {
                item {
                    DetailHeader(
                        title = m.title.stripAudioExtension(),
                        subtitle = "${m.children.size} items · ${formatHoursMinutes(m.totalDurationMs)} total",
                        coverPath = null,
                        coverOverrideUri = null,
                        paletteSeed = m.title.hashCode(),
                        primaryCta = null,
                    )
                }
                items(
                    items = m.children,
                    key = { node ->
                        when (node) {
                            is TreeNode.Folder -> "F::${node.folderUri}"
                            is TreeNode.Chapter -> "C::${node.chapterUri}"
                        }
                    },
                ) { node ->
                    when (node) {
                        is TreeNode.Folder -> FolderRowMinimal(
                            displayName = node.displayName.stripAudioExtension(),
                            onClick = { onOpenChild("FOLDER", node.folderUri) },
                        )
                        // Container-folder Chapter rows are NON-tappable in Phase 4.
                        // The user reaches a tappable version via the parent leaf folder.
                        is TreeNode.Chapter -> ChapterRow(
                            title = node.displayName.stripAudioExtension(),
                            durationMs = node.durationMs,
                            progressMs = 0L,
                            isFinished = false,
                            isCurrentlyPlaying = node.chapterUri == nowPlayingUri,
                            onClick = null,
                        )
                    }
                }
            }
        }
    }
}

private fun buildLeafSubtitle(m: LibraryItemDetailViewModel.Mode.LeafItem): String {
    val authorPart = m.author?.takeIf { it.isNotBlank() }?.let { "$it · " } ?: ""
    return "${authorPart}${m.chapters.size} chapters · ${formatHoursMinutes(m.totalDurationMs)}"
}

@Composable
private fun FolderRowMinimal(
    displayName: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Folder,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(16.dp))
        Text(
            text = displayName,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
