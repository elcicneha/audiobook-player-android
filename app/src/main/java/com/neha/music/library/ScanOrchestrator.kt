package com.neha.music.library

import android.content.Context
import android.net.Uri
import com.neha.music.di.IoDispatcher
import com.neha.music.library.metadata.AudioMetadata
import com.neha.music.library.metadata.CoverCache
import com.neha.music.library.metadata.MetadataExtractor
import com.neha.music.library.metadata.coverKeyForFolder
import com.neha.music.library.scan.ScanProgress
import com.neha.music.library.scan.ScannedChapter
import com.neha.music.library.scan.TreeScanner
import com.neha.music.prefs.UserPrefsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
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
    @ApplicationContext private val context: Context,
    private val treeScanner: TreeScanner,
    private val metadataExtractor: MetadataExtractor,
    private val repository: LibraryRepository,
    private val coverCache: CoverCache,
    private val prefs: UserPrefsRepository,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    private val scope = CoroutineScope(SupervisorJob() + io)
    private val mutex = Mutex()
    private val _state = MutableStateFlow<ScanState>(ScanState.Idle)
    val state: StateFlow<ScanState> = _state.asStateFlow()
    private var currentJob: Job? = null

    // One-shot guard: covers from the v2 schema have stale keys post-migration.
    private val coverCacheWiped = AtomicBoolean(false)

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
        currentJob = scope.launch { mutex.withLock { runScanLocked(rootTreeUri) } }
    }

    private suspend fun runScanLocked(rootTreeUri: Uri) {
        try {
            if (coverCacheWiped.compareAndSet(false, true)) {
                runCatching { coverCache.clearAll() }
            }
            repository.clearScanTables()
            _state.value = ScanState.Scanning(0, 0)

            val batch = ArrayList<Pair<ScannedChapter, AudioMetadata>>(BATCH_SIZE)
            var batchStartedAt = System.currentTimeMillis()
            var foundChapters = 0

            suspend fun flushBatch() {
                if (batch.isEmpty()) return
                repository.upsertScannedChapters(batch.toList())
                batch.clear()
                batchStartedAt = System.currentTimeMillis()
            }

            treeScanner.scan(rootTreeUri).collect { progress ->
                when (progress) {
                    is ScanProgress.Started -> { /* no-op */ }
                    is ScanProgress.FolderFound -> {
                        repository.upsertScannedFolder(progress.folder, hasDirectAudio = false)
                    }
                    is ScanProgress.FolderCoverFound -> {
                        runCatching {
                            val bytes = context.contentResolver.openInputStream(progress.sidecarUri)
                                ?.use { it.readBytes() }
                                ?: error("null input stream for sidecar ${progress.sidecarUri}")
                            coverCache.writeCover(coverKeyForFolder(progress.folderUri.toString()), bytes)
                        }
                    }
                    is ScanProgress.ChapterFound -> {
                        val meta = withContext(io) { metadataExtractor.extract(progress.chapter.uri) }
                        batch += progress.chapter to meta
                        foundChapters = progress.totalSoFar
                        val now = System.currentTimeMillis()
                        if (batch.size >= BATCH_SIZE || (now - batchStartedAt) >= BATCH_FLUSH_MS) {
                            flushBatch()
                            _state.value = ScanState.Scanning(foundChapters, 0)
                        }
                    }
                    is ScanProgress.Completed -> {
                        flushBatch()
                        withContext(io) { fixupHasDirectAudio() }
                        _state.value = ScanState.Completed(progress.chaptersFound)
                    }
                }
            }
        } catch (t: Throwable) {
            _state.value = ScanState.Error(t.message ?: t::class.java.simpleName)
        }
    }

    /**
     * After scan completes: every parentFolderUri found in chapters gets hasDirectAudio = 1.
     * LOAD-BEARING for the Play-folder button gating.
     */
    private suspend fun fixupHasDirectAudio(): Set<String> {
        val parentUris = repository.distinctChapterParentFolderUris()
        if (parentUris.isNotEmpty()) {
            repository.markFoldersWithDirectAudio(parentUris)
        }
        return parentUris.toSet()
    }

    companion object {
        const val BATCH_SIZE = 25
        const val BATCH_FLUSH_MS = 250L
    }
}
