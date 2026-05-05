package com.nehagupta.audiobook.playback

import java.util.concurrent.atomic.AtomicReference

/**
 * Process-singleton holder for the source context (folder-view or album-view) of whatever the
 * player currently has loaded. ProgressWriter consults this to stamp `lastSourceType` +
 * `lastSourceKey` on each progress row, so Phase 4's Continue Listening can group by source.
 *
 * Phase 3.1 reshape: dropped `bookId` (which keyed the old Progress PK). Per LIB-15, progress
 * is now keyed by the chapter file URI directly — sampled off the Player on each write.
 */
object CurrentBook {
    data class SourceContext(
        val sourceType: String,
        val sourceKey: String,
        val libraryItemId: Long,
        /**
         * True if this play call resumed from saved progress in continue-listening
         * (vs. starting fresh from chapter 0 / position 0). PlayerViewModel reads
         * this once on first connect to decide whether to surface the resume toast.
         */
        val resumedFromProgress: Boolean = false,
    )

    private val ref = AtomicReference<SourceContext?>(null)

    fun get(): SourceContext? = ref.get()

    fun set(context: SourceContext) {
        require(context.libraryItemId >= 0) { "libraryItemId must be non-negative" }
        require(context.sourceType.isNotBlank() && context.sourceKey.isNotBlank())
        ref.set(context)
    }

    fun clear() {
        ref.set(null)
    }
}
