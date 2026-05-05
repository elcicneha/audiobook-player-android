package com.nehagupta.audiobook.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "progress")
data class ProgressEntity(
    @PrimaryKey @ColumnInfo("chapterUri") val chapterUri: String,
    @ColumnInfo("positionMs") val positionMs: Long,
    @ColumnInfo("lastSourceType") val lastSourceType: String?,
    @ColumnInfo("lastSourceKey") val lastSourceKey: String?,
    @ColumnInfo("updatedAt") val updatedAt: Long,
)
