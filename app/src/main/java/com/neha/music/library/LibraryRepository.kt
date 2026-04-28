package com.neha.music.library

import com.neha.music.data.dao.ChapterDao
import com.neha.music.library.metadata.CoverCache
import javax.inject.Inject
import javax.inject.Singleton

// STUB — rewritten in plan 03.1-03. Phase 3.1 schema reshape (BookEntity → LibraryItemEntity)
// removed BookDao + the old ProgressEntity ctor shape. This file exists so KSP can emit
// AppDatabase/3.json before Hilt complains. Real surface lands in plan 03.1-03.
@Singleton
class LibraryRepository @Inject constructor(
    private val chapterDao: ChapterDao,
    private val coverCache: CoverCache,
) {
    suspend fun upsertScannedBook(scanned: Any, chapterMetadata: Any): Any =
        error("rewritten in plan 03.1-03")
}
