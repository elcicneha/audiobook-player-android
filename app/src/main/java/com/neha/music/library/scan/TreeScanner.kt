package com.neha.music.library.scan

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/**
 * Walks a SAF tree URI one level deep, treating each top-level child as a candidate book:
 * a directory becomes a multi-chapter book; an audio file becomes a single-file book.
 *
 * Uses [DocumentsContract.query] directly (NOT [androidx.documentfile.provider.DocumentFile.listFiles])
 * because the latter performs two IPC hops per call and is 25-50x slower for tree enumeration
 * (CLAUDE.md). Subdirectories of folder books are NOT recursed in MVP.
 */
@Singleton
class TreeScanner @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    fun scan(rootTreeUri: Uri): Flow<ScanProgress> = flow {
        val rootDocId = DocumentsContract.getTreeDocumentId(rootTreeUri)
        val rootChildrenUri =
            DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, rootDocId)

        // PASS 1: Count candidate books (directories OR audio files at root).
        val candidateBookCount = countCandidates(rootChildrenUri)
        emit(ScanProgress.Started(candidateBookCount))

        // PASS 2: Enumerate root children and emit BookFound for each non-empty candidate.
        var emittedIndex = 0
        context.contentResolver.query(
            rootChildrenUri,
            PROJECTION,
            null,
            null,
            null,
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)

            while (cursor.moveToNext()) {
                val childDocId = cursor.getString(idCol) ?: continue
                val displayName = cursor.getString(nameCol) ?: continue
                val mimeType = cursor.getString(mimeCol) ?: ""
                val sizeBytes = if (cursor.isNull(sizeCol)) -1L else cursor.getLong(sizeCol)
                val childUri =
                    DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, childDocId)

                val book: ScannedBook? = when {
                    mimeType == DocumentsContract.Document.MIME_TYPE_DIR -> {
                        val chapters = enumerateFolderChapters(rootTreeUri, childDocId)
                        if (chapters.isEmpty()) null
                        else ScannedBook(
                            folderUri = childUri,
                            displayName = displayName,
                            isSingleFile = false,
                            chapters = chapters,
                        )
                    }
                    isAudioFile(displayName, mimeType) -> {
                        ScannedBook(
                            folderUri = childUri,
                            displayName = stripExtension(displayName),
                            isSingleFile = true,
                            chapters = listOf(
                                ScannedChapter(
                                    uri = childUri,
                                    displayName = displayName,
                                    mimeType = mimeType,
                                    sizeBytes = sizeBytes,
                                ),
                            ),
                        )
                    }
                    else -> null
                }

                if (book != null) {
                    emittedIndex++
                    emit(ScanProgress.BookFound(book, emittedIndex, candidateBookCount))
                }
            }
        }

        emit(ScanProgress.Completed(emittedIndex))
    }.flowOn(Dispatchers.IO)

    private fun countCandidates(childrenUri: Uri): Int {
        var count = 0
        context.contentResolver.query(
            childrenUri,
            PROJECTION,
            null,
            null,
            null,
        )?.use { cursor ->
            val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameCol) ?: continue
                val mime = cursor.getString(mimeCol) ?: ""
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR || isAudioFile(name, mime)) {
                    count++
                }
            }
        }
        return count
    }

    private fun enumerateFolderChapters(
        rootTreeUri: Uri,
        folderDocId: String,
    ): List<ScannedChapter> {
        val childrenUri =
            DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, folderDocId)
        val out = ArrayList<ScannedChapter>()
        context.contentResolver.query(
            childrenUri,
            PROJECTION,
            null,
            null,
            null,
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)
            while (cursor.moveToNext()) {
                val docId = cursor.getString(idCol) ?: continue
                val name = cursor.getString(nameCol) ?: continue
                val mime = cursor.getString(mimeCol) ?: ""
                if (!isAudioFile(name, mime)) continue
                val size = if (cursor.isNull(sizeCol)) -1L else cursor.getLong(sizeCol)
                val uri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, docId)
                out.add(
                    ScannedChapter(
                        uri = uri,
                        displayName = name,
                        mimeType = mime,
                        sizeBytes = size,
                    ),
                )
            }
        }
        // LIB-05 fallback: natural-filename order. Plan 04 may re-sort by track tag once
        // metadata extraction lands.
        out.sortWith(compareBy(NaturalOrderComparator) { it.displayName })
        return out
    }

    private fun isAudioFile(displayName: String, mimeType: String): Boolean {
        if (mimeType.startsWith("audio/")) return true
        val lower = displayName.lowercase()
        return lower.endsWith(".mp3") || lower.endsWith(".m4a") || lower.endsWith(".m4b")
    }

    private fun stripExtension(name: String): String =
        name.substringBeforeLast('.', name)

    private companion object {
        val PROJECTION = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
        )
    }
}
