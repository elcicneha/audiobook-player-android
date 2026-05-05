package com.nehagupta.audiobook.library.scan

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
 * Walks a SAF tree URI recursively (max depth 8) and emits per-chapter / per-folder events.
 *
 * Hard rules (per CONTEXT and RESEARCH):
 * - DocumentsContract.query only — never DocumentFile.listFiles (25-50x IPC overhead).
 * - parentFolderUri for any chapter is built ONCE per folder enumeration via
 *   buildDocumentUriUsingTree(rootTreeUri, folderDocId) and reused for every child of that
 *   folder. Guarantees string equality across siblings (Pitfall 2).
 * - Cycle protection: HashSet<String> of visited folderDocIds.
 * - Symlink/loop defense: hard cap at MAX_DEPTH = 8 levels.
 */
@Singleton
class TreeScanner @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun scan(rootTreeUri: Uri): Flow<ScanProgress> = flow {
        emit(ScanProgress.Started)
        val rootDocId = DocumentsContract.getTreeDocumentId(rootTreeUri)
        val visited = HashSet<String>()
        var foundChapters = 0
        var foundFolders = 0

        data class Frame(val docId: String, val parentUri: Uri?, val displayName: String, val depth: Int)
        val stack = ArrayDeque<Frame>()
        stack.addLast(Frame(rootDocId, null, "(root)", 0))

        while (stack.isNotEmpty()) {
            val frame = stack.removeLast()
            if (frame.depth > MAX_DEPTH) continue
            if (!visited.add(frame.docId)) continue

            val folderUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, frame.docId)
            foundFolders++
            emit(
                ScanProgress.FolderFound(
                    ScannedFolder(
                        folderUri = folderUri,
                        parentFolderUri = frame.parentUri,
                        displayName = frame.displayName,
                    )
                )
            )

            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, frame.docId)
            val subfolders = ArrayList<Frame>()
            var bestSidecar: Pair<Int, Uri>? = null
            context.contentResolver.query(childrenUri, PROJECTION, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)
                while (cursor.moveToNext()) {
                    val childDocId = cursor.getString(idCol) ?: continue
                    val name = cursor.getString(nameCol) ?: continue
                    val mime = cursor.getString(mimeCol) ?: ""
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        subfolders += Frame(childDocId, folderUri, name, frame.depth + 1)
                    } else if (isAudioFile(name, mime)) {
                        val size = if (cursor.isNull(sizeCol)) -1L else cursor.getLong(sizeCol)
                        val chapterUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, childDocId)
                        foundChapters++
                        emit(
                            ScanProgress.ChapterFound(
                                chapter = ScannedChapter(
                                    uri = chapterUri,
                                    parentFolderUri = folderUri,
                                    displayName = name,
                                    mimeType = mime,
                                    sizeBytes = size,
                                ),
                                totalSoFar = foundChapters,
                            )
                        )
                    } else {
                        val priority = sidecarPriority(name, mime)
                        if (priority > 0) {
                            val current = bestSidecar
                            if (current == null || priority < current.first) {
                                val sidecarUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, childDocId)
                                bestSidecar = priority to sidecarUri
                            }
                        }
                    }
                }
            }
            bestSidecar?.let { (_, uri) ->
                emit(ScanProgress.FolderCoverFound(folderUri = folderUri, sidecarUri = uri))
            }
            for (i in subfolders.indices.reversed()) stack.addLast(subfolders[i])
        }

        emit(ScanProgress.Completed(chaptersFound = foundChapters, foldersFound = foundFolders))
    }.flowOn(Dispatchers.IO)

    private fun isAudioFile(name: String, mime: String): Boolean {
        if (mime.startsWith("audio/")) return true
        val l = name.lowercase()
        return l.endsWith(".mp3") || l.endsWith(".m4a") || l.endsWith(".m4b")
    }

    /**
     * Returns 1..N (lower = better) when [name] looks like a folder cover sidecar; 0 otherwise.
     * Convention: cover.jpg / folder.jpg / albumart.jpg / poster.jpg / front.jpg (also .jpeg .png .webp).
     */
    private fun sidecarPriority(name: String, mime: String): Int {
        val l = name.lowercase()
        val isImage = mime.startsWith("image/") ||
            l.endsWith(".jpg") || l.endsWith(".jpeg") || l.endsWith(".png") || l.endsWith(".webp")
        if (!isImage) return 0
        val base = l.substringBeforeLast('.')
        return when (base) {
            "cover" -> 1
            "folder" -> 2
            "albumart" -> 3
            "album" -> 4
            "poster" -> 5
            "front" -> 6
            else -> 0
        }
    }

    private companion object {
        const val MAX_DEPTH = 8
        val PROJECTION = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
        )
    }
}
