package com.neha.music.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.neha.music.data.entity.BookEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Query("SELECT * FROM books ORDER BY lastPlayedAt DESC, addedAt DESC")
    fun observeAll(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun getById(id: Long): BookEntity?

    @Query("SELECT * FROM books WHERE folderUri = :folderUri")
    suspend fun getByFolderUri(folderUri: String): BookEntity?

    @Query("SELECT * FROM books WHERE lastPlayedAt IS NOT NULL ORDER BY lastPlayedAt DESC LIMIT 1")
    suspend fun getMostRecentlyPlayed(): BookEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(book: BookEntity): Long

    @Update
    suspend fun update(book: BookEntity)

    @Query("UPDATE books SET lastPlayedAt = :ts WHERE id = :id")
    suspend fun touchLastPlayed(id: Long, ts: Long)

    @Query("UPDATE books SET playbackSpeed = :speed WHERE id = :id")
    suspend fun setSpeed(id: Long, speed: Float)

    @Query("UPDATE books SET coverOverrideUri = :uri WHERE id = :id")
    suspend fun setCoverOverride(id: Long, uri: String?)
}
