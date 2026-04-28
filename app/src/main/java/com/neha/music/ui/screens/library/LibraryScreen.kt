package com.neha.music.ui.screens.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel

// STUB — rewritten in plan 03.1-04 (tree-browser UI). The real implementation reuses the
// SAF picker + cover-override flow from Phase 3 and adds a one-level folder tree.
@Composable
fun LibraryScreen(
    onOpenPlayer: () -> Unit,
    @Suppress("UNUSED_PARAMETER") viewModel: LibraryViewModel = hiltViewModel(),
) {
    Scaffold { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Library — rebuild in progress (plan 03.1-04)")
        }
    }
}
