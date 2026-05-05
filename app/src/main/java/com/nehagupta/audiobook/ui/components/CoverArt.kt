package com.nehagupta.audiobook.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import java.io.File

/**
 * Single source of truth for how an album/book cover renders. Resolution order:
 *   coverOverrideUri (user-picked) → coverPath (CoverCache disk) → bundled fallback
 *   gradient (deterministic by [paletteSeed] from [GeneratedCovers]).
 *
 * When the fallback gradient is used the gradient ALWAYS renders. What sits on
 * top of it is gated by the drawn size — callers do NOT need to opt into a mode:
 *   - side < 64dp  → gradient only (mini-player swatch; a letter would crowd it)
 *   - side < 200dp → gradient + centered initial letter (list rows, grid cards)
 *   - side ≥ 200dp → gradient + serif title and author baked into the lower-left
 *                    (player hero, detail header)
 *
 * @param cornerRadius rounded-corner radius. UI-SPEC §Spacing exceptions: 8dp for
 *   list rows / carousel cards (default), 12dp for the DetailScreen + Player hero.
 */
@Composable
fun CoverArt(
    coverOverrideUri: String?,
    coverPath: String?,
    paletteSeed: Int,
    title: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 8.dp,
    author: String? = null,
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
        return
    }

    val palette = GeneratedCovers.forSeed(paletteSeed)
    BoxWithConstraints(modifier = modifier.clip(shape)) {
        val side = minOf(maxWidth, maxHeight)
        val tier = when {
            side < LETTER_MIN -> FallbackTier.GRADIENT_ONLY
            side < TEXT_MIN -> FallbackTier.INITIAL
            else -> FallbackTier.FULL_TEXT
        }

        Image(
            painter = painterResource(id = palette.drawable),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        when (tier) {
            FallbackTier.GRADIENT_ONLY -> Unit
            FallbackTier.INITIAL -> {
                Text(
                    text = title.firstOrNull()?.toString()?.uppercase() ?: "?",
                    style = TextStyle(
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Medium,
                        fontSize = 28.sp,
                    ),
                    color = palette.textColor,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            FallbackTier.FULL_TEXT -> {
                // Scale typography with cover size so a 200dp detail header reads
                // proportionally to a 280dp player hero — the hero stays elegant,
                // the smaller detail cover doesn't look like it's shouting.
                val s = side.value
                val titleSp = (s * 0.075f).coerceIn(13f, 22f).sp
                val titleLineSp = (s * 0.088f).coerceIn(15f, 26f).sp
                val authorSp = (s * 0.045f).coerceIn(10f, 13f).sp
                val padH = (s * 0.085f).coerceIn(16f, 24f).dp
                val padV = (s * 0.10f).coerceIn(16f, 28f).dp
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = padH, vertical = padV),
                ) {
                    Text(
                        text = title,
                        style = TextStyle(
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Medium,
                            fontSize = titleSp,
                            lineHeight = titleLineSp,
                        ),
                        color = palette.textColor,
                        maxLines = 5,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!author.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = author,
                            style = TextStyle(
                                fontFamily = FontFamily.SansSerif,
                                fontWeight = FontWeight.Normal,
                                fontSize = authorSp,
                            ),
                            color = palette.textColor.copy(alpha = 0.65f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

private enum class FallbackTier { GRADIENT_ONLY, INITIAL, FULL_TEXT }

private val LETTER_MIN = 64.dp
private val TEXT_MIN = 200.dp
