package com.nehagupta.audiobook.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable

/**
 * Music app theme entry. Wraps [MaterialTheme] with the static triadic
 * terracotta/purple/forest-green color scheme defined in `Color.kt` (UI-SPEC §Color).
 *
 * Dynamic Color (Material You) is explicitly disabled — the brand scheme is the
 * design intent, not a placeholder.
 *
 * **Material 3 Expressive deviation (UI-SPEC §Material 3 Expressive):**
 * UI-SPEC asks for `MaterialExpressiveTheme` + `MotionScheme.expressive()`. As of
 * Compose BOM 2026.04.01, those symbols exist in `androidx.compose.material3` but are
 * declared `internal` (`@ExperimentalMaterial3ExpressiveApi` is also `internal`),
 * so they are not callable from app code. The separate
 * `androidx.compose.material3:material3-expressive` artifact referenced in UI-SPEC
 * does not exist on Google Maven (HTTP 404). We fall back to standard `MaterialTheme`
 * with the triadic color scheme — the visible brand identity (terracotta CTA, purple
 * selection, forest-green affirmation) is preserved. Expressive motion / shape tokens
 * (Cookie, Pill, MotionScheme.expressive()) become a Phase-6 polish item once the
 * APIs are made public.
 */
@Composable
fun MusicTheme(
    useDarkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val scheme = if (useDarkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = scheme,
        typography = MusicTypography,
        content = content,
    )
}
