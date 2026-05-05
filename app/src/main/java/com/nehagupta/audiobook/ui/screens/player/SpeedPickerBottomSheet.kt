package com.nehagupta.audiobook.ui.screens.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private val PRESET_SPEEDS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

/**
 * Stateless speed-picker bottom sheet. The host (`PlayerScreen`) owns the open/close
 * boolean and the persist-on-dismiss DB write — this composable simply renders the
 * sheet, live-applies on every value change, and invokes [onDismiss] when the user
 * drags down or taps the scrim.
 *
 * Per UI-SPEC § Speed Picker — bottom sheet specification.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SpeedPickerBottomSheet(
    currentSpeed: Float,
    onSpeedChange: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp),
        ) {
            Text(
                text = "Playback speed",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(16.dp))

            // Preset chips — FlowRow wraps to a second line on narrow screens.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PRESET_SPEEDS.forEach { preset ->
                    FilterChip(
                        selected = currentSpeed == preset,
                        onClick = { onSpeedChange(preset) },
                        label = { Text(formatSpeed(preset)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        ),
                    )
                }
            }
            Spacer(Modifier.height(24.dp))

            // Live numeric readout — bodyLarge, centered, tabular figures so the
            // number doesn't dance horizontally as the user drags.
            Text(
                text = formatSpeed(currentSpeed),
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.CenterHorizontally),
            )
            Spacer(Modifier.height(8.dp))

            // Fine-control slider — steps=49 yields 51 discrete positions on
            // 0.5..3.0 inclusive at 0.05 increments. Live-apply on every drag tick.
            // contentDescription required by UI-SPEC for screen readers.
            Slider(
                value = currentSpeed,
                onValueChange = onSpeedChange,
                valueRange = 0.5f..3.0f,
                steps = 49,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = "Fine playback speed control" },
            )
            Spacer(Modifier.height(16.dp))

            // Reset button — only visible when current speed deviates from 1.0×.
            if (currentSpeed != 1.0f) {
                TextButton(
                    onClick = { onSpeedChange(1.0f) },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Text("Reset to 1.0×")
                }
            }
        }
    }
}
