"""Sung words with their times: Whisper on the vocal stem."""
from __future__ import annotations

import json
import re
from dataclasses import asdict, dataclass, replace
from pathlib import Path

import numpy as np

from .audio import VocalActivity, file_key, vocal_stem

DEFAULT_WHISPER = "large-v3-turbo"

# What Whisper writes over music without words; it learned these from video subtitles.
_CREDITS = re.compile(
    r"dimatorzok|субтитр|редактор\s+\w\.|корректор|продолжение следует|спасибо за (?:просмотр|внимание)|"
    r"amara\.org|subtitles? by|thanks for watching|thank you for watching", re.IGNORECASE)


@dataclass(frozen=True)
class Word:
    text: str  # as Whisper gives it: a leading space where the language uses spaces
    start: float
    end: float
    probability: float
    phrase_end: bool = False


def transcribe(stem: np.ndarray, model_name: str = DEFAULT_WHISPER, language: str | None = None) -> tuple[list[Word], str]:
    from faster_whisper import WhisperModel

    model = WhisperModel(model_name, device="cpu", compute_type="int8")
    segments, info = model.transcribe(
        stem, language=language, word_timestamps=True, beam_size=5,
        condition_on_previous_text=False,  # otherwise one bad line repeats through the whole song
        hallucination_silence_threshold=2.0)
    words: list[Word] = []
    for segment in segments:
        if _CREDITS.search(segment.text):
            continue
        spoken = [w for w in segment.words or [] if w.word.strip()]
        words += [Word(w.word, float(w.start), float(w.end), float(w.probability), i == len(spoken) - 1)
                  for i, w in enumerate(spoken)]
    return words, info.language


def hear(path: Path, cache_dir: Path, model_name: str = DEFAULT_WHISPER, language: str | None = None) -> tuple[list[Word], str]:
    """The sung words of a song file. What Whisper answered is cached, so lines can be tried again at once."""
    stem = vocal_stem(path, cache_dir)
    cached = cache_dir / f"{file_key(path)}-{re.sub(r'[^A-Za-z0-9.-]', '_', model_name)}-{language or 'auto'}.json"
    if cached.exists():
        saved = json.loads(cached.read_text(encoding="utf-8"))
        words, language = [Word(**word) for word in saved["words"]], saved["language"]
    else:
        words, language = transcribe(stem, model_name, language)
        cached.write_text(json.dumps({"language": language, "words": [asdict(w) for w in words]}, ensure_ascii=False), encoding="utf-8")
    return trim_pauses(keep_sung(words, VocalActivity(stem))), language


def trim_pauses(words: list[Word]) -> list[Word]:
    """Whisper glues the pause before a phrase to its first word, so lines light up too early.

    The end of that word is right; its start is moved to a length that fits its letters.
    """
    out: list[Word] = []
    for index, word in enumerate(words):
        opens = index == 0 or words[index - 1].phrase_end or word.start - words[index - 1].end > 0.3
        longest = 0.15 + 0.06 * sum(ch.isalnum() for ch in word.text)
        out.append(replace(word, start=word.end - longest) if opens and word.end - word.start > longest else word)
    return out


def keep_sung(words: list[Word], activity: VocalActivity) -> list[Word]:
    """Drops words placed over silence and moves a word that starts in a pause to where the voice comes in."""
    out: list[Word] = []
    previous_end = 0.0
    for word in words:
        if activity.share(word.start - 0.1, word.end + 0.1) < 0.1:
            continue
        start = max(previous_end, activity.onset(word.start, word.end))
        end = max(start, word.end)
        out.append(Word(word.text, start, end, word.probability, word.phrase_end))
        previous_end = start
    return out
