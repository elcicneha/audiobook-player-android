package com.neha.music.ui.screens.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.neha.music.data.dao.BookDao
import com.neha.music.data.entity.BookEntity
import com.neha.music.library.ScanOrchestrator
import com.neha.music.library.ScanState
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
    private val prefs: UserPrefsRepository,
    private val bookDao: BookDao,
    private val scanOrchestrator: ScanOrchestrator,
) : ViewModel() {

    val rootTreeUri: StateFlow<String?> = prefs.flow
        .map { it.rootTreeUri }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val books: StateFlow<List<BookEntity>> = bookDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val scanState: StateFlow<ScanState> = scanOrchestrator.state

    fun onRootTreePicked(uri: String) {
        viewModelScope.launch {
            prefs.setRootTreeUri(uri)
            scanOrchestrator.startScan(Uri.parse(uri))
        }
    }

    fun setCoverOverride(bookId: Long, overrideUri: String?) {
        viewModelScope.launch { bookDao.setCoverOverride(bookId, overrideUri) }
    }
}
