#!/usr/bin/env -S uv run
# /// script
# requires-python = ">=3.10,<3.13"
# dependencies = ["faster-whisper"]
# ///
"""
Step 1: Transcribe a long audiobook using faster-whisper on CPU (int8).
Pre-chunks the audio with ffmpeg so memory stays bounded — works on books of
any length without OOM.

Requirements:
    brew install ffmpeg
    uv run transcribe.py <audio_file> [--model small.en] [--threads 4] [--chunk-minutes 30]

Tip — for truly background behavior, prepend `nice -n 19`:
    nice -n 19 uv run tools/transcribe.py /path/to/book.mp3

Output (written incrementally — safe to ctrl+C, you keep what's done):
    <audio_file>.transcript.txt   — timestamped text to scan for chapter markers
    <audio_file>.transcript.json  — segment data used by split.py
"""
"""
run this command in terminal to transcribe
nice -n 19 uv run tools/transcribe.py /path/to/file.m4b
"""

import argparse
import json
import subprocess
import sys
import tempfile
import threading
import time
from pathlib import Path


def format_time(seconds: float) -> str:
    h = int(seconds // 3600)
    m = int((seconds % 3600) // 60)
    s = seconds % 60
    return f"{h:02d}:{m:02d}:{s:06.3f}"


def format_duration(seconds: float) -> str:
    h = int(seconds // 3600)
    m = int((seconds % 3600) // 60)
    s = int(seconds % 60)
    if h:
        return f"{h}h {m:02d}m {s:02d}s"
    if m:
        return f"{m}m {s:02d}s"
    return f"{s}s"


def check_ffmpeg():
    if subprocess.run(["ffmpeg", "-version"], capture_output=True).returncode != 0:
        print("ffmpeg not found. Install with: brew install ffmpeg", file=sys.stderr)
        sys.exit(1)


def get_duration(audio_path: Path) -> float:
    result = subprocess.run(
        ["ffprobe", "-v", "error", "-show_entries", "format=duration",
         "-of", "default=noprint_wrappers=1:nokey=1", str(audio_path)],
        capture_output=True, text=True, check=True
    )
    return float(result.stdout.strip())


def extract_chunk(audio_path: Path, start: float, duration: float, out_path: Path):
    """Extract a slice of the audio as 16kHz mono WAV — faster-whisper's preferred format."""
    subprocess.run(
        ["ffmpeg", "-y",
         "-ss", str(start), "-accurate_seek",
         "-i", str(audio_path),
         "-t", str(duration),
         "-ar", "16000", "-ac", "1",
         "-c:a", "pcm_s16le",
         str(out_path)],
        capture_output=True, check=True
    )


def progress_ticker(start_time: float, audio_duration: float,
                    current_pos: list, stop_event: threading.Event):
    while not stop_event.wait(10):
        elapsed = time.time() - start_time
        pos = current_pos[0]
        if pos > 0 and elapsed > 5:
            speed = pos / elapsed
            remaining_audio = max(0, audio_duration - pos)
            eta = remaining_audio / speed if speed > 0 else 0
            pct = (pos / audio_duration * 100) if audio_duration else 0
            line = (
                f"  ⏱  {format_duration(pos)} / {format_duration(audio_duration)}"
                f"  ({pct:.1f}%)"
                f"  |  {speed:.1f}x realtime"
                f"  |  ETA: ~{format_duration(eta)}"
            )
        else:
            line = f"  ⏱  Warming up... elapsed {format_duration(elapsed)}"
        print(f"\r{line:<90}", end="", flush=True)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("audio_file")
    parser.add_argument("--model", default="small.en",
                        choices=["tiny.en", "base.en", "small.en", "medium.en", "large-v3"],
                        help="Model size (default: small.en — plenty for chapter detection)")
    parser.add_argument("--threads", type=int, default=2,
                        help="CPU threads (default: 2 — leaves cores free for other apps)")
    parser.add_argument("--chunk-minutes", type=float, default=30,
                        help="Chunk size in minutes (default: 30 — keeps memory bounded)")
    args = parser.parse_args()

    audio_path = Path(args.audio_file)
    if not audio_path.exists():
        print(f"Error: file not found: {audio_path}", file=sys.stderr)
        sys.exit(1)

    check_ffmpeg()

    try:
        from faster_whisper import WhisperModel
    except ImportError:
        print("Run via:  uv run transcribe.py <file>", file=sys.stderr)
        sys.exit(1)

    audio_duration = get_duration(audio_path)
    chunk_secs = args.chunk_minutes * 60
    num_chunks = int(audio_duration / chunk_secs) + (1 if audio_duration % chunk_secs else 0)

    txt_path  = Path(str(audio_path) + ".transcript.txt")
    json_path = Path(str(audio_path) + ".transcript.json")

    print("=" * 60)
    print(f"  File    : {audio_path.name}")
    print(f"  Length  : {format_duration(audio_duration)}")
    print(f"  Engine  : faster-whisper / {args.model} / int8 / CPU x{args.threads}")
    print(f"  Chunks  : {num_chunks} × {args.chunk_minutes} min")
    print(f"  Output  : {txt_path}")
    print(f"          : {json_path}")
    print("=" * 60)

    # ── Load model once (reused across all chunks) ────────────────────────────
    print(f"\n[1/2] Loading {args.model} (downloads on first run, then cached) ...")
    load_start = time.time()
    model = WhisperModel(
        args.model,
        device="cpu",
        compute_type="int8",
        cpu_threads=args.threads,
        num_workers=1,
    )
    print(f"      Loaded in {format_duration(time.time() - load_start)}")

    # ── Transcribe each chunk ─────────────────────────────────────────────────
    print(f"\n[2/2] Transcribing {num_chunks} chunks — writing as it goes ...")
    print(f"      Tail in another terminal:  tail -f \"{txt_path}\"\n")

    current_pos = [0.0]
    stop_ticker = threading.Event()
    transcribe_start = time.time()
    ticker = threading.Thread(
        target=progress_ticker,
        args=(transcribe_start, audio_duration, current_pos, stop_ticker),
        daemon=True,
    )
    ticker.start()

    segments_data = []
    txt_f = txt_path.open("w", encoding="utf-8")

    try:
        with tempfile.TemporaryDirectory() as tmpdir:
            for i in range(num_chunks):
                start = i * chunk_secs
                if start >= audio_duration:
                    break
                duration = min(chunk_secs, audio_duration - start)
                chunk_path = Path(tmpdir) / f"chunk_{i:04d}.wav"

                extract_chunk(audio_path, start, duration, chunk_path)

                segments_iter, _ = model.transcribe(
                    str(chunk_path),
                    language="en",
                    beam_size=1,
                )

                for seg in segments_iter:
                    abs_start = seg.start + start
                    abs_end   = seg.end   + start
                    text      = seg.text.strip()
                    entry = {"start": abs_start, "end": abs_end, "text": text}
                    segments_data.append(entry)
                    txt_f.write(f"[{format_time(abs_start)} → {format_time(abs_end)}]  {text}\n")
                    txt_f.flush()
                    current_pos[0] = abs_end

                # Chunk done — its temp file is auto-cleaned at end of `with`
                chunk_path.unlink(missing_ok=True)
    finally:
        txt_f.close()
        stop_ticker.set()

    elapsed = time.time() - transcribe_start
    print(f"\nTranscription done in {format_duration(elapsed)}")

    # ── Save JSON ─────────────────────────────────────────────────────────────
    json_path.write_text(json.dumps(segments_data, indent=2, ensure_ascii=False))

    print(f"\n{'=' * 60}")
    print(f"  Segments : {len(segments_data)}")
    print(f"  TXT      : {txt_path}")
    print(f"  JSON     : {json_path}")
    print(f"{'=' * 60}")
    print("\nOpen the .txt file, find chapter markers, then run split.py.")


if __name__ == "__main__":
    main()
