#!/usr/bin/env python3
"""
Step 2: Split an audiobook into chapter files using titles you provide.
Looks up each title in the transcript JSON to find its timestamp, then splits
with ffmpeg — preserving album/artist/cover/etc. and adding per-chapter title
+ track metadata.

Requires ffmpeg installed (brew install ffmpeg). No Python deps.

Usage:
    python split.py <audio_file> <chapters.txt> [--transcript PATH]

chapters.txt format — one chapter title per line (blank lines and # comments ignored):
    Introduction
    Chapter one Places We Go When Things Are Uncertain or Too Much
    Chapter two Places We Go When We Compare
    chapter 10 Places We Go When the Heart Is Open
    ...

Matching is forgiving:
  - case-insensitive
  - punctuation stripped
  - numbers matched both ways ("chapter 10" matches "chapter ten" and vice versa)
  - falls back to first 3 / first 2 words if exact match fails

The transcript JSON defaults to <audio_file>.transcript.json.
"""

import argparse
import atexit
import json
import re
import subprocess
import sys
import tempfile
from pathlib import Path


DIGIT_TO_WORD = {
    "0": "zero", "1": "one", "2": "two", "3": "three", "4": "four",
    "5": "five", "6": "six", "7": "seven", "8": "eight", "9": "nine",
    "10": "ten", "11": "eleven", "12": "twelve", "13": "thirteen",
    "14": "fourteen", "15": "fifteen", "16": "sixteen", "17": "seventeen",
    "18": "eighteen", "19": "nineteen", "20": "twenty", "21": "twenty one",
    "22": "twenty two", "23": "twenty three", "24": "twenty four",
    "25": "twenty five", "26": "twenty six", "27": "twenty seven",
    "28": "twenty eight", "29": "twenty nine", "30": "thirty",
}
WORD_TO_DIGIT = {v: k for k, v in DIGIT_TO_WORD.items()}


def normalize(text: str) -> str:
    """Lowercase, strip punctuation, normalize whitespace. No number conversion — done at search time."""
    text = text.lower()
    text = re.sub(r"[^\w\s]", " ", text)
    return " ".join(text.split())


def variants(text: str) -> list[str]:
    """Return the normalized text plus versions with digits↔words swapped, for flexible matching."""
    base = normalize(text)

    # digits → words  ("chapter 10" → "chapter ten")
    as_words = re.sub(r"\b\d+\b", lambda m: DIGIT_TO_WORD.get(m.group(0), m.group(0)), base)

    # words → digits  ("chapter ten" → "chapter 10")
    # replace longest word-numbers first so "twenty one" doesn't half-match "twenty"
    as_digits = base
    for word, digit in sorted(WORD_TO_DIGIT.items(), key=lambda x: -len(x[0])):
        as_digits = re.sub(rf"\b{re.escape(word)}\b", digit, as_digits)

    seen = []
    for v in [base, as_words, as_digits]:
        if v not in seen:
            seen.append(v)
    return seen


def safe_filename(title: str) -> str:
    return re.sub(r'[\\/:*?"<>|]', "_", title).strip()


def fmt_time(seconds: float) -> str:
    h = int(seconds // 3600)
    m = int((seconds % 3600) // 60)
    s = seconds % 60
    return f"{h:02d}:{m:02d}:{s:05.2f}"


def parse_chapter_titles(path: Path) -> list[str]:
    titles = []
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        # Skip the header lines that the user might paste in
        if line.lower().startswith(("chapter list for", "transcript available at")):
            continue
        titles.append(line)
    return titles


def build_search_index(segments: list[dict]) -> tuple[str, list[int]]:
    """Concat all segment text into a single normalized string, with a
    parallel char→segment index so we can map a hit back to a timestamp."""
    full = []
    char_to_seg = []
    for i, seg in enumerate(segments):
        norm_text = normalize(seg["text"])
        if not norm_text:
            continue
        for c in norm_text:
            full.append(c)
            char_to_seg.append(i)
        full.append(" ")
        char_to_seg.append(i)
    return "".join(full), char_to_seg


def find_chapter_start(full_text: str, char_to_seg: list[int],
                       segments: list[dict], title: str,
                       search_from: int) -> tuple[float | None, int, str]:
    """Returns (start_time_seconds, new_search_pos, match_quality).
    Tries all number variants (as-is / digits / words) before falling back to shorter prefixes."""
    for v in variants(title):
        if not v:
            continue
        pos = full_text.find(v, search_from)
        if pos >= 0:
            seg_idx = char_to_seg[pos]
            return segments[seg_idx]["start"], pos + len(v), "exact"

    # Fuzzy: first 3 words across all variants
    for v in variants(title):
        words = v.split()
        if len(words) >= 3:
            short = " ".join(words[:3])
            pos = full_text.find(short, search_from)
            if pos >= 0:
                seg_idx = char_to_seg[pos]
                return segments[seg_idx]["start"], pos + len(short), "first-3"

    # Fuzzy: first 2 words across all variants
    for v in variants(title):
        words = v.split()
        if len(words) >= 2:
            short = " ".join(words[:2])
            pos = full_text.find(short, search_from)
            if pos >= 0:
                seg_idx = char_to_seg[pos]
                return segments[seg_idx]["start"], pos + len(short), "first-2"

    return None, search_from, "no-match"


def get_duration(audio_path: Path) -> float:
    result = subprocess.run(
        ["ffprobe", "-v", "error", "-show_entries", "format=duration",
         "-of", "default=noprint_wrappers=1:nokey=1", str(audio_path)],
        capture_output=True, text=True, check=True
    )
    return float(result.stdout.strip())


def extract_cover(audio_path: Path, out_path: Path) -> bool:
    """Extract embedded cover art as PNG. Returns True if found."""
    result = subprocess.run(
        ["ffmpeg", "-y", "-i", str(audio_path), "-an", "-frames:v", "1", str(out_path)],
        capture_output=True
    )
    return result.returncode == 0 and out_path.exists() and out_path.stat().st_size > 0


def split_chapter(audio_path: Path, start: float, end: float | None,
                  out_path: Path, track_num: int, total_tracks: int, title: str,
                  cover_path: Path | None = None):
    # -ss before -i = input seeking (fast, doesn't skip the cover frame)
    # -t duration instead of -to end (required when using input seeking)
    cmd = ["ffmpeg", "-y",
           "-ss", str(start),
           "-i", str(audio_path)]

    if cover_path:
        cmd += ["-i", str(cover_path)]

    if end is not None:
        cmd += ["-t", str(end - start)]

    if cover_path:
        cmd += [
            "-map", "0:a",
            "-map", "1:v",
            "-disposition:v:0", "attached_pic",
        ]
    else:
        cmd += ["-map", "0"]

    cmd += [
        "-map_metadata", "0",
        "-c", "copy",
        "-id3v2_version", "3",
        "-metadata", f"title={title}",
        "-metadata", f"track={track_num}/{total_tracks}",
        str(out_path),
    ]
    result = subprocess.run(cmd, capture_output=True, text=True)
    if result.returncode != 0:
        print(f"\nffmpeg error for chapter '{title}':\n{result.stderr}", file=sys.stderr)
        sys.exit(1)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("audio_file")
    parser.add_argument("chapters_file")
    parser.add_argument("--transcript", default=None,
                        help="Path to transcript JSON (default: <audio>.transcript.json)")
    parser.add_argument("--opening-title", default="Opening Credits",
                        help="Title for the pre-chapter section (default: 'Opening Credits')")
    args = parser.parse_args()

    audio_path = Path(args.audio_file)
    if not audio_path.exists():
        print(f"Error: audio file not found: {audio_path}", file=sys.stderr)
        sys.exit(1)

    chapters_path = Path(args.chapters_file)
    if not chapters_path.exists():
        print(f"Error: chapters file not found: {chapters_path}", file=sys.stderr)
        sys.exit(1)

    transcript_path = Path(args.transcript) if args.transcript \
        else Path(str(audio_path) + ".transcript.json")
    if not transcript_path.exists():
        print(f"Error: transcript not found: {transcript_path}", file=sys.stderr)
        sys.exit(1)

    if subprocess.run(["ffmpeg", "-version"], capture_output=True).returncode != 0:
        print("ffmpeg not found. Install with: brew install ffmpeg", file=sys.stderr)
        sys.exit(1)

    titles = parse_chapter_titles(chapters_path)
    if not titles:
        print("No chapter titles found in chapters file.", file=sys.stderr)
        sys.exit(1)

    segments = json.loads(transcript_path.read_text(encoding="utf-8"))
    full_text, char_to_seg = build_search_index(segments)

    # ── Resolve each chapter title to a start timestamp ───────────────────────
    print(f"Resolving {len(titles)} chapter titles against transcript ...\n")
    resolved: list[tuple[float, str, str]] = []  # (start, title, match_quality)
    search_pos = 0
    for title in titles:
        start, search_pos, quality = find_chapter_start(
            full_text, char_to_seg, segments, title, search_pos
        )
        if start is None:
            print(f"  ✗  NO MATCH  : {title}")
        else:
            tag = "  " if quality == "exact" else f"⚠ "
            print(f"  ✓ {tag}{fmt_time(start)}  [{quality}]  {title}")
            resolved.append((start, title, quality))

    if not resolved:
        print("\nNo chapters could be matched. Aborting.", file=sys.stderr)
        sys.exit(1)

    missing = len(titles) - len(resolved)
    if missing:
        print(f"\n{missing} chapter(s) had no match — they were skipped.")
        ans = input("Continue with the matched chapters? [y/N] ").strip().lower()
        if ans != "y":
            sys.exit(1)

    # ── Prepend opening credits + apply 1s lead-in offset ────────────────────
    # Opening Credits captures everything before the first chapter.
    # Each chapter starts 1s before the matched timestamp to avoid clipping
    # the first word. Previous chapter ends exactly where the next begins — no gaps.
    OFFSET = 1.0
    all_chapters: list[tuple[float, str]] = [
        (0.0, args.opening_title)
    ] + [
        (max(0.0, start - OFFSET), title) for start, title, _ in resolved
    ]

    # ── Split with ffmpeg ─────────────────────────────────────────────────────
    duration = get_duration(audio_path)
    out_dir = audio_path.parent / audio_path.stem
    out_dir.mkdir(exist_ok=True)
    total = len(all_chapters)
    print(f"\nWriting {total} chapters → {out_dir}/\n")

    ext = audio_path.suffix.lstrip(".")

    # Extract cover art once so every chapter gets it (seeking past the start
    # of the file drops the cover frame when using -c copy).
    _cover_tmp = tempfile.NamedTemporaryFile(suffix=".png", delete=False)
    _cover_tmp.close()
    cover_path = Path(_cover_tmp.name)
    atexit.register(lambda: cover_path.unlink(missing_ok=True))
    if not extract_cover(audio_path, cover_path):
        cover_path = None
        print("  (no embedded cover art found — skipping)\n")
    else:
        print(f"  Cover art extracted — injecting into all chapters.\n")

    for i, (start, title) in enumerate(all_chapters):
        end = all_chapters[i + 1][0] if i + 1 < total else None
        if end and end > duration:
            end = None
        out_name = f"{i + 1:02d} - {safe_filename(title)}.{ext}"
        out_path = out_dir / out_name
        print(f"  [{i + 1:02d}/{total}] {fmt_time(start)} → "
              f"{fmt_time(end) if end else 'EOF':<8}  {title}")
        split_chapter(audio_path, start, end, out_path, i + 1, total, title, cover_path)

    print(f"\nDone. {total} files written to {out_dir}/")


if __name__ == "__main__":
    main()
