package com.nehagupta.audiobook.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.nehagupta.audiobook.data.entity.LibraryItemEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryItemDao {
    @Query("SELECT * FROM library_items WHERE id = :id")
    suspend fun getById(id: Long): LibraryItemEntity?

    @Query("SELECT * FROM library_items WHERE sourceType = :type AND sourceKey = :key LIMIT 1")
    suspend fun findBySource(type: String, key: String): LibraryItemEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(item: LibraryItemEntity): Long

    @Update
    suspend fun update(item: LibraryItemEntity)

    @Query("UPDATE library_items SET lastPlayedAt = :ts WHERE id = :id")
    suspend fun touchLastPlayed(id: Long, ts: Long)

    @Query("UPDATE library_items SET lastPlayedAt = NULL WHERE id = :id")
    suspend fun clearLastPlayed(id: Long)

    @Query("UPDATE library_items SET playbackSpeed = :speed WHERE id = :id")
    suspend fun setSpeed(id: Long, speed: Float)

    @Query("UPDATE library_items SET coverOverrideUri = :uri WHERE id = :id")
    suspend fun setCoverOverride(id: Long, uri: String?)

    /**
     * Move a LibraryItem row from one sourceKey to another (same sourceType). Used by
     * the post-scan rekey to follow chapter URI changes when the SAF root swaps. UPDATE
     * OR REPLACE so that if a row already exists at the new key (auto-created during the
     * scan), the conflicting row is dropped and ours wins, preserving the override.
     * Returns the number of rows affected (0 if no row at oldKey).
     */
    @Query(
        "UPDATE OR REPLACE library_items SET sourceKey = :newKey " +
            "WHERE sourceType = :sourceType AND sourceKey = :oldKey"
    )
    suspend fun updateSourceKey(sourceType: String, oldKey: String, newKey: String): Int

    @Query("SELECT * FROM library_items ORDER BY lastPlayedAt DESC, addedAt DESC")
    fun observeAll(): Flow<List<LibraryItemEntity>>
}
