package com.neha.music.ui.screens.library

import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.neha.music.library.AlbumGroup
import com.neha.music.library.ScanState
import com.neha.music.library.TreeNode
import com.neha.music.prefs.LibraryViewMode
import com.neha.music.ui.components.CoverArt
import com.neha.music.ui.components.CoverPickerSheet
import com.neha.music.ui.components.EmptyState
import com.neha.music.ui.components.MiniPlayer
import java.io.File

/** Target entity for the cover-picker sheet. */
private sealed interface CoverTarget {
    val displayName: String
    val hasOverride: Boolean
    data class Folder(val folderUri: String, override val displayName: String, override val hasOverride: Boolean) : CoverTarget
    data class Chapter(val chapterUri: String, override val displayName: String, override val hasOverride: Boolean) : CoverTarget
    data class Album(val albumArtist: String, val album: String, override val displayName: String, override val hasOverride: Boolean) : CoverTarget
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onOpenItem: (sourceType: String, sourceKey: String) -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val rootTreeUri by viewModel.rootTreeUri.collectAsState()
    val scanState by viewModel.scanState.collectAsState()
    val permissionRevoked by viewModel.permissionRevoked.collectAsState()
    val tree by viewModel.tree.collectAsState()
    val albums by viewModel.albums.collectAsState()
    val tab by viewModel.tab.collectAsState()
    val canUp by viewModel.canNavigateUp.collectAsState()
    val currentFolder by viewModel.currentFolder.collectAsState()
    val viewMode by viewModel.viewMode.collectAsState()
    val recentItems by viewModel.recentItems.collectAsState()
    val mainSection by viewModel.mainSection.collectAsState()

    // System back: pop one level of folder navigation when inside Library → Folders tab.
    // Disabled on Home / Albums / at the SAF tree root so back falls through to the host
    // (which closes the app at the start screen — correct behavior per Android norms).
    BackHandler(
        enabled = canUp &&
            mainSection == MainSection.LIBRARY &&
            tab == LibraryTab.FOLDERS,
    ) {
        viewModel.navigateUp()
    }

    val coverTarget = remember { mutableStateOf<CoverTarget?>(null) }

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

    fun applyPickedCoverUri(target: CoverTarget, sourceUri: Uri) {
        runCatching {
            val ts = System.currentTimeMillis()
            val coversDir = File(context.filesDir, "covers").apply { mkdirs() }
            val keyFragment = Integer.toHexString(target.hashCode())
            val tmp = File(coversDir, "override_${keyFragment}_$ts.tmp")
            val finalFile = File(coversDir, "override_${keyFragment}_$ts.jpg")
            context.contentResolver.openInputStream(sourceUri)?.use { inp ->
                tmp.outputStream().use { out -> inp.copyTo(out) }
            } ?: error("contentResolver returned null InputStream for $sourceUri")
            if (!tmp.renameTo(finalFile)) {
                tmp.copyTo(finalFile, overwrite = true)
                tmp.delete()
            }
            Uri.fromFile(finalFile).toString()
        }.onSuccess { storedUri ->
            when (target) {
                is CoverTarget.Folder -> viewModel.setCoverOverrideForFolder(target.folderUri, target.displayName, storedUri)
                is CoverTarget.Chapter -> viewModel.setCoverOverrideForChapter(target.chapterUri, target.displayName, storedUri)
                is CoverTarget.Album -> viewModel.setCoverOverrideForAlbum(target.albumArtist, target.album, storedUri)
            }
        }.onFailure { t ->
            Log.w("LibraryScreen", "cover override copy failed", t)
        }
    }

    val pickGalleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val target = coverTarget.value
        coverTarget.value = null
        if (uri == null || target == null) return@rememberLauncherForActivityResult
        applyPickedCoverUri(target, uri)
    }

    val pickFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val target = coverTarget.value
        coverTarget.value = null
        if (uri == null || target == null) return@rememberLauncherForActivityResult
        applyPickedCoverUri(target, uri)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = when (mainSection) {
                            MainSection.HOME -> "Home"
                            MainSection.LIBRARY -> "Library"
                        },
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                actions = {
                    // Gear is unconditional — Settings is reachable from both Home and
                    // Library, and even when no library folder has been picked yet.
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = "Settings",
                        )
                    }
                    if (rootTreeUri != null &&
                        mainSection == MainSection.LIBRARY &&
                        tab == LibraryTab.ALBUMS) {
                        ViewModeToggleAction(
                            viewMode = viewMode,
                            onToggle = { viewModel.toggleViewMode() },
                        )
                    }
                },
            )
        },
        bottomBar = {
            Column {
                MiniPlayer(onClick = onOpenPlayer)
                NavigationBar {
                    NavigationBarItem(
                        selected = mainSection == MainSection.HOME,
                        onClick = { viewModel.selectMainSection(MainSection.HOME) },
                        icon = { Icon(Icons.Outlined.Home, contentDescription = null) },
                        label = { Text("Home") },
                    )
                    NavigationBarItem(
                        selected = mainSection == MainSection.LIBRARY,
                        onClick = { viewModel.selectMainSection(MainSection.LIBRARY) },
                        icon = { Icon(Icons.Outlined.LibraryMusic, contentDescription = null) },
                        label = { Text("Library") },
                    )
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (rootTreeUri == null) {
                EmptyState(
                    icon = Icons.Outlined.FolderOpen,
                    heading = "No library yet",
                    body = "Pick the folder where your audiobooks live to get started.",
                    ctaLabel = "Pick library folder",
                    onCta = { treeLauncher.launch(null) },
                    modifier = Modifier.fillMaxSize(),
                )
                return@Column
            }

            // Edge: SAF permission revoked / tree unreadable. Take over the whole
            // surface — no rail, no folders, no covers (all of which would be stale
            // or broken). Just a re-pick CTA, since nothing else is actionable.
            if (permissionRevoked) {
                EmptyState(
                    icon = Icons.Outlined.FolderOpen,
                    heading = "Library folder is unavailable",
                    body = "The app can't read the folder you picked. Re-pick to restore your library.",
                    ctaLabel = "Re-pick library folder",
                    onCta = { treeLauncher.launch(null) },
                    modifier = Modifier.fillMaxSize(),
                )
                return@Column
            }

            if (mainSection == MainSection.HOME) {
                HomeContent(
                    recentItems = recentItems,
                    onCardClick = { item ->
                        viewModel.resume(item, onPlaybackStarted = onOpenPlayer)
                    },
                    onCardRemove = { item ->
                        viewModel.removeFromContinueListening(item)
                    },
                    onOpenPlayer = onOpenPlayer,
                    onBrowseLibrary = { viewModel.selectMainSection(MainSection.LIBRARY) },
                )
                return@Column
            }

            // ----- Library section -----

            // Scan state row. Folder re-pick lives in Settings → Library →
            // "Change library folder" — single source of truth, no duplicate surface here.
            when (val s = scanState) {
                is ScanState.Scanning -> Text(
                    "Scanning… ${s.chaptersFound} chapters",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                is ScanState.Error -> Text(
                    "Scan error: ${s.message}",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                ScanState.Idle, is ScanState.Completed -> { /* no chrome — quiet success */ }
            }

            // Tabs.
            PrimaryTabRow(
                selectedTabIndex = tab.ordinal,
                indicator = {
                    TabRowDefaults.PrimaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(tab.ordinal, matchContentSize = true),
                        color = MaterialTheme.colorScheme.secondary,
                    )
                },
            ) {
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

            when (tab) {
                LibraryTab.FOLDERS -> FoldersTabContent(
                    canUp = canUp,
                    currentFolder = currentFolder,
                    tree = tree,
                    onUp = { viewModel.navigateUp() },
                    onFolderClick = { node -> viewModel.navigateInto(node.folderUri) },
                    onPickFolderCover = { node ->
                        coverTarget.value = CoverTarget.Folder(
                            folderUri = node.folderUri,
                            displayName = node.displayName,
                            hasOverride = node.coverOverrideUri != null,
                        )
                    },
                    onPickChapterCover = { node ->
                        coverTarget.value = CoverTarget.Chapter(
                            chapterUri = node.chapterUri,
                            displayName = node.displayName,
                            hasOverride = node.coverOverrideUri != null,
                        )
                    },
                    onPlayFolder = { node ->
                        viewModel.playFolder(
                            folderUri = node.folderUri,
                            displayName = node.displayName,
                            onPlaybackStarted = onOpenPlayer,
                        )
                    },
                    onChapterClick = { node ->
                        viewModel.playChapter(
                            chapterUri = node.chapterUri,
                            chapterDisplayName = node.displayName,
                            onPlaybackStarted = onOpenPlayer,
                        )
                    },
                )
                LibraryTab.ALBUMS -> AlbumsTabContent(
                    albums = albums,
                    viewMode = viewMode,
                    onAlbumClick = { album ->
                        onOpenItem("ALBUM", "${album.albumArtist}::${album.album}")
                    },
                    onPickAlbumCover = { album ->
                        coverTarget.value = CoverTarget.Album(
                            albumArtist = album.albumArtist,
                            album = album.album,
                            displayName = album.album,
                            hasOverride = album.coverOverrideUri != null,
                        )
                    },
                )
            }
        }
    }

    val target = coverTarget.value
    if (target != null) {
        CoverPickerSheet(
            targetLabel = target.displayName,
            canRemove = target.hasOverride,
            onPickGallery = {
                pickGalleryLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onPickFile = {
                pickFileLauncher.launch(arrayOf("image/*"))
            },
            onRemove = {
                when (target) {
                    is CoverTarget.Folder -> viewModel.setCoverOverrideForFolder(target.folderUri, target.displayName, null)
                    is CoverTarget.Chapter -> viewModel.setCoverOverrideForChapter(target.chapterUri, target.displayName, null)
                    is CoverTarget.Album -> viewModel.setCoverOverrideForAlbum(target.albumArtist, target.album, null)
                }
                coverTarget.value = null
            },
            onDismiss = { coverTarget.value = null },
        )
    }
}

@Composable
private fun HomeContent(
    recentItems: List<com.neha.music.library.RecentItemUi>,
    onCardClick: (com.neha.music.library.RecentItemUi) -> Unit,
    onCardRemove: (com.neha.music.library.RecentItemUi) -> Unit,
    onOpenPlayer: () -> Unit,
    onBrowseLibrary: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (recentItems.isEmpty()) {
            EmptyState(
                icon = Icons.Outlined.LibraryMusic,
                heading = "Nothing to resume yet",
                body = "Start a book from your library and it'll appear here.",
                ctaLabel = "Open Library",
                onCta = onBrowseLibrary,
                modifier = Modifier.fillMaxSize(),
            )
            return
        }
        Spacer(Modifier.height(8.dp))
        ContinueListeningRail(
            items = recentItems,
            onCardClick = onCardClick,
            onCardRemove = onCardRemove,
        )
        Spacer(Modifier.height(16.dp))
        Row(modifier = Modifier.padding(horizontal = 16.dp)) {
            TextButton(onClick = onOpenPlayer) { Text("Open Player") }
        }
    }
}

@Composable
private fun FoldersTabContent(
    canUp: Boolean,
    currentFolder: String?,
    tree: List<TreeNode>,
    onUp: () -> Unit,
    onFolderClick: (TreeNode.Folder) -> Unit,
    onPickFolderCover: (TreeNode.Folder) -> Unit,
    onPickChapterCover: (TreeNode.Chapter) -> Unit,
    onPlayFolder: (TreeNode.Folder) -> Unit,
    onChapterClick: (TreeNode.Chapter) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // At the SAF root we render no breadcrumb; once the user descends, show an Up
        // affordance + the current folder URI for orientation.
        if (canUp) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onUp) { Text("< Up") }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = currentFolder ?: "",
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            HorizontalDivider()
        }

        if (tree.isEmpty()) {
            EmptyState(
                icon = Icons.Outlined.FolderOpen,
                heading = "Nothing here",
                body = "This folder has no audio files or sub-folders.",
            )
        } else {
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
                            onClick = { onFolderClick(node) },
                            onPickCover = { onPickFolderCover(node) },
                            onPlay = { onPlayFolder(node) },
                        )
                        is TreeNode.Chapter -> ChapterRow(
                            node = node,
                            onClick = { onChapterClick(node) },
                            onPickCover = { onPickChapterCover(node) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumsTabContent(
    albums: List<AlbumGroup>,
    viewMode: LibraryViewMode,
    onAlbumClick: (AlbumGroup) -> Unit,
    onPickAlbumCover: (AlbumGroup) -> Unit,
) {
    if (albums.isEmpty()) {
        EmptyState(
            icon = Icons.Outlined.LibraryMusic,
            heading = "No albums yet",
            body = "Files need an ALBUM tag to appear here. Folder view shows everything.",
        )
        return
    }
    when (viewMode) {
        LibraryViewMode.GRID -> LibraryAlbumsGrid(
            albums = albums,
            onAlbumClick = onAlbumClick,
            onPickAlbumCover = onPickAlbumCover,
        )
        LibraryViewMode.LIST -> LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(
                items = albums,
                key = { it.albumArtist + "::" + it.album },
            ) { album ->
                AlbumRow(
                    album = album,
                    onClick = { onAlbumClick(album) },
                    onPickCover = { onPickAlbumCover(album) },
                )
            }
        }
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
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(
            coverOverrideUri = node.coverOverrideUri,
            coverPath = node.coverPath,
            paletteSeed = node.folderUri.hashCode(),
            fallbackInitial = node.displayName.firstOrNull()?.toString() ?: "?",
            modifier = Modifier.size(56.dp),
            cornerRadius = 8.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = node.displayName,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (node.hasDirectAudio) "folder · has audio" else "folder",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onPickCover) { Text("Cover") }
        if (node.hasDirectAudio) {
            TextButton(onClick = onPlay) { Text("Play") }
        }
    }
}

@Composable
private fun AlbumRow(album: AlbumGroup, onClick: () -> Unit, onPickCover: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(
            coverOverrideUri = album.coverOverrideUri,
            coverPath = album.coverPath,
            paletteSeed = (album.albumArtist + "::" + album.album).hashCode(),
            fallbackInitial = album.album.firstOrNull()?.toString() ?: "?",
            modifier = Modifier.size(56.dp),
            cornerRadius = 8.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = album.album,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val totalMin = album.totalDurationMs / 60_000L
            val h = totalMin / 60
            val m = totalMin % 60
            val length = if (h > 0) "${h}h ${m}m" else "${m}m"
            Text(
                text = "${album.albumArtist} · ${album.chapterCount} tracks · $length",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        TextButton(onClick = onPickCover) { Text("Cover") }
    }
}

@Composable
private fun ChapterRow(
    node: TreeNode.Chapter,
    onClick: () -> Unit,
    onPickCover: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(
            coverOverrideUri = node.coverOverrideUri,
            coverPath = node.coverPath,
            paletteSeed = node.chapterUri.hashCode(),
            fallbackInitial = node.displayName.firstOrNull()?.toString() ?: "?",
            modifier = Modifier.size(56.dp),
            cornerRadius = 8.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = node.displayName,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = formatChapterDuration(node.durationMs),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onPickCover) { Text("Cover") }
    }
}

/** Matches the rest of the app: "Xh Ym" for ≥1h, "Ym" otherwise, "<1m" near zero. */
private fun formatChapterDuration(ms: Long): String {
    val totalMin = (ms / 60_000L).coerceAtLeast(0L)
    if (totalMin == 0L) return "<1m"
    val h = totalMin / 60L
    val m = totalMin % 60L
    return if (h > 0) "${h}h ${m}m" else "${m}m"
}
