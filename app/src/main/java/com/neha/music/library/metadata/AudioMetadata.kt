package com.neha.music.library.metadata

/**
 * Immutable record describing the metadata extracted from a single audio file.
 *
 * Fields are best-effort: any tag may be null when the underlying container has
 * no value for it. [durationMs] falls back to 0 when unknown. [embeddedArt] is
 * the raw bytes returned by `MediaMetadataRetriever.getEmbeddedPicture()` and
 * may be JPEG, PNG, or any other format the container holds — Coil decodes by
 * content, not file extension.
 *
 * Note: this is a `data class`, so the auto-generated [equals] / [hashCode]
 * compare [embeddedArt] by reference identity. Plan 04 does not rely on
 * structural equality of these instances; if a future caller does, switch to
 * a manual override that excludes [embeddedArt].
 */
data class AudioMetadata(
    val title: String?,
    val artist: String?,
    val album: String?,
    val trackNumber: Int?,
    val durationMs: Long,
    val embeddedArt: ByteArray?,
)
