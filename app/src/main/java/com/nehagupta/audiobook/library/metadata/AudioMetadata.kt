package com.nehagupta.audiobook.library.metadata

/**
 * Immutable record describing the metadata extracted from a single audio file.
 * All fields are best-effort: any tag may be null when missing.
 */
data class AudioMetadata(
    val title: String?,
    val artist: String?,
    val albumArtist: String?,
    val album: String?,
    val trackNumber: Int?,
    val discNumber: Int?,
    val durationMs: Long,
    val embeddedArt: ByteArray?,
)
