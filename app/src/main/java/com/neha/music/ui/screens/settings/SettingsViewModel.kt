package com.neha.music.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.neha.music.prefs.UserPrefs
import com.neha.music.prefs.UserPrefsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * ViewModel for the Settings screen.
 *
 * Phase 06-01 ships the screen scaffold only — this VM exposes [prefs] so plans
 * 06-02 (skip durations) and 06-03 (change library folder) can wire row state
 * by widening the constructor and adding action methods. Do not delete the
 * binding; downstream plans depend on it being present.
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val userPrefsRepository: UserPrefsRepository,
) : ViewModel() {

    val prefs: StateFlow<UserPrefs> = userPrefsRepository.flow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = UserPrefs(),
    )

    fun setSkipBackSeconds(seconds: Int) {
        viewModelScope.launch { userPrefsRepository.setSkipBackSeconds(seconds) }
    }

    fun setSkipForwardSeconds(seconds: Int) {
        viewModelScope.launch { userPrefsRepository.setSkipForwardSeconds(seconds) }
    }
}
