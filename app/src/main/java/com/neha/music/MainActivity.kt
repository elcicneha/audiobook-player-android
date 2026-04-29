package com.neha.music

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.neha.music.playback.PlaybackController
import com.neha.music.ui.nav.MusicNavHost
import com.neha.music.ui.theme.MusicTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var playbackController: PlaybackController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Fresh entry: if no live session is loaded yet, hydrate one paused from the
        // last book so the mini-player + Player render the right thing on cold launch.
        // Audio doesn't start until the user taps play.
        if (savedInstanceState == null) {
            lifecycleScope.launch { playbackController.restoreLastSessionIfAny() }
        }
        setContent {
            MusicTheme {
                MusicNavHost()
            }
        }
    }
}
