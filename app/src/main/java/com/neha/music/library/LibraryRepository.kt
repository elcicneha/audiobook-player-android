package com.neha.music.library

import androidx.room.withTransaction
import com.neha.music.data.dao.AlbumRow
import com.neha.music.data.dao.ChapterDao
import com.neha.music.data.dao.FolderDao
import com.neha.music.data.dao.LibraryItemDao
import com.neha.music.data.db.AppDatabase
import com.neha.music.data.entity.ChapterEntity
import com.neha.music.data.entity.FolderEntity
import com.neha.music.data.entity.LibraryItemEntity
import com.neha.music.library.metadata.AudioMetadata
import com.neha.music.library.metadata.CoverCache
import com.neha.music.library.metadata.coverKeyForChapter
import com.neha.music.library.metadata.coverKeyForFolder
import com.neha.music.library.scan.NaturalOrderComparator
import java.io.File
import com.neha.music.library.scan.ScannedChapter
import com.neha.music.library.scan.ScannedFolder
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/**
 * Phase 3.1 repository — chapter-centric writes + dual-view queries.
 *
 * LIB-12 keystone (re-applied to LibraryItemEntity): scan-side writes here NEVER touch
 * library_items rows. Lazy LibraryItem creation happens only via getOrCreateLibraryItem,
 * called by playback code on first play. Cover override (LIB-11) flows through
 * setCoverOverride, which is called by UI long-press, never by scan.
 */
@Singleton
class LibraryRepository @Inject constructor(
    private val db: AppDatabase,
    private val libraryItemDao: LibraryItemDao,
    private val chapterDao: ChapterDao,
    private val folderDao: FolderDao,
    private val coverCache: CoverCache,
) {

    // ----- Scanner-side writes (called by ScanOrchestrator) -------------------------------

    suspend fun upsertScannedChapters(rows: List<Pair<ScannedChapter, AudioMetadata>>) {
        if (rows.isEmpty()) return
        val entities = rows.map { (c, m) ->
            ChapterEntity(
                uri = c.uri.toString(),
                parentFolderUri = c.parentFolderUri.toString(),
                displayName = c.displayName,
                trackNumber = m.trackNumber,
                discNumber = m.discNumber,
                album = m.album,
                albumArtist = m.albumArtist,
                artist = m.artist,
                title = m.title,
                durationMs = m.durationMs,
            )
        }
        db.withTransaction { chapterDao.upsertAll(entities) }
        for ((c, m) in rows) {
            val art = m.embeddedArt ?: continue
            runCatching { coverCache.writeCover(coverKeyForChapter(c.uri.toString()), art) }
        }
    }

    suspend fun upsertScannedFolder(folder: ScannedFolder, hasDirectAudio: Boolean = false) {
        folderDao.upsertAll(
            listOf(
                FolderEntity(
                    folderUri = folder.folderUri.toString(),
                    parentFolderUri = folder.parentFolderUri?.toString(),
                    displayName = folder.displayName,
                    hasDirectAudio = hasDirectAudio,
                )
            )
        )
    }

    suspend fun setFolderHasDirectAudio(folderUri: String, hasDirectAudio: Boolean) {
        folderDao.setHasDirectAudio(folderUri, hasDirectAudio)
    }

    suspend fun clearScanTables() {
        db.withTransaction {
            chapterDao.deleteAll()
            folderDao.deleteAll()
        }
    }

    // ----- Dual-view queries -------------------------------------------------------------

    fun observeFolderTree(parent: String?): Flow<List<TreeNode>> {
        val foldersFlow = folderDao.observeChildFolders(parent)
        val chaptersFlow: Flow<List<ChapterEntity>> =
            if (parent == null) flowOf(emptyList())
            else chapterDao.observeDirectChapters(parent)
        val itemsFlow = libraryItemDao.observeAll()

        return combine(foldersFlow, chaptersFlow, itemsFlow) { folders, chapters, items ->
            val ordered = chapters.sortedWith(
                compareBy<ChapterEntity> { it.discNumber ?: Int.MAX_VALUE }
                    .thenBy { it.trackNumber ?: Int.MAX_VALUE }
                    .thenBy(NaturalOrderComparator) { it.displayName }
            )
            // (sourceType, sourceKey) → coverOverrideUri lookup
            val overrideByKey = items
                .filter { it.sourceType == "FOLDER" && it.coverOverrideUri != null }
                .associate { it.sourceKey to it.coverOverrideUri!! }

            val folderNodes = folders.map { f ->
                val embeddedCover = if (f.hasDirectAudio) {
                    pickFolderCoverPath(f.folderUri)
                } else null
                TreeNode.Folder(
                    folderUri = f.folderUri,
                    displayName = f.displayName,
                    hasDirectAudio = f.hasDirectAudio,
                    coverOverrideUri = overrideByKey[f.folderUri],
                    coverPath = embeddedCover,
                )
            }
            val chapterNodes = ordered.map { c ->
                TreeNode.Chapter(
                    chapterUri = c.uri,
                    displayName = c.displayName,
                    durationMs = c.durationMs,
                    coverPath = existingCoverPath(c.uri),
                )
            }
            folderNodes + chapterNodes
        }
            .distinctUntilChanged()
            .conflate()
            .flowOn(Dispatchers.Default)
    }

    /**
     * Folder cover precedence:
     * 1. Sidecar image (cover.jpg / folder.png / etc) if the scanner copied one to CoverCache.
     * 2. First direct chapter's embedded art that exists on disk.
     */
    private suspend fun pickFolderCoverPath(folderUri: String): String? {
        existingFolderSidecarPath(folderUri)?.let { return it }
        val chapters = chapterDao.listDirectChapters(folderUri)
            .sortedWith(
                compareBy<ChapterEntity> { it.discNumber ?: Int.MAX_VALUE }
                    .thenBy { it.trackNumber ?: Int.MAX_VALUE }
                    .thenBy(NaturalOrderComparator) { it.displayName }
            )
        for (c in chapters) {
            val p = existingCoverPath(c.uri)
            if (p != null) return p
        }
        return null
    }

    private fun existingFolderSidecarPath(folderUri: String): String? {
        val p = coverCache.pathFor(coverKeyForFolder(folderUri))
        return if (File(p).exists()) p else null
    }

    private fun existingCoverPath(chapterUri: String): String? {
        val p = coverCache.pathFor(coverKeyForChapter(chapterUri))
        return if (File(p).exists()) p else null
    }

    fun observeAlbums(): Flow<List<AlbumGroup>> =
        chapterDao.observeAlbums()
            .map { rows -> rows.map { toAlbumGroup(it) } }
            .distinctUntilChanged()
            .conflate()
            .flowOn(Dispatchers.Default)

    private suspend fun toAlbumGroup(r: AlbumRow): AlbumGroup {
        // Cover precedence: parent folder sidecar → chapter embedded art.
        val parent = chapterDao.getByUri(r.coverChapterUri)?.parentFolderUri
        val cover = parent?.let { existingFolderSidecarPath(it) }
            ?: existingCoverPath(r.coverChapterUri)
        return AlbumGroup(
            albumArtist = r.albumArtist,
            album = r.album,
            chapterCount = r.chapterCount,
            totalDurationMs = r.totalDurationMs,
            coverChapterUri = r.coverChapterUri,
            coverPath = cover,
        )
    }

    suspend fun listAlbumChapters(albumArtist: String, album: String): List<ChapterEntity> =
        chapterDao.listAlbumChapters(albumArtist, album)
            .sortedWith(
                compareBy<ChapterEntity> { it.discNumber ?: Int.MAX_VALUE }
                    .thenBy { it.trackNumber ?: Int.MAX_VALUE }
                    .thenBy(NaturalOrderComparator) { it.displayName }
            )

    suspend fun listFolderChapters(folderUri: String): List<ChapterEntity> =
        chapterDao.listDirectChapters(folderUri)
            .sortedWith(
                compareBy<ChapterEntity> { it.discNumber ?: Int.MAX_VALUE }
                    .thenBy { it.trackNumber ?: Int.MAX_VALUE }
                    .thenBy(NaturalOrderComparator) { it.displayName }
            )

    // ----- Lazy LibraryItem identity -----------------------------------------------------

    suspend fun getOrCreateLibraryItem(
        sourceType: String,
        sourceKey: String,
        displayTitle: String,
        displayAuthor: String?,
        paletteSeed: Int,
    ): LibraryItemEntity = db.withTransaction {
        libraryItemDao.findBySource(sourceType, sourceKey)
            ?: run {
                libraryItemDao.insertIfAbsent(
                    LibraryItemEntity(
                        sourceType = sourceType,
                        sourceKey = sourceKey,
                        title = displayTitle,
                        author = displayAuthor,
                        coverPaletteSeed = paletteSeed,
                        addedAt = System.currentTimeMillis(),
                    )
                )
                libraryItemDao.findBySource(sourceType, sourceKey)
                    ?: error("LibraryItem disappeared after insertIfAbsent($sourceType, $sourceKey)")
            }
    }

    suspend fun setCoverOverride(libraryItemId: Long, uri: String?) {
        libraryItemDao.setCoverOverride(libraryItemId, uri)
    }

    fun observeAllLibraryItems(): Flow<List<LibraryItemEntity>> = libraryItemDao.observeAll()

    /** Used by ScanOrchestrator.fixupHasDirectAudio() — see Task 2. */
    suspend fun distinctChapterParentFolderUris(): List<String> =
        chapterDao.distinctParentFolderUris()

    suspend fun markFoldersWithDirectAudio(folderUris: List<String>) {
        folderDao.markFoldersWithDirectAudio(folderUris)
    }

}
