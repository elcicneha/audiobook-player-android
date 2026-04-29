package com.neha.music.ui.screens.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.neha.music.data.dao.LibraryItemDao
import com.neha.music.data.dao.ProgressDao
import com.neha.music.data.entity.ChapterEntity
import com.neha.music.library.LibraryRepository
import com.neha.music.playback.CurrentBook
import com.neha.music.playback.PlaybackController
import com.neha.music.playback.PlaybackState
import com.neha.music.prefs.UserPrefsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Single state hub for PlayerScreen (Phase 5). Mirrors LibraryItemDetailViewModel's Hilt
 * + Nav3 + StateFlow shape. Owns:
 *  - PlaybackState pass-through (`playbackState`)
 *  - Real-time scrubber position via 250ms poll loop (`positionMs`) — BLOCKER 1 fix
 *  - Sheet open/close flags (`speedPickerOpen`, `chapterSheetOpen`)
 *  - One-shot resume Snackbar event (`resumeSnackbarEvent`) gated by `resumeToastFired`
 *  - Book-metadata flows from LibraryItemEntity (`bookTitle`, `bookAuthor`, `coverPath`,
 *    `coverOverrideUri`) — BLOCKER 3 fix; PlayerScreen consumes these instead of
 *    parsing CurrentBook.sourceKey paths.
 *  - Chapter list + played-set for the chapter sheet (`currentChapters`, `playedChapterUris`)
 *
 * Also restores per-book speed BEFORE the first audible frame on re-entry (PLY-06) and
 * persists the final speed on speed-picker dismiss.
 */
@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val playbackController: PlaybackController,
    private val libraryItemDao: LibraryItemDao,
    private val progressDao: ProgressDao,
    private val libraryRepository: LibraryRepository,
    private val userPrefsRepository: UserPrefsRepository,
) : ViewModel() {

    /** Live PlaybackState. WhileSubscribed(5_000) mirrors LibraryItemDetailViewModel. */
    val playbackState: StateFlow<PlaybackState> = playbackController.state
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlaybackState.EMPTY)

    /**
     * BLOCKER 1 fix — real-time scrubber position.
     *
     * `playbackState.positionMs` only updates on position discontinuity (seeks). To make
     * the scrubber thumb and elapsed/remaining labels move during normal playback we
     * poll `playbackController.currentPositionMs()` every 250ms while isPlaying == true.
     * When paused the loop suspends and the value falls back to playbackState's value
     * so the displayed position is exact at the moment of pause.
     */
    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _speedPickerOpen = MutableStateFlow(false)
    val speedPickerOpen: StateFlow<Boolean> = _speedPickerOpen.asStateFlow()

    private val _chapterSheetOpen = MutableStateFlow(false)
    val chapterSheetOpen: StateFlow<Boolean> = _chapterSheetOpen.asStateFlow()

    /** Resume-Snackbar one-shot event. Screen collects in a LaunchedEffect. */
    private val _resumeSnackbarEvent = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val resumeSnackbarEvent: SharedFlow<Unit> = _resumeSnackbarEvent.asSharedFlow()

    /**
     * Single-fire guard. Keyed on ViewModel lifecycle (not Compose state) — survives
     * recomposition + config change, resets when Nav3 creates a new entry.
     */
    private var resumeToastFired: Boolean = false

    /** Chapter list snapshot — refreshed when activeChapterUri context changes. */
    private val _currentChapters = MutableStateFlow<List<ChapterEntity>>(emptyList())
    val currentChapters: StateFlow<List<ChapterEntity>> = _currentChapters.asStateFlow()

    /** URIs of chapters with progress > 0 (for the dim-played-rows visual). */
    private val _playedChapterUris = MutableStateFlow<Set<String>>(emptySet())
    val playedChapterUris: StateFlow<Set<String>> = _playedChapterUris.asStateFlow()

    /**
     * BLOCKER 3 fix — book metadata flows. PlayerScreen reads these (NOT
     * CurrentBook.sourceKey path mangling) so the Player surface shows the real title /
     * author / cover from the LibraryItemEntity.
     */
    private val _bookTitle = MutableStateFlow("")
    val bookTitle: StateFlow<String> = _bookTitle.asStateFlow()

    private val _bookAuthor = MutableStateFlow<String?>(null)
    val bookAuthor: StateFlow<String?> = _bookAuthor.asStateFlow()

    private val _coverPath = MutableStateFlow<String?>(null)
    val coverPath: StateFlow<String?> = _coverPath.asStateFlow()

    private val _coverOverrideUri = MutableStateFlow<String?>(null)
    val coverOverrideUri: StateFlow<String?> = _coverOverrideUri.asStateFlow()

    /**
     * libraryItemId of the currently-loaded book. Read once on first connect via
     * CurrentBook.get(), used as the key for per-book speed reads/writes (PLY-06)
     * and for fetching the LibraryItemEntity that drives bookTitle/bookAuthor/cover*.
     */
    private var libraryItemId: Long? = null

    /** Handle to the currently-running position-poll coroutine, so we can cancel/restart. */
    private var positionPollJob: Job? = null

    init {
        // 1) Resolve current book context once, then derive everything else from PlaybackState.
        viewModelScope.launch {
            // Wait for first connected emission so currentMediaItemIndex / activeChapterUri are valid.
            val first = playbackState.first { it.isConnected }
            val ctx = CurrentBook.get()
            libraryItemId = ctx?.libraryItemId

            // BLOCKER 3 — populate book-metadata flows from LibraryItemEntity.
            val itemId = libraryItemId
            val item = if (itemId != null) libraryItemDao.getById(itemId) else null
            if (item != null) {
                _bookTitle.value = item.title
                _bookAuthor.value = item.author
                _coverPath.value = item.coverPath
                _coverOverrideUri.value = item.coverOverrideUri
            }

            // Load chapter list + played set for the chapter sheet (PLY-07).
            val chapters = if (ctx != null) when (ctx.sourceType) {
                "FOLDER" -> libraryRepository.listFolderChapters(ctx.sourceKey)
                "ALBUM" -> {
                    val parts = ctx.sourceKey.split("::", limit = 2)
                    if (parts.size == 2) libraryRepository.listAlbumChapters(parts[0], parts[1])
                    else emptyList()
                }
                else -> emptyList()
            } else emptyList()
            _currentChapters.value = chapters
            if (chapters.isNotEmpty()) {
                val played = progressDao.listForChapters(chapters.map { it.uri })
                    .filter { it.positionMs > 0 }
                    .map { it.chapterUri }
                    .toSet()
                _playedChapterUris.value = played
            }

            // PLY-06: restore per-book speed BEFORE the user can hear a 1.0× moment.
            // The MediaController retains parameters across prepare(); calling setSpeed
            // here is a no-op if the speed already matches, otherwise it snaps before
            // the next playback frame (RESEARCH OQ-3 — RESOLVED).
            if (item != null) {
                if (item.playbackSpeed != first.playbackSpeed) {
                    playbackController.setSpeed(item.playbackSpeed)
                }
            }

            // Seed positionMs with the connect snapshot so the first frame of UI is correct
            // even before the poll loop starts.
            _positionMs.value = first.positionMs

            // PLY-09: single-fire resume Snackbar.
            if (!resumeToastFired && first.positionMs > 0) {
                resumeToastFired = true
                _resumeSnackbarEvent.tryEmit(Unit)
            }
        }

        // 2) BLOCKER 1 — 250ms position-poll loop, gated on isPlaying.
        viewModelScope.launch {
            playbackState
                .map { it.isPlaying }
                .distinctUntilChanged()
                .collect { isPlaying ->
                    positionPollJob?.cancel()
                    if (isPlaying) {
                        positionPollJob = launch {
                            while (isActive) {
                                _positionMs.value = playbackController.currentPositionMs()
                                delay(250)
                            }
                        }
                    } else {
                        // Snap to the exact paused position (PlaybackState reflects it accurately).
                        _positionMs.value = playbackState.value.positionMs
                    }
                }
        }
    }

    fun onPlayPause() {
        viewModelScope.launch { playbackController.togglePlayPause() }
    }

    fun onSkipBack() {
        viewModelScope.launch {
            val seconds = userPrefsRepository.flow.first().skipBackSeconds
            playbackController.seekRelative(-seconds * 1000L)
        }
    }

    fun onSkipForward() {
        viewModelScope.launch {
            val seconds = userPrefsRepository.flow.first().skipForwardSeconds
            playbackController.seekRelative(+seconds * 1000L)
        }
    }

    /**
     * Chapter-scoped scrubber drag handler. Caller passes the target position within the
     * current chapter (0..durationMs). fileIndex is read from PlaybackState; we never
     * cross chapter boundaries from the scrubber (UI-SPEC § Interaction Contract).
     */
    fun onScrubTo(positionMs: Long) {
        val s = playbackState.value
        viewModelScope.launch {
            playbackController.seekTo(s.fileIndex, positionMs.coerceAtLeast(0L))
        }
    }

    /** Live-apply on every drag tick / chip tap — DO NOT debounce (UI-SPEC contract). */
    fun onSpeedChange(speed: Float) {
        viewModelScope.launch { playbackController.setSpeed(speed) }
    }

    /** Per-book persistence (PLY-06) — write only on dismiss, never per-frame. */
    fun onSpeedPickerOpen() { _speedPickerOpen.value = true }
    fun onSpeedPickerDismiss() {
        _speedPickerOpen.value = false
        val itemId = libraryItemId ?: return
        val finalSpeed = playbackState.value.playbackSpeed
        viewModelScope.launch { libraryItemDao.setSpeed(itemId, finalSpeed) }
    }

    fun onChapterSheetOpen() { _chapterSheetOpen.value = true }
    fun onChapterSheetDismiss() { _chapterSheetOpen.value = false }

    /**
     * Chapter-row tap inside the chapter bottom sheet (PLY-07). Closes the sheet, calls
     * playFromChapter at chapter start. CONTEXT lock: this does NOT re-fire the resume
     * Snackbar — single-fire guard remains true for the rest of this VM's lifetime.
     */
    fun onChapterTap(chapterUri: String) {
        _chapterSheetOpen.value = false
        val ctx = CurrentBook.get() ?: return
        val chapters = _currentChapters.value
        if (chapters.isEmpty()) return
        viewModelScope.launch {
            playbackController.playFromChapter(
                sourceType = ctx.sourceType,
                sourceKey = ctx.sourceKey,
                libraryItemId = ctx.libraryItemId,
                chapters = chapters,
                chapterUri = chapterUri,
                startPositionMs = 0L,
            )
        }
    }

    /** Resume Snackbar "Start over" action (PLY-09). */
    fun onSnackbarStartOver() {
        viewModelScope.launch { playbackController.seekToChapterStart() }
    }
}
