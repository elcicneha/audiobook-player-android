package com.neha.music.library

import android.net.Uri
import com.neha.music.di.IoDispatcher
import com.neha.music.library.metadata.MetadataExtractor
import com.neha.music.library.scan.ScanProgress
import com.neha.music.library.scan.ScannedBook
import com.neha.music.library.scan.TreeScanner
import com.neha.music.prefs.UserPrefsRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Singleton
class ScanOrchestrator @Inject constructor(
    private val treeScanner: TreeScanner,
    private val metadataExtractor: MetadataExtractor,
    private val repository: LibraryRepository,
    private val prefs: UserPrefsRepository,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    private val scope = CoroutineScope(SupervisorJob() + io)
    private val mutex = Mutex()
    private val _state = MutableStateFlow<ScanState>(ScanState.Idle)
    val state: StateFlow<ScanState> = _state.asStateFlow()

    private var currentJob: Job? = null

    fun startScanIfConfigured() {
        currentJob = scope.launch {
            mutex.withLock {
                val root = prefs.flow.first().rootTreeUri
                if (root.isNullOrBlank()) {
                    _state.value = ScanState.Idle
                    return@withLock
                }
                runScanLocked(Uri.parse(root))
            }
        }
    }

    fun startScan(rootTreeUri: Uri) {
        currentJob = scope.launch {
            mutex.withLock { runScanLocked(rootTreeUri) }
        }
    }

    private suspend fun runScanLocked(rootTreeUri: Uri) {
        try {
            var total = 0
            var found = 0
            _state.value = ScanState.Scanning(0, 0)
            treeScanner.scan(rootTreeUri).collect { progress ->
                when (progress) {
                    is ScanProgress.Started -> {
                        total = progress.candidateBookCount
                        _state.value = ScanState.Scanning(0, total)
                    }
                    is ScanProgress.BookFound -> {
                        total = progress.total
                        found = progress.index
                        persistBook(progress.book)
                        _state.value = ScanState.Scanning(found, total)
                    }
                    is ScanProgress.Completed -> {
                        _state.value = ScanState.Completed(progress.booksFound)
                    }
                }
            }
        } catch (t: Throwable) {
            _state.value = ScanState.Error(t.message ?: t::class.java.simpleName)
        }
    }

    private suspend fun persistBook(book: ScannedBook) = withContext(io) {
        val metas = coroutineScope {
            book.chapters.map { ch ->
                async(io) { metadataExtractor.extract(ch.uri) }
            }.awaitAll()
        }
        repository.upsertScannedBook(book, metas)
    }
}
