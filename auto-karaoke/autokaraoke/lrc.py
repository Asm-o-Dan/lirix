"""LRC text: building it and checking it by the rules of LRC Hub v1.

`validate_lrc` repeats lrc-hub/src/validation.ts (contract .sdd/contracts/lrc_hub_api_v1.md, section 5)
and is tested against the same golden vectors. Word times go into lines of their own under the sung line,
contract .sdd/contracts/lrc_words_v1.md; the hub does not keep them.
"""
from __future__ import annotations

import re
from dataclasses import dataclass

MAX_LRC_BYTES = 65_536
MAX_LRC_LINES = 500
MIN_TIMED_LINES = 5
MAX_LINE_CHARS = 500
DURATION_TOLERANCE_MS = 10_000

_TIMED = re.compile(r"\[([0-9]{2}):([0-9]{2})\.([0-9]{2,3})\](.*)", re.DOTALL)
_STARTS_WITH_TIMESTAMP = re.compile(r"\[[0-9]")
_METADATA = re.compile(r"\[[A-Za-z#][^\]]*\]")
_MARKUP = re.compile(r"<[^<>]*>")
_LINE_BREAK = re.compile(r"\r\n|\r|\n")
_LINE_SPACE = " \t\u00a0\u1680" + "".join(map(chr, range(0x2000, 0x200B))) + "\u202f\u205f\u3000"
_FORBIDDEN_SINGLE = {0x061C, 0x200B, 0x200E, 0x200F, 0x2028, 0x2029, 0xFEFF, 0xFFFD}


class LrcRejected(ValueError):
    def __init__(self, reason: str, line: int = 0):
        super().__init__(f"{reason} (line {line})" if line else reason)
        self.reason = reason
        self.line = line


@dataclass(frozen=True)
class Lrc:
    canonical: str
    timed_lines: int
    last_timestamp_ms: int


@dataclass(frozen=True)
class SungWord:
    """A word of a line: where its text begins (an index into the Python string) and when it is sung, seconds."""
    at: int
    start: float
    end: float


@dataclass(frozen=True)
class TimedLine:
    start_ms: int
    text: str
    words: tuple[SungWord, ...] = ()


def is_forbidden(cp: int) -> bool:
    if cp < 0x20:
        return cp not in (0x09, 0x0A, 0x0D)
    return (0x7F <= cp <= 0x9F or 0xD800 <= cp <= 0xDFFF or 0x202A <= cp <= 0x202E
            or 0x2066 <= cp <= 0x2069 or cp in _FORBIDDEN_SINGLE)


def validate_lrc(text: str, duration_ms: int = 0) -> Lrc:
    """Returns the canonical LRC or raises LrcRejected with the hub's reason code."""
    if any(is_forbidden(ord(ch)) for ch in text):
        raise LrcRejected("FORBIDDEN_CHARACTER")
    if len(text.encode("utf-8")) > MAX_LRC_BYTES:
        raise LrcRejected("TOO_LARGE")
    canonical: list[str] = []
    non_empty = with_text = 0
    last = -1
    for number, raw in enumerate(_LINE_BREAK.split(text), 1):
        line = raw.rstrip(_LINE_SPACE)
        if not line:
            continue
        non_empty += 1
        if non_empty > MAX_LRC_LINES:
            raise LrcRejected("TOO_MANY_LINES", number)
        match = _TIMED.fullmatch(line)
        if match is None:
            if _STARTS_WITH_TIMESTAMP.match(line):
                raise LrcRejected("BAD_TIMESTAMP", number)
            if _METADATA.fullmatch(line):
                continue
            raise LrcRejected("UNTIMED_LINE", number)
        minutes, seconds, fraction, body = int(match[1]), int(match[2]), match[3], match[4]
        if seconds >= 60:
            raise LrcRejected("BAD_TIMESTAMP", number)
        millis = minutes * 60_000 + seconds * 1_000 + int(fraction) * (10 if len(fraction) == 2 else 1)
        if _STARTS_WITH_TIMESTAMP.match(body):
            raise LrcRejected("MULTIPLE_TIMESTAMPS", number)
        if len(body.encode("utf-16-le")) // 2 > MAX_LINE_CHARS:
            raise LrcRejected("LINE_TOO_LONG", number)
        if _MARKUP.search(body):
            raise LrcRejected("MARKUP", number)
        if millis < last:
            raise LrcRejected("DECREASING_TIMESTAMPS", number)
        last = millis
        if body.strip(_LINE_SPACE):
            with_text += 1
        canonical.append(line)
    if with_text < MIN_TIMED_LINES:
        raise LrcRejected("TOO_FEW_LINES")
    if duration_ms > 0 and last > duration_ms + DURATION_TOLERANCE_MS:
        raise LrcRejected("BEYOND_DURATION")
    return Lrc("\n".join(canonical), len(canonical), last)


def format_timestamp(ms: int) -> str:
    centis = max(0, ms) // 10
    return f"[{centis // 6000:02d}:{centis // 100 % 60:02d}.{centis % 100:02d}]"


_WORDS = "[re:words/"


def word_tag(line: TimedLine) -> str | None:
    """`[re:words/1 13 0@0-350 8@380-700]`: the text length, then character@from-to in ms after the line's own time."""
    if not line.words:
        return None
    units = lambda text: len(text.encode("utf-16-le")) // 2  # Kotlin counts characters this way
    base = max(0, line.start_ms) // 10 * 10  # the time a reader sees in the line
    parts, before = [], 0
    for word in line.words:
        begin = max(before, round(word.start * 1000) - base)
        parts.append(f"{units(line.text[:word.at])}@{begin}-{max(begin, round(word.end * 1000) - base)}")
        before = begin
    return f"{_WORDS}1 {units(line.text)} {' '.join(parts)}]"


def strip_words(text: str) -> str:
    """The LRC with lines only, as LRC Hub v1 takes it."""
    return "\n".join(line for line in _LINE_BREAK.split(text) if not line.lstrip().startswith(_WORDS))


def render_lrc(lines: list[TimedLine]) -> str:
    out: list[str] = []
    for line in lines:
        out.append(format_timestamp(line.start_ms) + line.text)
        if tag := word_tag(line):
            out.append(tag)
    return "\n".join(out)


def parse_lrc(text: str) -> list[TimedLine]:
    """Lenient reader for comparing with somebody else's LRC; lines without a timestamp are ignored."""
    out: list[TimedLine] = []
    for raw in _LINE_BREAK.split(text):
        match = _TIMED.fullmatch(raw.strip())
        if match:
            fraction = int(match[3]) * (10 if len(match[3]) == 2 else 1)
            out.append(TimedLine(int(match[1]) * 60_000 + int(match[2]) * 1_000 + fraction, match[4].strip()))
    return out
