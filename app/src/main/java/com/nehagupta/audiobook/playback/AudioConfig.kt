package com.nehagupta.audiobook.playback

import androidx.media3.common.AudioAttributes
import androidx.media3.common.C

/**
 * Audio configuration for spoken-word audiobook playback.
 *
 * SYS-04 requires: on transient audio focus loss (e.g., navigation prompt, notification),
 * we PAUSE rather than DUCK. AudioAttributes with CONTENT_TYPE_SPEECH triggers this
 * behavior in ExoPlayer's built-in audio focus handler when handleAudioFocus = true.
 *
 * USAGE_MEDIA puts us on the media stream (not assistant/notification), which is what
 * the user expects from a "music" app and what lock-screen / Bluetooth controls target.
 */
object AudioConfig {

    /**
     * AudioAttributes used for the ExoPlayer instance. Phase 2 calls
     * `exoPlayer.setAudioAttributes(AudioConfig.SPOKEN_WORD, /* handleAudioFocus = */ true)`.
     */
    val SPOKEN_WORD: AudioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
        .build()

    /**
     * ExoPlayer should pause when wired headphones are unplugged or BT disconnects.
     * Phase 2 passes this to `exoPlayer.setHandleAudioBecomingNoisy(true)`.
     */
    const val HANDLE_AUDIO_BECOMING_NOISY: Boolean = true
}
