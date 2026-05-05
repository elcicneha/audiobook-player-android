package com.nehagupta.audiobook.ui.util

private val AUDIO_EXTENSIONS = setOf(
    "mp3", "m4a", "m4b", "m4p", "mp4", "flac", "ogg", "oga",
    "opus", "wav", "aac", "wma", "alac", "aif", "aiff",
)

/**
 * Strip a trailing audio file extension for display. No-op when the trailing
 * token isn't one of [AUDIO_EXTENSIONS], so album/folder titles that happen to
 * contain dots (e.g. "Vol. 1") are preserved.
 */
fun String.stripAudioExtension(): String {
    val dot = lastIndexOf('.')
    if (dot <= 0 || dot == length - 1) return this
    val ext = substring(dot + 1).lowercase()
    return if (ext in AUDIO_EXTENSIONS) substring(0, dot).trimEnd() else this
}
