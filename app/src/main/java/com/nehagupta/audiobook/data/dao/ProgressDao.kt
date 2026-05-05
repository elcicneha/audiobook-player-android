package com.nehagupta.audiobook.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.nehagupta.audiobook.data.entity.ProgressEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ProgressDao {
    @Query("SELECT * FROM progress WHERE chapterUri = :uri")
    suspend fun get(uri: String): ProgressEntity?

    @Query("SELECT * FROM progress WHERE chapterUri = :uri")
    fun observe(uri: String): Flow<ProgressEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(progress: ProgressEntity)

    @Query("DELETE FROM progress WHERE chapterUri = :uri")
    suspend fun delete(uri: String)

    /**
     * Returns the most-recently-updated progress row for the given chapter URIs,
     * or null if none of them have a progress row. Used by Continue Listening
     * (LibraryRepository.observeRecentPlayed) and DetailScreen resume-target derivation.
     */
    @Query(
        "SELECT * FROM progress " +
            "WHERE chapterUri IN (:uris) " +
            "ORDER BY updatedAt DESC " +
            "LIMIT 1"
    )
    suspend fun findMostRecentForChapters(uris: List<String>): ProgressEntity?

    /**
     * Batch fetch — returns every progress row whose chapterUri is in [uris].
     * Used by DetailScreen to compute the played-chapter set in a single round-trip.
     */
    @Query("SELECT * FROM progress WHERE chapterUri IN (:uris)")
    suspend fun listForChapters(uris: List<String>): List<ProgressEntity>
}
