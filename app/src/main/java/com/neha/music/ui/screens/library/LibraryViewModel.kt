package com.neha.music.ui.screens.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.neha.music.prefs.UserPrefsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val prefs: UserPrefsRepository
) : ViewModel() {

    val rootTreeUri: StateFlow<String?> = prefs.flow
        .map { it.rootTreeUri }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun onRootTreePicked(uri: String) {
        viewModelScope.launch { prefs.setRootTreeUri(uri) }
    }
}
