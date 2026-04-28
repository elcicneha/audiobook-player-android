package com.neha.music.ui.screens.library

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import com.neha.music.prefs.LibraryViewMode

/**
 * TopAppBar action that flips the Albums view between GRID and LIST. Visible
 * only when the Albums tab is active (the parent screen guards visibility).
 *
 * Icon is the *target* mode (when in GRID, show "list" icon — tap to switch
 * to list). contentDescription matches UI-SPEC §Copywriting Contract.
 */
@Composable
fun ViewModeToggleAction(
    viewMode: LibraryViewMode,
    onToggle: () -> Unit,
) {
    val (icon, contentDescription) = when (viewMode) {
        LibraryViewMode.GRID -> Icons.AutoMirrored.Outlined.ViewList to "Switch to list"
        LibraryViewMode.LIST -> Icons.Outlined.GridView to "Switch to grid"
    }
    IconButton(onClick = onToggle) {
        Icon(imageVector = icon, contentDescription = contentDescription)
    }
}
