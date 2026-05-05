package com.nehagupta.audiobook.ui.screens.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nehagupta.audiobook.ui.components.CoverArt

/**
 * DetailScreen hero — large cover, title, subtitle, optional primary CTA.
 * `primaryCta` is null for container folders with no direct audio (no Play/Resume).
 */
@Composable
fun DetailHeader(
    title: String,
    subtitle: String,
    coverPath: String?,
    coverOverrideUri: String?,
    paletteSeed: Int,
    primaryCta: PrimaryCta?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top,
    ) {
        BoxWithConstraints {
            val side = maxWidth.coerceAtMost(200.dp)
            CoverArt(
                coverOverrideUri = coverOverrideUri,
                coverPath = coverPath,
                paletteSeed = paletteSeed,
                title = title,
                author = subtitle,
                modifier = Modifier.size(side),
                cornerRadius = 12.dp,
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (primaryCta != null) {
            Spacer(Modifier.height(32.dp))
            // Pill-shaped CTA per UI-SPEC §Material 3 Expressive.
            // MaterialShapes.Pill is internal in current Compose BOM (per 04-05 deviation
            // notes); RoundedCornerShape(percent = 50) is the green-lit fallback.
            Button(
                onClick = primaryCta.onClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
                shape = RoundedCornerShape(percent = 50),
            ) {
                Text(primaryCta.label, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

data class PrimaryCta(val label: String, val onClick: () -> Unit)
