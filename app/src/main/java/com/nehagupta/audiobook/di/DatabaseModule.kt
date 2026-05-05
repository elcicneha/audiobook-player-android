package com.nehagupta.audiobook.di

import android.content.Context
import androidx.room.Room
import com.nehagupta.audiobook.data.dao.ChapterDao
import com.nehagupta.audiobook.data.dao.FolderDao
import com.nehagupta.audiobook.data.dao.LibraryItemDao
import com.nehagupta.audiobook.data.dao.ProgressDao
import com.nehagupta.audiobook.data.db.AppDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.DB_NAME)
            .addMigrations(
                AppDatabase.MIGRATION_1_2,
                AppDatabase.MIGRATION_2_3,
                AppDatabase.MIGRATION_3_4,
            )
            .build()

    @Provides
    fun provideLibraryItemDao(db: AppDatabase): LibraryItemDao = db.libraryItemDao()

    @Provides
    fun provideChapterDao(db: AppDatabase): ChapterDao = db.chapterDao()

    @Provides
    fun provideFolderDao(db: AppDatabase): FolderDao = db.folderDao()

    @Provides
    fun provideProgressDao(db: AppDatabase): ProgressDao = db.progressDao()
}
