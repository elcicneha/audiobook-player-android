package com.nehagupta.audiobook.ui.screens.library

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nehagupta.audiobook.library.AlbumGroup
import com.nehagupta.audiobook.library.LibraryRepository
import com.nehagupta.audiobook.library.RecentItemUi
import com.nehagupta.audiobook.library.ScanOrchestrator
import com.nehagupta.audiobook.library.ScanState
import com.nehagupta.audiobook.library.TreeNode
import com.nehagupta.audiobook.playback.PlaybackController
import com.nehagupta.audiobook.prefs.LibraryViewMode
import com.nehagupta.audiobook.prefs.UserPrefsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class LibraryTab { FOLDERS, ALBUMS }

/** Bottom-nav top-level destinations. Session state — not persisted. */
enum class MainSection { HOME, LIBRARY }

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LibraryViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val prefs: UserPrefsRepository,
    private val repository: LibraryRepository,
    private val scanOrchestrator: ScanOrchestrator,
    private val playbackController: PlaybackController,
    private val libraryItemDao: com.nehagupta.audiobook.data.dao.LibraryItemDao,
    private val progressDao: com.nehagupta.audiobook.data.dao.ProgressDao,
) : ViewModel() {

    val rootTreeUri: StateFlow<String?> = prefs.flow
        .map { it.rootTreeUri }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val scanState: StateFlow<ScanState> = scanOrchestrator.state

    /**
     * True when [rootTreeUri] is set in DataStore but the app cannot read the tree
     * anymore — either the SAF persisted grant is gone, or the document tree itself
     * has become unreadable for some other reason (storage unmounted, root deleted).
     *
     * Two-layer check:
     *  1. Cheap: is the URI still in [contentResolver.persistedUriPermissions]?
     *  2. Authoritative: does [DocumentFile.fromTreeUri].canRead() return true?
     *     (Catches cases where the grant lingers but reads actually fail — common
     *     when the underlying storage volume changed or the root document was
     *     removed at the OS level.)
     *
     * Rechecks on rootTreeUri changes AND on every scanState transition so a
     * scan-time SecurityException surfaces the banner without needing app resume.
     */
    val permissionRevoked: StateFlow<Boolean> = combine(
        prefs.flow.map { it.rootTreeUri }.distinctUntilChanged(),
        scanOrchestrator.state,
    ) { rootUri, _ ->
        if (rootUri.isNullOrBlank()) return@combine false
        val held = appContext.contentResolver.persistedUriPermissions
            .any { it.uri.toString() == rootUri && it.isReadPermission }
        if (!held) return@combine true
        // Authoritative probe — DocumentFile.canRead opens a quick query against
        // the tree URI. Returns false if the underlying tree is gone.
        runCatching {
            val tree = androidx.documentfile.provider.DocumentFile
                .fromTreeUri(appContext, Uri.parse(rootUri))
            tree?.canRead() != true
        }.getOrDefault(true)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val pathStack = MutableStateFlow<List<String?>>(listOf(null))

    init {
        // Restore the persisted folder path stack on cold start. One-shot read; later
        // mutations write through navigateInto / navigateUp.
        viewModelScope.launch {
            val saved = prefs.flow.first().folderPathStack
            if (saved.isNotEmpty()) pathStack.value = saved
        }
        // Pick the initial bottom-nav section based on whether there's anything to resume.
        // First non-stale emission of the rail decides: empty → Library, non-empty → Home.
        // Runs once; subsequent changes don't override the user's manual selection.
        viewModelScope.launch {
            val initialRail = repository.observeRecentPlayed(limit = 5).first()
            if (initialRail.isEmpty()) _mainSection.value = MainSection.LIBRARY
        }
    }

    val currentFolder: StateFlow<String?> = pathStack
        .map { it.last() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val canNavigateUp: StateFlow<Boolean> = pathStack
        .map { it.size > 1 }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val tree: StateFlow<List<TreeNode>> = pathStack
        .flatMapLatest { stack -> repository.observeFolderTree(stack.last()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val albums: StateFlow<List<AlbumGroup>> = repository.observeAlbums()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _tab = MutableStateFlow(LibraryTab.FOLDERS)
    val tab: StateFlow<LibraryTab> = _tab

    private val _mainSection = MutableStateFlow(MainSection.HOME)
    val mainSection: StateFlow<MainSection> = _mainSection

    fun selectMainSection(section: MainSection) { _mainSection.value = section }

    /**
     * View-mode for the Albums tab (LIB-07/LIB-08). Sourced from DataStore via
     * [UserPrefsRepository.flow]; persists across process death.
     *
     * Eagerly started so the first composition after process restore already has the
     * persisted mode (avoids a one-frame GRID flash when the user had picked LIST).
     */
    val viewMode: StateFlow<LibraryViewMode> = prefs.flow
        .map { it.libraryViewMode }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = LibraryViewMode.GRID,
        )

    /**
     * Continue Listening carousel surface (LIB-06). Re-emits only when the *set* of
     * recent items or their order changes (see [LibraryRepository.observeRecentPlayed]
     * for the dedup logic). WhileSubscribed(5s) lets the upstream cancel during config
     * changes without tearing down the cold flow.
     */
    val recentItems: StateFlow<List<RecentItemUi>> =
        repository.observeRecentPlayed(limit = 5)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000),
                initialValue = emptyList(),
            )

    fun selectTab(t: LibraryTab) { _tab.value = t }

    fun onRootTreePicked(uri: String) {
        viewModelScope.launch {
            prefs.setRootTreeUri(uri)
            val resetStack = listOf<String?>(null)
            pathStack.value = resetStack
            prefs.setFolderPathStack(resetStack)
            scanOrchestrator.startScan(Uri.parse(uri))
        }
    }

    fun navigateInto(folderUri: String) {
        val next = pathStack.value + folderUri
        pathStack.value = next
        viewModelScope.launch { prefs.setFolderPathStack(next) }
    }

    fun navigateUp() {
        val s = pathStack.value
        if (s.size > 1) {
            val next = s.dropLast(1)
            pathStack.value = next
            viewModelScope.launch { prefs.setFolderPathStack(next) }
        }
    }

    fun setCoverOverrideForFolder(folderUri: String, displayName: String, overrideUri: String?) {
        viewModelScope.launch {
            val item = repository.getOrCreateLibraryItem(
                sourceType = "FOLDER",
                sourceKey = folderUri,
                displayTitle = displayName,
                displayAuthor = null,
                paletteSeed = folderUri.hashCode(),
            )
            if (overrideUri == null) repository.clearCoverOverrideAndSyncedRelatives(item)
            else repository.setCoverOverride(item.id, overrideUri)
        }
    }

    fun setCoverOverrideForChapter(chapterUri: String, displayName: String, overrideUri: String?) {
        viewModelScope.launch {
            val item = repository.getOrCreateLibraryItem(
                sourceType = "CHAPTER",
                sourceKey = chapterUri,
                displayTitle = displayName,
                displayAuthor = null,
                paletteSeed = chapterUri.hashCode(),
            )
            if (overrideUri == null) repository.clearCoverOverrideAndSyncedRelatives(item)
            else repository.setCoverOverride(item.id, overrideUri)
        }
    }

    fun setCoverOverrideForAlbum(
        albumArtist: String,
        album: String,
        overrideUri: String?,
    ) {
        viewModelScope.launch {
            val item = repository.getOrCreateLibraryItem(
                sourceType = "ALBUM",
                sourceKey = "$albumArtist::$album",
                displayTitle = album,
                displayAuthor = albumArtist.takeIf { it.isNotBlank() },
                paletteSeed = (albumArtist + "::" + album).hashCode(),
            )
            if (overrideUri == null) repository.clearCoverOverrideAndSyncedRelatives(item)
            else repository.setCoverOverride(item.id, overrideUri)
        }
    }

    /** LIB-07: top-bar icon tap; flips persisted view mode for the Albums tab. */
    fun toggleViewMode() {
        viewModelScope.launch {
            val next = if (viewMode.value == LibraryViewMode.GRID) {
                LibraryViewMode.LIST
            } else {
                LibraryViewMode.GRID
            }
            prefs.setLibraryViewMode(next)
        }
    }

    /**
     * LIB-06 resume action. Used by the Continue Listening carousel tap. Fetches the
     * full chapter list for [item]'s LibraryItem (FOLDER or ALBUM), then delegates to
     * [PlaybackController.playFromChapter]. The optional [onPlaybackStarted] callback
     * fires after `playFromChapter` returns (used by the screen to navigate to Player).
     */
    /**
     * Plays a folder's direct chapters. Used by the Folders-tab "Play" button and by
     * tap-to-play on a [TreeNode.Chapter] row (which passes [startChapterUri]).
     */
    /**
     * Plays a single audio file as its own book — no folder grouping. Used for files
     * that sit directly at the SAF root, where the "containing folder" is just the
     * library tree and not a per-book folder.
     */
    private suspend fun playStandaloneChapter(
        chapterUri: String,
        displayName: String,
        onPlaybackStarted: () -> Unit,
    ) {
        val chapter = repository.getChapterByUri(chapterUri) ?: return
        val item = repository.getOrCreateLibraryItem(
            sourceType = "CHAPTER",
            sourceKey = chapterUri,
            displayTitle = chapter.title?.takeIf { it.isNotBlank() } ?: displayName,
            displayAuthor = chapter.albumArtist ?: chapter.artist,
            paletteSeed = chapterUri.hashCode(),
        )
        val recent = progressDao.findMostRecentForChapters(listOf(chapterUri))
        val resumed = recent != null && recent.positionMs > 0L
        playbackController.setSpeed(item.playbackSpeed)
        playbackController.playFromChapter(
            sourceType = "CHAPTER",
            sourceKey = chapterUri,
            libraryItemId = item.id,
            chapters = listOf(chapter),
            chapterUri = chapterUri,
            startPositionMs = if (resumed) recent!!.positionMs else 0L,
            resumedFromProgress = resumed,
        )
        onPlaybackStarted()
    }

    fun playFolder(
        folderUri: String,
        displayName: String,
        startChapterUri: String? = null,
        onPlaybackStarted: () -> Unit = {},
    ) {
        viewModelScope.launch {
            // Files sitting directly at the SAF root aren't a "book" — each is its own.
            if (repository.isRootFolder(folderUri)) {
                if (startChapterUri != null) {
                    playStandaloneChapter(startChapterUri, displayName, onPlaybackStarted)
                }
                return@launch
            }
            val chapters = repository.listFolderChapters(folderUri)
            if (chapters.isEmpty()) return@launch
            val author = chapters.firstOrNull()?.albumArtist
                ?: chapters.firstOrNull()?.artist
            val seed = (displayName + (author ?: "")).hashCode()
            val item = repository.getOrCreateLibraryItem(
                sourceType = "FOLDER",
                sourceKey = folderUri,
                displayTitle = displayName,
                displayAuthor = author,
                paletteSeed = seed,
            )
            // Resolve resume target:
            //  - No specific chapter requested → most-recent across the folder.
            //  - Specific chapter requested → that chapter's saved progress (so tapping
            //    a single-file chapter row still picks up where the user left off).
            val recent = if (startChapterUri == null) {
                progressDao.findMostRecentForChapters(chapters.map { it.uri })
            } else {
                progressDao.findMostRecentForChapters(listOf(startChapterUri))
            }
            val resumed = recent != null && recent.positionMs > 0L
            val startUri = startChapterUri
                ?: recent?.chapterUri
                ?: chapters.first().uri
            val startPos = if (resumed) recent!!.positionMs else 0L
            playbackController.playFromChapter(
                sourceType = "FOLDER",
                sourceKey = folderUri,
                libraryItemId = item.id,
                chapters = chapters,
                chapterUri = startUri,
                startPositionMs = startPos,
                resumedFromProgress = resumed,
            )
            onPlaybackStarted()
        }
    }

    /**
     * Plays the chapter's parent folder starting at this chapter. Looks up
     * [ChapterEntity.parentFolderUri] via the repository.
     */
    fun playChapter(
        chapterUri: String,
        chapterDisplayName: String,
        onPlaybackStarted: () -> Unit = {},
    ) {
        viewModelScope.launch {
            val chapter = repository.getChapterByUri(chapterUri) ?: return@launch
            // Standalone single-file at the SAF root: don't group with siblings.
            if (repository.isRootFolder(chapter.parentFolderUri)) {
                playStandaloneChapter(chapterUri, chapterDisplayName, onPlaybackStarted)
                return@launch
            }
            val folderUri = chapter.parentFolderUri
            val folderName = repository.getFolderDisplayName(folderUri)
                ?: folderUri.substringAfterLast('/').ifEmpty { chapterDisplayName }
            playFolder(
                folderUri = folderUri,
                displayName = folderName,
                startChapterUri = chapterUri,
                onPlaybackStarted = onPlaybackStarted,
            )
        }
    }

    /** LIB-06 long-press action: removes the item from the Continue Listening rail. */
    fun removeFromContinueListening(item: RecentItemUi) {
        viewModelScope.launch {
            repository.removeFromContinueListening(item.item.id)
        }
    }

    /** PLY-10: resume Snackbar "Start over" action — delegates to PlaybackController. */
    fun seekToChapterStart() {
        viewModelScope.launch { playbackController.seekToChapterStart() }
    }

    fun resume(item: RecentItemUi, onPlaybackStarted: () -> Unit = {}) {
        if (item.isCurrentlyPlaying) {
            onPlaybackStarted()
            return
        }
        viewModelScope.launch {
            // Stale CL entry from before the standalone-file fix: a FOLDER LibraryItem
            // keyed to the SAF root grouped all root-level files. Resume just the saved
            // chapter as its own book instead.
            if (item.item.sourceType == "FOLDER" && repository.isRootFolder(item.item.sourceKey)) {
                playStandaloneChapter(
                    chapterUri = item.resumeChapterUri,
                    displayName = item.resumeChapterDisplayName,
                    onPlaybackStarted = onPlaybackStarted,
                )
                return@launch
            }
            val chapters = when (item.item.sourceType) {
                "FOLDER" -> repository.listFolderChapters(item.item.sourceKey)
                "ALBUM" -> {
                    val parts = item.item.sourceKey.split("::", limit = 2)
                    if (parts.size != 2) return@launch
                    repository.listAlbumChapters(parts[0], parts[1])
                }
                "CHAPTER" -> listOfNotNull(repository.getChapterByUri(item.item.sourceKey))
                else -> return@launch
            }
            if (chapters.isEmpty()) return@launch
            playbackController.playFromChapter(
                sourceType = item.item.sourceType,
                sourceKey = item.item.sourceKey,
                libraryItemId = item.item.id,
                chapters = chapters,
                chapterUri = item.resumeChapterUri,
                startPositionMs = item.resumePositionMs,
            )
            onPlaybackStarted()
        }
    }
}
