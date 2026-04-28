package com.neha.music.ui.screens.library

import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import coil3.compose.AsyncImage
import com.neha.music.library.AlbumGroup
import com.neha.music.library.ScanState
import com.neha.music.library.TreeNode
import java.io.File

private fun colorFromSeed(seed: Int): Color {
    val hue = ((seed.toLong() and 0xFFFFFFFFL) % 360L).toFloat()
    return Color.hsv(hue, 0.55f, 0.75f)
}

@Composable
fun LibraryScreen(
    onOpenPlayer: () -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val rootTreeUri by viewModel.rootTreeUri.collectAsState()
    val scanState by viewModel.scanState.collectAsState()
    val tree by viewModel.tree.collectAsState()
    val albums by viewModel.albums.collectAsState()
    val tab by viewModel.tab.collectAsState()
    val canUp by viewModel.canNavigateUp.collectAsState()
    val currentFolder by viewModel.currentFolder.collectAsState()

    val selectedFolderForCover = remember { mutableStateOf<Pair<String, String>?>(null) }

    val treeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
            viewModel.onRootTreePicked(uri.toString())
        }
    }

    val pickImageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { galleryUri ->
        val target = selectedFolderForCover.value
        selectedFolderForCover.value = null
        if (galleryUri == null || target == null) return@rememberLauncherForActivityResult
        val (folderUri, folderName) = target
        runCatching {
            val ts = System.currentTimeMillis()
            val coversDir = File(context.filesDir, "covers").apply { mkdirs() }
            val keyFragment = Integer.toHexString(folderUri.hashCode())
            val tmp = File(coversDir, "override_${keyFragment}_$ts.tmp")
            val finalFile = File(coversDir, "override_${keyFragment}_$ts.jpg")
            context.contentResolver.openInputStream(galleryUri)?.use { inp ->
                tmp.outputStream().use { out -> inp.copyTo(out) }
            } ?: error("contentResolver returned null InputStream for $galleryUri")
            if (!tmp.renameTo(finalFile)) {
                tmp.copyTo(finalFile, overwrite = true)
                tmp.delete()
            }
            Uri.fromFile(finalFile).toString()
        }.onSuccess { storedUri ->
            viewModel.setCoverOverrideForFolder(folderUri, folderName, storedUri)
        }.onFailure { t ->
            Log.w("LibraryScreen", "cover override copy failed", t)
        }
    }

    Scaffold { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            if (rootTreeUri == null) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("No library yet")
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { treeLauncher.launch(null) }) { Text("Pick library folder") }
                }
            } else {
                when (val s = scanState) {
                    ScanState.Idle -> Text("Idle", style = MaterialTheme.typography.bodySmall)
                    is ScanState.Scanning -> Text(
                        "Scanning: ${s.chaptersFound} chapters",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    is ScanState.Completed -> Text(
                        "Scan complete: ${s.chaptersFound} chapters",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    is ScanState.Error -> Text(
                        "Scan error: ${s.message}",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { treeLauncher.launch(null) }) { Text("Re-pick root") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = onOpenPlayer) { Text("Open Player") }
                }
                Spacer(Modifier.height(8.dp))
                PrimaryTabRow(selectedTabIndex = tab.ordinal) {
                    Tab(
                        selected = tab == LibraryTab.FOLDERS,
                        onClick = { viewModel.selectTab(LibraryTab.FOLDERS) },
                        text = { Text("Folders") },
                    )
                    Tab(
                        selected = tab == LibraryTab.ALBUMS,
                        onClick = { viewModel.selectTab(LibraryTab.ALBUMS) },
                        text = { Text("Albums (${albums.size})") },
                    )
                }
                Spacer(Modifier.height(8.dp))

                when (tab) {
                    LibraryTab.FOLDERS -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (canUp) {
                                TextButton(onClick = { viewModel.navigateUp() }) { Text("< Up") }
                            } else {
                                Text("(root)", style = MaterialTheme.typography.bodySmall)
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                currentFolder ?: "(SAF root)",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                            )
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            items(
                                items = tree,
                                key = { node ->
                                    when (node) {
                                        is TreeNode.Folder -> "F:" + node.folderUri
                                        is TreeNode.Chapter -> "C:" + node.chapterUri
                                    }
                                },
                            ) { node ->
                                when (node) {
                                    is TreeNode.Folder -> FolderRow(
                                        node = node,
                                        onClick = { viewModel.navigateInto(node.folderUri) },
                                        onPickCover = {
                                            selectedFolderForCover.value = node.folderUri to node.displayName
                                            pickImageLauncher.launch(
                                                PickVisualMediaRequest(
                                                    ActivityResultContracts.PickVisualMedia.ImageOnly
                                                )
                                            )
                                        },
                                        onPlay = {
                                            Log.i("LibraryScreen", "Play folder requested: ${node.folderUri}")
                                        },
                                    )
                                    is TreeNode.Chapter -> ChapterRow(node)
                                }
                            }
                        }
                    }
                    LibraryTab.ALBUMS -> {
                        if (albums.isEmpty()) {
                            Text(
                                "No albums detected. Files need ALBUM tags to appear here.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        } else {
                            LazyColumn(modifier = Modifier.fillMaxSize()) {
                                items(
                                    items = albums,
                                    key = { it.albumArtist + "::" + it.album },
                                ) { album -> AlbumRow(album) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CoverArt(
    overrideUri: String?,
    coverPath: String?,
    fallbackSeed: Int,
    modifier: Modifier = Modifier,
) {
    val source: Any? = overrideUri ?: coverPath?.let { File(it) }
    if (source != null) {
        AsyncImage(
            model = source,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(RoundedCornerShape(4.dp)),
        )
    } else {
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(4.dp))
                .background(colorFromSeed(fallbackSeed)),
        )
    }
}

@Composable
private fun FolderRow(
    node: TreeNode.Folder,
    onClick: () -> Unit,
    onPickCover: () -> Unit,
    onPlay: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(
            overrideUri = node.coverOverrideUri,
            coverPath = node.coverPath,
            fallbackSeed = node.folderUri.hashCode(),
            modifier = Modifier.size(40.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(node.displayName, style = MaterialTheme.typography.titleSmall)
            Text(
                if (node.hasDirectAudio) "folder · has audio" else "folder",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        TextButton(onClick = onPickCover) { Text("Cover") }
        if (node.hasDirectAudio) {
            TextButton(onClick = onPlay) { Text("Play") }
        }
    }
}

@Composable
private fun AlbumRow(album: AlbumGroup) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(
            overrideUri = null,
            coverPath = album.coverPath,
            fallbackSeed = (album.albumArtist + "::" + album.album).hashCode(),
            modifier = Modifier.size(40.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(album.album, style = MaterialTheme.typography.titleSmall)
            val totalMin = album.totalDurationMs / 60_000L
            val h = totalMin / 60
            val m = totalMin % 60
            val length = if (h > 0) "${h}h ${m}m" else "${m}m"
            Text(
                "${album.albumArtist} · ${album.chapterCount} tracks · $length",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        TextButton(onClick = {
            Log.i("LibraryScreen", "Play album requested: ${album.albumArtist}::${album.album}")
        }) { Text("Play") }
    }
}

@Composable
private fun ChapterRow(node: TreeNode.Chapter) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(
            overrideUri = null,
            coverPath = node.coverPath,
            fallbackSeed = node.chapterUri.hashCode(),
            modifier = Modifier.size(40.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column {
            Text(node.displayName, style = MaterialTheme.typography.bodyMedium)
            val mins = node.durationMs / 60_000L
            val secs = (node.durationMs / 1_000L) % 60L
            Text(String.format("%d:%02d", mins, secs), style = MaterialTheme.typography.bodySmall)
        }
    }
}
