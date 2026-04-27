package com.neha.music.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import com.neha.music.ui.screens.library.LibraryScreen
import com.neha.music.ui.screens.player.PlayerScreen

@Composable
fun MusicNavHost() {
    val backStack = remember { mutableStateListOf<Routes>(Routes.Library) }

    NavDisplay(
        backStack = backStack,
        onBack = { backStack.removeAt(backStack.lastIndex) },
        entryProvider = entryProvider {
            entry(Routes.Library) {
                LibraryScreen(
                    onOpenPlayer = { backStack.add(Routes.Player) }
                )
            }
            entry(Routes.Player) {
                PlayerScreen(
                    onBack = { backStack.removeAt(backStack.lastIndex) }
                )
            }
        }
    )
}
