package com.neha.music.ui.screens.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.neha.music.library.ScanOrchestrator
import com.neha.music.library.ScanState
import com.neha.music.prefs.UserPrefs
import com.neha.music.prefs.UserPrefsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val userPrefsRepository: UserPrefsRepository,
    private val scanOrchestrator: ScanOrchestrator,
) : ViewModel() {

    val prefs: StateFlow<UserPrefs> = userPrefsRepository.flow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = UserPrefs(),
    )

    /** True while a scan is in flight — used to disable the Change-folder row. */
    val isScanning: StateFlow<Boolean> = scanOrchestrator.state
        .map { it is ScanState.Scanning }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setSkipBackSeconds(seconds: Int) {
        viewModelScope.launch { userPrefsRepository.setSkipBackSeconds(seconds) }
    }

    fun setSkipForwardSeconds(seconds: Int) {
        viewModelScope.launch { userPrefsRepository.setSkipForwardSeconds(seconds) }
    }

    fun setSmartRewindEnabled(enabled: Boolean) {
        viewModelScope.launch { userPrefsRepository.setSmartRewindEnabled(enabled) }
    }

    /**
     * Persist the new SAF tree URI and trigger a rescan. Progress preservation across
     * the swap is handled transparently by ScanOrchestrator's pre-prune rekey path
     * (no LIB-03-specific orchestration here).
     *
     * SAF takePersistableUriPermission must be called by the UI layer (Context-bound)
     * before invoking this method, mirroring the LibraryScreen.treeLauncher pattern.
     */
    fun onRootTreePicked(uri: String) {
        viewModelScope.launch {
            userPrefsRepository.setRootTreeUri(uri)
            userPrefsRepository.setFolderPathStack(listOf(null))
            scanOrchestrator.startScan(Uri.parse(uri))
        }
    }
}
