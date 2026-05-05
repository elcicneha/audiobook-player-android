package com.nehagupta.audiobook.ui.screens.player

/**
 * Formats a chapter-scoped position as `m:ss` when under 1h, `h:mm:ss` otherwise. Used
 * for the elapsed/remaining labels under the player scrubber. Values are clamped at 0.
 *
 * Per UI-SPEC § Time-string format policy: choose format per-chapter, not per-book.
 */
internal fun formatChapterTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/**
 * Formats whole-book remaining time as the inline label under the scrubber. Returns
 * "Hh Mm left in book" when >= 1h, "Mm left in book" when 1m..59m, and the literal
 * "Less than a minute left in book" when < 1m (including 0).
 *
 * Per UI-SPEC § Copywriting Contract.
 */
internal fun formatBookRemaining(ms: Long): String {
    val totalMin = (ms / 60_000L).coerceAtLeast(0L)
    if (totalMin == 0L) return "Less than a minute left in book"
    val h = totalMin / 60L
    val m = totalMin % 60L
    return if (h > 0) "%dh %dm left in book".format(h, m) else "%dm left in book".format(m)
}

/**
 * Short whole-book-remaining label for the player scrubber row, where space is tight
 * and the "in book" suffix would crowd the elapsed/remaining columns. Returns
 * "Hh Mm left", "Mm left", or "<1m left".
 */
internal fun formatBookRemainingShort(ms: Long): String {
    val totalMin = (ms / 60_000L).coerceAtLeast(0L)
    if (totalMin == 0L) return "<1m left"
    val h = totalMin / 60L
    val m = totalMin % 60L
    return if (h > 0) "%dh %dm left".format(h, m) else "%dm left".format(m)
}

/**
 * Formats a playback speed multiplier for display. Uses the multiplication sign U+00D7
 * (`×`), NOT ASCII `x`. Trailing zeros are trimmed past one decimal place — `1.0×` stays,
 * `1.25×` stays, `1.50×` becomes `1.5×`.
 *
 * Per UI-SPEC § Time-string format policy.
 */
internal fun formatSpeed(speed: Float): String {
    // Two-decimal then trim a trailing zero; keep at least one decimal digit.
    val raw = "%.2f".format(speed)            // e.g. "1.00", "1.25", "0.50"
    val trimmed = if (raw.endsWith("0") && !raw.endsWith(".00")) raw.dropLast(1) else raw
    val final = if (trimmed.endsWith(".00")) trimmed.dropLast(1) else trimmed   // "1.00" -> "1.0"
    return "$final×"
}
