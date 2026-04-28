package com.neha.music.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.neha.music.data.entity.ProgressEntity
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
}
