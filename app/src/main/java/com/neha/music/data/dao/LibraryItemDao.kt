package com.neha.music.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.neha.music.data.entity.LibraryItemEntity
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

    @Query("SELECT * FROM library_items ORDER BY lastPlayedAt DESC, addedAt DESC")
    fun observeAll(): Flow<List<LibraryItemEntity>>
}
