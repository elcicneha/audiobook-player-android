package com.neha.music.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey

@Entity(
    tableName = "progress",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class ProgressEntity(
    @PrimaryKey @ColumnInfo(name = "bookId") val bookId: Long,
    @ColumnInfo(name = "fileIndex") val fileIndex: Int,
    @ColumnInfo(name = "positionMs") val positionMs: Long,
    @ColumnInfo(name = "updatedAt") val updatedAt: Long
)
