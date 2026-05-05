# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project

Local audiobook + music player for Android. Single Kotlin/Jetpack Compose app, single module (`:app`).

App ID / package: `com.nehagupta.audiobook`. Display name: "Audiobook". Version `0.1.0` (versionCode 1).

Milestone v1.0 is **complete and shipped on-device** as of 2026-04-29 (see [.planning/STATE.md](.planning/STATE.md)). The app has a working SAF-rooted library scanner, Room v4 persistence, Media3 foreground playback service with system media controls, dual library views (Folders / Albums), Continue Listening rail, Player + Detail screens, and configurable settings. No tests yet. No CI.

## Toolchain — non-obvious version constraints

This project deliberately uses the latest stable stack as of April 2026, which has tight inter-version coupling:

- **JDK 21** (required by AGP 9). JDK 17 will fail.
- **Gradle 9.4.1** (pinned in `gradle/wrapper/gradle-wrapper.properties`). AGP 9.2 rejects Gradle < 9.4.1.
- **AGP 9.2.0** with **built-in Kotlin** (`org.jetbrains.kotlin.android` plugin must NOT be applied — AGP 9 rejects it). The legacy `kotlinOptions { jvmTarget = ... }` block also doesn't exist; JVM target follows `compileOptions`.
- **Kotlin 2.3.21**, applied only via `org.jetbrains.kotlin.plugin.compose` (Compose Compiler is now a Kotlin plugin, not an AGP `composeOptions { kotlinCompilerExtensionVersion }` value).
- **compileSdk / targetSdk = 36**, **minSdk = 24**.
- **Compose BOM 2026.04.01** controls all `androidx.compose.*` versions.

If you bump any of AGP / Kotlin / Gradle, verify the matrix at https://developer.android.com/build/releases/gradle-plugin and https://kotl.in/gradle/agp-built-in-kotlin — they evolve together.

`local.properties` pins the SDK location and is gitignored (or should be).

## Common commands

Builds and installs assume `JAVA_HOME` points at JDK 21:

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
```

(Already exported via `~/.zshrc`; only needed if env is missing.)

| Task | Command |
|------|---------|
| Build debug APK | `./gradlew assembleDebug` |
| Install to connected device (see Samsung note below) | `adb install --user 0 -r app/build/outputs/apk/debug/app-debug.apk` |
| Build + install in one step | `./gradlew installDebug` (then clean clone — see below) |
| Launch app | `adb shell am start -n com.nehagupta.audiobook/.MainActivity` |
| Logs | `adb logcat --pid=$(adb shell pidof -s com.nehagupta.audiobook)` |
| List connected devices | `adb devices` |
| Clean | `./gradlew clean` |

APK output: `app/build/outputs/apk/debug/app-debug.apk` (~11 MB).

### Standard verify-on-device command

After **every** code change, run this exact pipeline to confirm the change works on the test device:

```sh
./gradlew assembleDebug && \
  adb install --user 0 -r app/build/outputs/apk/debug/app-debug.apk && \
  adb shell am start -n com.nehagupta.audiobook/.MainActivity
```

This is the canonical build → install → launch loop for this project. Do not skip the install/launch step — type-checking verifies code correctness, not feature correctness, and there is no IDE preview here. If you only ran `assembleDebug`, the change has not been verified.

If a stale install of the old package id lingers, uninstall it first: `adb uninstall --user 0 com.neha.music`. If a Hilt-related compile error like `Could not find class file for 'com.…'` appears after a refactor that moved/renamed classes, run `./gradlew clean assembleDebug` once to flush stale Hilt aggregation caches.

## Samsung Dual App: install must target user 0

The test device (Samsung, serial `RZCW905GPJR`) has a permanent system user `95: DUAL_APP` alongside `0: Owner` and `150: Secure Folder`. Stock `adb install` and `./gradlew installDebug` install to **all current users**, which on this device duplicates the app into User 95 — visible in the launcher with a clone badge.

Always install with `--user 0`:
```sh
adb install --user 0 -r app/build/outputs/apk/debug/app-debug.apk
```

To clean a clone after the fact:
```sh
adb shell pm uninstall --user 95 com.nehagupta.audiobook
```

To inspect: `adb shell dumpsys package com.nehagupta.audiobook | grep "User [0-9]"`.

## Code search

ALWAYS use `semble search "<query>" <path>` for codebase searches in this repo. Use `semble find-related <file> <line>` to discover related code. Never use grep or ripgrep — not even for exhaustive literal matches. Rely on semble alone. The `semble-search` agent (`.claude/agents/semble-search.md`) is the configured search tool.

## Workflow notes

- No tests, no lint config, no CI yet — add as the project grows.
- No Android Studio in use; develop via Claude Code + CLI. There is no IDE-driven layout preview — to see UI changes, build and install on the physical device.
- A debug-only `PlaybackSmokeActivity` lives in [app/src/debug/](app/src/debug/) for manual exercise of the playback pipeline.
- Room exports schemas to [app/schemas/](app/schemas/) (KSP arg `room.schemaLocation`). Migrations 1→2, 2→3, 3→4 are byte-matched against those JSON exports — do not hand-edit migration `CREATE` strings without re-exporting.
- The Gradle wrapper was generated outside this directory (Gradle 9 refuses to run `gradle wrapper` against a project with AGP plugins it can't resolve). To regenerate: `cd /tmp && mkdir gw && cd gw && touch settings.gradle && gradle wrapper --gradle-version <ver> --distribution-type bin && cp -r gradle gradlew gradlew.bat /path/to/project/`.

## Code map

Single Gradle module `:app`, package root `com.nehagupta.audiobook`. Entry points:

- [MusicApp.kt](app/src/main/java/com/nehagupta/audiobook/MusicApp.kt) — `@HiltAndroidApp`. `onCreate` triggers `ScanOrchestrator.startScanIfConfigured()` so a previously-picked SAF root is rescanned on every cold launch.
- [MainActivity.kt](app/src/main/java/com/nehagupta/audiobook/MainActivity.kt) — `@AndroidEntryPoint`, edge-to-edge Compose host that mounts `MusicNavHost`. On fresh entry (`savedInstanceState == null`) calls `PlaybackController.restoreLastSessionIfAny()` so a cold launch hydrates a paused session from the top Continue Listening entry — the mini-player + Player both render the last book on app open, but audio waits for the user to tap play. No-op when the service kept a session alive across activity restart.
- [playback/PlaybackService.kt](app/src/main/java/com/nehagupta/audiobook/playback/PlaybackService.kt) — `MediaSessionService` (`@AndroidEntryPoint`), declared with `foregroundServiceType="mediaPlayback"` and intent-filter `androidx.media3.session.MediaSessionService` in [AndroidManifest.xml](app/src/main/AndroidManifest.xml). Owns the single injected `ExoPlayer`. The session is built on a `ChaptersAlwaysAvailablePlayer` ForwardingPlayer wrapper that always reports `COMMAND_SEEK_TO_PREVIOUS/NEXT_MEDIA_ITEM` available so the chapter buttons stay rendered on single-file books — without it, the OEM media widget hides any SECONDARY-slot button whose underlying player command is unavailable. Underlying seeks fall back to `seekTo(0)` for prev / silent no-op for next when there is no adjacent item. The custom layout has five `CommandButton`s — prev_chapter (SLOT_BACK_SECONDARY, player command), skip_back (SLOT_BACK, custom session command), play/pause (SLOT_CENTRAL, framework default), skip_fwd (SLOT_FORWARD, session command), next_chapter (SLOT_FORWARD_SECONDARY, player command) — with the numbered `ICON_SKIP_BACK_{5,10,15,30}` / `ICON_SKIP_FORWARD_*` glyphs picked from the user's skip-duration pref (60s falls back to the 30 glyph — Media3 notification icons have no numberless variant). The layout is rebuilt and re-applied via `setCustomLayout(...)` whenever `UserPrefsRepository.flow` emits a new pair. `OrderedNotificationProvider` subclasses `DefaultMediaNotificationProvider` and overrides `getMediaButtons` to emit all five buttons in the notification action list — the stock provider only emits BACK/CENTRAL/FORWARD when those slots are filled, so the SECONDARY-slot chapter buttons would otherwise be dropped. The notification persists while paused (SYS-02). The notification channel is pre-created with `setBypassDnd(true)` and `lockscreenVisibility=PUBLIC` so the player can stay visible/interactive while DND is on — bypassDnd only takes effect once the user separately grants notification-policy access. **Limitations we accept**: the OEM media widget on Samsung One UI lays the row out as `[skip_back, prev_chapter, play, next_chapter, skip_fwd]` rather than the in-app `[prev, skip_back, play, skip_fwd, next]` order; and `setEnabled(false)` on a CommandButton causes `getCustomLayoutFromMediaButtonPreferences` to filter the button out entirely (not gray it), so the next-chapter button cannot be shown visually disabled when there is no adjacent chapter — taps just no-op via the wrapper. `onTaskRemoved` keeps the service alive while media is loaded and fires a non-blocking `ProgressWriter.writeOnce()` to bound progress loss on OEMs that skip `onDestroy`. `onDestroy` synchronously flushes ProgressWriter before releasing the player.

### Packages

| Package | Role |
|---------|------|
| `playback/` | `PlaybackService`, `PlaybackController` (singleton coroutine handle around a `MediaController`, all calls bounce through `@MainDispatcher`), `ProgressWriter` (5s ticker + transition-immediate writes, `runBlocking` flush on destroy), `CurrentBook` (process-global source-context stamp read by ProgressWriter), `MediaSourceConfig`, `AudioConfig`, `PlaybackState`. |
| `library/` | `ScanOrchestrator` (mutex-guarded incremental scan: walks tree, skips chapters whose `(uri, sizeBytes, displayName, parentFolderUri)` signature is unchanged, batches upserts at 25 rows or 250ms, prunes orphans, then `fixupHasDirectAudio()`), `LibraryRepository` (chapter-centric writes; `library_items` rows are created lazily by playback, never by scan — LIB-12), `ScanState`, `TreeNode`, `AlbumGroup`, `RecentItemUi`. |
| `library/scan/` | `TreeScanner` (`DocumentsContract.query` directly — never `DocumentFile.listFiles`; max depth 8, cycle protection via visited docId set; `parentFolderUri` built once per folder via `buildDocumentUriUsingTree` for stable cross-sibling equality), `ScanModels`, `NaturalOrderComparator`. |
| `library/metadata/` | `MetadataExtractor` (wraps `MediaMetadataRetriever`), `AudioMetadata`, `CoverCache` (filesystem cache keyed by chapter URI or folder URI). |
| `data/entity/` | `LibraryItemEntity`, `ChapterEntity`, `FolderEntity`, `ProgressEntity`. |
| `data/dao/` | `LibraryItemDao`, `ChapterDao`, `FolderDao`, `ProgressDao` — Flow + suspend. |
| `data/db/` | `AppDatabase` (Room v4, exports schemas), `Converters`. |
| `prefs/` | `UserPrefs` (skip durations, lastBookId, rootTreeUri, libraryViewMode, folderPathStack, smartRewindEnabled), `UserPrefsRepository` (DataStore-backed Flow), `UserPrefsKeys`. |
| `di/` | Hilt modules: `DatabaseModule`, `PlayerModule`, `PlaybackControllerModule`, `LibraryModule`, `PrefsModule`, `DispatcherModule` (defines `@IoDispatcher` + `@MainDispatcher` qualifiers). |
| `ui/nav/` | `Routes` (sealed `NavKey`: `Library`, `Player`, `Settings`, `LibraryItemDetail(sourceType, sourceKey)`), `MusicNavHost` (Navigation3 `NavDisplay` with both `rememberSaveableStateHolderNavEntryDecorator` AND `rememberViewModelStoreNavEntryDecorator` — the latter is mandatory so stacked `LibraryItemDetail` entries don't share VM state). The `Routes.Player` entry carries `NavDisplay.transitionSpec` / `popTransitionSpec` / `predictivePopTransitionSpec` metadata so the full player slides up from the bottom on push and slides back down on pop — the predictive variant is required so the system back gesture matches the down-arrow tap (Nav3 routes gesture-driven pops through a separate spec and otherwise falls back to a cross-fade). |
| `ui/screens/library/` | `LibraryScreen` + `LibraryViewModel`, grid/list cards, view-mode toggle. Home tab renders the Continue Listening rail vertically centered between the top app bar and the mini-player; the full Player is reached via the persistent mini-player tap, not via a Home CTA. |
| `ui/screens/detail/` | `LibraryItemDetailScreen` + VM, `DetailHeader`, `ChapterRow`. |
| `ui/screens/player/` | `PlayerScreen` + VM, `ChapterBottomSheet`, `SpeedPickerBottomSheet`, `PlayerFormatters`. Player layout (top→bottom): hero cover, weighted spacer, tappable chapter-title row (opens `ChapterBottomSheet`), scrubber with three-column time row (elapsed · whole-book remaining · `–chapter remaining` with en-dash), transport (prev-chapter · skip-back · play/pause · skip-forward · next-chapter), speed pill. The skip-back/skip-forward buttons render `Icons.Rounded.Replay{5,10,30}` / `Forward{5,10,30}` picked live from `UserPrefs` skip durations; unknown values (e.g. 60s) fall back to the numberless `Icons.Rounded.Replay` / `Forward`. The chapter title uses a custom ticker (`ScrollingChapterText`) instead of `basicMarquee`: it measures natural text width via `TextMeasurer`, renders two copies with a 48dp gap, and animates `translationX` from `0 → textWidth + gap` then snaps back (one cycle = same glyphs return to the left edge). Both edges get a 16dp horizontal-gradient fade (`BlendMode.DstIn` on an offscreen layer); the left fade is suppressed while the offset is at rest so short pauses at the start of each cycle don't show a stub-fade on the first character. |
| `ui/screens/settings/` | `SettingsScreen` + VM (skip durations, smart rewind toggle, library folder swap). |
| `ui/components/` | `CoverArt` (single source of truth for cover rendering — when no real cover is available it picks one of three fallback tiers via `BoxWithConstraints` on the drawn side: `<64dp` gradient only, `<200dp` gradient + centered serif initial letter, `≥200dp` gradient + serif title and sans author overlay with typography scaled to size — callers just pass `title`/`author`, the tier choice is internal), `GeneratedCovers` (registry of bundled fallback `.webp` backgrounds in `res/drawable-nodpi/`; each entry is `(drawable, textColor)` and the seed→index mapping is `paletteSeed % palettes.size` — list order is stable, do NOT reorder existing entries or every coverless book gets reshuffled), `CoverPickerSheet`, `EmptyState`, `MiniPlayer` + `MiniPlayerViewModel` (persistent bar mounted in `LibraryScreen`'s `bottomBar` above the Home/Library `NavigationBar`; renders only while a book is loaded; tap opens the full Player; skip-back icon and seek amount are both driven live from the user's skip-back pref). |
| `ui/util/` | `FileNames.kt` — `String.stripAudioExtension()`. Whitelist-based (`mp3, m4a, m4b, m4p, mp4, flac, ogg, oga, opus, wav, aac, wma, alac, aif, aiff`) so titles with incidental dots like "Vol. 1" survive untouched. Apply at every user-facing display site (library rows + grid, Continue Listening, detail header + chapter rows, Player hero/chapter, ChapterBottomSheet, MiniPlayer, cover-picker label, and `PlaybackController.buildChapterMetadata` `setTitle` / `setDisplayTitle` for the system notification). DB rows still hold the raw `displayName` — stripping is display-only so scan/sort/match keys are unchanged. |
| `ui/theme/` | Material 3 expressive theme (uses `MaterialExpressiveTheme` / `MaterialShapes` / `MotionScheme` from `androidx.compose.material3:material3` 2026.04.01 — there is no separate `:material3-expressive` artifact; see [app/build.gradle.kts](app/build.gradle.kts) comment). |

**Icon convention:** every icon in the app is sourced from `androidx.compose.material.icons.rounded.*` (or `automirrored.rounded.*` for RTL-aware glyphs). Do not introduce `outlined`, `filled`, or `sharp` variants — keep the visual family consistent. The Rounded variant of Play/Pause/SkipNext/SkipPrevious is already filled, so it doubles as the "filled" play/pause aesthetic without breaking the rule.

### Persistence schema (Room v4)

Chapter-centric — there is no `bookId` foreign key. The `library_items` row is a lightweight per-source-key façade created lazily by playback.

- **`library_items`** — `(id, sourceType, sourceKey, title, author, coverPath, coverOverrideUri, coverPaletteSeed, playbackSpeed, addedAt, lastPlayedAt)`. Unique index on `(sourceType, sourceKey)`. `sourceType` is `"FOLDER"` (`sourceKey` = folder URI string) or `"ALBUM"` (`sourceKey` = `"$albumArtist::$album"`).
- **`chapters`** — `(id, uri, parentFolderUri, displayName, trackNumber, discNumber, album, albumArtist, artist, title, durationMs, sizeBytes)`. Unique index on `uri`. `sizeBytes` (added in v3→v4) is the SAF `COLUMN_SIZE` and powers the incremental-scan freshness check.
- **`folders`** — `(folderUri PK, parentFolderUri, displayName, hasDirectAudio)`. `hasDirectAudio` is set by `fixupHasDirectAudio()` at scan completion and gates the Play-folder button.
- **`progress`** — `(chapterUri PK, positionMs, lastSourceType, lastSourceKey, updatedAt)`. Single source of truth for resume position. `LibraryRepository.rekeyOrphanedProgress` is invoked before deleting orphan chapter rows so progress survives a SAF root swap when album metadata still matches (LIB-03).

Migrations live in [AppDatabase.kt](app/src/main/java/com/nehagupta/audiobook/data/db/AppDatabase.kt) and `MIGRATION_2_3` performs a sanctioned data wipe (chapter-centric reshape — no real users at the time).

### Playback control flow

1. UI (e.g. Continue Listening tap, Detail Resume CTA, chapter-row tap) calls `PlaybackController.playFromChapter(sourceType, sourceKey, libraryItemId, chapters, chapterUri, startPositionMs)` via a ViewModel that pre-fetched `chapters` from `LibraryRepository`.
2. Controller stamps `CurrentBook` (so ProgressWriter knows what to persist), eagerly bumps `library_items.lastPlayedAt` (so the Continue Listening rail reorders without waiting for a tick), persists `lastBookId` in prefs, caches the ordered chapter URI list (so `PlaybackState.activeChapterUri` can be derived from `currentMediaItemIndex`), builds `MediaItem`s with **both** `setUri` and `setMediaId` set to the chapter URI string (ProgressWriter's mediaId fallback depends on this — RESEARCH Pitfall 2) plus `MediaMetadata` (book title, author, chapter `displayTitle`, artwork URI) so the system notification / lock screen render real book identity instead of the raw URI, then `setMediaItems / prepare / play` on the main looper. The artwork URI resolves through `coverArtworkUri()`: `coverOverrideUri` → `coverPath` (`file://` from `LibraryRepository.coverPathForLibraryItem`) → bundled gradient drawable as `android.resource://<pkg>/<resId>` from `GeneratedCovers.forSeed(item.coverPaletteSeed)`, so coverless books surface the same gradient on the lock screen / notification that the in-app `CoverArt` shows (text overlay is intentionally not baked in — Media3 renders title/artist itself).
3. `prepareForResume(...)` is the cold-launch variant: same setup, but no `play()` and no `lastPlayedAt` bump — the user taps the play button to start.
4. **Smart rewind on resume (P14):** `PlaybackController.pause()` / the pause branch of `togglePlayPause()` stamps `pauseStartMs`. On `resume()` / the play branch of `togglePlayPause()`, `applySmartRewindIfNeeded()` computes elapsed pause time and seeks back before calling `play()`: < 5s → 1s, 5–20s → 3s, 20s+ → 6s. No-ops when `pauseStartMs` is null (cold-launch restore, fresh `playFromChapter`) or when `smartRewindEnabled` is off in settings.
5. `ProgressWriter` (attached in `PlaybackService.onCreate`) listens to player events: 5s ticker while playing, immediate write on `onIsPlayingChanged(false)` / `onMediaItemTransition`. SLA: ≤5s of progress lost on Force Stop.
5. `onPlayerError` (chapter file revoked / missing) clears the playlist and emits a one-shot `PlaybackErrorEvent.ChapterUnavailable` on `PlaybackController.errors` for the UI Snackbar.

### Planning artifacts

The repo includes a [.planning/](.planning/) GSD workflow tree (`PROJECT.md`, `REQUIREMENTS.md`, `ROADMAP.md`, `STATE.md`, per-phase research/plans/summaries under `phases/`). Inline references like `PLY-08`, `LIB-12`, `SYS-02`, `LIB-03` in code comments are requirement IDs from `REQUIREMENTS.md` — search there when a comment cites one and you need the full rationale.

<!-- GSD:project-start source:PROJECT.md -->
## Project

**Music — Local Audiobook Player**

An Android audiobook player for local files you've downloaded yourself (not Audible). It handles the messy reality of audiobook files — sometimes a single big m4b, sometimes a folder of mp3 chapters — and presents them with the polish of a commercial player: per-book progress, configurable skip controls, variable speed, lock-screen controls that don't disappear the moment you pause. Built for personal use first, with the door left open to ship on Play Store later.

**Core Value:** **Open the app, tap a book, hear it pick up exactly where you left off — every time, with no friction.** Resume reliability is the one thing that cannot fail. Everything else (UI polish, format support, library views) is supporting cast.

### Constraints

- **Tech stack**: Kotlin + Jetpack Compose, single `:app` module — Already scaffolded; no plan to introduce additional modules unless complexity demands it
- **Tech stack**: AGP 9.2 / Kotlin 2.3.21 / Gradle 9.4.1 / JDK 21 — Pinned; documented coupling in CLAUDE.md must be respected when adding deps
- **Compatibility**: minSdk 24, targetSdk 36 — User's device is modern but minSdk 24 keeps the door open for older devices if anyone else uses the app
- **Audio engine**: Use AndroidX Media3 (ExoPlayer + MediaSession) — Standard for modern Android audio, handles all required formats, integrates with system media controls
- **Storage**: Storage Access Framework (SAF) for file access — Required by Android 11+ scoped storage; avoids `READ_EXTERNAL_STORAGE` permission churn
- **Distribution**: APK sideload for MVP; design for Play Store eligibility later — Avoid behaviors that would block Play Store submission
- **Privacy**: No network access in MVP — App is fully offline; no analytics, no cover art lookup, no cloud features
- **Workflow**: Develop via Claude Code + CLI; build/install on physical device for visual testing — No Android Studio in the loop, no IDE preview
- **Install workflow**: `adb install --user 0` on the test device — Samsung DUAL_APP otherwise clones the install
<!-- GSD:project-end -->

<!-- GSD:stack-start source:research/STACK.md -->
## Technology Stack

## Recommended Stack
### Core Technologies
| Technology | Version | Purpose | Why Recommended |
|------------|---------|---------|-----------------|
| AndroidX Media3 ExoPlayer | 1.10.0 | Audio engine — decode/play mp3, m4a, m4b | Only officially-supported successor to the legacy ExoPlayer. Handles variable speed, gapless playback, audio focus, and all required formats. 1.10.0 is the current stable (March 26, 2026). |
| AndroidX Media3 MediaSession | 1.10.0 | MediaSession / system media controls | Replaces MediaSessionCompat. Bundled with Media3, integrates with ExoPlayer directly. MediaSessionService provides the foreground service + lock-screen notification automatically. |
| AndroidX Room | 2.8.4 | Library DB — books, chapters, progress | Stable, Kotlin-first, suspend/Flow DAO support. KSP-only in 2.x (no KAPT). Room 3.0 is alpha — wait for stable. 2.8.4 released November 2025. |
| KSP (Kotlin Symbol Processing) | 2.3.6 | Annotation processor for Room + Hilt | Replaces KAPT. Required for Room 2.x and Hilt with Kotlin 2.x. Version 2.3.6 is verified compatible with Kotlin 2.3.21. KSP1 is NOT compatible with Kotlin 2.3+ — KSP2 (default since KSP 2.0.0) is required. |
| Hilt | 2.59.1 | Dependency injection | Google-endorsed, compile-time safe. 2.59+ is the first version whose Gradle plugin supports AGP 9.0 (dropped AGP 8 support). Required version for this toolchain. |
| androidx.hilt:hilt-navigation-compose | 1.2.0 | hiltViewModel() in Compose nav destinations | Standard bridge between Hilt and Compose Navigation. Stable. |
| Coil | 3.4.0 | Cover art image loading in Compose | Best-in-class Kotlin/Compose image loader. Uses coroutines natively. Custom Fetcher API is how you load embedded album art (see below). 3.4.0 released February 2026. |
| AndroidX Navigation3 | 1.1.1 | In-app navigation | NEW Compose-first navigation (stable November 2025, 1.1.1 released April 2026). Replaces navigation-compose's retrofitted API with purpose-built back-stack control. Simple push/pop list model. |
| Kotlin Coroutines + Flow | bundled with Kotlin 2.3.21 | Async file scanning, DB queries, state | The standard Android async primitive. Flow for reactive state, Dispatchers.IO for scanning. No external version needed beyond Kotlin stdlib. |
### Supporting Libraries
| Library | Version | Purpose | When to Use |
|---------|---------|---------|-------------|
| androidx.media3:media3-exoplayer | 1.10.0 | Core ExoPlayer playback engine | Always — the audio engine |
| androidx.media3:media3-session | 1.10.0 | MediaSession + MediaSessionService + notification | Always — lock-screen controls, foreground service |
| androidx.media3:media3-common | 1.10.0 | Shared Media3 types (MediaItem, PlaybackParameters, etc.) | Transitive dep, but declare explicitly |
| androidx.media3:media3-ui | 1.10.0 | DefaultMediaNotificationProvider, icon resources | Only if you want the default Media3 notification styling; can omit and build your own |
| androidx.room:room-runtime | 2.8.4 | Room runtime | Always |
| androidx.room:room-ktx | 2.8.4 | Kotlin extensions (suspend DAO, Flow DAO) | Always — enables `suspend fun` and `Flow<>` in DAOs |
| androidx.room:room-compiler (KSP) | 2.8.4 | Room code generation | Build-only; declared as `ksp(...)` |
| androidx.datastore:datastore-preferences | 1.2.1 | User preferences (skip durations, default speed) | For small, flat key-value settings. NOT for per-book progress — use Room for that. |
| com.google.dagger:hilt-android | 2.59.1 | Hilt runtime | Always |
| com.google.dagger:hilt-android-compiler (KSP) | 2.59.1 | Hilt code generation | Build-only; declared as `ksp(...)` |
| io.coil-kt.coil3:coil-compose | 3.4.0 | AsyncImage composable | Always — cover art in list/grid/player |
| io.coil-kt.coil3:coil-core | 3.4.0 | Custom Fetcher for embedded album art | Needed when building a MediaMetadataRetrieverFetcher |
| androidx.navigation3:navigation3-runtime | 1.1.1 | Navigation3 back stack | Always |
| androidx.navigation3:navigation3-ui | 1.1.1 | Navigation3 NavDisplay composable | Always |
| androidx.documentfile:documentfile | 1.1.0 | DocumentFile wrapper for SAF URIs | Use for simple single-URI access. For bulk tree enumeration, drop to DocumentsContract directly for 25-50x faster IPC. |
| com.google.guava:guava | (transitive via Media3) | ListenableFuture support in MediaSession callbacks | Don't add directly; transitive. Wrap with `kotlinx-coroutines-guava` if you need to await a ListenableFuture from Kotlin. |
| org.jetbrains.kotlinx:kotlinx-coroutines-guava | 1.10.x | `ListenableFuture.await()` bridge | Needed to bridge Media3's Java ListenableFuture callbacks into Kotlin coroutines |
### Development Tools
| Tool | Purpose | Notes |
|------|---------|-------|
| KSP 2.3.6 | Annotation processing for Room + Hilt | Applied via `id("com.google.devtools.ksp") version "2.3.6"` in build.gradle.kts. Must NOT use KAPT — incompatible with Kotlin 2.3+ |
| Compose BOM 2026.04.01 | Pin all androidx.compose.* versions | Already pinned. Do not declare individual Compose versions — let BOM resolve them. |
| AGP 9.2.0 / Gradle 9.4.1 / JDK 21 | Build toolchain | Pinned. Kotlin is applied via built-in AGP mechanism — do NOT apply `org.jetbrains.kotlin.android` plugin. Use only `org.jetbrains.kotlin.plugin.compose`. |
## Installation
## Alternatives Considered
| Recommended | Alternative | Why Not |
|-------------|-------------|---------|
| Media3 ExoPlayer | Legacy MediaPlayer | MediaPlayer has no playlist, no playback speed control pre-API 23 (our minSdk is 24 so speed works, but API is primitive), no MediaSession integration. Cannot meet requirements without massive custom code. Do not use. |
| Media3 ExoPlayer | legacy ExoPlayer (com.google.android.exoplayer2) | Deprecated in 2023. Package renamed to androidx.media3. Same library, old coordinates are abandoned. Do not use. |
| Media3 MediaSession | MediaBrowserServiceCompat (media-compat) | Deprecated pattern. Media3 MediaSessionService subsumes it cleanly. Using compat layer would require bridging two APIs. Do not use. |
| Room 2.8.4 | SQLDelight | SQLDelight is excellent but adds KMP ceremony unnecessary for a single-Android-module app. Room's suspend/Flow DAO is idiomatic Kotlin Android. SQLDelight is the better pick only if you plan cross-platform. |
| Room 2.8.4 | DataStore (for library/progress) | DataStore is correct for flat key-value settings (skip duration, speed default). It is NOT a relational store — querying "books by recent play date" requires relational queries. Use Room for structured data, DataStore for preferences. |
| Room 2.8.4 | Room 3.0-alpha | Room 3.0 is in alpha as of April 2026. New package, new APIs, breaking changes from 2.x. Wait for stable. |
| Hilt | Koin | For a single-module app Koin's runtime lookup overhead is small, but Hilt provides compile-time safety (broken graph = build error, not crash). Hilt is also the Google Architecture Guide default, meaning all AndroidX ViewModel/Nav integration is tested against it. On this specific project, Hilt 2.59.1's required minimum for AGP 9 is a hard gate — use it. |
| Hilt | Manual DI | Manual DI is viable at this scope but breaks down when the MediaSessionService (a different process entry point) needs dependencies. Hilt's service injection (@AndroidEntryPoint on the Service class) handles this cleanly. |
| Navigation3 1.1.1 | navigation-compose 2.9.8 | nav-compose 2.9.8 is still stable and battle-tested. Nav3 1.1.1 is stable since November 2025 and is purpose-built for Compose. For a new greenfield project starting in 2026, Nav3 is the forward path. The simple push/pop list model is a better fit for an audiobook app's shallow navigation (Library → Book detail → Player is just three keys on a stack). |
| Coil 3.4.0 | Glide | Glide is Java-first, larger, and its Compose integration is a third-party addon. Coil is Kotlin-native, coroutine-backed, and has first-class Compose support. For embedded art, Coil's custom Fetcher API is exactly the hook needed. |
| Coil 3.4.0 | Picasso | Abandoned for modern Android. No Compose integration. Do not use. |
| Media3 MetadataRetriever | android.media.MediaMetadataRetriever | Both can extract embedded album art (`getEmbeddedPicture()`). Prefer android.media.MediaMetadataRetriever for album art at scan time because it is simpler (synchronous byte array, wrap in Dispatchers.IO). Media3's MetadataRetriever is better for extracting track counts and Timeline; use it for the m4b chapter spike (see below). |
| KSP | KAPT | KAPT is not compatible with Kotlin 2.x. KSP is the only processor option with this toolchain. |
## What NOT to Use
| Avoid | Why | Use Instead |
|-------|-----|-------------|
| `org.jetbrains.kotlin.android` Gradle plugin | AGP 9 rejects it — built-in Kotlin is now part of AGP itself. Applying the old plugin causes a build error. | Remove it; AGP 9.2 handles Kotlin compilation automatically. |
| `kotlinOptions { jvmTarget = "21" }` block | Does not exist in AGP 9. JVM target follows `compileOptions { sourceCompatibility / targetCompatibility }`. | Set `compileOptions { sourceCompatibility = JavaVersion.VERSION_21 }` — that propagates to Kotlin. |
| `composeOptions { kotlinCompilerExtensionVersion = "..." }` | Compose Compiler is now a Kotlin plugin (`org.jetbrains.kotlin.plugin.compose`), not an AGP option. This block is no longer valid. | Apply `id("org.jetbrains.kotlin.plugin.compose")` plugin; the BOM controls Compose versions. |
| KAPT annotation processing | Incompatible with Kotlin 2.x. Will not compile. | KSP only: `ksp("androidx.room:room-compiler:...")` and `ksp("com.google.dagger:hilt-android-compiler:...")`. |
| `com.google.android.exoplayer2.*` imports | Legacy ExoPlayer package, abandoned since Media3 stable (2023). | `androidx.media3.*` |
| `android.support.v4.media.session.MediaSessionCompat` / `MediaBrowserServiceCompat` | Deprecated compat layer. Media3's MediaSession supersedes it fully. | `androidx.media3.session.MediaSession` + `MediaSessionService` |
| `android.media.MediaPlayer` | Primitive API, no built-in playlist, no MediaSession, unreliable speed on older devices, no audio focus management. | `androidx.media3.exoplayer.ExoPlayer` |
| `PlayerNotificationManager` (old ExoPlayer) | Deprecated. Media3's `MediaSessionService` publishes the notification automatically when the session is active. | `MediaSessionService` — notification is managed automatically. |
| FFmpeg for metadata/format support | Adds ~10 MB to APK, requires native build pipeline, complex licensing (LGPL/GPL). mp3 and m4a/m4b are natively supported by Android and ExoPlayer without it. | `MediaMetadataRetriever` for album art + tag reads; Media3 `MetadataRetriever` for track timeline. |
| `DocumentFile.listFiles()` in a recursive tree walk | Extremely slow for large trees. Each call is two IPC hops. On a 300-file library it can take several seconds. | `DocumentsContract.query()` directly on the tree URI with `COLUMN_DOCUMENT_ID`, `COLUMN_MIME_TYPE`, `COLUMN_DISPLAY_NAME`. One query returns all children at once. |
| Room 3.0-alpha (`androidx.room3:*`) | Alpha quality, new package, breaking API changes. Not production-ready as of April 2026. | Room 2.8.4 |
## Domain-Specific Implementation Notes
### Audio Engine: Media3 1.10.0
### Persistence: Room 2.8.4
- `Book` table: id, title, author, folderUri (SAF tree URI string), coverOverrideUri, playbackSpeed, lastChapterIndex, lastPositionMs, addedAt, lastPlayedAt
- `Chapter` table: id, bookId (FK), displayName, uri (SAF doc URI string), trackNumber, durationMs, orderIndex
- Progress is stored in the `Book` row (lastChapterIndex + lastPositionMs) — no separate progress table needed for MVP.
### Persistence: DataStore 1.2.1 (for preferences only)
- Default skip-back duration (10/30/60 s)
- Default skip-forward duration (10/30/60 s)
- Last-opened bookId (for resume-on-launch)
- Library grid vs list view preference
### Storage Access Framework
### Metadata: Album Art + Tags
### Dependency Injection: Hilt 2.59.1
- `@HiltAndroidApp` on `Application` subclass
- `@AndroidEntryPoint` on `MainActivity` and `PlaybackService`
- `@HiltViewModel` on all ViewModels
- `hiltViewModel()` at Compose call sites (requires `hilt-navigation-compose:1.2.0`)
- `SingletonComponent` for MediaSession/ExoPlayer lifecycle (they outlive any single Activity)
### Navigation: Navigation3 1.1.1
## Version Compatibility Matrix
| Package | Version | Compatible With | Notes |
|---------|---------|-----------------|-------|
| AGP | 9.2.0 | Gradle 9.4.1, JDK 21, Kotlin 2.3.21 | AGP 9 requires Gradle ≥ 9.4.1 and JDK 21. AGP 9.2 ships built-in Kotlin; do NOT apply kotlin-android plugin. |
| Kotlin | 2.3.21 | AGP 9.2, KSP 2.3.6 | KSP1 not compatible; KSP2 (default since KSP 2.0) required. |
| KSP | 2.3.6 | Kotlin 2.3.21 | Version numbering is now independent of Kotlin version. `2.3.6` is current stable for Kotlin 2.3.21. |
| Hilt | 2.59.1 | AGP 9.0+, KSP 2.3.6, Kotlin 2.3.21 | Hilt 2.59+ is required for AGP 9 support. Earlier Hilt versions will fail. |
| Room | 2.8.4 | KSP 2.3.6, Kotlin 2.3.21 | KSP-only since 2.6.x. `ksp(room-compiler)` required. |
| Media3 | 1.10.0 | minSdk 24, targetSdk 36, Kotlin 2.3.21 | No known compatibility issues. Guava is a transitive dependency; use kotlinx-coroutines-guava to bridge ListenableFuture. |
| Coil | 3.4.0 | Kotlin 2.3.21, Compose BOM 2026.04.01 | Coil 3.x uses `io.coil-kt.coil3` group (not `io.coil-kt`). Different artifact coordinates from Coil 2.x. |
| Navigation3 | 1.1.1 | Compose BOM 2026.04.01 | ViewModel integration with Nav3 + Hilt uses `rememberScoped` pattern, NOT `hiltViewModel()` directly — verify exact API before coding navigation. |
| DataStore | 1.2.1 | Kotlin 2.3.21 | Stable. No compatibility concerns. |
| compileSdk / targetSdk | 36 | FOREGROUND_SERVICE_MEDIA_PLAYBACK permission required | Targeting API 36 requires declaring `FOREGROUND_SERVICE_MEDIA_PLAYBACK` in manifest. |
## Sources
- Official AndroidX Media3 releases page — version 1.10.0 stable (March 26, 2026): https://developer.android.com/jetpack/androidx/releases/media3
- Context7 `/androidx/media` — MediaSession background service pattern, PlaybackParameters API, MetadataRetriever API (HIGH confidence)
- Android Developers: background-playback — notification persistence, 10-minute foreground timeout, FOREGROUND_SERVICE_MEDIA_PLAYBACK permission: https://developer.android.com/media/media3/session/background-playback
- Official AndroidX Room releases page — version 2.8.4 stable (November 2025): https://developer.android.com/jetpack/androidx/releases/room
- Room 3.0 announcement blog (alpha, not production-ready): https://android-developers.googleblog.com/2026/03/room-30-modernizing-room.html
- Official AndroidX DataStore releases page — version 1.2.1 stable (March 2026): https://developer.android.com/jetpack/androidx/releases/datastore
- Coil changelog — version 3.4.0 stable (February 24, 2026): https://coil-kt.github.io/coil/changelog/
- Official AndroidX Navigation3 releases page — version 1.1.1 stable (April 22, 2026): https://developer.android.com/jetpack/androidx/releases/navigation3
- Official AndroidX Navigation releases page — navigation-compose 2.9.8 stable: https://developer.android.com/jetpack/androidx/releases/navigation
- KSP releases — 2.3.6 for Kotlin 2.3.21, KSP1 incompatible with Kotlin 2.3+: https://github.com/google/ksp/releases
- Hilt 2.59.1 — first version with AGP 9 support: https://javadoc.io/doc/com.google.dagger/hilt-android/latest/index.html; confirmed via AGP 9 migration guide
- CommonsWare SAF series — DocumentsContract vs DocumentFile performance (25-50x IPC overhead): https://commonsware.com/blog/2019/11/23/scoped-storage-stories-documentscontract.html
- Android Developers: retrieving-metadata — MetadataRetriever API for track groups + timeline: https://developer.android.com/media/media3/exoplayer/retrieving-metadata
- Context7 `/websites/dagger_dev_hilt` — Hilt @AndroidEntryPoint, SingletonComponent patterns (HIGH confidence)
- Context7 `/coil-kt/coil` — Custom Fetcher API in Coil 3 (HIGH confidence)
<!-- GSD:stack-end -->

<!-- GSD:conventions-start source:CONVENTIONS.md -->
## Conventions

Conventions not yet established. Will populate as patterns emerge during development.
<!-- GSD:conventions-end -->

<!-- GSD:architecture-start source:ARCHITECTURE.md -->
## Architecture

Architecture not yet mapped. Follow existing patterns found in the codebase.
<!-- GSD:architecture-end -->

<!-- GSD:skills-start source:skills/ -->
## Project Skills

| Skill | Description | Path |
|-------|-------------|------|
| frontend-design | Create distinctive, production-grade frontend interfaces with high design quality. Use this skill when the user asks to build web components, pages, or applications. Generates creative, polished code that avoids generic AI aesthetics. | `.claude/skills/frontend-design/SKILL.md` |
<!-- GSD:skills-end -->

<!-- GSD:profile-start -->
## Developer Profile

> Profile not yet configured. Run `/gsd-profile-user` to generate your developer profile.
> This section is managed by `generate-claude-profile` -- do not edit manually.
<!-- GSD:profile-end -->
