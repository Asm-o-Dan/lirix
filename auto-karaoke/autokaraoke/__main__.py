"""python -m autokaraoke make <songs> · python -m autokaraoke publish <lrc files>"""
from __future__ import annotations

import argparse
import sys
import time
from pathlib import Path

from . import audio, hub, lines, lyrics, pipeline, words
from .lrc import LrcRejected, strip_words, validate_lrc

ROOT = Path(__file__).resolve().parent.parent


def song_paths(items: list[str]) -> list[Path]:
    out: list[Path] = []
    for item in map(Path, items):
        if item.is_dir():
            out += sorted(p for p in item.iterdir() if p.suffix.lower() in audio.AUDIO_SUFFIXES)
        else:
            out.append(item)
    return out


def better_exists(server: hub.Hub, artist: str, title: str, duration_ms: int) -> str | None:
    """Lirix asks the hub BEFORE LRCLIB, so a generated LRC would push out a synced text made by people."""
    if server.lookup(hub.track_fingerprint(artist, title), duration_ms):
        return "the hub already has this song"
    known = lyrics.fetch_lrclib(artist, title, duration_ms)
    if known and known.synced and abs(known.duration_ms - duration_ms) <= 10_000:
        return "LRCLIB already has synced lyrics"
    return None


def command_make(args: argparse.Namespace) -> int:
    failed = 0
    paths = song_paths(args.songs)
    if args.lyrics and len(paths) != 1:
        sys.exit("--lyrics works with one song")
    for path in paths:
        started = time.monotonic()
        try:
            song = audio.read_song(path, args.artist, args.title)
            print(f"{song.artist} — {song.title}")
            if not args.force:
                reason = better_exists(hub.Hub(args.hub), song.artist, song.title, song.duration_ms)
                if reason:
                    print(f"  skipped: {reason} (--force to generate anyway)")
                    continue
            text, source = (Path(args.lyrics).read_text(encoding="utf-8-sig"), "file") if args.lyrics else (None, "")
            if text is None and not args.ignore_known:
                known = lyrics.fetch_lrclib(song.artist, song.title, song.duration_ms)
                text, source = (known.plain, "lrclib") if known else (None, "")
            karaoke, lrc_text = pipeline.make(song, pipeline.Options(
                cache_dir=ROOT / ".cache", whisper=args.whisper, gemini=args.gemini, language=args.language,
                use_gemini=not args.no_gemini, known_text=text, known_source=source))
            saved = pipeline.save(karaoke, lrc_text, Path(args.out))
        except (OSError, ValueError, hub.HubError) as error:
            failed += 1
            print(f"  failed: {error}", file=sys.stderr)
            continue
        tokens = karaoke.stats.get("input_tokens", 0) + karaoke.stats.get("output_tokens", 0)
        print(f"  {karaoke.grade}: {karaoke.stats['lines']} lines, text: {karaoke.text_source}, split: {karaoke.line_method}, "
              f"{time.monotonic() - started:.0f} s" + (f", {tokens} free tokens" if tokens else ""))
        for problem in karaoke.problems:
            print(f"  ! {problem}")
        print(f"  {saved}")
    return 1 if failed else 0


def command_publish(args: argparse.Namespace) -> int:
    server = hub.Hub(args.hub)
    queue: list[tuple[Path, pipeline.Karaoke, str]] = []
    for path in map(Path, args.files):
        karaoke, text = pipeline.load(path)
        name = f"{karaoke.artist} — {karaoke.title}"
        try:
            checked = validate_lrc(strip_words(text), karaoke.duration_ms)
            skip = ("already published" if karaoke.published else
                    f"needs a look: {'; '.join(karaoke.problems)}" if karaoke.grade != pipeline.READY and not args.reviewed else
                    better_exists(server, karaoke.artist, karaoke.title, karaoke.duration_ms))
        except LrcRejected as error:
            skip = f"the hub would refuse it: {error}"
        if skip:
            print(f"skip     {name}: {skip}")
        else:
            print(f"publish  {name}: {checked.timed_lines} lines")
            queue.append((path, karaoke, checked.canonical))
    if not queue:
        return 0
    if not args.yes:
        print(f"\nEveryone who uses {server.base_url} will see these lyrics.")
        if input(f"Publish {len(queue)}? Type yes: ").strip().lower() != "yes":
            print("Nothing was sent.")
            return 1
    identity = hub.Identity.load_or_create(Path(args.identity))
    for path, karaoke, canonical in queue:
        try:
            result = server.submit(identity, karaoke.track_fp, karaoke.duration_ms, canonical)
        except hub.HubError as error:
            print(f"{karaoke.artist} — {karaoke.title}: {error}", file=sys.stderr)
            if error.status == 429:
                print(f"The daily limit is used up; try again in {error.retry_after_sec // 60 + 1} min.", file=sys.stderr)
            if error.status in (401, 403, 429):
                return 1
            continue
        karaoke.published = {"hub": server.base_url, "id": result.entry_id, "author": identity.key_id[:8]}
        pipeline.write_report(path, karaoke)
        print(f"sent     {karaoke.artist} — {karaoke.title}: {result.entry_id}" + (" (it was already there)" if result.duplicate else ""))
    return 0


def main() -> int:
    for stream in (sys.stdout, sys.stderr):
        stream.reconfigure(encoding="utf-8", errors="replace")
    parser = argparse.ArgumentParser(prog="autokaraoke", description=__doc__)
    commands = parser.add_subparsers(required=True)
    make = commands.add_parser("make", help="song files -> LRC files; nothing is published")
    make.add_argument("songs", nargs="+", help="audio files or folders")
    make.add_argument("--artist")
    make.add_argument("--title")
    make.add_argument("--lyrics", help="text file with the right lyrics, one line per karaoke line")
    make.add_argument("--ignore-known", action="store_true", help="recognise the words even if LRCLIB has the text")
    make.add_argument("--force", action="store_true", help="generate even if a synced text already exists")
    make.add_argument("--language", help="language code such as ru; detected by default")
    make.add_argument("--whisper", default=words.DEFAULT_WHISPER)
    make.add_argument("--gemini", default=lines.DEFAULT_GEMINI, choices=lines.FREE_MODELS, help="model that splits lines (default: %(default)s)")
    make.add_argument("--no-gemini", action="store_true", help="split lines by pauses")
    make.add_argument("--out", default=str(ROOT / "out"))
    make.add_argument("--hub", default=hub.DEFAULT_HUB)
    make.set_defaults(run=command_make)
    publish = commands.add_parser("publish", help="send finished LRC files to the hub (lines only: v1 has no word times)")
    publish.add_argument("files", nargs="+", help=".lrc files made by `make`")
    publish.add_argument("--reviewed", action="store_true", help="also send files marked `review`: you have checked them")
    publish.add_argument("--yes", action="store_true", help="do not ask")
    publish.add_argument("--identity", default=str(hub.default_identity_path()))
    publish.add_argument("--hub", default=hub.DEFAULT_HUB)
    publish.set_defaults(run=command_publish)
    args = parser.parse_args()
    return args.run(args)


if __name__ == "__main__":
    sys.exit(main())
