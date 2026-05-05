package com.nehagupta.audiobook.ui.screens.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel

/**
 * Settings screen scaffold for Phase 06.
 *
 * Plan 06-01 shipped the route, top bar with back arrow, three section headers
 * (Playback / Library / About), and an About row. Plan 06-02 wires the two
 * skip-duration rows under Playback. Plan 06-03 will wire the change-folder row.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val prefs by viewModel.prefs.collectAsState()
    val isScanning by viewModel.isScanning.collectAsState()
    val context = LocalContext.current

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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
        ) {
            // ----- Playback -----
            Text(
                text = "Playback",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            SkipDurationRow(
                label = "Skip back",
                supportingLabel = "${prefs.skipBackSeconds}s",
                leadingIcon = Icons.Rounded.Replay,
                seconds = prefs.skipBackSeconds,
                onSecondsChange = viewModel::setSkipBackSeconds,
            )
            SkipDurationRow(
                label = "Skip forward",
                supportingLabel = "${prefs.skipForwardSeconds}s",
                leadingIcon = Icons.Rounded.FastForward,
                seconds = prefs.skipForwardSeconds,
                onSecondsChange = viewModel::setSkipForwardSeconds,
            )
            ListItem(
                leadingContent = { Icon(Icons.Rounded.History, contentDescription = null) },
                headlineContent = { Text("Smart resume rewind") },
                supportingContent = { Text("Rewind a few seconds when you resume") },
                trailingContent = {
                    Switch(
                        checked = prefs.smartRewindEnabled,
                        onCheckedChange = viewModel::setSmartRewindEnabled,
                    )
                },
            )
            Spacer(Modifier.height(4.dp))

            HorizontalDivider()

            // ----- Library -----
            Text(
                text = "Library",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            ListItem(
                modifier = Modifier.clickable(enabled = !isScanning) {
                    treeLauncher.launch(null)
                },
                leadingContent = { Icon(Icons.Rounded.FolderOpen, contentDescription = null) },
                headlineContent = { Text("Change library folder") },
                supportingContent = {
                    Text(
                        text = if (isScanning) "Scanning…"
                            else prefs.rootTreeUri?.let { Uri.parse(it).lastPathSegment ?: it }
                                ?: "Not set",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                },
                trailingContent = if (isScanning) {
                    { CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp) }
                } else null,
            )
            Spacer(Modifier.height(4.dp))

            HorizontalDivider()

            // ----- About -----
            Text(
                text = "About",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            ListItem(
                headlineContent = { Text("Audiobook — Local Audiobook Player") },
                supportingContent = { Text("v1.0 — MVP") },
            )
        }
    }
}

@Composable
private fun SkipDurationRow(
    label: String,
    supportingLabel: String,
    leadingIcon: ImageVector,
    seconds: Int,
    onSecondsChange: (Int) -> Unit,
) {
    val options = listOf(10, 30, 60)
    ListItem(
        leadingContent = { Icon(leadingIcon, contentDescription = null) },
        headlineContent = { Text(label) },
        supportingContent = { Text(supportingLabel) },
        trailingContent = {
            SingleChoiceSegmentedButtonRow {
                options.forEachIndexed { i, s ->
                    SegmentedButton(
                        selected = s == seconds,
                        onClick = { onSecondsChange(s) },
                        shape = SegmentedButtonDefaults.itemShape(i, options.size),
                    ) { Text("${s}s") }
                }
            }
        },
    )
}
