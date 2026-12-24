"""How far generated times are from people's: songs that LRCLIB has synced are the reference.

    python tools/evaluate.py <songs or folders> [--no-gemini]

Recognises every song from scratch and prints, per song:
  heard    share of the reference words found in the recording
  median, p90   distance between the generated and the reference start of a line, seconds
  shift    the same with its sign (minus: generated earlier)
  <=0.5s   share of lines closer than half a second
  breaks   F1 of line starts against the reference lines
"""
from __future__ import annotations

import argparse
import json
import statistics
import sys
import time
from dataclasses import asdict
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT))

from autokaraoke import audio, lines, lyrics, words  # noqa: E402
from autokaraoke.__main__ import song_paths  # noqa: E402
from autokaraoke.lrc import parse_lrc  # noqa: E402

CACHE = ROOT / ".cache"


def recognised(song: audio.SongFile, model: str) -> list[words.Word]:
    stem = audio.vocal_stem(song.path, CACHE)
    cached = CACHE / f"{audio.file_key(song.path)}-{model.replace('/', '_')}.json"
    if cached.exists():
        heard = [words.Word(**w) for w in json.loads(cached.read_text(encoding="utf-8"))]
    else:
        heard, _ = words.transcribe(stem, model)
        cached.write_text(json.dumps([asdict(w) for w in heard], ensure_ascii=False), encoding="utf-8")
    return words.keep_sung(heard, audio.VocalActivity(stem))


def evaluate(song: audio.SongFile, args: argparse.Namespace) -> dict | None:
    known = lyrics.fetch_lrclib(song.artist, song.title, song.duration_ms)
    if not known or not known.synced or abs(known.duration_ms - song.duration_ms) > 1500:
        return None
    reference = [line for line in parse_lrc(known.synced) if lyrics.lyric_lines(line.text)]
    heard = recognised(song, args.whisper)
    placed = lyrics.place_lyrics([line.text for line in reference], heard)
    offsets = [p.start - r.start_ms / 1000 for p, r in zip(placed, reference) if p.matched]
    split = lines.split_by_pauses(heard) if args.no_gemini else lines.ask_gemini(heard, args.gemini)
    made = lines.to_lines(lines.tidy_starts(split.starts, heard), heard)
    truth, mine = [p.start for p in placed if p.matched >= 0.5], [m.start for m in made]
    hit = sum(any(abs(a - b) < 0.05 for b in mine) for a in truth)
    distance = sorted(map(abs, offsets))
    return {"heard": statistics.mean(p.matched for p in placed), "median": statistics.median(distance),
            "p90": distance[int(len(distance) * 0.9)], "shift": statistics.median(offsets),
            "close": sum(d <= 0.5 for d in distance) / len(reference), "breaks": 2 * hit / (len(truth) + len(mine)),
            "confidence": statistics.mean(w.probability for w in heard), "cost": split.cost_usd() or 0}


def main() -> None:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    parser = argparse.ArgumentParser()
    parser.add_argument("songs", nargs="+")
    parser.add_argument("--whisper", default=words.DEFAULT_WHISPER)
    parser.add_argument("--gemini", default=lines.DEFAULT_GEMINI)
    parser.add_argument("--no-gemini", action="store_true")
    args = parser.parse_args()
    print(f"{'song':34} heard median   p90  shift <=0.5s breaks  conf   sec")
    for path in song_paths(args.songs):
        started = time.monotonic()
        try:
            r = evaluate(audio.read_song(path), args)
        except Exception as error:
            print(f"{path.stem[:34]:34} {type(error).__name__}: {error}")
            continue
        print(f"{path.stem[:34]:34} " + ("no reference" if r is None else
              f"{r['heard']:5.0%} {r['median']:6.2f} {r['p90']:5.2f} {r['shift']:+6.2f} {r['close']:6.0%} {r['breaks']:6.0%} "
              f"{r['confidence']:5.2f} {time.monotonic() - started:5.0f}"), flush=True)


if __name__ == "__main__":
    main()
