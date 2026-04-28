package com.neha.music.library

import com.neha.music.data.dao.BookDao
import com.neha.music.data.dao.ChapterDao
import com.neha.music.data.entity.BookEntity
import com.neha.music.data.entity.ChapterEntity
import com.neha.music.library.metadata.AudioMetadata
import com.neha.music.library.metadata.CoverCache
import com.neha.music.library.scan.NaturalOrderComparator
import com.neha.music.library.scan.ScannedBook
import com.neha.music.library.scan.ScannedChapter
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LibraryRepository @Inject constructor(
    private val bookDao: BookDao,
    private val chapterDao: ChapterDao,
    private val coverCache: CoverCache,
) {
    data class UpsertResult(val bookId: Long, val wasInsert: Boolean)

    suspend fun upsertScannedBook(
        scanned: ScannedBook,
        chapterMetadata: List<AudioMetadata>,
    ): UpsertResult {
        require(chapterMetadata.size == scanned.chapters.size) {
            "metadata count mismatch: ${chapterMetadata.size} vs ${scanned.chapters.size}"
        }

        val folderUriStr = scanned.folderUri.toString()
        val now = System.currentTimeMillis()
        val existing = bookDao.getByFolderUri(folderUriStr)

        val firstMeta = chapterMetadata.firstOrNull()
        val derivedTitle = firstMeta?.album?.takeIf { it.isNotBlank() }
            ?: firstMeta?.title?.takeIf { it.isNotBlank() }
            ?: scanned.displayName
        val derivedAuthor = firstMeta?.artist?.takeIf { it.isNotBlank() }

        val bookKey = bookKeyFor(folderUriStr)
        val artBytes = chapterMetadata.firstNotNullOfOrNull { it.embeddedArt }
        val newCoverPath: String? = artBytes?.let { coverCache.writeCover(bookKey, it) }
        val paletteSeed = folderUriStr.hashCode()

        val bookId: Long
        val wasInsert: Boolean
        if (existing == null) {
            val toInsert = BookEntity(
                title = derivedTitle,
                author = derivedAuthor,
                folderUri = folderUriStr,
                coverUri = null,
                coverOverrideUri = null,
                coverPath = newCoverPath,
                coverPaletteSeed = paletteSeed,
                playbackSpeed = 1.0f,
                addedAt = now,
                lastPlayedAt = null,
            )
            bookId = bookDao.insert(toInsert)
            wasInsert = true
        } else {
            val updated = existing.copy(
                title = derivedTitle,
                author = derivedAuthor,
                coverPath = newCoverPath ?: existing.coverPath,
                coverPaletteSeed = if (existing.coverPaletteSeed == 0) paletteSeed else existing.coverPaletteSeed,
            )
            bookDao.update(updated)
            bookId = existing.id
            wasInsert = false
        }

        val zipped: List<Pair<ScannedChapter, AudioMetadata>> = scanned.chapters.zip(chapterMetadata)
        val ordered = zipped.sortedWith(
            compareBy<Pair<ScannedChapter, AudioMetadata>> { (_, m) -> m.trackNumber ?: Int.MAX_VALUE }
                .thenBy(NaturalOrderComparator) { (c, _) -> c.displayName }
        )

        chapterDao.deleteForBook(bookId)
        val chapterRows = ordered.mapIndexed { idx, (c, m) ->
            ChapterEntity(
                bookId = bookId,
                displayName = c.displayName,
                uri = c.uri.toString(),
                trackNumber = m.trackNumber,
                durationMs = m.durationMs,
                orderIndex = idx,
            )
        }
        chapterDao.upsertAll(chapterRows)

        return UpsertResult(bookId = bookId, wasInsert = wasInsert)
    }

    private fun bookKeyFor(folderUriStr: String): String =
        "book_" + Integer.toHexString(folderUriStr.hashCode())
}
