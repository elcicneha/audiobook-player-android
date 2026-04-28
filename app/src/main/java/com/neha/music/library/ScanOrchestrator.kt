package com.neha.music.library

import android.net.Uri
import com.neha.music.di.IoDispatcher
import com.neha.music.library.metadata.MetadataExtractor
import com.neha.music.library.scan.TreeScanner
import com.neha.music.prefs.UserPrefsRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// STUB — rewritten in plan 03.1-03. Real orchestrator wires the recursive scanner +
// LibraryRepository + chapter-keyed progress.
@Singleton
class ScanOrchestrator @Inject constructor(
    private val treeScanner: TreeScanner,
    private val metadataExtractor: MetadataExtractor,
    private val repository: LibraryRepository,
    private val prefs: UserPrefsRepository,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    private val _state = MutableStateFlow<ScanState>(ScanState.Idle)
    val state: StateFlow<ScanState> = _state.asStateFlow()

    fun startScanIfConfigured(): Unit = error("rewritten in plan 03.1-03")
    fun startScan(rootTreeUri: Uri): Unit = error("rewritten in plan 03.1-03")
}
