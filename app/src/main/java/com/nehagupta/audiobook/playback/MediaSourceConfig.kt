package com.nehagupta.audiobook.playback

import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor

/**
 * MediaSource configuration for VBR-accurate seeking.
 *
 * PLY-12 requires VBR mp3 seeks within 1s of the target. Default ExoPlayer behavior
 * estimates VBR seek positions from average bitrate — accurate to within ~10s on long
 * files. Enabling INDEX_SEEKING makes ExoPlayer build a per-frame index on first read,
 * giving sample-accurate seeks at the cost of one full-file scan on first open.
 *
 * DISABLE_ID3_METADATA: Media3's MetadataRetriever path handles ID3 separately. The
 * extractor's redundant pass adds startup latency for no benefit in our pipeline.
 */
object MediaSourceConfig {

    /**
     * Builds the ExoPlayer ExtractorsFactory used in Phase 2's PlaybackService.
     * Returns a fresh instance each call; ExoPlayer holds its own reference.
     *
     * Phase 2 wiring:
     * `ExoPlayer.Builder(context)
     *     .setMediaSourceFactory(DefaultMediaSourceFactory(context, MediaSourceConfig.buildExtractorsFactory()))
     *     .build()`
     */
    fun buildExtractorsFactory(): DefaultExtractorsFactory =
        DefaultExtractorsFactory()
            .setMp3ExtractorFlags(
                Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING or
                    Mp3Extractor.FLAG_DISABLE_ID3_METADATA
            )
}
