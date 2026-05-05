package com.nehagupta.audiobook.ui.nav

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.nehagupta.audiobook.ui.screens.detail.LibraryItemDetailScreen
import com.nehagupta.audiobook.ui.screens.library.LibraryScreen
import com.nehagupta.audiobook.ui.screens.player.PlayerScreen
import com.nehagupta.audiobook.ui.screens.settings.SettingsScreen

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
                    onOpenSettings = { backStack.add(Routes.Settings) },
                )
            }
            entry<Routes.LibraryItemDetail> { key ->
                LibraryItemDetailScreen(
                    sourceType = key.sourceType,
                    sourceKey = key.sourceKey,
                    onOpenChild = { type, k ->
                        backStack.add(Routes.LibraryItemDetail(type, k))
                    },
                    onPlaybackStarted = { backStack.add(Routes.Player) },
                    onBack = { backStack.removeAt(backStack.lastIndex) },
                )
            }
            entry(
                Routes.Player,
                metadata = NavDisplay.transitionSpec {
                    slideIntoContainer(
                        AnimatedContentTransitionScope.SlideDirection.Up,
                    ) togetherWith fadeOut()
                } + NavDisplay.popTransitionSpec {
                    fadeIn() togetherWith slideOutOfContainer(
                        AnimatedContentTransitionScope.SlideDirection.Down,
                    )
                } + NavDisplay.predictivePopTransitionSpec {
                    fadeIn() togetherWith slideOutOfContainer(
                        AnimatedContentTransitionScope.SlideDirection.Down,
                    )
                },
            ) {
                PlayerScreen(
                    onBack = { backStack.removeAt(backStack.lastIndex) }
                )
            }
            entry(Routes.Settings) {
                SettingsScreen(
                    onBack = { backStack.removeAt(backStack.lastIndex) },
                )
            }
        }
    )
}
