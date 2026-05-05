package com.nehagupta.audiobook.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "library_items",
    indices = [Index(value = ["sourceType", "sourceKey"], unique = true)]
)
data class LibraryItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo("sourceType") val sourceType: String,
    @ColumnInfo("sourceKey") val sourceKey: String,
    val title: String,
    val author: String?,
    @ColumnInfo("coverPath") val coverPath: String? = null,
    @ColumnInfo("coverOverrideUri") val coverOverrideUri: String? = null,
    @ColumnInfo("coverPaletteSeed") val coverPaletteSeed: Int = 0,
    @ColumnInfo("playbackSpeed") val playbackSpeed: Float = 1.0f,
    @ColumnInfo("addedAt") val addedAt: Long,
    @ColumnInfo("lastPlayedAt") val lastPlayedAt: Long? = null,
)
