package com.neha.music.ui.screens.library

import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.neha.music.library.ScanState
import java.io.File

private fun initialsOf(title: String): String {
    val words = title.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    return when {
        words.isEmpty() -> "?"
        words.size == 1 -> words[0].first().uppercase()
        else -> (words[0].first().toString() + words[1].first().toString()).uppercase()
    }
}

private fun colorFromSeed(seed: Int): Color {
    val hue = ((seed.toLong() and 0xFFFFFFFFL) % 360L).toFloat()
    return Color.hsv(hue, 0.55f, 0.75f)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    onOpenPlayer: () -> Unit,
    viewModel: LibraryViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val rootTreeUri by viewModel.rootTreeUri.collectAsState()
    val books by viewModel.books.collectAsState()
    val scanState by viewModel.scanState.collectAsState()
    val selectedBookId = remember { mutableStateOf<Long?>(null) }

    val treeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            viewModel.onRootTreePicked(uri.toString())
        }
    }

    val pickImageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val bookId = selectedBookId.value
        selectedBookId.value = null
        if (uri == null || bookId == null) return@rememberLauncherForActivityResult
        runCatching {
            val ts = System.currentTimeMillis()
            val coversDir = File(context.filesDir, "covers").apply { mkdirs() }
            val tmp = File(coversDir, "override_${bookId}_$ts.tmp")
            val target = File(coversDir, "override_${bookId}_$ts.jpg")
            context.contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            } ?: error("contentResolver returned null InputStream for $uri")
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            Uri.fromFile(target).toString()
        }.onSuccess { storedUri ->
            viewModel.setCoverOverride(bookId, storedUri)
        }.onFailure { t ->
            Log.w("LibraryScreen", "cover override copy failed", t)
        }
    }

    Scaffold { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = if (rootTreeUri == null) Arrangement.Center else Arrangement.Top,
            horizontalAlignment = if (rootTreeUri == null) Alignment.CenterHorizontally else Alignment.Start
        ) {
            if (rootTreeUri == null) {
                Text("No library yet")
                Spacer(Modifier.height(8.dp))
                Button(onClick = { treeLauncher.launch(null) }) {
                    Text("Pick library folder")
                }
            } else {
                when (val s = scanState) {
                    ScanState.Idle -> {}
                    is ScanState.Scanning -> Text("Scanning: ${s.booksFound} / ${s.total}")
                    is ScanState.Completed -> Text("Scan complete: ${s.booksFound} books")
                    is ScanState.Error -> Text(
                        "Scan error: ${s.message}",
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Spacer(Modifier.height(8.dp))
                Button(onClick = onOpenPlayer) { Text("Open Player") }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = rootTreeUri ?: "",
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(8.dp))
                Button(onClick = { treeLauncher.launch(null) }) { Text("Re-pick library folder") }
                Spacer(Modifier.height(12.dp))

                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(books, key = { it.id }) { book ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = {},
                                    onLongClick = {
                                        selectedBookId.value = book.id
                                        pickImageLauncher.launch(
                                            PickVisualMediaRequest(
                                                ActivityResultContracts.PickVisualMedia.ImageOnly
                                            )
                                        )
                                    }
                                )
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (book.coverPath == null) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .background(colorFromSeed(book.coverPaletteSeed))
                                ) {
                                    Text(
                                        initialsOf(book.title),
                                        modifier = Modifier.align(Alignment.Center),
                                        color = Color.White,
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                ) {
                                    Text(
                                        "[art]",
                                        modifier = Modifier.align(Alignment.Center),
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(book.title, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    book.author ?: "(unknown)",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            if (book.coverOverrideUri != null) {
                                Text(
                                    "[custom cover]",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
