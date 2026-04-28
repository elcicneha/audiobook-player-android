package com.neha.music.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "books",
    indices = [Index(value = ["folderUri"], unique = true)]
)
data class BookEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val author: String?,
    @ColumnInfo(name = "folderUri") val folderUri: String,
    @ColumnInfo(name = "coverUri") val coverUri: String?,
    @ColumnInfo(name = "coverOverrideUri") val coverOverrideUri: String?,
    @ColumnInfo(name = "coverPath") val coverPath: String? = null,
    @ColumnInfo(name = "coverPaletteSeed") val coverPaletteSeed: Int = 0,
    @ColumnInfo(name = "playbackSpeed") val playbackSpeed: Float = 1.0f,
    @ColumnInfo(name = "addedAt") val addedAt: Long,
    @ColumnInfo(name = "lastPlayedAt") val lastPlayedAt: Long? = null
)
