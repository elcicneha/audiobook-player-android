package com.neha.music.ui.nav

import androidx.navigation3.runtime.NavKey

sealed interface Routes : NavKey {
    data object Library : Routes
    data object Player : Routes
}
