package com.nehagupta.audiobook.ui.screens.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nehagupta.audiobook.library.RecentItemUi

/**
 * Horizontal rail of [ContinueListeningCard]s. Shown only when [items] is non-empty
 * (the caller guards against empty lists per UI-SPEC §State Coverage Checklist).
 */
@Composable
fun ContinueListeningRail(
    items: List<RecentItemUi>,
    onCardClick: (RecentItemUi) -> Unit,
    onCardRemove: (RecentItemUi) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text(
            text = "Continue listening",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(items, key = { it.item.id }) { item ->
                ContinueListeningCard(
                    item = item,
                    onClick = { onCardClick(item) },
                    onRemove = { onCardRemove(item) },
                )
            }
        }
    }
}
