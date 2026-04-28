package com.neha.music.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "chapters",
    indices = [
        Index(value = ["uri"], unique = true),
        Index(value = ["parentFolderUri"]),
        Index(value = ["albumArtist", "album"]),
    ]
)
data class ChapterEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo("uri") val uri: String,
    @ColumnInfo("parentFolderUri") val parentFolderUri: String,
    @ColumnInfo("displayName") val displayName: String,
    @ColumnInfo("trackNumber") val trackNumber: Int?,
    @ColumnInfo("discNumber") val discNumber: Int?,
    @ColumnInfo("album") val album: String?,
    @ColumnInfo("albumArtist") val albumArtist: String?,
    @ColumnInfo("artist") val artist: String?,
    @ColumnInfo("title") val title: String?,
    @ColumnInfo("durationMs") val durationMs: Long,
)
