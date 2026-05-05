package com.nehagupta.audiobook.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.nehagupta.audiobook.data.dao.LibraryItemDao
import com.nehagupta.audiobook.data.entity.ChapterEntity
import com.nehagupta.audiobook.data.entity.LibraryItemEntity
import com.nehagupta.audiobook.di.MainDispatcher
import com.nehagupta.audiobook.library.LibraryRepository
import com.nehagupta.audiobook.ui.components.GeneratedCovers
import com.nehagupta.audiobook.ui.util.stripAudioExtension
import java.io.File
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Coroutine-friendly handle to PlaybackService. Holds a single MediaController bound to
 * the service's MediaSession. Hilt @Singleton — same instance across ViewModels.
 *
 * All Player API calls must run on the application's "looper" thread (Main here, since
 * the controller is built with the application context). We bounce through @MainDispatcher
 * for every operation that touches the MediaController.
 *
 * Connection lifecycle:
 *  - connect() is idempotent; first call awaits the ListenableFuture; subsequent calls
 *    return the existing controller.
 *  - release() can be called on app process shutdown (Phase 4/5 will own this).
 */
@Singleton
class PlaybackController @Inject constructor(
    @ApplicationContext private val context: Context,
    @MainDispatcher private val mainDispatcher: CoroutineDispatcher,
    private val libraryItemDao: LibraryItemDao,
    private val libraryRepository: LibraryRepository,
    private val userPrefsRepository: com.nehagupta.audiobook.prefs.UserPrefsRepository,
) {

    private val scope = CoroutineScope(SupervisorJob() + mainDispatcher)
    private val connectMutex = Mutex()
    private var controller: MediaController? = null

    /**
     * Cached ordered list of chapter URIs from the most recent playFromChapter(...) call.
     * Read inside snapshot() to derive PlaybackState.activeChapterUri from fileIndex.
     * @Volatile because it's written from a coroutine and read from the main thread
     * inside snapshot() (which is invoked on the player looper).
     */
    @Volatile
    private var activeChapterUris: List<String> = emptyList()

    /**
     * Wall-clock timestamp (ms) recorded when the user pauses. Used by the smart-rewind
     * feature (P14) to compute how long the user was away and rewind accordingly on resume.
     * Null means there was no user-initiated pause (e.g. cold-launch restore, or fresh
     * playback via playFromChapter) — in those cases no rewind is applied.
     */
    @Volatile
    private var pauseStartMs: Long? = null

    private val _state = MutableStateFlow(PlaybackState.EMPTY)
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    /**
     * One-shot playback errors (chapter file missing/unreadable, etc). The Player.Listener
     * fires onPlayerError once per failure; we drop the playlist to abort retries and emit
     * an event for the UI to show a Snackbar.
     */
    private val _errors = MutableSharedFlow<PlaybackErrorEvent>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val errors: SharedFlow<PlaybackErrorEvent> = _errors.asSharedFlow()

    suspend fun connect(): MediaController = connectMutex.withLock {
        controller?.let { return@withLock it }
        val token = SessionToken(
            context,
            ComponentName(context, PlaybackService::class.java)
        )
        val newController = withContext(mainDispatcher) {
            MediaController.Builder(context, token).buildAsync().await()
        }
        newController.addListener(StateBridge())
        controller = newController
        // Initial state push.
        _state.value = snapshot(newController, isConnected = true)
        newController
    }

    /** Set the playlist (one MediaItem per file/chapter), prepare, and start playback. */
    suspend fun play(items: List<MediaItem>, startIndex: Int = 0, startPositionMs: Long = 0L) {
        val c = connect()
        withContext(mainDispatcher) {
            c.setMediaItems(items, startIndex, startPositionMs)
            c.prepare()
            c.play()
        }
    }

    /**
     * Cold-launch restore (PLY-10): set up the playlist, seek to last position, but do NOT
     * call play(). User taps the play button to start audio. Mirrors [play] except for the
     * final c.play() call. playWhenReady is forced false so the controller stays paused.
     */
    suspend fun prepareWithoutPlay(
        items: List<MediaItem>,
        startIndex: Int = 0,
        startPositionMs: Long = 0L,
    ) {
        val c = connect()
        withContext(mainDispatcher) {
            c.playWhenReady = false
            c.setMediaItems(items, startIndex, startPositionMs)
            c.prepare()
        }
    }

    /**
     * Unified play entry point for Phase 4. Used by:
     *  - Continue Listening card tap (resume saved position)
     *  - DetailScreen Resume CTA (resume saved position)
     *  - DetailScreen Play CTA (chapter index 0, position 0)
     *  - DetailScreen chapter row tap (specific chapterUri, position 0)
     *
     * The caller (a ViewModel) pre-fetches `chapters` and `libraryItemId` via
     * LibraryRepository, keeping this controller free of Room queries (RESEARCH §Pattern 4).
     *
     * Side effects, in order:
     *  1. Stamps CurrentBook so ProgressWriter writes the correct (sourceType, sourceKey).
     *  2. Eagerly bumps lastPlayedAt so the Continue Listening rail reorders immediately
     *     (without waiting for ProgressWriter's up-to-5s tick).
     *  3. Caches the chapter URI list so PlaybackState.activeChapterUri can be derived
     *     from the current fileIndex on every state emission.
     *  4. Builds MediaItems with BOTH setUri and setMediaId set to the chapter URI string
     *     (RESEARCH Pitfall 2 — ProgressWriter's mediaId fallback depends on this).
     *  5. Resolves startIndex from chapterUri (coerced to 0 if not found).
     *  6. Delegates to play(items, startIndex, startPositionMs).
     *
     * @param sourceType "FOLDER" or "ALBUM"
     * @param sourceKey  folder URI string OR "$albumArtist::$album"
     * @param libraryItemId pre-resolved by ViewModel via LibraryRepository.getOrCreateLibraryItem
     * @param chapters    full ordered list of chapters for this LibraryItem
     * @param chapterUri  URI of the chapter to start at; if not in `chapters`, falls back to index 0
     * @param startPositionMs starting position within the chapter, default 0
     */
    suspend fun playFromChapter(
        sourceType: String,
        sourceKey: String,
        libraryItemId: Long,
        chapters: List<ChapterEntity>,
        chapterUri: String,
        startPositionMs: Long = 0L,
        resumedFromProgress: Boolean = false,
    ) {
        if (chapters.isEmpty()) return

        // 1. Stamp CurrentBook so ProgressWriter writes the correct (sourceType, sourceKey).
        CurrentBook.set(
            CurrentBook.SourceContext(
                sourceType = sourceType,
                sourceKey = sourceKey,
                libraryItemId = libraryItemId,
                resumedFromProgress = resumedFromProgress,
            )
        )

        // 2. Eagerly bump lastPlayedAt so the Continue Listening rail reorders immediately.
        //    Done BEFORE play() so even if play() throws or the user backs out, the row
        //    reflects user intent.
        libraryItemDao.touchLastPlayed(libraryItemId, System.currentTimeMillis())

        // PLY-10: persist last-opened book so cold-launch auto-load has a target.
        userPrefsRepository.setLastBookId(libraryItemId)

        // 3. Cache active chapter URI list so PlaybackState.activeChapterUri tracks the
        //    currently-playing chapter (used by DetailScreen leading-bar pulse).
        activeChapterUris = chapters.map { it.uri }

        // 4. Build MediaItems. Set BOTH setUri and setMediaId to the chapter URI string,
        //    so ProgressWriter's fallback (mediaId when localConfiguration is null) still
        //    resolves the chapter URI correctly (RESEARCH Pitfall 2). Attach MediaMetadata
        //    so the system notification / lock screen show book title, author, and cover.
        val libraryItem = libraryItemDao.getById(libraryItemId)
        val artworkUri = libraryItem?.let { coverArtworkUri(it) }
        val items = chapters.map { c ->
            MediaItem.Builder()
                .setMediaId(c.uri)
                .setUri(Uri.parse(c.uri))
                .setMediaMetadata(buildChapterMetadata(libraryItem, c, artworkUri))
                .build()
        }

        // 5. Resolve start index from chapterUri; coerce to 0 if not found.
        val startIndex = chapters.indexOfFirst { it.uri == chapterUri }.coerceAtLeast(0)

        // 6. Delegate to existing play() — already routes through @MainDispatcher correctly.
        //    Reset pauseStartMs so the first resume() from this fresh playlist does not
        //    apply smart rewind (the user just navigated to a new chapter, not returning
        //    from a pause of the same content).
        pauseStartMs = null
        play(items, startIndex, startPositionMs)
    }

    /**
     * Cold-launch restore variant of [playFromChapter]: stamps CurrentBook, caches the
     * chapter URI list, builds MediaItems, then [prepareWithoutPlay]. Does NOT bump
     * lastPlayedAt and does NOT call play() — the user taps the play button to start.
     */
    suspend fun prepareForResume(
        sourceType: String,
        sourceKey: String,
        libraryItemId: Long,
        chapters: List<ChapterEntity>,
        chapterUri: String,
        startPositionMs: Long = 0L,
    ) {
        if (chapters.isEmpty()) return

        CurrentBook.set(
            CurrentBook.SourceContext(
                sourceType = sourceType,
                sourceKey = sourceKey,
                libraryItemId = libraryItemId,
            )
        )

        // Persist last-opened book so the next cold launch points at the same place.
        userPrefsRepository.setLastBookId(libraryItemId)

        activeChapterUris = chapters.map { it.uri }

        val libraryItem = libraryItemDao.getById(libraryItemId)
        val artworkUri = libraryItem?.let { coverArtworkUri(it) }
        val items = chapters.map { c ->
            MediaItem.Builder()
                .setMediaId(c.uri)
                .setUri(Uri.parse(c.uri))
                .setMediaMetadata(buildChapterMetadata(libraryItem, c, artworkUri))
                .build()
        }

        val startIndex = chapters.indexOfFirst { it.uri == chapterUri }.coerceAtLeast(0)

        prepareWithoutPlay(items, startIndex, startPositionMs)
    }

    /**
     * Cold-launch hook: if no live session exists, hydrate one from the top
     * Continue Listening entry so the mini-player + Player both have something to
     * render. The session is loaded paused via [prepareForResume] — the user taps
     * play when they actually want audio. No-op when [CurrentBook] is already set
     * (service kept alive across an activity restart) or when there's no recent
     * book to restore.
     */
    suspend fun restoreLastSessionIfAny() {
        if (CurrentBook.get() != null) return
        val recent = libraryRepository.observeRecentPlayed(limit = 1).first().firstOrNull() ?: return
        val sourceType = recent.item.sourceType
        val sourceKey = recent.item.sourceKey
        val chapters = when (sourceType) {
            "FOLDER" -> {
                if (libraryRepository.isRootFolder(sourceKey)) {
                    listOfNotNull(libraryRepository.getChapterByUri(recent.resumeChapterUri))
                } else {
                    libraryRepository.listFolderChapters(sourceKey)
                }
            }
            "ALBUM" -> {
                val parts = sourceKey.split("::", limit = 2)
                if (parts.size != 2) return
                libraryRepository.listAlbumChapters(parts[0], parts[1])
            }
            "CHAPTER" -> listOfNotNull(libraryRepository.getChapterByUri(sourceKey))
            else -> return
        }
        if (chapters.isEmpty()) return
        setSpeed(recent.item.playbackSpeed)
        prepareForResume(
            sourceType = sourceType,
            sourceKey = sourceKey,
            libraryItemId = recent.item.id,
            chapters = chapters,
            chapterUri = recent.resumeChapterUri,
            startPositionMs = recent.resumePositionMs,
        )
    }

    /**
     * Build the MediaMetadata stamped on a chapter's MediaItem. Drives what the system
     * media notification and lock-screen controls display:
     *  - title: book title (Audible-style — book identity is primary)
     *  - artist: author
     *  - displayTitle: chapter display name (rendered as the secondary line)
     *  - artworkUri: file:// URI of the cached cover, if any.
     */
    private fun buildChapterMetadata(
        item: LibraryItemEntity?,
        chapter: ChapterEntity,
        artworkUri: Uri?,
    ): MediaMetadata {
        val builder = MediaMetadata.Builder()
            .setTitle((item?.title ?: chapter.displayName).stripAudioExtension())
            .setArtist(item?.author ?: chapter.albumArtist ?: chapter.artist)
            .setDisplayTitle((chapter.title ?: chapter.displayName).stripAudioExtension())
            .setIsBrowsable(false)
            .setIsPlayable(true)
        if (artworkUri != null) builder.setArtworkUri(artworkUri)
        return builder.build()
    }

    private suspend fun coverArtworkUri(item: LibraryItemEntity): Uri? {
        item.coverOverrideUri?.let { return runCatching { it.toUri() }.getOrNull() }
        val path = libraryRepository.coverPathForLibraryItem(item)
        if (path != null) {
            runCatching { Uri.fromFile(File(path)) }.getOrNull()?.let { return it }
        }
        // No real cover — surface the same bundled gradient the in-app fallback uses
        // so the system notification / lock screen show the book's deterministic
        // background instead of a generic placeholder. Text overlay is intentionally
        // omitted: the notification renders title/artist itself.
        val resId = GeneratedCovers.forSeed(item.coverPaletteSeed).drawable
        return runCatching {
            Uri.parse("android.resource://${context.packageName}/$resId")
        }.getOrNull()
    }

    suspend fun pause() {
        val c = controller ?: return
        pauseStartMs = System.currentTimeMillis()
        withContext(mainDispatcher) { c.pause() }
    }

    suspend fun resume() {
        val c = controller ?: return
        applySmartRewindIfNeeded(c)
        pauseStartMs = null
        withContext(mainDispatcher) { c.play() }
    }

    /**
     * P14 — Tiered smart rewind on resume. Rewinds by an amount proportional to how long
     * the user was paused, so they catch the last word/sentence/thought they heard:
     *   < 5s pause  → rewind 1s  (lost the last word)
     *   5–20s pause → rewind 3s  (lost the last sentence)
     *   20s+ pause  → rewind 6s  (lost the thought)
     *
     * No-ops if [pauseStartMs] is null (fresh playlist, cold-launch restore, etc.) or if
     * smart rewind is disabled in settings.
     */
    private suspend fun applySmartRewindIfNeeded(c: MediaController) {
        val startMs = pauseStartMs ?: return
        val prefs = userPrefsRepository.flow.first()
        if (!prefs.smartRewindEnabled) return
        val pausedForMs = System.currentTimeMillis() - startMs
        val rewindMs = when {
            pausedForMs < 5_000L -> 1_000L
            pausedForMs < 20_000L -> 3_000L
            else -> 6_000L
        }
        if (rewindMs > 0L) {
            withContext(mainDispatcher) {
                val current = c.currentPosition.coerceAtLeast(0L)
                c.seekTo(c.currentMediaItemIndex, (current - rewindMs).coerceAtLeast(0L))
            }
        }
    }

    /** PLY-11: cross-file seeking via (fileIndex, positionMs). */
    suspend fun seekTo(fileIndex: Int, positionMs: Long) {
        val c = controller ?: return
        withContext(mainDispatcher) { c.seekTo(fileIndex, positionMs) }
    }

    suspend fun setSpeed(speed: Float) {
        val c = controller ?: return
        withContext(mainDispatcher) {
            c.playbackParameters = c.playbackParameters.withSpeed(speed)
        }
    }

    /**
     * PLY-03: skip-back / skip-forward primitive. Seeks within the current chapter only;
     * negative deltas clamp at 0 (chapter start). Cross-chapter navigation is via the
     * chapter sheet, not skip buttons.
     */
    suspend fun seekRelative(deltaMs: Long) {
        val c = controller ?: return
        withContext(mainDispatcher) {
            val current = c.currentPosition.coerceAtLeast(0L)
            val duration = c.duration.coerceAtLeast(0L)
            val target = (current + deltaMs).coerceIn(
                0L,
                if (duration > 0) duration else Long.MAX_VALUE,
            )
            c.seekTo(c.currentMediaItemIndex, target.coerceAtLeast(0L))
        }
    }

    /** PLY-02: central transport button. */
    suspend fun togglePlayPause() {
        val c = controller ?: return
        val isPlaying = withContext(mainDispatcher) { c.isPlaying }
        if (isPlaying) {
            pauseStartMs = System.currentTimeMillis()
            withContext(mainDispatcher) { c.pause() }
        } else {
            applySmartRewindIfNeeded(c)
            pauseStartMs = null
            withContext(mainDispatcher) { c.play() }
        }
    }

    /** Jump to the next chapter at position 0. No-op at the last chapter. */
    suspend fun seekToNextChapter() {
        val c = controller ?: return
        withContext(mainDispatcher) {
            val next = c.currentMediaItemIndex + 1
            if (next < c.mediaItemCount) {
                c.seekTo(next, 0L)
            }
        }
    }

    /**
     * Two-step "previous": first click rewinds the current chapter to position 0;
     * subsequent click jumps to the previous chapter (also at 0). The threshold is
     * 1500 ms — anything below counts as "already at the start", so a fast double
     * tap from the start of a chapter reliably moves backwards one chapter.
     */
    suspend fun seekToPreviousChapter() {
        val c = controller ?: return
        withContext(mainDispatcher) {
            val pos = c.currentPosition
            if (pos > 1_500L) {
                c.seekTo(c.currentMediaItemIndex, 0L)
            } else if (c.currentMediaItemIndex > 0) {
                c.seekTo(c.currentMediaItemIndex - 1, 0L)
            } else {
                c.seekTo(c.currentMediaItemIndex, 0L)
            }
        }
    }

    /**
     * PLY-09: resume-Snackbar "Start over" action. Seeks the current chapter to position 0
     * without changing fileIndex. If the current fileIndex == 0, this lands at book start
     * (same call). Does NOT change playWhenReady — paused stays paused, playing stays
     * playing (CONTEXT lock).
     */
    suspend fun seekToChapterStart() {
        val c = controller ?: return
        withContext(mainDispatcher) {
            c.seekTo(c.currentMediaItemIndex, 0L)
        }
    }

    /**
     * PLY-01 real-time scrubber: snapshot accessor for the current playback position.
     * The `state` StateFlow only emits on position discontinuity (seeks), NOT continuously
     * during normal playback — so the scrubber/elapsed/remaining labels would freeze
     * between user actions. PlayerViewModel polls this method every 250ms while
     * isPlaying == true to drive a smooth UI tick (RESEARCH OQ-3 / Don't Hand-Roll row).
     * Returns 0L if the controller is not connected (silent fallback, never throws).
     */
    suspend fun currentPositionMs(): Long {
        val c = controller ?: return 0L
        return withContext(mainDispatcher) { c.currentPosition.coerceAtLeast(0L) }
    }

    fun release() {
        controller?.release()
        controller = null
        _state.value = PlaybackState.EMPTY
    }

    private fun snapshot(c: MediaController, isConnected: Boolean): PlaybackState {
        val fileIndex = c.currentMediaItemIndex
        return PlaybackState(
            isConnected = isConnected,
            isPlaying = c.isPlaying,
            fileIndex = fileIndex,
            positionMs = c.currentPosition.coerceAtLeast(0L),
            durationMs = c.duration.coerceAtLeast(0L),
            playbackSpeed = c.playbackParameters.speed,
            activeChapterUri = activeChapterUris.getOrNull(fileIndex),
        )
    }

    private inner class StateBridge : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) { push() }
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { push() }
        override fun onPlaybackStateChanged(playbackState: Int) { push() }
        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) { push() }
        override fun onPlaybackParametersChanged(
            playbackParameters: androidx.media3.common.PlaybackParameters
        ) { push() }

        /**
         * Phase 6 edge: chapter file unreadable/missing/permission-revoked. Abort the
         * playlist (so ExoPlayer doesn't keep retrying) and push a one-shot event for
         * the UI to surface a Snackbar. Don't crash, don't loop.
         */
        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            scope.launch {
                val c = controller
                if (c != null) {
                    runCatching { c.stop() }
                    runCatching { c.clearMediaItems() }
                    _state.value = snapshot(c, isConnected = true)
                }
                _errors.tryEmit(
                    PlaybackErrorEvent.ChapterUnavailable(
                        message = error.message ?: "Playback error",
                        errorCode = error.errorCode,
                    )
                )
            }
        }

        private fun push() {
            scope.launch {
                val c = controller ?: return@launch
                _state.value = snapshot(c, isConnected = true)
            }
        }
    }
}

sealed interface PlaybackErrorEvent {
    data class ChapterUnavailable(val message: String, val errorCode: Int) : PlaybackErrorEvent
}
