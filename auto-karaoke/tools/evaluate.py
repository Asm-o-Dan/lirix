"""How far generated times are from LRCLIB: songs it has synced are the reference.

    python tools/evaluate.py <songs or folders> [--gemini] [--cached] [--worst N]

The words are recognised from scratch (or taken from .cache; `--cached` skips songs that are not there yet).
Three tables:
  lines   the reference TEXT put on the recognised words; distance between generated and reference line starts.
          `even` is the same after the constant shift of the song is taken away: people often sync a little early.
  words   the same for single words, only where LRCLIB has word sync. That sync is made by another aligner,
          not by hand, so this is agreement of two machines, not an error against the truth.
  breaks  lines made WITHOUT the reference text: F1 of their starts against the reference line starts.
Song texts stay in .cache; nothing of them is printed.
"""
from __future__ import annotations

import argparse
import json
import statistics
import sys
import urllib.parse
import urllib.request
from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT))

from autokaraoke import audio, lines, lyrics, words  # noqa: E402
from autokaraoke.__main__ import song_paths  # noqa: E402
from autokaraoke.lrc import parse_lrc  # noqa: E402

CACHE = ROOT / ".cache"


@dataclass(frozen=True)
class RefLine:
    text: str
    start: float
    words: tuple[tuple[int, float], ...]  # (character, start)


def reference(song: audio.SongFile) -> list[RefLine] | None:
    cached = CACHE / f"{audio.file_key(song.path)}-lrclib.json"
    if not cached.exists():
        query = urllib.parse.urlencode({"artist_name": song.artist, "track_name": song.title})
        request = urllib.request.Request(f"{lyrics.LRCLIB}/search?{query}", headers={"User-Agent": "lrc-client/1"})
        with urllib.request.urlopen(request, timeout=20) as response:
            cached.write_text(json.dumps(json.load(response), ensure_ascii=False), encoding="utf-8")
    close = [r for r in json.loads(cached.read_text(encoding="utf-8"))
             if r.get("syncedLyrics") and r.get("duration") and abs(float(r["duration"]) * 1000 - song.duration_ms) <= 1500]
    if not close:
        return None
    best = min(close, key=lambda r: (not r.get("hasWordSync"), abs(float(r["duration"]) * 1000 - song.duration_ms)))
    if not best.get("hasWordSync"):
        return [RefLine(line.text, line.start_ms / 1000, ()) for line in parse_lrc(best["syncedLyrics"]) if lyrics.lyric_lines(line.text)]
    import yaml

    out = []
    for line in yaml.safe_load(best["lyricsfile"])["lines"]:
        text = " ".join(str(line["text"]).split())
        if not lyrics.lyric_lines(text):
            continue
        timed, at = [], 0
        for word in line.get("words") or []:
            found = text.find(str(word["text"]).strip(), at)
            if found < 0:
                timed = []
                break
            timed.append((found, word["start_ms"] / 1000))
            at = found + len(str(word["text"]).strip())
        out.append(RefLine(text, line["start_ms"] / 1000, tuple(timed)))
    return out


def quantile(values: list[float], share: float) -> float:
    ordered = sorted(values)
    return ordered[min(len(ordered) - 1, int(len(ordered) * share))]


def within(values: list[float], limit: float, total: int) -> float:
    return sum(abs(v) <= limit for v in values) / max(1, total)


def f1(truth: list[float], mine: list[float], tolerance: float = 0.05) -> float:
    hit = sum(any(abs(a - b) < tolerance for b in mine) for a in truth)
    return 2 * hit / max(1, len(truth) + len(mine))


def main() -> None:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("songs", nargs="+")
    parser.add_argument("--whisper", default=words.DEFAULT_WHISPER)
    parser.add_argument("--gemini", action="store_true", help="also split lines with the free Gemini model")
    parser.add_argument("--cached", action="store_true", help="only songs that were recognised before")
    parser.add_argument("--worst", type=int, default=0, help="show that many worst lines of every song")
    args = parser.parse_args()
    line_rows, word_rows, break_rows, worst = [], [], [], []
    all_lines, all_even, all_words, total_lines, total_words = [], [], [], 0, 0
    for path in song_paths(args.songs):
        name = path.stem[:30]
        if args.cached and not list(CACHE.glob(f"{audio.file_key(path)}-{args.whisper}-*.json")):
            continue
        song = audio.read_song(path)
        truth = reference(song)
        if not truth:
            line_rows.append(f"{name:30} no synced reference of this length")
            continue
        heard, _ = words.hear(path, CACHE, args.whisper)
        placed = lyrics.place_lyrics([line.text for line in truth], heard)
        off = [(p.start - r.start, n) for n, (p, r) in enumerate(zip(placed, truth)) if p.matched]
        errors = [e for e, _ in off]
        shift = statistics.median(errors)
        even = [e - shift for e in errors]
        size = [abs(e) for e in errors]
        line_rows.append(f"{name:30} {len(truth):5} {statistics.mean(p.matched for p in placed):6.0%} {statistics.median(size):6.2f} {quantile(size, .9):6.2f} "
                         f"{shift:+6.2f} {within(errors, .3, len(truth)):6.0%} {within(even, .3, len(truth)):6.0%} {within(errors, 1, len(truth)):6.0%}")
        all_lines += errors
        all_even += even
        total_lines += len(truth)
        for error, n in sorted(off, key=lambda item: -abs(item[0]))[:args.worst]:
            worst.append(f"{name:30} line {n + 1:3} at {truth[n].start:6.1f} s: {error:+6.2f} s, {placed[n].matched:4.0%} of its words heard")
        pairs, expected = [], 0
        for p, r in zip(placed, truth):
            mine = {w.at: w.start for w in p.words}
            expected += len(r.words)
            pairs += [mine[at] - start for at, start in r.words if at in mine]
        if pairs:
            size = [abs(e) for e in pairs]
            word_rows.append(f"{name:30} {expected:5} {len(pairs) / expected:6.0%} {statistics.median(size):6.2f} {quantile(size, .9):6.2f} "
                             f"{statistics.median(pairs):+6.2f} {within(pairs, .1, expected):6.0%} {within(pairs, .2, expected):6.0%} {within(pairs, .3, expected):6.0%}")
            all_words += pairs
            total_words += expected
        starts = [p.start for p in placed if p.matched >= 0.5]
        split = {"pauses": lines.split_by_pauses(heard)}
        if args.gemini:
            split["gemini"] = lines.ask_gemini(heard)
        row = f"{name:30} {len(truth):5}"
        for made in split.values():
            made = lines.to_lines(lines.tidy_starts(made.starts, heard), heard)
            row += f" {len(made):7} {f1(starts, [m.start for m in made]):6.0%}"
        break_rows.append(row)
    print(f"{'LINES':30} {'lines':>5} {'heard':>6} {'median':>6} {'p90':>6} {'shift':>6} {'<=0.3':>6} {'even':>6} {'<=1.0':>6}")
    print("\n".join(line_rows))
    if all_lines:
        size = [abs(e) for e in all_lines]
        print(f"{'all':30} {total_lines:5} {'':6} {statistics.median(size):6.2f} {quantile(size, .9):6.2f} {statistics.median(all_lines):+6.2f} "
              f"{within(all_lines, .3, total_lines):6.0%} {within(all_even, .3, total_lines):6.0%} {within(all_lines, 1, total_lines):6.0%}")
    if all_words:
        print(f"\n{'WORDS':30} {'words':>5} {'timed':>6} {'median':>6} {'p90':>6} {'shift':>6} {'<=0.1':>6} {'<=0.2':>6} {'<=0.3':>6}")
        size = [abs(e) for e in all_words]
        print("\n".join(word_rows))
        print(f"{'all':30} {total_words:5} {len(all_words) / total_words:6.0%} {statistics.median(size):6.2f} {quantile(size, .9):6.2f} {statistics.median(all_words):+6.2f} "
              f"{within(all_words, .1, total_words):6.0%} {within(all_words, .2, total_words):6.0%} {within(all_words, .3, total_words):6.0%}")
    if break_rows:
        print(f"\n{'BREAKS':30} {'lines':>5} {'pauses':>7} {'F1':>6}" + (f" {'gemini':>7} {'F1':>6}" if args.gemini else ""))
        print("\n".join(break_rows))
    if worst:
        print("\nWORST LINES\n" + "\n".join(worst))


if __name__ == "__main__":
    main()
