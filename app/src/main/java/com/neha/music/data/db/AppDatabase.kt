package com.neha.music.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.neha.music.data.dao.BookDao
import com.neha.music.data.dao.ChapterDao
import com.neha.music.data.dao.ProgressDao
import com.neha.music.data.entity.BookEntity
import com.neha.music.data.entity.ChapterEntity
import com.neha.music.data.entity.ProgressEntity

@Database(
    entities = [BookEntity::class, ChapterEntity::class, ProgressEntity::class],
    version = 2,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun chapterDao(): ChapterDao
    abstract fun progressDao(): ProgressDao

    companion object {
        const val DB_NAME = "music.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN coverPath TEXT")
                db.execSQL("ALTER TABLE books ADD COLUMN coverPaletteSeed INTEGER NOT NULL DEFAULT 0")
            }
        }
    }
}
