package com.neha.music.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import com.neha.music.data.dao.BookDao
import com.neha.music.data.dao.ChapterDao
import com.neha.music.data.dao.ProgressDao
import com.neha.music.data.entity.BookEntity
import com.neha.music.data.entity.ChapterEntity
import com.neha.music.data.entity.ProgressEntity

@Database(
    entities = [BookEntity::class, ChapterEntity::class, ProgressEntity::class],
    version = 1,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun chapterDao(): ChapterDao
    abstract fun progressDao(): ProgressDao

    companion object {
        const val DB_NAME = "music.db"
    }
}
