package com.neha.music.ui.screens.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.neha.music.data.dao.FolderDao
import com.neha.music.data.dao.ProgressDao
import com.neha.music.data.entity.ChapterEntity
import com.neha.music.library.LibraryRepository
import com.neha.music.library.TreeNode
import com.neha.music.playback.PlaybackController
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

/**
 * ViewModel for [LibraryItemDetailScreen]. Materialises a LibraryItem (leaf folder /
 * album), or renders a container-folder mixed child list without materialising one.
 *
 * Route args ("sourceType", "sourceKey") are auto-populated into [SavedStateHandle]
 * by Nav3 1.1.1 + lifecycle-viewmodel-navigation3 from the serializable
 * [com.neha.music.ui.nav.Routes.LibraryItemDetail] property names.
 */
@HiltViewModel
class LibraryItemDetailViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val progressDao: ProgressDao,
    private val folderDao: FolderDao,
    private val playbackController: PlaybackController,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val sourceType: String = checkNotNull(savedStateHandle["sourceType"]) {
        "LibraryItemDetailViewModel: missing 'sourceType' in SavedStateHandle"
    }
    private val sourceKey: String = checkNotNull(savedStateHandle["sourceKey"]) {
        "LibraryItemDetailViewModel: missing 'sourceKey' in SavedStateHandle"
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
            val playedChapterUris: Set<String>,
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
     * Pass-through of [com.neha.music.playback.PlaybackState.activeChapterUri] (added in
     * plan 04-03) — drives the leading-bar indicator on the currently-playing chapter row.
     */
    val currentlyPlayingChapterUri: StateFlow<String?> = playbackController.state
        .map { it.activeChapterUri }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init { load() }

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
        val played: Set<String> =
            progressDao.listForChapters(uris).map { it.chapterUri }.toSet()
        val recent = progressDao.findMostRecentForChapters(uris)
        return Mode.LeafItem(
            libraryItemId = item.id,
            title = album,
            author = authorOrNull,
            coverPath = null, // palette+initials fallback (see SUMMARY).
            coverOverrideUri = item.coverOverrideUri,
            paletteSeed = seed,
            chapters = chapters,
            totalDurationMs = chapters.sumOf { it.durationMs },
            resumeChapterUri = recent?.chapterUri,
            resumePositionMs = recent?.positionMs ?: 0L,
            playedChapterUris = played,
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
            val played: Set<String> =
                progressDao.listForChapters(uris).map { it.chapterUri }.toSet()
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
                playedChapterUris = played,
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
