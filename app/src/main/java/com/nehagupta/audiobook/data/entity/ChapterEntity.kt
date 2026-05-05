package com.nehagupta.audiobook.data.entity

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
    /**
     * SAF-reported file size from `DocumentsContract.Document.COLUMN_SIZE`. Used by the
     * incremental scan path to skip metadata extraction when a previously-known chapter's
     * size hasn't changed (cheapest reliable freshness signal short of a content hash).
     * Defaults to 0 for rows written by older code paths; first scan after upgrade will
     * still re-extract those.
     */
    @ColumnInfo("sizeBytes", defaultValue = "0") val sizeBytes: Long = 0L,
)
