"""Ready lyrics: LRCLIB lookup and putting known text on the times of the recognised words."""
from __future__ import annotations

import json
import re
import unicodedata
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass
from difflib import SequenceMatcher
from functools import lru_cache

from .words import Word

LRCLIB = "https://lrclib.net/api"


@dataclass(frozen=True)
class KnownLyrics:
    plain: str | None
    synced: str | None
    duration_ms: int


@dataclass(frozen=True)
class SungLine:
    text: str
    start: float
    end: float
    matched: float  # share of the line's words found in the recording


def fetch_lrclib(artist: str, title: str, duration_ms: int) -> KnownLyrics | None:
    """The closest record by length. Raises OSError when LRCLIB does not answer."""
    query = urllib.parse.urlencode({"artist_name": artist, "track_name": title})
    request = urllib.request.Request(f"{LRCLIB}/search?{query}", headers={"User-Agent": "lrc-client/1"})
    with urllib.request.urlopen(request, timeout=20) as response:
        records = [r for r in json.load(response) if r.get("plainLyrics") or r.get("syncedLyrics")]
    if not records:
        return None

    def rank(record: dict) -> tuple[bool, float]:
        far = abs(float(record.get("duration") or 0) * 1000 - duration_ms)
        return far > 3000 or not record.get("syncedLyrics"), far

    best = min(records, key=rank)
    return KnownLyrics(best.get("plainLyrics"), best.get("syncedLyrics"), round(float(best.get("duration") or 0) * 1000))


def lyric_lines(text: str) -> list[str]:
    """Lines to sing: no blank lines and no `[Chorus]` headings."""
    lines = (" ".join(line.split()) for line in text.splitlines())
    return [line for line in lines if line and not re.fullmatch(r"[\[(][^\])]*[\])]:?", line)]


def _key(token: str) -> str:
    token = unicodedata.normalize("NFKC", token).lower().replace("ё", "е")
    return "".join(ch for ch in token if ch.isalnum())


@lru_cache(maxsize=200_000)
def _similarity(a: str, b: str) -> float:
    if a == b:
        return 1.0
    if min(len(a), len(b)) < 3 or abs(len(a) - len(b)) > 4:
        return 0.0
    return SequenceMatcher(None, a, b, autojunk=False).ratio()


def _align(left: list[str], right: list[str]) -> list[int | None]:
    """Global alignment; for every left token the index of its right token, or None."""
    gap = -0.4
    rows, cols = len(left), len(right)
    score = [[0.0] * (cols + 1) for _ in range(rows + 1)]
    move = [bytearray(cols + 1) for _ in range(rows + 1)]
    for i in range(1, rows + 1):
        score[i][0], move[i][0] = i * gap, 1
    for j in range(1, cols + 1):
        score[0][j], move[0][j] = j * gap, 2
    for i in range(1, rows + 1):
        above, row, moves, token = score[i - 1], score[i], move[i], left[i - 1]
        for j in range(1, cols + 1):
            similar = _similarity(token, right[j - 1])
            best, step = above[j - 1] + (2 * similar if similar >= 0.7 else -1.0), 0
            if above[j] + gap > best:
                best, step = above[j] + gap, 1
            if row[j - 1] + gap > best:
                best, step = row[j - 1] + gap, 2
            row[j], moves[j] = best, step
    out: list[int | None] = [None] * rows
    i, j = rows, cols
    while i and j:
        step = move[i][j]
        if step == 0:
            if _similarity(left[i - 1], right[j - 1]) >= 0.7:
                out[i - 1] = j - 1
            i, j = i - 1, j - 1
        elif step == 1:
            i -= 1
        else:
            j -= 1
    return out


def place_lyrics(lines: list[str], words: list[Word]) -> list[SungLine]:
    """Known lines at the times of the recognised words. Lines nobody heard are placed between neighbours."""
    tokens: list[tuple[int, int, str]] = []  # line, position in line, key
    sizes: list[int] = []
    for number, line in enumerate(lines):
        keys = [k for k in map(_key, re.split(r"[\s\-–—/]+", line)) if k]
        sizes.append(len(keys))
        tokens += [(number, position, k) for position, k in enumerate(keys)]
    heard = [(k, w) for k, w in ((_key(w.text), w) for w in words) if k]
    if not tokens or not heard:
        return []
    found: list[list[tuple[int, int]]] = [[] for _ in lines]
    for (number, position, _), index in zip(tokens, _align([t[2] for t in tokens], [k for k, _ in heard])):
        if index is not None:
            found[number].append((position, index))
    pace = sorted(b[1].start - a[1].start for a, b in zip(heard, heard[1:]))[len(heard) // 2 - 1] if len(heard) > 1 else 0.3
    pace = min(max(pace, 0.12), 0.8)
    placed: list[SungLine | None] = []
    for number, line in enumerate(lines):
        if not found[number]:
            placed.append(None)
            continue
        position, index = found[number][0]
        start = heard[index][1].start
        if position:  # the first words were not recognised: step back at the song's pace, but not over the word before
            earliest = heard[index - 1][1].end if index else 0.0
            start = max(min(earliest, start), start - position * pace)
        placed.append(SungLine(line, start, heard[found[number][-1][1]][1].end, len(found[number]) / sizes[number]))
    return _fill_unheard(lines, sizes, placed, pace)


def _fill_unheard(lines: list[str], sizes: list[int], placed: list[SungLine | None], pace: float) -> list[SungLine]:
    out: list[SungLine] = []
    number = 0
    while number < len(lines):
        line = placed[number]
        if line is not None:
            start = max(line.start, out[-1].start) if out else line.start
            out.append(SungLine(line.text, start, max(start, line.end), line.matched))
            number += 1
            continue
        last = number
        while last + 1 < len(lines) and placed[last + 1] is None:
            last += 1
        following = placed[last + 1].start if last + 1 < len(lines) else None
        need = [max(1, size) * pace for size in sizes[number:last + 1]]
        begin = out[-1].end if out else max(0.0, (following or 0.0) - sum(need))
        room = max(0.0, following - begin) if following is not None else sum(need)
        scale = min(1.0, room / sum(need))
        for offset, seconds in enumerate(need):
            out.append(SungLine(lines[number + offset], begin, begin + seconds * scale, 0.0))
            begin += seconds * scale
        number = last + 1
    return out
