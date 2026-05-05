# Phase 04: Library UI — Context

**Gathered:** 2026-04-28
**Status:** Ready for planning
**Source:** /gsd-discuss-phase (4 areas, all resolved)

<domain>

## Phase Boundary

Replace the debug LibraryScreen (3.1's tree-browser stub) with the production library home and a Spotify-playlist-style **DetailScreen** that shows the contents of any folder, album, or book. Adds the **Continue Listening carousel** at the top of the library, the **grid/list toggle** for the Albums tab, and wires **tap-chapter → playback** through to the existing PlaybackController + (placeholder) Player route.

Player UI itself is Phase 5 — Phase 4 navigates to the Player route after starting playback but does NOT redesign the player screen. Per-book speed UI, resume toast, and scrubber are Phase 5.

</domain>

<decisions>

## Implementation Decisions

### Continue Listening (LIB-06)
- **Layout: horizontal-scroll carousel** of the N most recent distinct LibraryItems (N=5; Claude's discretion to tune).
- **Card content:**
  - Cover art (existing CoverArt composable; embedded → folder sidecar → palette+initials)
  - Book title (folder displayName / album title)
  - Current chapter name (chapter `displayName`; defaults to filename when no title tag)
  - Linear progress bar showing position-within-chapter or position-within-book (planner picks; book-level is more meaningful with chapter-keyed progress — sum durations of preceding chapters + current chapter position)
  - Time-remaining label ("3h 12m left")
  - Big circular **Play/Resume button overlaid on the cover** (Spotify pattern)
- **Tap anywhere on card → resume playback at saved chapter + position AND navigate to Player route.** Identical code path to the BookDetail Resume button.
- **Source-row resolution:** order LibraryItems by `lastPlayedAt DESC`, take top N. Each LibraryItem already preserves which view (`sourceType` FOLDER vs ALBUM) it represents — the card just renders that LibraryItem; no cross-view dedup needed (folder book and album book are explicitly different LibraryItems in 3.1's model).
- **Position lookup:** join LibraryItem → Progress on `lastSourceType + lastSourceKey`; the most recent Progress row for that source is the resume target. Planner verifies this query against the schema.
- **Empty state:** carousel hidden entirely when no LibraryItem has any progress.

### DetailScreen (the Spotify-playlist-style screen for everything)
- **Single screen used for:** album row tap, leaf folder row tap (folder containing audio files directly), AND container folder row tap (folder containing only subfolders).
- **Header:**
  - Large cover (square, top of screen)
  - Title (LibraryItem title; folder name if no title)
  - Subtitle: author / albumArtist / folder context
  - Total duration ("12h 47m" — sum of children chapter durations; recursive for container folders so Author/ shows total across all books)
  - Primary button(s):
    - **Resume** when Progress exists for any chapter in this LibraryItem — resumes saved chapter + position, starts playback, navigates to Player route.
    - **Play** when no progress exists — plays from chapter index 0 (first audio child by the canonical chapter ordering: `discNumber → trackNumber → NaturalOrderComparator(displayName)`).
    - **Container folder with no direct audio:** no Play/Resume button — header is informational only; user navigates further via the children list.
- **Body — content list, ordered:**
  - For leaf folders / albums: chapter rows (name, duration, played-indicator).
  - For container folders: subfolder rows AND any direct chapter rows (mixed at one level — same as today's tree view), tappable to drill in.
  - **Played-indicator on chapter rows:** chapters with a Progress row are dimmed or marked with a check; the most-recently-played chapter is highlighted (accent background or leading bar). Planner picks the exact visual.
- **Navigation: full-screen Nav3 push.** Back button returns to Library at the same scroll/tab/folder. Tap-into-container-folder pushes a NEW DetailScreen (stacked Nav3 keys). No bottom sheet, no master-detail.
- **Cover override:** stays on the Library row affordance (existing "Cover" button pattern). NOT surfaced on DetailScreen for Phase 4 (keep the screen Spotify-clean).
- **Per-book speed UI:** deferred to Phase 5.

### Tap-chapter behavior
- **Tap a chapter row in DetailScreen → start playback at that chapter AND navigate to the Player route.** One tap = playing + Player visible.
- **Different book currently playing → silent swap.** Stop old, start new. ProgressWriter (Phase 2) already auto-saves position on stop, so old book's position is preserved without confirmation.
- **Resume button code path === Continue Listening tap code path === chapter-tap code path** (same `playFromChapter(chapterUri)` API on PlaybackController; the only difference is which chapter URI / start position is passed).
- **No mini-player in Phase 4.** Single-action UX: tap → playing + Player screen. (Mini-player can be reconsidered in Phase 6 polish if needed.)

### Grid vs list toggle (LIB-07, LIB-08)
- **Albums tab only.** Folders tab stays a file-browser list (folder tree is hierarchical — grid feels wrong for nested folders). Folder rows continue to render as today's list rows.
- **Toggle UI: top app bar icon** in the Library Scaffold — single tap swaps modes. Icon switches glyph (grid ↔ list) to reflect current mode.
- **Default on first install: GRID.**
- **Persistence:** add a key to existing `UserPrefsKeys` / `UserPrefsRepository` (DataStore Preferences). Single key (e.g., `albums_view_mode`) with values `GRID` / `LIST`. Survives launches (LIB-08).
- **Toggle visibility:** the icon is shown only when the Albums tab is active. (Or always shown but inert on Folders tab — planner picks the cleaner Compose pattern.)
- **Grid layout details:** square cover-forward cards (LazyVerticalGrid, ~3 columns at 360dp width; planner refines for adaptive sizing). Title under cover; albumArtist as subtitle.

### Library home structure (carrying forward from 3.1)
- Top of screen: scan-state header (existing) + Re-pick root + Open Player buttons.
- Below header: **Continue Listening carousel** (when non-empty).
- Below carousel: PrimaryTabRow (Folders / Albums) — both tabs preserved from 3.1.
- Tab content: today's tree-browser (Folders) and album list/grid (Albums), with the toggle changing only the Albums tab's layout.

### Routes / Navigation
- New Nav3 route: `LibraryItemDetail(libraryItemId | sourceType+sourceKey)` for DetailScreen. Reuses existing `Routes.kt` and `MusicNavHost.kt` patterns from Phase 1.
- LibraryItem may not exist yet (lazy creation per 3.1) — DetailScreen entry call MUST go through `LibraryRepository.getOrCreateLibraryItem(sourceType, sourceKey)` to materialize the row before rendering.
- For container folders (no LibraryItem at all), the DetailScreen renders directly from `observeFolderTree(parentFolderUri)` without creating a LibraryItem.

### Claude's Discretion
- Carousel item count (suggested 5).
- Exact progress-bar semantics (book-level vs chapter-level) and whether to show both.
- Played-indicator visual (check, dim, leading bar).
- Grid column count and adaptive breakpoints.
- DataStore key name for the view-mode preference.
- Whether the Albums tab toggle is hidden or inert on the Folders tab.
- Internal Compose state hoisting and whether DetailScreen uses one ViewModel per LibraryItem or a single shared ViewModel parameterized by route args.
- Exact `playFromChapter(chapterUri, startPositionMs?)` signature on PlaybackController if it doesn't already exist (Phase 2 work may need a thin extension).

</decisions>

<canonical_refs>

## Canonical References

**Downstream agents MUST read these before planning or implementing.**

### Project foundation
- `CLAUDE.md` — toolchain pinning (AGP 9.2 / Kotlin 2.3.21 / Compose BOM 2026.04.01 / Coil 3.4.0 / Navigation3 1.1.1). KSP only.
- `.planning/PROJECT.md` — invariant: resume reliability cannot fail.
- `.planning/REQUIREMENTS.md` — LIB-06, LIB-07, LIB-08 (Phase 4 scope).
- `.planning/ROADMAP.md` — Phase 4 entry, success criteria.

### Phase 3 + 3.1 carry-over (Phase 4 builds on)
- `.planning/phases/03.1-dual-library-view-folder-and-album/03.1-CONTEXT.md` — dual-view design, lazy LibraryItem identity, chapter-keyed progress with `lastSourceType`/`lastSourceKey`.
- `.planning/phases/03.1-dual-library-view-folder-and-album/03.1-03-repository-and-orchestrator-SUMMARY.md` (and adjacent SUMMARYs) — `LibraryRepository.observeFolderTree`, `observeAlbums`, `getOrCreateLibraryItem`, `setCoverOverride` surfaces.
- `.planning/phases/03-library-scanner/03-03-metadata-extractor-SUMMARY.md` — `CoverCache` and embedded-art pipeline reused for grid covers.

### Existing source files Phase 4 modifies / extends
- `app/src/main/java/com/nehagupta/audiobook/ui/screens/library/LibraryScreen.kt` — current debug stub; replaced/refactored.
- `app/src/main/java/com/nehagupta/audiobook/ui/screens/library/LibraryViewModel.kt` — extends with carousel state + view-mode flow.
- `app/src/main/java/com/nehagupta/audiobook/ui/nav/Routes.kt` and `MusicNavHost.kt` — add DetailScreen route.
- `app/src/main/java/com/nehagupta/audiobook/prefs/UserPrefsKeys.kt` and `UserPrefsRepository.kt` — add view-mode key.
- `app/src/main/java/com/nehagupta/audiobook/playback/PlaybackController.kt` — needs `playFromChapter(chapterUri, startPositionMs?)` (or equivalent) for the unified play code path.
- `app/src/main/java/com/nehagupta/audiobook/data/dao/ProgressDao.kt` and `LibraryItemDao` (or equivalent) — query for "most recent N LibraryItems with progress" feeding the carousel.

### Android API references
- Coil 3.4.0 `AsyncImage` — already wired in LibraryScreen for both file paths and gallery URIs.
- Navigation3 1.1.1 — Phase 1 set up `Routes` + NavDisplay; Phase 4 adds one more key. ViewModel + Hilt with Nav3 uses `rememberScoped` (per CLAUDE.md note in Phase 5 blocker — verify exact API before coding navigation).
- DataStore Preferences 1.2.1 — existing wiring in `prefs/`.

</canonical_refs>

<specifics>

## Specific Ideas

- **Suggested plan breakdown** (planner refines):
  1. **DataStore + repository surfaces** — view-mode preference key; carousel query (`observeRecentLibraryItemsWithProgress(limit)`); position-within-book computation helper.
  2. **PlaybackController unified play API** — `playFromChapter(chapterUri, startPositionMs? = null)` that loads the parent LibraryItem's chapter list, seeks to the right index + position, starts playback, returns success.
  3. **Continue Listening carousel composable** — horizontal LazyRow, card with cover/title/chapter/progress/play-button, tap → resume + nav.
  4. **Library home refactor** — keep tabs from 3.1, add carousel above, add view-mode top-bar icon (Albums tab only), add Albums grid layout.
  5. **DetailScreen** (the Spotify-style content screen) — one Composable + one ViewModel; renders LibraryItem header + chapter list OR container-folder mixed children list. New Nav3 route.
  6. **Tap-chapter wiring** — DetailScreen chapter row click → PlaybackController → navigate Player route. Resume button + Play button + Continue Listening tap all hit the same path.
  7. **On-device UAT** — combined Phase 4 walkthrough against the user's real library (all 4 LIB-06/07/08 success criteria + the new DetailScreen + Continue Listening behaviors).

- New requirements to consider appending to REQUIREMENTS.md (planner's call):
  - LIB-16 (optional): "Continue Listening carousel surfaces the N most recent books with progress; tapping a card resumes from saved chapter + position."
  - LIB-17 (optional): "DetailScreen shows folder/album/book contents with Resume (when progress exists) or Play, and a chapter list with played indicators."

</specifics>

<deferred>

## Deferred Ideas

These came up during discussion or were explicitly out of scope:

- **Mini-player at the bottom of Library / DetailScreen.** Reconsider in Phase 6 polish if the always-go-to-Player flow feels heavy.
- **Per-book speed UI on DetailScreen.** Phase 5 (Player UI) owns speed.
- **Cover override on DetailScreen.** Stays on the Library row affordance for now.
- **Resume toast with Undo.** Phase 5 (PLY-03/04).
- **Bottom-sheet DetailScreen / master-detail tablet layout.** Out of scope; phone-first full-screen Nav3 push.
- **Confirm-on-switch dialog when interrupting a different playing book.** Rejected — silent swap is correct (ProgressWriter already preserves position).
- **Folders-tab grid mode.** Folder tree stays list-only; reconsider only if grid-on-tree becomes a real ask.
- **Cross-source linking** ("this folder book IS that album book") — carried over from 3.1's deferred list.
- **Stale chapter reaping** — carried over.

</deferred>

---

*Phase: 04-library-ui*
*Context gathered: 2026-04-28 via /gsd-discuss-phase (4-area interactive)*
