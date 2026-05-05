---
phase: 02-playback-service
plan: "02"
subsystem: playback
tags: [progress, room, lifecycle, player-listener, ply-08, ply-11]
requires:
  - 02-01 (PlaybackService + ExoPlayer Hilt singleton)
  - 01-02 (ProgressEntity + ProgressDao with upsert)
  - 01-04 (DispatcherModule with @IoDispatcher)
provides:
  - ProgressWriter (Player.Listener, @Singleton) — 5s checkpoint + synchronous flush
  - CurrentBook (object, AtomicLong) — process-singleton bookId holder
  - PlaybackService onCreate/onDestroy/onTaskRemoved progress wiring
affects:
  - app/src/main/java/com/nehagupta/audiobook/playback/PlaybackService.kt
tech-stack:
  added: []
  patterns:
    - Player.Listener for state-driven persistence
    - runBlocking in Service.onDestroy as the load-bearing flush for PLY-08
    - withContext(Dispatchers.Main) to sample player state, @IoDispatcher for DAO
key-files:
  created:
    - app/src/main/java/com/nehagupta/audiobook/playback/CurrentBook.kt
    - app/src/main/java/com/nehagupta/audiobook/playback/ProgressWriter.kt
  modified:
    - app/src/main/java/com/nehagupta/audiobook/playback/PlaybackService.kt
decisions:
  - 5s ticker chosen over event-only writes — bounds Force-Stop loss to ~5s, well inside PLY-08's 10s SLA
  - runBlocking in onDestroy is intentional — single SQLite upsert (~<50ms), no second chance for PLY-08
  - onTaskRemoved uses non-blocking launch (not flush) — avoids ANR if IO dispatcher is busy on OEMs that kill the process on task swipe
metrics:
  duration: ~6 minutes
  tasks_completed: 3
  files_changed: 3
  completed: 2026-04-28
---

# Phase 02 Plan 02: Progress Writer Summary

ProgressWriter persists `(fileIndex, positionMs)` to the Room `progress` table on a 5-second debounced ticker while playing, immediately on pause / `onMediaItemTransition` (PLY-11) / IDLE / ENDED, and synchronously on `PlaybackService.onDestroy` before `player.release()` — structurally guaranteeing PLY-08's 10-second loss-on-Force-Stop SLA.

## What Shipped

### CurrentBook.kt (new, 33 lines)
Process-singleton holder backed by `AtomicLong` with -1 sentinel for unset.
- `get(): Long?` — null when no book loaded
- `set(bookId: Long)` — required ≥0
- `clear()`

Implemented as a Kotlin `object` (not Hilt @Singleton) so the smoke harness in 02-04 and Phase 4/5 selection code can set it without DI plumbing; reads from the Player.Listener and writes from the controller side never race.

### ProgressWriter.kt (new, 162 lines)
`@Singleton class ProgressWriter @Inject constructor(ProgressDao, @IoDispatcher CoroutineDispatcher) : Player.Listener`

Trigger model:
- `onIsPlayingChanged(true)` → `startTicker()` (5s loop)
- `onIsPlayingChanged(false)` → `stopTicker()` + immediate `writeOnce()`
- `onMediaItemTransition(...)` → immediate `writeOnce()` (PLY-11 file boundary)
- `onPlaybackStateChanged(STATE_IDLE | STATE_ENDED)` → `stopTicker()` + immediate `writeOnce()`

`writeOnce()` (public suspend) samples `currentMediaItemIndex` + `currentPosition` on `Dispatchers.Main` (where ExoPlayer was built), then upserts on the injected @IoDispatcher. `flush()` does the same but `runBlocking` for the onDestroy code path. `shutdown()` detaches and cancels the owned scope.

### PlaybackService.kt (modified)
- `@Inject lateinit var progressWriter: ProgressWriter`
- `onCreate`: `progressWriter.attach(player)` after MediaSession build
- `onTaskRemoved`: non-blocking `serviceScope.launch { progressWriter.writeOnce() }` if `CurrentBook.get() != null`, then existing SYS-03 keep-alive logic
- `onDestroy`: `progressWriter.flush()` → `progressWriter.shutdown()` → `serviceScope.cancel()` → `player.release()` → `mediaSession.release()`
- `serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)` for the task-swipe code path

## Commits

| Task | Commit | Message |
|------|--------|---------|
| 1 | 761dce4 | feat(02-02): add CurrentBook process-singleton holder for active bookId |
| 2 | ec750f5 | feat(02-02): add ProgressWriter Player.Listener with 5s ticker and synchronous flush |
| 3 | 7c1f976 | feat(02-02): wire ProgressWriter into PlaybackService lifecycle |

## Build Status

`./gradlew :app:assembleDebug` — **BUILD SUCCESSFUL**. APK at `app/build/outputs/apk/debug/app-debug.apk` (~17.7 MB). Hilt graph builds clean (KSP `hiltJavaCompileDebug` succeeded), confirming `ProgressWriter` is reachable from the `@AndroidEntryPoint` service.

One non-blocking compiler warning surfaced (Kotlin 2.3 future-compat advisory on the `@IoDispatcher` parameter annotation target — KT-73255). Pre-existing across the codebase wherever qualifier annotations are used on constructor parameters; not introduced by this plan and out of scope per executor scope-boundary rules.

## Deviations from Plan

### Auto-fixed Issues

**1. [Rule 1 - Bug] Fixed uncompilable `val` reassignment pattern in ProgressWriter writeOnce/flush**
- **Found during:** Task 2
- **Issue:** The plan's literal source declared `val fileIndex: Int` and `val positionMs: Long` outside a `withContext` block then assigned to them inside. Kotlin's `val` cannot be assigned in a separate statement after declaration without an initializer; this would not compile.
- **Fix:** Replaced with `withContext(Dispatchers.Main) { p.currentMediaItemIndex to p.currentPosition.coerceAtLeast(0L) }` returning a `Pair`, then `val (fileIndex, positionMs) = sample` destructure. Same semantics, compiles cleanly. Applied to both `writeOnce()` and `flush()`.
- **Files modified:** app/src/main/java/com/nehagupta/audiobook/playback/ProgressWriter.kt
- **Commit:** ec750f5

**2. [Rule 2 - Missing import] Added explicit `import kotlinx.coroutines.withContext`**
- **Found during:** Task 2
- **Issue:** Plan source used `kotlinx.coroutines.withContext(...)` fully-qualified inline; cleaner to import it once.
- **Fix:** Added single import line; calls now read `withContext(...)`.
- **Commit:** ec750f5

No architectural changes (Rule 4) were needed.

## Authentication Gates

None.

## Verified Acceptance Criteria

- [x] CurrentBook.kt exists; `object CurrentBook`, `AtomicLong`, `fun get(): Long?`, `fun set(bookId: Long)`, `fun clear()` all present
- [x] ProgressWriter.kt exists; tokens present: `class ProgressWriter @Inject constructor`, `Player.Listener`, `override fun onIsPlayingChanged`, `override fun onMediaItemTransition`, `override fun onPlaybackStateChanged`, `progressDao.upsert`, `@IoDispatcher`, `fun flush()`, `PERIODIC_FLUSH_MS`, `5_000L`, `@Singleton`
- [x] PlaybackService.kt contains: `progressWriter: ProgressWriter`, `progressWriter.attach(player)`, `progressWriter.flush()`, `progressWriter.shutdown()`, `progressWriter.writeOnce()`, `serviceScope.launch`
- [x] `flush()` in `onDestroy` precedes `player.release()` (lines 88–95 of PlaybackService.kt)
- [x] `writeOnce()` invocation inside `onTaskRemoved` (line 73)
- [x] `:app:assembleDebug` clean; APK produced

## Manual UAT — Deferred to 02-04

Per plan acceptance criterion 5, end-to-end DB-after-kill verification will be performed by the smoke harness in 02-04. Procedure (recorded for the next agent):

1. `adb install --user 0 -r app/build/outputs/apk/debug/app-debug.apk`
2. Launch 02-04 smoke harness, play an mp3 30+ seconds, then pause
3. Wait 6 seconds (one ticker interval + margin)
4. `adb shell am force-stop com.nehagupta.audiobook`
5. `adb shell "run-as com.nehagupta.audiobook sqlite3 /data/data/com.nehagupta.audiobook/databases/music.db 'SELECT bookId,fileIndex,positionMs,updatedAt FROM progress;'"`
6. Expect a row with `positionMs` within ±5000ms of paused position. Record the row in 02-04 SUMMARY.

## Self-Check: PASSED

- FOUND: app/src/main/java/com/nehagupta/audiobook/playback/CurrentBook.kt
- FOUND: app/src/main/java/com/nehagupta/audiobook/playback/ProgressWriter.kt
- FOUND: app/src/main/java/com/nehagupta/audiobook/playback/PlaybackService.kt (modified)
- FOUND: 761dce4 (CurrentBook)
- FOUND: ec750f5 (ProgressWriter)
- FOUND: 7c1f976 (PlaybackService wiring)
- BUILD: :app:assembleDebug SUCCESSFUL
