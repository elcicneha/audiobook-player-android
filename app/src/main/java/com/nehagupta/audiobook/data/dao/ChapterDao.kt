package com.nehagupta.audiobook.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.nehagupta.audiobook.data.entity.ChapterEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ChapterDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(chapters: List<ChapterEntity>)

    @Query("DELETE FROM chapters")
    suspend fun deleteAll()

    /** Returns the (uri, sizeBytes, displayName, parentFolderUri) tuple for every row. */
    @Query("SELECT uri, sizeBytes, displayName, parentFolderUri FROM chapters")
    suspend fun listAllSignatures(): List<ChapterSignature>

    /** Bulk delete by URI. Used by the incremental scan to prune orphans. */
    @Query("DELETE FROM chapters WHERE uri IN (:uris)")
    suspend fun deleteByUris(uris: List<String>)

    @Query("SELECT * FROM chapters WHERE uri = :uri LIMIT 1")
    suspend fun getByUri(uri: String): ChapterEntity?

    @Query("SELECT * FROM chapters WHERE parentFolderUri = :parent")
    fun observeDirectChapters(parent: String): Flow<List<ChapterEntity>>

    @Query("SELECT * FROM chapters WHERE parentFolderUri = :parent")
    suspend fun listDirectChapters(parent: String): List<ChapterEntity>

    /**
     * Direct chapters of the SAF root folder. Used by the top of the folders view so
     * standalone audio files sitting loose at the root surface as chapter rows even
     * after observeChildrenOfRoot drops the root folder itself.
     */
    @Query(
        """
        SELECT c.* FROM chapters c
        JOIN folders root ON root.folderUri = c.parentFolderUri
        WHERE root.parentFolderUri IS NULL
        """
    )
    fun observeRootDirectChapters(): Flow<List<ChapterEntity>>

    @Query(
        """
        SELECT
          COALESCE(NULLIF(c.albumArtist, ''), NULLIF(c.artist, ''), 'Unknown') AS albumArtist,
          COALESCE(NULLIF(c.album, ''), f.displayName)                         AS album,
          COUNT(*)                                                             AS chapterCount,
          SUM(c.durationMs)                                                    AS totalDurationMs,
          MIN(c.uri)                                                           AS coverChapterUri
        FROM chapters c
        LEFT JOIN folders f ON f.folderUri = c.parentFolderUri
        WHERE COALESCE(NULLIF(c.album, ''), f.displayName) IS NOT NULL
        GROUP BY COALESCE(NULLIF(c.albumArtist, ''), NULLIF(c.artist, ''), 'Unknown'),
                 COALESCE(NULLIF(c.album, ''), f.displayName)
        ORDER BY album COLLATE NOCASE, albumArtist COLLATE NOCASE
        """
    )
    fun observeAlbums(): Flow<List<AlbumRow>>

    @Query(
        """
        SELECT c.* FROM chapters c
        LEFT JOIN folders f ON f.folderUri = c.parentFolderUri
        WHERE COALESCE(NULLIF(c.album, ''), f.displayName) = :album
          AND COALESCE(NULLIF(c.albumArtist, ''), NULLIF(c.artist, ''), 'Unknown') = :albumArtist
        """
    )
    suspend fun listAlbumChapters(albumArtist: String, album: String): List<ChapterEntity>

    @Query("SELECT DISTINCT parentFolderUri FROM chapters WHERE parentFolderUri IS NOT NULL")
    suspend fun distinctParentFolderUris(): List<String>
}

data class ChapterSignature(
    val uri: String,
    val sizeBytes: Long,
    val displayName: String,
    val parentFolderUri: String,
)

data class AlbumRow(
    val albumArtist: String,
    val album: String,
    val chapterCount: Int,
    val totalDurationMs: Long,
    val coverChapterUri: String,
)
