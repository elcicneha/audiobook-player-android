package com.nehagupta.audiobook.library

import androidx.room.withTransaction
import com.nehagupta.audiobook.data.dao.AlbumRow
import com.nehagupta.audiobook.data.dao.ChapterDao
import com.nehagupta.audiobook.data.dao.FolderDao
import com.nehagupta.audiobook.data.dao.LibraryItemDao
import com.nehagupta.audiobook.data.dao.ProgressDao
import com.nehagupta.audiobook.data.db.AppDatabase
import com.nehagupta.audiobook.data.entity.ChapterEntity
import com.nehagupta.audiobook.data.entity.FolderEntity
import com.nehagupta.audiobook.data.entity.LibraryItemEntity
import com.nehagupta.audiobook.library.metadata.AudioMetadata
import com.nehagupta.audiobook.library.metadata.CoverCache
import com.nehagupta.audiobook.library.metadata.coverKeyForChapter
import com.nehagupta.audiobook.library.metadata.coverKeyForFolder
import com.nehagupta.audiobook.library.scan.NaturalOrderComparator
import java.io.File
import com.nehagupta.audiobook.library.scan.ScannedChapter
import com.nehagupta.audiobook.library.scan.ScannedFolder
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.firstOrNull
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
    private val progressDao: ProgressDao,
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
                sizeBytes = c.sizeBytes,
            )
        }
        db.withTransaction { chapterDao.upsertAll(entities) }
        for ((c, m) in rows) {
            val art = m.embeddedArt ?: continue
            runCatching { coverCache.writeCover(coverKeyForChapter(c.uri.toString()), art) }
        }
    }

    /** Returns a map of every chapter row keyed by URI — used by the incremental scan. */
    suspend fun listAllChapterSignatures():
        Map<String, com.nehagupta.audiobook.data.dao.ChapterSignature> =
        chapterDao.listAllSignatures().associateBy { it.uri }

    /** Bulk delete chapters whose URIs are no longer present on disk. */
    suspend fun deleteChaptersByUris(uris: Collection<String>) {
        if (uris.isEmpty()) return
        // SQLite "expression tree too large" guard: chunk to keep parameter count sane.
        uris.chunked(500).forEach { chapterDao.deleteByUris(it) }
    }

    suspend fun listAllFolderUris(): List<String> = folderDao.listAllUris()

    suspend fun deleteFoldersByUris(uris: Collection<String>) {
        if (uris.isEmpty()) return
        uris.chunked(500).forEach { folderDao.deleteByUris(it) }
    }

    /**
     * Phase 6 LIB-03: when chapter URIs change between scans (typically because the user
     * picked a different SAF root that points at the same files), reattach progress rows
     * and chapter cover overrides to the new chapter URIs by matching on album metadata.
     *
     * Match key: (albumArtist or artist, album, trackNumber or displayName). A chapter
     * with no album/albumArtist tags cannot match — its progress drops on a tree swap.
     *
     * MUST be called BEFORE [deleteChaptersByUris] so the orphan rows are still queryable
     * for their old metadata. Returns counts for diagnostics / SUMMARY.
     */
    suspend fun rekeyOrphanedProgress(orphanedChapterUris: Set<String>): RekeyResult {
        if (orphanedChapterUris.isEmpty()) return RekeyResult(0, 0)

        // Snapshot orphan rows (still in DB at this point in the scan lifecycle).
        val orphanChapters = orphanedChapterUris
            .mapNotNull { chapterDao.getByUri(it) }
        if (orphanChapters.isEmpty()) return RekeyResult(0, 0)

        val orphanProgress = progressDao
            .listForChapters(orphanedChapterUris.toList())
            .associateBy { it.chapterUri }

        // Build lookup of NEW chapters keyed by match identity.
        val newChapterUris = chapterDao.listAllSignatures()
            .map { it.uri }
            .filter { it !in orphanedChapterUris }
        val newByKey = HashMap<MatchKey, ChapterEntity>(newChapterUris.size)
        for (uri in newChapterUris) {
            val ch = chapterDao.getByUri(uri) ?: continue
            val k = matchKey(ch) ?: continue
            // First writer wins — duplicate keys (rare; tagged duplicates) are skipped.
            newByKey.putIfAbsent(k, ch)
        }

        var progressRekeyed = 0
        var coverRekeyed = 0

        for (old in orphanChapters) {
            val key = matchKey(old) ?: continue
            val newCh = newByKey[key] ?: continue
            if (newCh.uri == old.uri) continue

            orphanProgress[old.uri]?.let { p ->
                progressDao.delete(p.chapterUri)
                progressDao.upsert(p.copy(chapterUri = newCh.uri))
                progressRekeyed++
            }

            val moved = libraryItemDao.updateSourceKey(
                sourceType = "CHAPTER",
                oldKey = old.uri,
                newKey = newCh.uri,
            )
            if (moved > 0) coverRekeyed++
        }

        return RekeyResult(progressRekeyed, coverRekeyed)
    }

    private fun matchKey(c: ChapterEntity): MatchKey? {
        val artist = (c.albumArtist?.takeIf { it.isNotBlank() }
            ?: c.artist?.takeIf { it.isNotBlank() })
            ?: return null
        val album = c.album?.takeIf { it.isNotBlank() } ?: return null
        val track: Any = c.trackNumber ?: c.displayName
        return MatchKey(artist, album, track)
    }

    private data class MatchKey(val artist: String, val album: String, val track: Any)

    data class RekeyResult(
        val progressRekeyed: Int,
        val coverOverridesRekeyed: Int,
    )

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
        // At the top of the folders view (parent == null) we never want to surface the
        // SAF root itself as a tappable "(root)" row — show its CHILDREN directly.
        // Direct chapters at the SAF root continue to be hidden in folders view; they
        // surface via the standalone-single-file path (cedd150) on the rail.
        val foldersFlow = if (parent == null) folderDao.observeChildrenOfRoot()
            else folderDao.observeChildFolders(parent)
        val chaptersFlow: Flow<List<ChapterEntity>> =
            if (parent == null) chapterDao.observeRootDirectChapters()
            else chapterDao.observeDirectChapters(parent)
        val itemsFlow = libraryItemDao.observeAll()

        return combine(foldersFlow, chaptersFlow, itemsFlow) { folders, chapters, items ->
            val ordered = chapters.sortedWith(
                compareBy<ChapterEntity> { it.discNumber ?: Int.MAX_VALUE }
                    .thenBy { it.trackNumber ?: Int.MAX_VALUE }
                    .thenBy(NaturalOrderComparator) { it.displayName }
            )
            val folderOverrideByKey = items
                .filter { it.sourceType == "FOLDER" && it.coverOverrideUri != null }
                .associate { it.sourceKey to it.coverOverrideUri!! }
            val chapterOverrideByKey = items
                .filter { it.sourceType == "CHAPTER" && it.coverOverrideUri != null }
                .associate { it.sourceKey to it.coverOverrideUri!! }
            // ALBUM key is "albumArtist::album". For folder ↔ album sync, build a
            // reverse lookup: for each ALBUM override, find the parent folders of any of
            // its chapters and project the override onto each of those folders. A folder
            // with multiple albums simply takes the first one's override (per spec).
            val albumOverrides = items.filter { it.sourceType == "ALBUM" && it.coverOverrideUri != null }
            // Project ALBUM overrides onto the parent folders AND onto each constituent
            // chapter's URI; project CHAPTER overrides onto their own parent folder.
            // First match wins ("if coming from multiple folders, take any one").
            val folderOverrideFromOther = HashMap<String, String>()
            val chapterOverrideFromAlbum = HashMap<String, String>()
            for (album in albumOverrides) {
                val parts = album.sourceKey.split("::", limit = 2)
                if (parts.size != 2) continue
                val albumChapters = chapterDao.listAlbumChapters(parts[0], parts[1])
                for (ch in albumChapters) {
                    folderOverrideFromOther.putIfAbsent(ch.parentFolderUri, album.coverOverrideUri!!)
                    chapterOverrideFromAlbum.putIfAbsent(ch.uri, album.coverOverrideUri!!)
                }
            }
            for ((chapterUri, override) in chapterOverrideByKey) {
                val ch = chapterDao.getByUri(chapterUri) ?: continue
                folderOverrideFromOther.putIfAbsent(ch.parentFolderUri, override)
            }

            val folderNodes = folders.map { f ->
                val embeddedCover = if (f.hasDirectAudio) {
                    pickFolderCoverPath(f.folderUri)
                } else null
                TreeNode.Folder(
                    folderUri = f.folderUri,
                    displayName = f.displayName,
                    hasDirectAudio = f.hasDirectAudio,
                    coverOverrideUri = folderOverrideByKey[f.folderUri]
                        ?: folderOverrideFromOther[f.folderUri],
                    coverPath = embeddedCover,
                )
            }
            val chapterNodes = ordered.map { c ->
                TreeNode.Chapter(
                    chapterUri = c.uri,
                    displayName = c.displayName,
                    durationMs = c.durationMs,
                    coverOverrideUri = chapterOverrideByKey[c.uri]
                        ?: folderOverrideByKey[c.parentFolderUri]
                        ?: chapterOverrideFromAlbum[c.uri],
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
     *
     * Does NOT recurse into subfolders — a parent folder of many book-folders should
     * not borrow art from one of its children, otherwise the root tile shows the cover
     * of an arbitrary book.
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
        combine(chapterDao.observeAlbums(), libraryItemDao.observeAll()) { rows, items ->
            val albumOverride = items
                .filter { it.sourceType == "ALBUM" && it.coverOverrideUri != null }
                .associate { it.sourceKey to it.coverOverrideUri!! }
            val folderOverride = items
                .filter { it.sourceType == "FOLDER" && it.coverOverrideUri != null }
                .associate { it.sourceKey to it.coverOverrideUri!! }
            val chapterOverride = items
                .filter { it.sourceType == "CHAPTER" && it.coverOverrideUri != null }
                .associate { it.sourceKey to it.coverOverrideUri!! }
            rows.map { toAlbumGroup(it, albumOverride, folderOverride, chapterOverride) }
        }
            .distinctUntilChanged()
            .conflate()
            .flowOn(Dispatchers.Default)

    /**
     * Resolves the on-disk cover-art path for a [LibraryItemEntity] using the same
     * precedence as the library views. Used by the Player surface so its hero cover
     * matches what the user saw on the library tile they tapped.
     *
     * Precedence:
     *  - FOLDER source: folder sidecar → first direct chapter's embedded art.
     *  - ALBUM source: parent folder's sidecar of any chapter → first chapter's
     *    embedded art across the whole album.
     */
    suspend fun coverPathForLibraryItem(item: LibraryItemEntity): String? {
        return when (item.sourceType) {
            "FOLDER" -> pickFolderCoverPath(item.sourceKey)
            "ALBUM" -> {
                val parts = item.sourceKey.split("::", limit = 2)
                if (parts.size != 2) return null
                val (artist, album) = parts[0] to parts[1]
                val all = chapterDao.listAlbumChapters(artist, album)
                if (all.isEmpty()) return null
                for (c in all) {
                    existingFolderSidecarPath(c.parentFolderUri)?.let { return it }
                }
                for (c in all) {
                    val p = existingCoverPath(c.uri)
                    if (p != null) return p
                }
                null
            }
            "CHAPTER" -> existingCoverPath(item.sourceKey)
                ?: chapterDao.getByUri(item.sourceKey)?.parentFolderUri
                    ?.let { existingFolderSidecarPath(it) }
            else -> null
        }
    }

    /**
     * Resolves the user-set cover override for a [LibraryItemEntity], including the
     * folder ↔ album sync described in [observeAlbums] / [observeFolderTree]. Used by
     * the Player surface so the hero cover honors a folder override even when it was
     * set on the sibling album, and vice versa.
     */
    suspend fun coverOverrideUriForLibraryItem(item: LibraryItemEntity): String? {
        if (item.coverOverrideUri != null) return item.coverOverrideUri
        return when (item.sourceType) {
            "FOLDER" -> {
                // Any chapter in this folder with its own override?
                val chapters = chapterDao.listDirectChapters(item.sourceKey)
                for (ch in chapters) {
                    val o = libraryItemDao.findBySource("CHAPTER", ch.uri)?.coverOverrideUri
                    if (o != null) return o
                }
                // Any album whose chapters live in this folder?
                val all = libraryItemDao.observeAll().firstOrNull().orEmpty()
                for (o in all) {
                    if (o.sourceType != "ALBUM" || o.coverOverrideUri == null) continue
                    val parts = o.sourceKey.split("::", limit = 2)
                    if (parts.size != 2) continue
                    val albumChapters = chapterDao.listAlbumChapters(parts[0], parts[1])
                    if (albumChapters.any { it.parentFolderUri == item.sourceKey }) {
                        return o.coverOverrideUri
                    }
                }
                null
            }
            "ALBUM" -> {
                val parts = item.sourceKey.split("::", limit = 2)
                if (parts.size != 2) return null
                val all = chapterDao.listAlbumChapters(parts[0], parts[1])
                for (ch in all) {
                    val o = libraryItemDao.findBySource("CHAPTER", ch.uri)?.coverOverrideUri
                    if (o != null) return o
                }
                val folderUris = all.map { it.parentFolderUri }.distinct()
                for (uri in folderUris) {
                    val o = libraryItemDao.findBySource("FOLDER", uri)?.coverOverrideUri
                    if (o != null) return o
                }
                null
            }
            "CHAPTER" -> {
                val ch = chapterDao.getByUri(item.sourceKey) ?: return null
                libraryItemDao.findBySource("FOLDER", ch.parentFolderUri)?.coverOverrideUri
            }
            else -> null
        }
    }

    private suspend fun toAlbumGroup(
        r: AlbumRow,
        albumOverrideByKey: Map<String, String>,
        folderOverrideByKey: Map<String, String>,
        chapterOverrideByKey: Map<String, String>,
    ): AlbumGroup {
        val albumKey = "${r.albumArtist}::${r.album}"
        val parent = chapterDao.getByUri(r.coverChapterUri)?.parentFolderUri
        val cover = parent?.let { existingFolderSidecarPath(it) }
            ?: existingCoverPath(r.coverChapterUri)
            ?: run {
                val all = chapterDao.listAlbumChapters(r.albumArtist, r.album)
                all.asSequence()
                    .map { existingCoverPath(it.uri) }
                    .firstOrNull { it != null }
            }
        // Cross-entity sync: if the album has no own override, fall back to any of its
        // chapters' overrides, then any of its parent folders' overrides.
        val albumOverride = albumOverrideByKey[albumKey] ?: run {
            val all = chapterDao.listAlbumChapters(r.albumArtist, r.album)
            all.asSequence()
                .mapNotNull { chapterOverrideByKey[it.uri] ?: folderOverrideByKey[it.parentFolderUri] }
                .firstOrNull()
        }
        return AlbumGroup(
            albumArtist = r.albumArtist,
            album = r.album,
            chapterCount = r.chapterCount,
            totalDurationMs = r.totalDurationMs,
            coverChapterUri = r.coverChapterUri,
            coverOverrideUri = albumOverride,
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

    suspend fun getChapterByUri(uri: String): ChapterEntity? = chapterDao.getByUri(uri)

    suspend fun getFolderDisplayName(folderUri: String): String? =
        folderDao.getByUri(folderUri)?.displayName

    /**
     * True if [folderUri] is the SAF library root — i.e. its FolderEntity has no
     * parent folder. Used to short-circuit folder grouping for files that sit
     * directly at the picked tree, since 'all files at root' is rarely a single book.
     */
    suspend fun isRootFolder(folderUri: String): Boolean =
        folderDao.getByUri(folderUri)?.parentFolderUri == null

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

    /**
     * Remove the cover override on [item] AND on every related entity that the
     * folder ↔ album ↔ chapter sync would otherwise pick up. Called when the user
     * picks "Remove cover" from any of the three views — without the cascade, the
     * UI would still show the override surfaced from a sibling LibraryItem.
     */
    suspend fun clearCoverOverrideAndSyncedRelatives(item: LibraryItemEntity) {
        libraryItemDao.setCoverOverride(item.id, null)
        when (item.sourceType) {
            "FOLDER" -> {
                val chapters = chapterDao.listDirectChapters(item.sourceKey)
                for (ch in chapters) {
                    libraryItemDao.findBySource("CHAPTER", ch.uri)
                        ?.let { libraryItemDao.setCoverOverride(it.id, null) }
                }
                val albums = libraryItemDao.observeAll().firstOrNull().orEmpty()
                for (a in albums) {
                    if (a.sourceType != "ALBUM" || a.coverOverrideUri == null) continue
                    val parts = a.sourceKey.split("::", limit = 2)
                    if (parts.size != 2) continue
                    val albumChapters = chapterDao.listAlbumChapters(parts[0], parts[1])
                    if (albumChapters.any { it.parentFolderUri == item.sourceKey }) {
                        libraryItemDao.setCoverOverride(a.id, null)
                    }
                }
            }
            "ALBUM" -> {
                val parts = item.sourceKey.split("::", limit = 2)
                if (parts.size != 2) return
                val all = chapterDao.listAlbumChapters(parts[0], parts[1])
                for (ch in all) {
                    libraryItemDao.findBySource("CHAPTER", ch.uri)
                        ?.let { libraryItemDao.setCoverOverride(it.id, null) }
                }
                for (folderUri in all.map { it.parentFolderUri }.distinct()) {
                    libraryItemDao.findBySource("FOLDER", folderUri)
                        ?.let { libraryItemDao.setCoverOverride(it.id, null) }
                }
            }
            "CHAPTER" -> {
                val ch = chapterDao.getByUri(item.sourceKey) ?: return
                // Single-file books typically share a folder with no other chapters;
                // clear the parent folder override too so the cover actually disappears.
                libraryItemDao.findBySource("FOLDER", ch.parentFolderUri)
                    ?.let { libraryItemDao.setCoverOverride(it.id, null) }
                if (!ch.album.isNullOrBlank() && !ch.albumArtist.isNullOrBlank()) {
                    libraryItemDao.findBySource("ALBUM", "${ch.albumArtist}::${ch.album}")
                        ?.let { libraryItemDao.setCoverOverride(it.id, null) }
                }
            }
        }
    }

    /**
     * Removes a library item from the Continue Listening rail by clearing its
     * `lastPlayedAt`. The item itself stays in the library; only its surfaceability
     * on the rail is removed. Resuming via the detail screen later will re-touch
     * `lastPlayedAt` and bring it back to the rail.
     */
    suspend fun removeFromContinueListening(libraryItemId: Long) {
        libraryItemDao.clearLastPlayed(libraryItemId)
    }

    fun observeAllLibraryItems(): Flow<List<LibraryItemEntity>> = libraryItemDao.observeAll()

    /** Used by ScanOrchestrator.fixupHasDirectAudio() — see Task 2. */
    suspend fun distinctChapterParentFolderUris(): List<String> =
        chapterDao.distinctParentFolderUris()

    suspend fun markFoldersWithDirectAudio(folderUris: List<String>) {
        folderDao.markFoldersWithDirectAudio(folderUris)
    }

    // ----- Continue Listening (LIB-06) ---------------------------------------------------

    /**
     * Emits the [limit] most-recently-played LibraryItems (those with `lastPlayedAt != null`),
     * each projected into a [RecentItemUi] containing its resume-target chapter, book-level
     * position, and cover path.
     *
     * The [distinctUntilChanged] guard prevents the carousel from re-emitting on every 5s
     * ProgressWriter tick — only changes to the *set* of items or their `lastPlayedAt` order
     * propagate. Per-card progress staleness up to 5s is accepted (RESEARCH Pitfall 4).
     *
     * Per-item lookups (chapter list + most-recent progress + cover-path stat) run on
     * [Dispatchers.Default] via [flowOn].
     */
    fun observeRecentPlayed(limit: Int = 5): Flow<List<RecentItemUi>> {
        // 5s tick keeps the rail in sync with ProgressWriter's writes during playback,
        // since the libraryItemDao flow only re-emits on lastPlayedAt-table changes
        // (not progress-table changes).
        val tick = kotlinx.coroutines.flow.flow {
            while (true) { emit(Unit); kotlinx.coroutines.delay(5_000L) }
        }
        return combine(libraryItemDao.observeAll(), tick) { items, _ ->
            // Drop stale FOLDER LibraryItems whose key is the SAF root — those were
            // created before the standalone-file fix and would double up against the
            // new per-file CHAPTER LibraryItems on the rail.
            items
                .filter { it.lastPlayedAt != null }
                .filter { !(it.sourceType == "FOLDER" && isRootFolder(it.sourceKey)) }
                .take(limit)
        }
            // No distinctUntilChanged here — any library_items table change (cover
            // override on a synced sibling, lastPlayedAt bump, etc.) should re-project.
            // The downstream conflate keeps the work bounded under rapid emissions.
            .map { items ->
                items.mapNotNull { toRecentItemUi(it) }
                    .sortedByDescending { it.item.lastPlayedAt ?: 0L }
                    // Dedupe by resume chapter URI so a single-file book that has both
                    // a CHAPTER LibraryItem (new model) and an ALBUM/FOLDER LibraryItem
                    // from earlier plays only shows once on the rail. The most recently
                    // played item wins thanks to the preceding sort.
                    .distinctBy { it.resumeChapterUri }
            }
            .conflate()
            .flowOn(Dispatchers.Default)
    }

    private suspend fun toRecentItemUi(item: LibraryItemEntity): RecentItemUi? {
        // Stale FOLDER items pointing at the SAF root used to aggregate every loose
        // file into one phantom book. Project them down to just the saved chapter so
        // duration / progress make sense for the user.
        val isRootFolderItem = item.sourceType == "FOLDER" && isRootFolder(item.sourceKey)
        val chapters: List<ChapterEntity> = when {
            isRootFolderItem -> {
                val recent = progressDao.findMostRecentForChapters(
                    chapterDao.listDirectChapters(item.sourceKey).map { it.uri }
                )
                listOfNotNull(recent?.chapterUri?.let { chapterDao.getByUri(it) })
            }
            item.sourceType == "FOLDER" -> listFolderChapters(item.sourceKey)
            item.sourceType == "ALBUM" -> {
                val parts = item.sourceKey.split("::", limit = 2)
                if (parts.size != 2) return null
                listAlbumChapters(parts[0], parts[1])
            }
            item.sourceType == "CHAPTER" -> listOfNotNull(chapterDao.getByUri(item.sourceKey))
            else -> return null
        }
        if (chapters.isEmpty()) return null

        val uris = chapters.map { it.uri }
        val recent = progressDao.findMostRecentForChapters(uris) ?: return null

        val resumeChapter = chapters.firstOrNull { it.uri == recent.chapterUri } ?: return null
        val precedingDuration = chapters
            .takeWhile { it.uri != resumeChapter.uri }
            .sumOf { it.durationMs }
        val bookDuration = chapters.sumOf { it.durationMs }
        val bookPosition = precedingDuration + recent.positionMs

        val coverPath = existingCoverPath(resumeChapter.uri)
            ?: existingFolderSidecarPath(resumeChapter.parentFolderUri)
            ?: chapters.asSequence()
                .map { existingCoverPath(it.uri) }
                .firstOrNull { it != null }

        val isCurrentlyPlaying =
            com.nehagupta.audiobook.playback.CurrentBook.get()?.libraryItemId == item.id
        return RecentItemUi(
            item = item,
            resumeChapterUri = resumeChapter.uri,
            resumeChapterDisplayName = resumeChapter.displayName,
            resumePositionMs = recent.positionMs,
            bookPositionMs = bookPosition,
            bookDurationMs = bookDuration,
            coverPath = coverPath,
            coverOverrideUri = coverOverrideUriForLibraryItem(item),
            isCurrentlyPlaying = isCurrentlyPlaying,
        )
    }

}
