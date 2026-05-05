package com.nehagupta.audiobook.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Color
import com.nehagupta.audiobook.R

/**
 * Registry of bundled fallback cover backgrounds. Each entry pairs a drawable with
 * the on-cover text color (used for the title/author overlay on the player hero
 * and the centered-letter overlay on medium surfaces).
 *
 * To add a palette: drop `cover_bg_NN.webp` into `res/drawable-nodpi/`, append an
 * entry below. Order is stable — the seed→index mapping uses list position, so do
 * not reorder existing entries (that would re-shuffle every existing book's cover).
 */
internal object GeneratedCovers {
    data class Palette(
        @param:DrawableRes val drawable: Int,
        val textColor: Color,
    )

    val palettes: List<Palette> = listOf(
        Palette(
            drawable = R.drawable.cover_bg_01,
            textColor = Color.White,
        ),
    )

    fun forSeed(seed: Int): Palette {
        val mod = (seed.toLong() and 0xFFFFFFFFL) % palettes.size
        return palettes[mod.toInt()]
    }
}
