package com.neha.music.ui.screens.library

import androidx.lifecycle.ViewModel
import com.neha.music.library.ScanOrchestrator
import com.neha.music.library.ScanState
import com.neha.music.prefs.UserPrefsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// STUB — rewritten in plan 03.1-04 (tree-browser surface).
@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val prefs: UserPrefsRepository,
    private val scanOrchestrator: ScanOrchestrator,
) : ViewModel() {
    val rootTreeUri: StateFlow<String?> = MutableStateFlow<String?>(null).asStateFlow()
    val scanState: StateFlow<ScanState> = scanOrchestrator.state
    fun onRootTreePicked(uri: String): Unit = error("rewritten in plan 03.1-04")
}
