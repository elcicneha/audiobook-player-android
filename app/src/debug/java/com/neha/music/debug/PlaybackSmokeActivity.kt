package com.neha.music.debug

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import com.neha.music.data.dao.BookDao
import com.neha.music.data.entity.BookEntity
import com.neha.music.playback.CurrentBook
import com.neha.music.playback.PlaybackController
import com.neha.music.ui.theme.MusicTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * DEBUG-ONLY harness for Phase 2 manual UAT.
 *
 * Hardcodes three test URIs that the developer must push to the device first:
 *   adb push samples/sample.mp3  /sdcard/Music/
 *   adb push samples/sample.m4a  /sdcard/Music/
 *   adb push samples/sample.m4b  /sdcard/Music/
 *
 * Note: file:// URIs into /sdcard/Music/ require the READ_MEDIA_AUDIO runtime permission
 * (API 33+); the debug manifest declares it and onCreate requests it on first launch.
 * Production code uses SAF content:// URIs (Phase 3) and does not need this permission.
 *
 * FK note: ProgressEntity has a FK on BookEntity.id with onDelete=CASCADE. Persisting a
 * progress row keyed by bookId=1 requires a Book row with id=1 to already exist, otherwise
 * Room raises SQLiteConstraintException. Therefore onCreate inserts a sentinel BookEntity
 * (OnConflictStrategy.IGNORE makes it idempotent across runs) BEFORE calling
 * CurrentBook.set(SENTINEL_BOOK_ID). Phase 4 replaces the sentinel with real library rows.
 *
 * The progress row is wiped between runs by the developer if isolation is needed:
 *   adb shell "run-as com.neha.music sqlite3 /data/data/com.neha.music/databases/music.db 'DELETE FROM progress;'"
 */
@AndroidEntryPoint
class PlaybackSmokeActivity : ComponentActivity() {

    @Inject lateinit var playbackController: PlaybackController
    @Inject lateinit var bookDao: BookDao

    private val requestAudioPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* no-op; user retries playback */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestAudioPermission.launch(Manifest.permission.READ_MEDIA_AUDIO)
        }
        // Insert sentinel Book row first (FK target for ProgressEntity.bookId), then
        // mark it current so ProgressWriter can persist progress without a FK violation.
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                bookDao.insert(
                    BookEntity(
                        id = SENTINEL_BOOK_ID,
                        title = "Smoke Test",
                        author = null,
                        folderUri = "file:///sdcard/Music/",
                        coverUri = null,
                        coverOverrideUri = null,
                        playbackSpeed = 1.0f,
                        addedAt = System.currentTimeMillis(),
                        lastPlayedAt = null
                    )
                )
            }
            CurrentBook.set(SENTINEL_BOOK_ID)
        }
        setContent {
            MusicTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    SmokeUi(
                        onPlay = { uri -> playUri(uri) },
                        onPlayTwoFile = { playTwoFilePlaylist() },
                        onCrossFileSeek = { crossFileSeek() },
                        onPause = { lifecycleScope.launch { playbackController.pause() } },
                        onResume = { lifecycleScope.launch { playbackController.resume() } },
                        playbackController = playbackController
                    )
                }
            }
        }
    }

    private fun playUri(uri: String) {
        lifecycleScope.launch {
            val item = MediaItem.Builder()
                .setUri(Uri.parse(uri))
                .setMediaId(uri)
                .build()
            playbackController.play(listOf(item))
        }
    }

    /**
     * PLY-11 runtime path: build a two-MediaItem playlist (the test mp3 used twice — same
     * file is fine; what we are verifying is `MediaController.seekTo(mediaItemIndex=1, ...)`
     * while the first item is playing). Starts playback at index 0, position 0.
     */
    private fun playTwoFilePlaylist() {
        lifecycleScope.launch {
            val a = MediaItem.Builder().setUri(Uri.parse(URI_MP3)).setMediaId("$URI_MP3#0").build()
            val b = MediaItem.Builder().setUri(Uri.parse(URI_MP3)).setMediaId("$URI_MP3#1").build()
            playbackController.play(listOf(a, b), startIndex = 0, startPositionMs = 0L)
        }
    }

    /** PLY-11: cross-item seek — jump from index 0 to index 1 at position 0. */
    private fun crossFileSeek() {
        lifecycleScope.launch {
            playbackController.seekTo(fileIndex = 1, positionMs = 0L)
        }
    }

    companion object {
        const val SENTINEL_BOOK_ID = 1L
        const val URI_MP3 = "file:///sdcard/Music/sample.mp3"
        const val URI_M4A = "file:///sdcard/Music/sample.m4a"
        const val URI_M4B = "file:///sdcard/Music/sample.m4b"
    }
}

@Composable
private fun SmokeUi(
    onPlay: (String) -> Unit,
    onPlayTwoFile: () -> Unit,
    onCrossFileSeek: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    playbackController: PlaybackController
) {
    val state by playbackController.state.collectAsState()
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Phase 2 Smoke Harness", style = MaterialTheme.typography.titleLarge)
        Text(
            "isPlaying=${state.isPlaying} fileIndex=${state.fileIndex} pos=${state.positionMs}ms",
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = { onPlay(PlaybackSmokeActivity.URI_MP3) }) { Text("Play mp3") }
        Button(onClick = { onPlay(PlaybackSmokeActivity.URI_M4A) }) { Text("Play m4a") }
        Button(onClick = { onPlay(PlaybackSmokeActivity.URI_M4B) }) { Text("Play m4b") }
        Spacer(Modifier.height(8.dp))
        Button(onClick = onPlayTwoFile) { Text("Play two-file playlist (PLY-11)") }
        Button(onClick = onCrossFileSeek) { Text("Cross-file seek -> index 1 (PLY-11)") }
        Spacer(Modifier.height(8.dp))
        Button(onClick = onPause) { Text("Pause") }
        Button(onClick = onResume) { Text("Resume") }
    }
}
