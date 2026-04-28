package com.neha.music.ui.nav

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.neha.music.ui.screens.library.LibraryScreen
import com.neha.music.ui.screens.player.PlayerScreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicNavHost() {
    val backStack = remember { mutableStateListOf<Routes>(Routes.Library) }

    NavDisplay(
        backStack = backStack,
        onBack = { backStack.removeAt(backStack.lastIndex) },
        entryDecorators = listOf(
            // Per-entry SaveableStateHolder — preserves rememberSaveable across pop/push.
            rememberSaveableStateHolderNavEntryDecorator(),
            // Per-entry ViewModelStoreOwner — required so hiltViewModel() returns a fresh
            // VM per Nav3 entry instead of sharing the Activity-scoped instance.
            // Without this, stacked LibraryItemDetail entries would share VM state
            // (RESEARCH §Pitfall 1, the "single biggest landmine in this phase").
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = entryProvider {
            entry(Routes.Library) {
                LibraryScreen(
                    onOpenItem = { sourceType, sourceKey ->
                        backStack.add(Routes.LibraryItemDetail(sourceType, sourceKey))
                    },
                    onOpenPlayer = { backStack.add(Routes.Player) },
                )
            }
            entry<Routes.LibraryItemDetail> { route ->
                // Placeholder — real DetailScreen lands in plan 04-06.
                // Renders a Scaffold with a Back button so the route is reachable
                // and pop works; body shows the route args for debugging.
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { Text("Detail (placeholder)") },
                            navigationIcon = {
                                IconButton(
                                    onClick = { backStack.removeAt(backStack.lastIndex) }
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "Back"
                                    )
                                }
                            }
                        )
                    }
                ) { padding ->
                    Text(
                        "${route.sourceType} :: ${route.sourceKey}",
                        modifier = Modifier.padding(padding)
                    )
                }
            }
            entry(Routes.Player) {
                PlayerScreen(
                    onBack = { backStack.removeAt(backStack.lastIndex) }
                )
            }
        }
    )
}
