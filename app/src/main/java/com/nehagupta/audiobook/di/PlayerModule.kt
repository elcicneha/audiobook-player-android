package com.nehagupta.audiobook.di

import android.content.Context
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.nehagupta.audiobook.playback.AudioConfig
import com.nehagupta.audiobook.playback.MediaSourceConfig
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Provides the singleton ExoPlayer instance used by [com.nehagupta.audiobook.playback.PlaybackService].
 *
 * Wires the Phase 1 audio configuration:
 *  - [AudioConfig.SPOKEN_WORD] AudioAttributes (USAGE_MEDIA + AUDIO_CONTENT_TYPE_SPEECH).
 *    Together with `handleAudioFocus = true`, this satisfies SYS-04 — transient audio
 *    focus loss (e.g., navigation prompt, phone call) results in PAUSE rather than DUCK
 *    because the platform's focus handler treats SPEECH content specially.
 *  - [AudioConfig.HANDLE_AUDIO_BECOMING_NOISY] — pause when wired headphones unplug or
 *    BT disconnects.
 *  - [MediaSourceConfig.buildExtractorsFactory] — VBR-friendly mp3 extractor with
 *    INDEX_SEEKING enabled (PLY-12: VBR seeks accurate to within 1s).
 */
@Module
@InstallIn(SingletonComponent::class)
object PlayerModule {

    @Provides
    @Singleton
    fun provideExoPlayer(
        @ApplicationContext context: Context
    ): ExoPlayer = ExoPlayer.Builder(context)
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(context, MediaSourceConfig.buildExtractorsFactory())
        )
        .setAudioAttributes(AudioConfig.SPOKEN_WORD, /* handleAudioFocus = */ true)
        .setHandleAudioBecomingNoisy(AudioConfig.HANDLE_AUDIO_BECOMING_NOISY)
        .build()
}
