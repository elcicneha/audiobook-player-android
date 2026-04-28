package com.neha.music.playback

import java.util.concurrent.atomic.AtomicLong

/**
 * Process-singleton holder for the bookId of whatever the player currently has loaded.
 *
 * Why this exists: ExoPlayer's MediaItems carry their own ids (the file URI), but our
 * progress write is keyed by the audiobook's database row, not by file. The Phase 4/5
 * code that loads a book into the player will call `CurrentBook.set(bookId)`. The smoke
 * harness in 02-04 will do the same for ad-hoc test files (using a sentinel id).
 *
 * Implemented as an `object` rather than a Hilt @Singleton because it must be readable
 * from the PlaybackService AND any caller; making it injection-free keeps wiring trivial.
 * Uses `AtomicLong` so reads in the Player.Listener and writes from the controller side
 * never race.
 */
object CurrentBook {
    private const val NONE: Long = -1L
    private val ref = AtomicLong(NONE)

    /** Returns null if no book is loaded. */
    fun get(): Long? = ref.get().takeIf { it != NONE }

    fun set(bookId: Long) {
        require(bookId >= 0) { "bookId must be non-negative, was $bookId" }
        ref.set(bookId)
    }

    fun clear() {
        ref.set(NONE)
    }
}
