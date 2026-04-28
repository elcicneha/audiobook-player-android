package com.neha.music.ui.screens.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.neha.music.library.AlbumGroup
import com.neha.music.library.LibraryRepository
import com.neha.music.library.ScanOrchestrator
import com.neha.music.library.ScanState
import com.neha.music.library.TreeNode
import com.neha.music.prefs.UserPrefsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class LibraryTab { FOLDERS, ALBUMS }

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val prefs: UserPrefsRepository,
    private val repository: LibraryRepository,
    private val scanOrchestrator: ScanOrchestrator,
) : ViewModel() {

    val rootTreeUri: StateFlow<String?> = prefs.flow
        .map { it.rootTreeUri }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val scanState: StateFlow<ScanState> = scanOrchestrator.state

    private val pathStack = MutableStateFlow<List<String?>>(listOf(null))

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

    fun selectTab(t: LibraryTab) { _tab.value = t }

    fun onRootTreePicked(uri: String) {
        viewModelScope.launch {
            prefs.setRootTreeUri(uri)
            pathStack.value = listOf(null)
            scanOrchestrator.startScan(Uri.parse(uri))
        }
    }

    fun navigateInto(folderUri: String) {
        pathStack.value = pathStack.value + folderUri
    }

    fun navigateUp() {
        val s = pathStack.value
        if (s.size > 1) pathStack.value = s.dropLast(1)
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
            repository.setCoverOverride(item.id, overrideUri)
        }
    }
}
