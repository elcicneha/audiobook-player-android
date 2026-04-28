package com.neha.music.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.neha.music.data.entity.FolderEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FolderDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(folders: List<FolderEntity>)

    @Query("DELETE FROM folders")
    suspend fun deleteAll()

    @Query("SELECT folderUri FROM folders")
    suspend fun listAllUris(): List<String>

    @Query("DELETE FROM folders WHERE folderUri IN (:uris)")
    suspend fun deleteByUris(uris: List<String>)

    @Query("SELECT * FROM folders WHERE parentFolderUri IS :parent ORDER BY displayName COLLATE NOCASE")
    fun observeChildFolders(parent: String?): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders WHERE parentFolderUri IS :parent ORDER BY displayName COLLATE NOCASE")
    suspend fun listChildFolders(parent: String?): List<FolderEntity>

    @Query("SELECT * FROM folders WHERE folderUri = :uri LIMIT 1")
    suspend fun getByUri(uri: String): FolderEntity?

    @Query("UPDATE folders SET hasDirectAudio = :v WHERE folderUri = :uri")
    suspend fun setHasDirectAudio(uri: String, v: Boolean)

    @Query("UPDATE folders SET hasDirectAudio = 1 WHERE folderUri IN (:uris)")
    suspend fun markFoldersWithDirectAudio(uris: List<String>)
}
