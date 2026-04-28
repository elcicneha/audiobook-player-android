package com.neha.music.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import java.io.File

/**
 * Shared cover-art composable used by Library list rows, Continue Listening cards,
 * Album grid cards, and (eventually) the DetailScreen hero. Handles the resolution
 * order: `coverOverrideUri` (user-picked) → `coverPath` (CoverCache disk path) →
 * deterministic palette + initial fallback (no network).
 *
 * @param cornerRadius rounded-corner radius. UI-SPEC §Spacing exceptions: 8dp for
 *   list rows / carousel cards (default), 12dp for the DetailScreen hero.
 */
@Composable
fun CoverArt(
    coverOverrideUri: String?,
    coverPath: String?,
    paletteSeed: Int,
    fallbackInitial: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 8.dp,
) {
    val source: Any? = coverOverrideUri ?: coverPath?.let { File(it) }
    val shape = RoundedCornerShape(cornerRadius)
    if (source != null) {
        AsyncImage(
            model = source,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(shape),
        )
    } else {
        Box(
            modifier = modifier
                .clip(shape)
                .background(colorFromSeed(paletteSeed)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = fallbackInitial.take(1).uppercase(),
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
            )
        }
    }
}

/** Deterministic warm-hue derivation from a stable seed (folder URI hash, etc). */
private fun colorFromSeed(seed: Int): Color {
    val hue = ((seed.toLong() and 0xFFFFFFFFL) % 360L).toFloat()
    return Color.hsv(hue, 0.55f, 0.75f)
}
