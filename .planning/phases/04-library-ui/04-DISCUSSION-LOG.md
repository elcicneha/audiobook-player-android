# Phase 04: Library UI — Discussion Log

**Discussion date:** 2026-04-28
**Mode:** /gsd-discuss-phase (interactive, 4 areas)

This log is for human reference only — audits, retrospectives. Downstream agents read CONTEXT.md, not this file.

---

## Areas Selected

User selected all four offered gray areas (multiSelect) and added a fifth direction inline:
- Continue Listening card
- BookDetail screen scope (renamed to "DetailScreen" after user clarified Spotify-playlist framing)
- Grid vs list toggle scope
- Tap-chapter behavior
- (User addition) "When tapping on an album, open the files in that album. with view of the library."

---

## Area 1 — Continue Listening

**Q1: Source rows feeding the card.**
- Options: single most-recent LibraryItem / single card preferring last-view-used / carousel of N most recent.
- **Selected:** Carousel of N most recent.

**Q2: Card content (multi-select).**
- **Selected:** Progress bar + time remaining; current chapter name; big play/resume button on the card.
- Not selected: cover + title + author. Treated by Claude as obvious-default UI (cover + title are still rendered; this is captured under "Claude's Discretion" / standard book identity in CONTEXT.md).

**Q3: Tap behavior.**
- **Selected:** Resume playback + open Player screen.

---

## Area 2 — DetailScreen (originally "BookDetail")

**Q1: Entry pattern.**
- Options ranged from asymmetric (album → BookDetail, folder leaf keeps Play button) to symmetric tap-to-detail.
- **User feedback (verbatim):** "I don't understand what you mean by BookDetail. Don't complicate this. Very simply. Each folder/album/book click on it I can see all files in it, and on top buttons to play the entire thing (kinda like how Spotify shows playlists) I see overall metadata for the book on this page. the album art etc"
- **Result:** Single consistent screen ("DetailScreen") used for every folder/album/book tap. Spotify-playlist pattern.

**Q2: Screen contents (multi-select).**
- **Selected:** Cover (large) + title + author + total duration; Resume button; Chapter list with played indicator.
- Not selected: cover override button + per-book speed UI (deferred).

**Q3: Navigation pattern.**
- **Selected:** Full-screen with back button (Nav3 push).

**Q4 (follow-up): Container folders (Author/, Series/) — tap behavior.**
- Asked because the Spotify framing didn't address container folders that have no direct audio.
- Options: navigate-only / always open DetailScreen with mixed children list / tap navigates + long-press recursive play.
- **Selected:** Always open DetailScreen, listing subfolders + audio files. (Consistent UI; no Play/Resume button when there's no direct audio to play.)

---

## Area 3 — Grid vs List Toggle

**Q1: Scope.**
- **Selected:** Albums tab only. Folders tab stays a file-browser list.

**Q2: Toggle UI location.**
- **Selected:** Top app bar icon, single tap to swap.

**Q3: Default on first install.**
- **Selected:** Grid.

---

## Area 4 — Tap-Chapter Behavior

**Q1: Tap a chapter row.**
- **Selected:** Start playback at that chapter + open Player screen.

**Q2: Interrupting a different playing book.**
- **Selected:** Silently swap — stop old, start new. (ProgressWriter already auto-saves the old position.)

**Q3: Resume button behavior.**
- **Selected:** Resume from saved chapter + saved position (one tap, plays + opens Player).

---

## Deferred Ideas (raised but out of scope)

- Mini-player at bottom of Library / DetailScreen.
- Per-book speed UI on DetailScreen (Phase 5).
- Cover override on DetailScreen (stays on Library row).
- Resume toast with Undo (Phase 5).
- Bottom-sheet / master-detail layouts.
- Confirm-on-switch dialog (explicitly rejected — silent swap).
- Folders-tab grid mode.

---

## Claude's Discretion Items (left for planner / executor)

- Carousel item count (suggested 5).
- Progress-bar semantics on the carousel card (book-level vs chapter-level).
- Played-indicator visual on chapter rows.
- Grid column count and adaptive breakpoints for Albums grid.
- DataStore key name for the Albums view-mode preference.
- Whether the view-mode toggle icon is hidden or inert on the Folders tab.
- Compose state hoisting / ViewModel-per-DetailScreen vs single shared ViewModel.
- Exact `playFromChapter` API signature on PlaybackController if it doesn't already exist.
