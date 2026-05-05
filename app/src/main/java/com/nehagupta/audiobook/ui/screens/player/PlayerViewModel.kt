package com.nehagupta.audiobook.ui.screens.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nehagupta.audiobook.data.dao.LibraryItemDao
import com.nehagupta.audiobook.data.dao.ProgressDao
import com.nehagupta.audiobook.data.entity.ChapterEntity
import com.nehagupta.audiobook.library.LibraryRepository
import com.nehagupta.audiobook.playback.CurrentBook
import com.nehagupta.audiobook.playback.PlaybackController
import com.nehagupta.audiobook.playback.PlaybackState
import com.nehagupta.audiobook.prefs.UserPrefsRepository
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Single state hub for PlayerScreen. Owns the playback pass-through, the smooth
 * scrubber position (poll while playing, mirror state while paused, freeze while the
 * user is dragging), book metadata flows, per-chapter progress, and sheet state.
 */
@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val playbackController: PlaybackController,
    private val libraryItemDao: LibraryItemDao,
    private val progressDao: ProgressDao,
    private val libraryRepository: LibraryRepository,
    private val userPrefsRepository: UserPrefsRepository,
) : ViewModel() {

    val playbackState: StateFlow<PlaybackState> = playbackController.state
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlaybackState.EMPTY)

    /** One-shot playback errors (chapter file missing, etc) for the screen Snackbar. */
    val playbackErrors: kotlinx.coroutines.flow.SharedFlow<com.nehagupta.audiobook.playback.PlaybackErrorEvent> =
        playbackController.errors

    /** Live skip durations from UserPrefs. Eagerly collected so a Settings change
     *  reaches the next button press without waiting for a re-collect. */
    val skipBackSeconds: StateFlow<Int> = userPrefsRepository.flow
        .map { it.skipBackSeconds }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 30)

    val skipForwardSeconds: StateFlow<Int> = userPrefsRepository.flow
        .map { it.skipForwardSeconds }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 30)

    private val skipBackMs: StateFlow<Long> = skipBackSeconds
        .map { it * 1000L }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 30_000L)

    private val skipForwardMs: StateFlow<Long> = skipForwardSeconds
        .map { it * 1000L }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 30_000L)

    /**
     * The smooth, single source of truth for the slider thumb and elapsed/remaining
     * labels. Updated by:
     *  - The 250ms poll loop while [PlaybackState.isPlaying] is true.
     *  - A one-shot bind to [PlaybackState.positionMs] every time playback state
     *    changes (covers seeks while paused — onPositionDiscontinuity reaches the VM
     *    via PlaybackState).
     *  - User drag (onScrub) which is the authoritative source while [isUserSeeking].
     *
     * While [isUserSeeking] is true, no upstream signal is allowed to overwrite the
     * value, so the thumb does not jitter against the polled position.
     */
    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    @Volatile private var isUserSeeking: Boolean = false

    private val _speedPickerOpen = MutableStateFlow(false)
    val speedPickerOpen: StateFlow<Boolean> = _speedPickerOpen.asStateFlow()

    private val _chapterSheetOpen = MutableStateFlow(false)
    val chapterSheetOpen: StateFlow<Boolean> = _chapterSheetOpen.asStateFlow()

    private val _currentChapters = MutableStateFlow<List<ChapterEntity>>(emptyList())
    val currentChapters: StateFlow<List<ChapterEntity>> = _currentChapters.asStateFlow()

    /** chapterUri → progressMs for every chapter in the current book. Drives the
     *  per-row progress bar / check / time-left in the chapter bottom sheet. */
    private val _chapterProgress = MutableStateFlow<Map<String, Long>>(emptyMap())
    val chapterProgress: StateFlow<Map<String, Long>> = _chapterProgress.asStateFlow()

    /** Subset of chapters considered finished (>= 95% of duration played). */
    private val _finishedChapterUris = MutableStateFlow<Set<String>>(emptySet())
    val finishedChapterUris: StateFlow<Set<String>> = _finishedChapterUris.asStateFlow()

    private val _bookTitle = MutableStateFlow("")
    val bookTitle: StateFlow<String> = _bookTitle.asStateFlow()

    private val _bookAuthor = MutableStateFlow<String?>(null)
    val bookAuthor: StateFlow<String?> = _bookAuthor.asStateFlow()

    private val _coverPath = MutableStateFlow<String?>(null)
    val coverPath: StateFlow<String?> = _coverPath.asStateFlow()

    private val _coverOverrideUri = MutableStateFlow<String?>(null)
    val coverOverrideUri: StateFlow<String?> = _coverOverrideUri.asStateFlow()

    /** Stable color seed for the no-cover fallback. Sourced from
     *  [LibraryItemEntity.coverPaletteSeed] so the color is fixed per book and does
     *  not flicker as title/cover flows resolve. */
    private val _paletteSeed = MutableStateFlow(0)
    val paletteSeed: StateFlow<Int> = _paletteSeed.asStateFlow()

    /** One-shot toast event emitted on first connect when [CurrentBook] indicates this
     *  play call resumed from saved progress. PlayerScreen collects + shows. */
    private val _resumeToast = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val resumeToast: SharedFlow<Unit> = _resumeToast.asSharedFlow()

    private var libraryItemId: Long? = null
    private var positionPollJob: Job? = null
    private var lastFileIndex: Int = -1

    init {
        // 1) Resolve current book metadata + chapter list once.
        viewModelScope.launch {
            val ctx = CurrentBook.get()
            libraryItemId = ctx?.libraryItemId
            // One-shot resume toast — fires only when the play call that loaded this
            // book carried resumedFromProgress = true. Consume the flag so subsequent
            // navigation back into the Player doesn't re-fire the toast.
            if (ctx?.resumedFromProgress == true) {
                _resumeToast.tryEmit(Unit)
                CurrentBook.set(ctx.copy(resumedFromProgress = false))
            }
            val item = ctx?.libraryItemId?.let { libraryItemDao.getById(it) }
            if (item != null) {
                _bookTitle.value = item.title
                _bookAuthor.value = item.author
                _coverPath.value = libraryRepository.coverPathForLibraryItem(item)
                _coverOverrideUri.value = item.coverOverrideUri
                _paletteSeed.value = item.coverPaletteSeed
            }

            val chapters = if (ctx != null) when (ctx.sourceType) {
                "FOLDER" -> libraryRepository.listFolderChapters(ctx.sourceKey)
                "ALBUM" -> {
                    val parts = ctx.sourceKey.split("::", limit = 2)
                    if (parts.size == 2) libraryRepository.listAlbumChapters(parts[0], parts[1])
                    else emptyList()
                }
                "CHAPTER" -> libraryRepository.getChapterByUri(ctx.sourceKey)
                    ?.let { listOf(it) } ?: emptyList()
                else -> emptyList()
            } else emptyList()
            _currentChapters.value = chapters

            if (chapters.isNotEmpty()) {
                refreshChapterProgress(chapters)
            }
        }

        // 2) Drive _positionMs from PlaybackState (fires on every seek/discontinuity)
        //    and from the 250ms poll loop while isPlaying. User drag wins via
        //    isUserSeeking.
        viewModelScope.launch {
            playbackState.collect { state ->
                // Reset the slider immediately on chapter transition so the thumb
                // doesn't briefly show the old chapter's position against the new
                // chapter's duration (slider would jump until the next poll tick).
                if (state.fileIndex != lastFileIndex) {
                    lastFileIndex = state.fileIndex
                    if (!isUserSeeking) _positionMs.value = state.positionMs
                }
                if (!isUserSeeking) _positionMs.value = state.positionMs
            }
        }
        viewModelScope.launch {
            playbackState
                .map { it.isPlaying }
                .distinctUntilChanged()
                .collect { isPlaying ->
                    positionPollJob?.cancel()
                    if (isPlaying) {
                        positionPollJob = launch {
                            while (isActive) {
                                if (!isUserSeeking) {
                                    _positionMs.value = playbackController.currentPositionMs()
                                }
                                delay(250)
                            }
                        }
                    }
                }
        }
    }

    private suspend fun refreshChapterProgress(chapters: List<ChapterEntity>) {
        val rows = progressDao.listForChapters(chapters.map { it.uri })
        val map = rows.associate { it.chapterUri to it.positionMs }
        _chapterProgress.value = map
        _finishedChapterUris.value = chapters
            .filter { c ->
                val pos = map[c.uri] ?: 0L
                c.durationMs > 0L && pos >= (c.durationMs * 0.95).toLong()
            }
            .map { it.uri }
            .toSet()
    }

    fun onPlayPause() {
        viewModelScope.launch { playbackController.togglePlayPause() }
    }

    /** Skip durations come from UserPrefs (Settings → Playback). */
    fun onSkipBack() {
        viewModelScope.launch { playbackController.seekRelative(-skipBackMs.value) }
    }

    fun onSkipForward() {
        viewModelScope.launch { playbackController.seekRelative(+skipForwardMs.value) }
    }

    fun onPreviousChapter() {
        viewModelScope.launch { playbackController.seekToPreviousChapter() }
    }

    fun onNextChapter() {
        viewModelScope.launch { playbackController.seekToNextChapter() }
    }

    /** User started dragging the slider — freeze upstream updates. */
    fun onScrubStart() {
        isUserSeeking = true
    }

    /** Drag tick — slider value drives the displayed position only; do NOT seek the
     *  player until the user releases (smoother UX, fewer redundant seeks). */
    fun onScrubChange(positionMs: Long) {
        if (isUserSeeking) {
            _positionMs.value = positionMs.coerceAtLeast(0L)
        }
    }

    /** User released the slider — commit the seek and resume upstream updates. */
    fun onScrubFinished() {
        val target = _positionMs.value
        val s = playbackState.value
        viewModelScope.launch {
            playbackController.seekTo(s.fileIndex, target.coerceAtLeast(0L))
            isUserSeeking = false
        }
    }

    fun onSpeedChange(speed: Float) {
        viewModelScope.launch { playbackController.setSpeed(speed) }
    }

    fun onSpeedPickerOpen() { _speedPickerOpen.value = true }
    fun onSpeedPickerDismiss() {
        _speedPickerOpen.value = false
        val itemId = libraryItemId ?: return
        val finalSpeed = playbackState.value.playbackSpeed
        viewModelScope.launch { libraryItemDao.setSpeed(itemId, finalSpeed) }
    }

    fun onChapterSheetOpen() {
        _chapterSheetOpen.value = true
        // Refresh progress in case the user has been listening since they last opened
        // the sheet — the sheet is the only surface that shows per-chapter progress.
        viewModelScope.launch {
            val chapters = _currentChapters.value
            if (chapters.isNotEmpty()) refreshChapterProgress(chapters)
        }
    }
    fun onChapterSheetDismiss() { _chapterSheetOpen.value = false }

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
}
