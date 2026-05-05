package com.nehagupta.audiobook.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "folders",
    indices = [Index(value = ["parentFolderUri"])]
)
data class FolderEntity(
    @PrimaryKey @ColumnInfo("folderUri") val folderUri: String,
    @ColumnInfo("parentFolderUri") val parentFolderUri: String?,
    @ColumnInfo("displayName") val displayName: String,
    @ColumnInfo("hasDirectAudio") val hasDirectAudio: Boolean,
)
