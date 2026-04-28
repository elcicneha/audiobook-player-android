package com.neha.music.ui.nav

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.neha.music.ui.screens.detail.LibraryItemDetailScreen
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
            entry<Routes.LibraryItemDetail> { _ ->
                // Nav3 1.1.1 + lifecycle-viewmodel-navigation3 auto-populates SavedStateHandle
                // from the serializable Routes.LibraryItemDetail property names ("sourceType",
                // "sourceKey"); the VM reads them directly. No assisted injection needed.
                LibraryItemDetailScreen(
                    onOpenChild = { type, key ->
                        backStack.add(Routes.LibraryItemDetail(type, key))
                    },
                    onPlaybackStarted = { backStack.add(Routes.Player) },
                    onBack = { backStack.removeAt(backStack.lastIndex) },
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
