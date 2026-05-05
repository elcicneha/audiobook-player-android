package com.nehagupta.audiobook.library

import android.content.Context
import android.net.Uri
import com.nehagupta.audiobook.di.IoDispatcher
import com.nehagupta.audiobook.library.metadata.AudioMetadata
import com.nehagupta.audiobook.library.metadata.CoverCache
import com.nehagupta.audiobook.library.metadata.MetadataExtractor
import com.nehagupta.audiobook.library.metadata.coverKeyForChapter
import com.nehagupta.audiobook.library.metadata.coverKeyForFolder
import java.io.File
import com.nehagupta.audiobook.library.scan.ScanProgress
import com.nehagupta.audiobook.library.scan.ScannedChapter
import com.nehagupta.audiobook.library.scan.TreeScanner
import com.nehagupta.audiobook.prefs.UserPrefsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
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
            // Incremental scan: leave existing rows in place so the UI keeps showing the
            // previous library while we walk the tree. We extract metadata only for chapters
            // whose (uri, sizeBytes, displayName, parentFolderUri) signature has changed,
            // and prune rows for URIs that no longer exist on disk at the end.
            _state.value = ScanState.Scanning(0, 0)

            val knownByUri = repository.listAllChapterSignatures()
            val knownFolderUris = repository.listAllFolderUris().toSet()

            val seenChapterUris = HashSet<String>(knownByUri.size + 64)
            val seenFolderUris = HashSet<String>(knownFolderUris.size + 64)
            val batch = ArrayList<Pair<ScannedChapter, AudioMetadata>>(BATCH_SIZE)
            var batchStartedAt = System.currentTimeMillis()
            var foundChapters = 0
            var skippedChapters = 0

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
                        val uri = progress.folder.folderUri.toString()
                        seenFolderUris += uri
                        if (uri !in knownFolderUris) {
                            // New folder — write a placeholder row; hasDirectAudio is fixed up
                            // at completion. Existing folder rows are left untouched so the
                            // UI doesn't lose hasDirectAudio mid-scan.
                            repository.upsertScannedFolder(progress.folder, hasDirectAudio = false)
                        }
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
                        val ch = progress.chapter
                        val uriStr = ch.uri.toString()
                        seenChapterUris += uriStr
                        foundChapters = progress.totalSoFar

                        val existing = knownByUri[uriStr]
                        val unchanged = existing != null &&
                            existing.sizeBytes == ch.sizeBytes &&
                            existing.displayName == ch.displayName &&
                            existing.parentFolderUri == ch.parentFolderUri.toString()

                        if (unchanged) {
                            skippedChapters++
                            // Cover backfill: an earlier scan may have been run before
                            // embedded-art extraction was wired (or extraction failed
                            // transiently). If the file is unchanged but no cover exists
                            // on disk, extract once now to populate the cache.
                            val coverFile = File(coverCache.pathFor(coverKeyForChapter(uriStr)))
                            if (!coverFile.exists()) {
                                val art = withContext(io) {
                                    runCatching { metadataExtractor.extract(ch.uri).embeddedArt }
                                        .getOrNull()
                                }
                                if (art != null) {
                                    runCatching {
                                        coverCache.writeCover(coverKeyForChapter(uriStr), art)
                                    }
                                }
                            }
                        } else {
                            // New or changed file → run metadata extraction (the slow part).
                            val meta = withContext(io) { metadataExtractor.extract(ch.uri) }
                            batch += ch to meta
                            val now = System.currentTimeMillis()
                            if (batch.size >= BATCH_SIZE || (now - batchStartedAt) >= BATCH_FLUSH_MS) {
                                flushBatch()
                                _state.value = ScanState.Scanning(foundChapters, 0)
                            }
                        }
                    }
                    is ScanProgress.Completed -> {
                        flushBatch()

                        // Prune rows whose URIs no longer exist on disk.
                        val orphanedChapters = knownByUri.keys - seenChapterUris
                        val orphanedFolders = knownFolderUris - seenFolderUris

                        // Phase 6 LIB-03: rekey progress + chapter cover overrides from
                        // orphans to matching new chapters by album metadata. MUST run
                        // before deleteChaptersByUris so the orphan rows are still
                        // queryable for their old metadata.
                        if (orphanedChapters.isNotEmpty()) {
                            repository.rekeyOrphanedProgress(orphanedChapters)
                            repository.deleteChaptersByUris(orphanedChapters)
                        }
                        if (orphanedFolders.isNotEmpty()) {
                            repository.deleteFoldersByUris(orphanedFolders)
                        }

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
