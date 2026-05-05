package com.nehagupta.audiobook.library.metadata

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Extracts tag + embedded-art metadata from a single audio file URI using the
 * platform [MediaMetadataRetriever].
 *
 * Per CLAUDE.md, we deliberately use `android.media.MediaMetadataRetriever`
 * (not `androidx.media3.exoplayer.MetadataRetriever`) for embedded album art
 * at scan time: it is synchronous, returns a `ByteArray?` directly, and has a
 * smaller surface than the Media3 retriever (which is built around track
 * timelines and ListenableFuture bridging).
 *
 * Synchronous by design — the caller (Plan 04 scan orchestrator) is
 * responsible for dispatching extraction on `Dispatchers.IO`. Keeping this
 * class dispatcher-free lets the orchestrator parallelize across files.
 */
@Singleton
class MetadataExtractor @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /**
     * Returns a populated [AudioMetadata] for [uri]. On any extractor failure
     * (corrupt or unsupported file), returns a degraded record with all-null
     * tags and `durationMs = 0` rather than throwing — so a single bad file
     * cannot abort a whole-library scan.
     *
     * Always releases the underlying native [MediaMetadataRetriever] handle in
     * a `finally` block.
     */
    fun extract(uri: Uri): AudioMetadata {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            val title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
            val artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            val albumArtist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
            val album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
            val rawTrack = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
            // Tags often look like "3/12" — keep only the leading integer.
            val trackNumber = rawTrack?.substringBefore('/')?.trim()?.toIntOrNull()
            val rawDisc = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER)
            val discNumber = rawDisc?.substringBefore('/')?.trim()?.toIntOrNull()
            val durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val art = runCatching { mmr.embeddedPicture }.getOrNull()
            return AudioMetadata(
                title = title,
                artist = artist,
                albumArtist = albumArtist,
                album = album,
                trackNumber = trackNumber,
                discNumber = discNumber,
                durationMs = durationMs,
                embeddedArt = art,
            )
        } catch (t: Throwable) {
            // Corrupt / unsupported / unreadable: degrade gracefully so the
            // orchestrator can keep scanning the rest of the library.
            return AudioMetadata(
                title = null,
                artist = null,
                albumArtist = null,
                album = null,
                trackNumber = null,
                discNumber = null,
                durationMs = 0L,
                embeddedArt = null,
            )
        } finally {
            // Native handle MUST be released — leaking it starves the
            // platform's MediaExtractor pool on long scans.
            runCatching { mmr.release() }
        }
    }
}
