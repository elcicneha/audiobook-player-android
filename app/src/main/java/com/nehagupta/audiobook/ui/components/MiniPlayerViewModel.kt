package com.nehagupta.audiobook.ui.components

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nehagupta.audiobook.data.dao.LibraryItemDao
import com.nehagupta.audiobook.library.LibraryRepository
import com.nehagupta.audiobook.playback.CurrentBook
import com.nehagupta.audiobook.playback.PlaybackController
import com.nehagupta.audiobook.playback.PlaybackState
import com.nehagupta.audiobook.prefs.UserPrefs
import com.nehagupta.audiobook.prefs.UserPrefsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Backs the persistent mini-player surface. Resolves book metadata reactively from
 * [CurrentBook] each time the active libraryItemId changes (a fresh play call), and
 * polls position at 500ms while playing — coarser than the full Player's 250ms since
 * the mini bar only drives a thin progress strip.
 */
@HiltViewModel
class MiniPlayerViewModel @Inject constructor(
    private val playbackController: PlaybackController,
    private val libraryItemDao: LibraryItemDao,
    private val libraryRepository: LibraryRepository,
    userPrefsRepository: UserPrefsRepository,
) : ViewModel() {

    val skipBackSeconds: StateFlow<Int> = userPrefsRepository.flow
        .map { it.skipBackSeconds }
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserPrefs.DEFAULT.skipBackSeconds)

    private val skipBackMs: StateFlow<Long> = skipBackSeconds
        .map { it * 1000L }
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserPrefs.DEFAULT.skipBackSeconds * 1000L)

    val playbackState: StateFlow<PlaybackState> = playbackController.state
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlaybackState.EMPTY)

    private val _libraryItemId = MutableStateFlow<Long?>(null)
    private val _title = MutableStateFlow("")
    val title: StateFlow<String> = _title.asStateFlow()

    private val _coverPath = MutableStateFlow<String?>(null)
    val coverPath: StateFlow<String?> = _coverPath.asStateFlow()

    private val _coverOverrideUri = MutableStateFlow<String?>(null)
    val coverOverrideUri: StateFlow<String?> = _coverOverrideUri.asStateFlow()

    private val _paletteSeed = MutableStateFlow(0)
    val paletteSeed: StateFlow<Int> = _paletteSeed.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    val visible: StateFlow<Boolean> = combine(playbackState, _libraryItemId) { s, id ->
        s.isConnected && id != null
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private var lastResolvedId: Long? = null
    private var pollJob: Job? = null

    init {
        viewModelScope.launch {
            playbackState.collect { state ->
                val ctx = CurrentBook.get()
                val id = ctx?.libraryItemId
                if (id != null && id != lastResolvedId) {
                    lastResolvedId = id
                    _libraryItemId.value = id
                    val item = libraryItemDao.getById(id)
                    if (item != null) {
                        _title.value = item.title
                        _coverPath.value = libraryRepository.coverPathForLibraryItem(item)
                        _coverOverrideUri.value = item.coverOverrideUri
                        _paletteSeed.value = item.coverPaletteSeed
                    }
                } else if (id == null) {
                    lastResolvedId = null
                    _libraryItemId.value = null
                }
                _positionMs.value = state.positionMs
            }
        }
        viewModelScope.launch {
            playbackState.map { it.isPlaying }.distinctUntilChanged().collect { playing ->
                pollJob?.cancel()
                if (playing) {
                    pollJob = viewModelScope.launch {
                        while (isActive) {
                            _positionMs.value = playbackController.currentPositionMs()
                            delay(500)
                        }
                    }
                }
            }
        }
    }

    fun onPlayPause() {
        viewModelScope.launch { playbackController.togglePlayPause() }
    }

    fun onSkipBack() {
        viewModelScope.launch { playbackController.seekRelative(-skipBackMs.value) }
    }
}
