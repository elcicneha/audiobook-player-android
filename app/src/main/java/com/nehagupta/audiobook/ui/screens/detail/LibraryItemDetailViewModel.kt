package com.nehagupta.audiobook.ui.screens.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nehagupta.audiobook.data.dao.FolderDao
import com.nehagupta.audiobook.data.dao.ProgressDao
import com.nehagupta.audiobook.data.entity.ChapterEntity
import com.nehagupta.audiobook.library.LibraryRepository
import com.nehagupta.audiobook.library.TreeNode
import com.nehagupta.audiobook.playback.PlaybackController
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class LibraryItemDetailViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val progressDao: ProgressDao,
    private val folderDao: FolderDao,
    private val playbackController: PlaybackController,
) : ViewModel() {

    private var sourceType: String = ""
    private var sourceKey: String = ""
    private var started = false

    fun start(sourceType: String, sourceKey: String) {
        if (started) return
        started = true
        this.sourceType = sourceType
        this.sourceKey = sourceKey
        load()
    }

    sealed interface Mode {
        data class LeafItem(
            val libraryItemId: Long,
            val title: String,
            val author: String?,
            val coverPath: String?,
            val coverOverrideUri: String?,
            val paletteSeed: Int,
            val chapters: List<ChapterEntity>,
            val totalDurationMs: Long,
            val resumeChapterUri: String?,
            val resumePositionMs: Long,
            val chapterProgressMs: Map<String, Long>,
            val finishedChapterUris: Set<String>,
        ) : Mode

        data class ContainerFolder(
            val title: String,
            val children: List<TreeNode>,
            val totalDurationMs: Long,
        ) : Mode

        data object Loading : Mode
        data object Empty : Mode
    }

    private val _mode = MutableStateFlow<Mode>(Mode.Loading)
    val mode: StateFlow<Mode> = _mode.asStateFlow()

    /**
     * Pass-through of [com.nehagupta.audiobook.playback.PlaybackState.activeChapterUri] (added in
     * plan 04-03) — drives the leading-bar indicator on the currently-playing chapter row.
     */
    val currentlyPlayingChapterUri: StateFlow<String?> = playbackController.state
        .map { it.activeChapterUri }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun load() {
        viewModelScope.launch {
            _mode.value = when (sourceType) {
                "ALBUM" -> loadAlbum()
                "FOLDER" -> loadFolder()
                else -> Mode.Empty
            }
        }
    }

    private suspend fun loadAlbum(): Mode {
        val parts = sourceKey.split("::", limit = 2)
        if (parts.size != 2) return Mode.Empty
        val artist = parts[0]
        val album = parts[1]
        val chapters = libraryRepository.listAlbumChapters(artist, album)
        if (chapters.isEmpty()) return Mode.Empty
        val authorOrNull = artist.takeIf { it.isNotBlank() }
        val seed = (album + (authorOrNull ?: "")).hashCode()
        val item = libraryRepository.getOrCreateLibraryItem(
            sourceType = "ALBUM",
            sourceKey = sourceKey,
            displayTitle = album,
            displayAuthor = authorOrNull,
            paletteSeed = seed,
        )
        val uris = chapters.map { it.uri }
        val progressMap: Map<String, Long> = progressDao.listForChapters(uris)
            .associate { it.chapterUri to it.positionMs }
        val finished: Set<String> = chapters
            .filter { c ->
                val pos = progressMap[c.uri] ?: 0L
                c.durationMs > 0L && pos >= (c.durationMs * 0.95).toLong()
            }
            .map { it.uri }
            .toSet()
        val recent = progressDao.findMostRecentForChapters(uris)
        return Mode.LeafItem(
            libraryItemId = item.id,
            title = album,
            author = authorOrNull,
            coverPath = libraryRepository.coverPathForLibraryItem(item),
            coverOverrideUri = libraryRepository.coverOverrideUriForLibraryItem(item),
            paletteSeed = seed,
            chapters = chapters,
            totalDurationMs = chapters.sumOf { it.durationMs },
            resumeChapterUri = recent?.chapterUri,
            resumePositionMs = recent?.positionMs ?: 0L,
            chapterProgressMs = progressMap,
            finishedChapterUris = finished,
        )
    }

    private suspend fun loadFolder(): Mode {
        val direct = libraryRepository.listFolderChapters(sourceKey)
        val folderDisplayName: String =
            folderDao.getByUri(sourceKey)?.displayName
                ?: sourceKey.substringAfterLast('/')

        if (direct.isNotEmpty()) {
            val author = direct.firstOrNull()?.albumArtist
                ?: direct.firstOrNull()?.artist
            val seed = (folderDisplayName + (author ?: "")).hashCode()
            val item = libraryRepository.getOrCreateLibraryItem(
                sourceType = "FOLDER",
                sourceKey = sourceKey,
                displayTitle = folderDisplayName,
                displayAuthor = author,
                paletteSeed = seed,
            )
            val uris = direct.map { it.uri }
            val progressMap: Map<String, Long> = progressDao.listForChapters(uris)
                .associate { it.chapterUri to it.positionMs }
            val finished: Set<String> = direct
                .filter { c ->
                    val pos = progressMap[c.uri] ?: 0L
                    c.durationMs > 0L && pos >= (c.durationMs * 0.95).toLong()
                }
                .map { it.uri }
                .toSet()
            val recent = progressDao.findMostRecentForChapters(uris)
            return Mode.LeafItem(
                libraryItemId = item.id,
                title = item.title,
                author = item.author,
                coverPath = null, // palette+initials fallback (see SUMMARY).
                coverOverrideUri = item.coverOverrideUri,
                paletteSeed = (item.title + (item.author ?: "")).hashCode(),
                chapters = direct,
                totalDurationMs = direct.sumOf { it.durationMs },
                resumeChapterUri = recent?.chapterUri,
                resumePositionMs = recent?.positionMs ?: 0L,
                chapterProgressMs = progressMap,
                finishedChapterUris = finished,
            )
        }

        // Container folder — render mixed children, do NOT materialise a LibraryItem.
        val children = libraryRepository.observeFolderTree(sourceKey).first()
        if (children.isEmpty()) return Mode.Empty
        val totalMs = children.filterIsInstance<TreeNode.Chapter>().sumOf { it.durationMs }
        return Mode.ContainerFolder(
            title = folderDisplayName,
            children = children,
            totalDurationMs = totalMs,
        )
    }

    fun resumeOrPlay(onStarted: () -> Unit) {
        val m = _mode.value as? Mode.LeafItem ?: return
        val resumed = m.resumeChapterUri != null && m.resumePositionMs > 0L
        val (chapterUri, posMs) = if (m.resumeChapterUri != null) {
            m.resumeChapterUri to m.resumePositionMs
        } else {
            m.chapters.first().uri to 0L
        }
        viewModelScope.launch {
            playbackController.playFromChapter(
                sourceType = sourceType,
                sourceKey = sourceKey,
                libraryItemId = m.libraryItemId,
                chapters = m.chapters,
                chapterUri = chapterUri,
                startPositionMs = posMs,
                resumedFromProgress = resumed,
            )
            onStarted()
        }
    }

    fun playChapter(chapterUri: String, onStarted: () -> Unit) {
        val m = _mode.value as? Mode.LeafItem ?: return
        viewModelScope.launch {
            playbackController.playFromChapter(
                sourceType = sourceType,
                sourceKey = sourceKey,
                libraryItemId = m.libraryItemId,
                chapters = m.chapters,
                chapterUri = chapterUri,
                startPositionMs = 0L,
            )
            onStarted()
        }
    }
}
