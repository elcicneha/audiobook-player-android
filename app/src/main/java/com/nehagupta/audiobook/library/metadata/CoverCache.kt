package com.nehagupta.audiobook.library.metadata

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Stable, filesystem-safe cache key for the embedded art of a chapter. */
fun coverKeyForChapter(chapterUri: String): String =
    "ch_" + Integer.toHexString(chapterUri.hashCode())

/** Stable cache key for a folder's sidecar cover image (cover.jpg / folder.png / etc). */
fun coverKeyForFolder(folderUri: String): String =
    "fld_" + Integer.toHexString(folderUri.hashCode())

/**
 * Filesystem-backed store for embedded cover art bytes extracted by
 * [MetadataExtractor]. Covers live under `cacheDir/covers/<bookKey>.jpg` so
 * the OS can evict them when storage is tight — they are always re-derivable
 * from the source audio file.
 *
 * Hilt-injectable as `@Singleton` via constructor injection only; no module
 * provider is required. The caller (Plan 04) supplies a stable `bookKey`
 * (typically a hash of the book's folder URI) so the cache can be agnostic
 * about how books are identified.
 */
@Singleton
class CoverCache @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val coversDir: File = File(context.cacheDir, "covers").apply {
        if (!exists()) mkdirs()
    }

    /** Path-only lookup, no I/O. The file may or may not exist. */
    fun pathFor(bookKey: String): String =
        File(coversDir, "$bookKey.jpg").absolutePath

    /**
     * Writes [bytes] to `cacheDir/covers/[bookKey].jpg` and returns the
     * absolute file path. Same key always maps to the same path
     * (overwrite-safe). The `.jpg` extension is cosmetic — Coil decodes by
     * content, not extension, so PNG / WebP bytes are loaded correctly too.
     *
     * Uses a `<name>.jpg.tmp` staging file + `renameTo(...)` to make the
     * write atomic from the consumer's perspective: a partially-written
     * cover never appears at the final path.
     */
    fun writeCover(bookKey: String, bytes: ByteArray): String {
        if (!coversDir.exists()) coversDir.mkdirs()
        val target = File(coversDir, "$bookKey.jpg")
        val tmp = File(coversDir, "$bookKey.jpg.tmp")
        tmp.writeBytes(bytes)
        // If a stale target exists, renameTo can fail on some filesystems.
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            // Fallback: copy + delete. Keeps the cover available even when
            // the rename path is blocked (e.g. cross-device on emulated FS).
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        return target.absolutePath
    }

    /** Returns true if a cover existed and was deleted. */
    fun delete(bookKey: String): Boolean =
        File(coversDir, "$bookKey.jpg").delete()

    /** Wipes the entire covers directory. Used after MIGRATION_2_3 to drop orphaned cover files. */
    fun clearAll() {
        coversDir.listFiles()?.forEach { it.delete() }
    }
}
