package com.nehagupta.audiobook.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.nehagupta.audiobook.data.dao.ChapterDao
import com.nehagupta.audiobook.data.dao.FolderDao
import com.nehagupta.audiobook.data.dao.LibraryItemDao
import com.nehagupta.audiobook.data.dao.ProgressDao
import com.nehagupta.audiobook.data.entity.ChapterEntity
import com.nehagupta.audiobook.data.entity.FolderEntity
import com.nehagupta.audiobook.data.entity.LibraryItemEntity
import com.nehagupta.audiobook.data.entity.ProgressEntity

@Database(
    entities = [LibraryItemEntity::class, ChapterEntity::class, FolderEntity::class, ProgressEntity::class],
    version = 4,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun libraryItemDao(): LibraryItemDao
    abstract fun chapterDao(): ChapterDao
    abstract fun folderDao(): FolderDao
    abstract fun progressDao(): ProgressDao

    companion object {
        const val DB_NAME = "music.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN coverPath TEXT")
                db.execSQL("ALTER TABLE books ADD COLUMN coverPaletteSeed INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v2 → v3: chapter-centric reshape. CONTEXT.md sanctions a data wipe — no real users.
         * CREATE statements are byte-matched against `app/schemas/.../3.json` so
         * RoomOpenHelper.validate() succeeds at first connection on a fresh upgrade.
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS progress")
                db.execSQL("DROP TABLE IF EXISTS chapters")
                db.execSQL("DROP TABLE IF EXISTS books")

                db.execSQL("CREATE TABLE IF NOT EXISTS `library_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sourceType` TEXT NOT NULL, `sourceKey` TEXT NOT NULL, `title` TEXT NOT NULL, `author` TEXT, `coverPath` TEXT, `coverOverrideUri` TEXT, `coverPaletteSeed` INTEGER NOT NULL, `playbackSpeed` REAL NOT NULL, `addedAt` INTEGER NOT NULL, `lastPlayedAt` INTEGER)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_library_items_sourceType_sourceKey` ON `library_items` (`sourceType`, `sourceKey`)")

                db.execSQL("CREATE TABLE IF NOT EXISTS `chapters` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `uri` TEXT NOT NULL, `parentFolderUri` TEXT NOT NULL, `displayName` TEXT NOT NULL, `trackNumber` INTEGER, `discNumber` INTEGER, `album` TEXT, `albumArtist` TEXT, `artist` TEXT, `title` TEXT, `durationMs` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_chapters_uri` ON `chapters` (`uri`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_chapters_parentFolderUri` ON `chapters` (`parentFolderUri`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_chapters_albumArtist_album` ON `chapters` (`albumArtist`, `album`)")

                db.execSQL("CREATE TABLE IF NOT EXISTS `folders` (`folderUri` TEXT NOT NULL, `parentFolderUri` TEXT, `displayName` TEXT NOT NULL, `hasDirectAudio` INTEGER NOT NULL, PRIMARY KEY(`folderUri`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_folders_parentFolderUri` ON `folders` (`parentFolderUri`)")

                db.execSQL("CREATE TABLE IF NOT EXISTS `progress` (`chapterUri` TEXT NOT NULL, `positionMs` INTEGER NOT NULL, `lastSourceType` TEXT, `lastSourceKey` TEXT, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`chapterUri`))")
            }
        }

        /**
         * v3 → v4: add `sizeBytes` to chapters for cheap incremental-scan freshness checks.
         * Default 0 so existing rows still validate against the new entity definition; the
         * first scan after upgrade will overwrite them with real sizes.
         */
        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE chapters ADD COLUMN sizeBytes INTEGER NOT NULL DEFAULT 0")
            }
        }
    }
}
