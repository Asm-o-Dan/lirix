"""Sung words with their times: Whisper on the vocal stem."""
from __future__ import annotations

import re
from dataclasses import dataclass

import numpy as np

from .audio import VocalActivity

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
