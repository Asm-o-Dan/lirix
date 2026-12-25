"""One song from file to a checked LRC."""
from __future__ import annotations

import json
import re
import time
from dataclasses import asdict, dataclass, field
from pathlib import Path

from . import audio, hub, lines, lyrics, words
from .lrc import LrcRejected, TimedLine, render_lrc, strip_words, validate_lrc

INSTRUMENTAL_GAP = 7.0  # after this many seconds without words the last line is cleared from the screen
READY, REVIEW = "ready", "review"


@dataclass
class Karaoke:
    artist: str
    title: str
    duration_ms: int
    track_fp: str
    grade: str
    problems: list[str]
    text_source: str  # "recognised", "lrclib" or "file"
    line_method: str
    language: str
    stats: dict = field(default_factory=dict)
    published: dict | None = None


@dataclass
class Options:
    cache_dir: Path
    whisper: str = words.DEFAULT_WHISPER
    gemini: str = lines.DEFAULT_GEMINI
    language: str | None = None
    use_gemini: bool = True
    known_text: str | None = None
    known_source: str = "file"


def make(song: audio.SongFile, options: Options, say=print) -> tuple[Karaoke, str]:
    clock, seconds = time.monotonic(), {}

    def lap(name: str) -> None:
        nonlocal clock
        now = time.monotonic()
        seconds[name], clock = round(now - clock, 1), now

    say("  separating the voice…")
    audio.vocal_stem(song.path, options.cache_dir)
    lap("vocals")
    say("  recognising the words…")
    heard, language = words.hear(song.path, options.cache_dir, options.whisper, options.language)
    lap("words")
    stats: dict = {"words": len(heard)}
    if not heard:
        raise ValueError("no singing was recognised")

    if options.known_text:
        source, method = options.known_source, "lyrics"
        sung = lyrics.place_lyrics(lyrics.lyric_lines(options.known_text), heard)
    else:
        source = "recognised"
        split = _split(heard, options, say)
        method = split.method
        stats |= {"input_tokens": split.input_tokens, "output_tokens": split.output_tokens, "cost_usd": split.cost_usd()}
        sung = lines.to_lines(lines.best_starts(heard, split.starts), heard)
    lap("lines")

    text = render_lrc(with_pauses(sung))
    problems = find_problems(sung, source, text, song.duration_ms)
    stats |= {"lines": len(sung), "lines_with_words": sum(1 for s in sung if s.words),
              "confidence": round(sum(s.matched for s in sung) / max(1, len(sung)), 3), "seconds": seconds}
    return Karaoke(song.artist, song.title, song.duration_ms, hub.track_fingerprint(song.artist, song.title),
                   REVIEW if problems else READY, problems, source, method, language, stats), text


def _split(heard: list[words.Word], options: Options, say) -> lines.SplitResult:
    if options.use_gemini:
        try:
            return lines.ask_gemini(heard, options.gemini)
        except Exception as error:  # network, quota, bad answer: the song still gets lines
            say(f"  Gemini did not split the lines ({error}); splitting by pauses")
    return lines.SplitResult([], "pauses")


def with_pauses(sung: list[lyrics.SungLine]) -> list[TimedLine]:
    out: list[TimedLine] = []
    for index, line in enumerate(sung):
        out.append(TimedLine(round(line.start * 1000), line.text, line.words))
        following = sung[index + 1].start if index + 1 < len(sung) else None
        if following is not None and following - line.end > INSTRUMENTAL_GAP:
            out.append(TimedLine(round((line.end + 1) * 1000), ""))
    return out


def find_problems(sung: list[lyrics.SungLine], source: str, text: str, duration_ms: int) -> list[str]:
    """Why a person should look at the result before it goes to the hub; empty means it may be published."""
    problems: list[str] = []
    try:
        validate_lrc(strip_words(text), duration_ms)
    except LrcRejected as error:
        problems.append(f"the hub would refuse it: {error}")
    if not sung:
        return problems
    weak = [line for line in sung if line.matched < 0.5]
    if len(weak) > len(sung) * 0.15:
        reason = "were not found in the recording" if source != "recognised" else "were recognised poorly"
        problems.append(f"{len(weak)} of {len(sung)} lines {reason}")
    rushed = sum(1 for a, b in zip(sung, sung[1:]) if b.start - a.start < 0.35)
    if rushed > max(1, len(sung) * 0.05):
        problems.append(f"{rushed} lines last less than 0.35 s")
    run = longest = 1
    for a, b in zip(sung, sung[1:]):
        run = run + 1 if a.text == b.text else 1
        longest = max(longest, run)
    if source == "recognised" and longest > 6:
        problems.append(f"the same line repeats {longest} times in a row")
    return problems


def file_stem(artist: str, title: str) -> str:
    return re.sub(r'[<>:"/\\|?*\x00-\x1f]', "_", f"{artist} - {title}")[:150].rstrip(". ")


def save(karaoke: Karaoke, text: str, out_dir: Path) -> Path:
    out_dir.mkdir(parents=True, exist_ok=True)
    path = out_dir / (file_stem(karaoke.artist, karaoke.title) + ".lrc")
    path.write_text(text + "\n", encoding="utf-8", newline="\n")
    write_report(path, karaoke)
    return path


def write_report(lrc_path: Path, karaoke: Karaoke) -> None:
    lrc_path.with_suffix(".json").write_text(json.dumps(asdict(karaoke), ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def load(lrc_path: Path) -> tuple[Karaoke, str]:
    report = json.loads(lrc_path.with_suffix(".json").read_text(encoding="utf-8"))
    return Karaoke(**report), lrc_path.read_text(encoding="utf-8")
