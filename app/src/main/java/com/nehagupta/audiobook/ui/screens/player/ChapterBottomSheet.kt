package com.nehagupta.audiobook.ui.screens.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nehagupta.audiobook.data.entity.ChapterEntity
import com.nehagupta.audiobook.ui.util.stripAudioExtension
import com.nehagupta.audiobook.ui.screens.detail.ChapterRow

/**
 * Stateless chapter-list bottom sheet. Reuses Phase 4's [ChapterRow] verbatim, including
 * its leading-bar / dimmed-played / trailing-check visual grammar. Auto-scrolls to the
 * active chapter on open. Tapping a row invokes [onChapterTap] AND closes the sheet.
 *
 * Per UI-SPEC § Chapter Bottom Sheet — specification.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChapterBottomSheet(
    chapters: List<ChapterEntity>,
    activeChapterUri: String?,
    chapterProgressMs: Map<String, Long>,
    finishedChapterUris: Set<String>,
    onChapterTap: (chapterUri: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState()
    val listState = rememberLazyListState()

    // Auto-scroll to active chapter when sheet opens (or when active/list changes
    // while open). The composable is included in the host composition only when
    // the sheet is open, so this effect runs on open.
    LaunchedEffect(activeChapterUri, chapters) {
        if (activeChapterUri == null || chapters.isEmpty()) return@LaunchedEffect
        val activeIndex = chapters.indexOfFirst { it.uri == activeChapterUri }
        if (activeIndex >= 0) listState.scrollToItem(activeIndex)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Header.
            Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                Text(
                    text = "Chapters",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                val totalMs = chapters.sumOf { it.durationMs }
                val activeIndex = chapters.indexOfFirst { it.uri == activeChapterUri }
                val remainingMs = if (activeIndex >= 0) {
                    // Sum of chapters AFTER the active one. Whole-book remaining estimate
                    // — does not account for in-chapter position; the player surface label
                    // shows the precise number. This is the sheet's coarse summary.
                    chapters.drop(activeIndex + 1).sumOf { it.durationMs }
                } else totalMs
                Text(
                    text = "${chapters.size} chapters · ${formatHoursMinutesShort(totalMs)} total · " +
                        formatBookRemaining(remainingMs),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
            }

            // List.
            LazyColumn(state = listState, modifier = Modifier.fillMaxWidth()) {
                items(items = chapters, key = { it.uri }) { c ->
                    ChapterRow(
                        title = c.displayName.stripAudioExtension(),
                        durationMs = c.durationMs,
                        progressMs = chapterProgressMs[c.uri] ?: 0L,
                        isFinished = c.uri in finishedChapterUris,
                        isCurrentlyPlaying = c.uri == activeChapterUri,
                        onClick = {
                            onChapterTap(c.uri)
                            onDismiss()
                        },
                    )
                }
            }
        }
    }
}

/** "Hh Mm" / "Mm" form for the sheet header subtitle. Kept private to this file. */
private fun formatHoursMinutesShort(ms: Long): String {
    val totalMin = (ms / 60_000L).coerceAtLeast(0L)
    val h = totalMin / 60L
    val m = totalMin % 60L
    return if (h > 0) "%dh %dm".format(h, m) else "%dm".format(m)
}
