import json
import socket
from types import SimpleNamespace

import numpy as np
import pytest

from autokaraoke import lines, lyrics, pipeline
from autokaraoke.audio import VocalActivity
from autokaraoke.words import Word, keep_sung, trim_pauses


def sing(text, start=10.0, step=0.4, probability=0.9):
    """`text` with `/` for a one-second pause."""
    out, at = [], start
    for token in text.split():
        if token == "/":
            at += 1.0
            continue
        out.append(Word(" " + token, at, at + step * 0.9, probability))
        at += step
    return out


SONG = sing("paper boats are drifting slow / every bridge remembers someone / who forgot the way to go")


class FakeGemini:
    def __init__(self, answer):
        self.answer, self.calls = answer, []
        self.interactions = SimpleNamespace(create=self._create)

    def _create(self, **request):
        self.calls.append(request)
        return SimpleNamespace(output_text=self.answer if isinstance(self.answer, str) else json.dumps(self.answer),
                               usage=SimpleNamespace(total_input_tokens=1000, total_output_tokens=200, total_thought_tokens=None))


def test_gemini_chooses_only_the_breaks():
    client = FakeGemini({"lines": [{"i": 0, "w": "paper"}, {"i": 5, "w": "Every"}, {"i": 9, "w": "who"}]})
    result = lines.ask_gemini(SONG, client=client)
    assert result.starts == [0, 5, 9]
    assert result.cost_usd() == pytest.approx(0.0008)
    assert client.calls[0]["model"] == "gemini-3.5-flash-lite"
    assert client.calls[0]["store"] is False
    assert [line.text for line in lines.to_lines(result.starts, SONG)] == [
        "Paper boats are drifting slow", "Every bridge remembers someone", "Who forgot the way to go"]


def test_a_shifted_number_is_moved_to_its_word():
    assert lines.check_starts({"lines": [{"i": 0, "w": "paper"}, {"i": 6, "w": "every"}, {"i": 8, "w": "who"}]}, SONG) == [0, 5, 9]


@pytest.mark.parametrize("answer", [
    {}, {"lines": []}, [], {"lines": [{"i": n, "w": "invented"} for n in range(6)]}, "not json",
])
def test_a_bad_answer_is_an_error_not_a_bad_lrc(answer):
    with pytest.raises(lines.LineSplitError):
        lines.ask_gemini(SONG, client=FakeGemini(answer))


def test_without_gemini_the_song_still_gets_lines(monkeypatch, tmp_path):
    monkeypatch.delenv("GEMINI_API_KEY", raising=False)
    monkeypatch.setenv("APPDATA", str(tmp_path))
    said = []
    result = pipeline._split(SONG, pipeline.Options(cache_dir=tmp_path), said.append)
    assert result.method == "pauses"
    assert lines.best_starts(SONG, result.starts) == [0, 5, 9]
    assert "GEMINI_API_KEY" in said[0]


def test_the_key_comes_from_the_environment_or_the_private_file(monkeypatch, tmp_path):
    monkeypatch.setenv("APPDATA", str(tmp_path))
    monkeypatch.delenv("GEMINI_API_KEY", raising=False)
    lines.key_file().parent.mkdir()
    lines.key_file().write_text("from-file\n", encoding="utf-8")
    assert lines.api_key() == "from-file"
    monkeypatch.setenv("GEMINI_API_KEY", "from-env")
    assert lines.api_key() == "from-env"


def test_a_silent_server_does_not_hold_the_song(monkeypatch, tmp_path):
    genai = pytest.importorskip("google.genai")
    with socket.create_server(("127.0.0.1", 0)) as silent:
        real = genai.Client
        monkeypatch.setenv("GEMINI_API_KEY", "x")
        monkeypatch.setattr(lines, "GEMINI_TIMEOUT_MS", 300)
        monkeypatch.setattr(genai, "Client", lambda api_key, http_options: real(
            api_key=api_key, http_options={**http_options, "base_url": f"http://127.0.0.1:{silent.getsockname()[1]}"}))
        said = []
        result = pipeline._split(sing("one two three"), pipeline.Options(tmp_path), said.append)
    assert result.method == "pauses" and "timed out" in said[0]


def test_long_pauses_and_wide_lines_are_always_cut():
    song = sing("one two / / / three four five")
    assert lines.best_starts(song) == [0, 2]
    wide = sing(" ".join(["wonderful"] * 12))
    parts = lines.to_lines(lines.best_starts(wide), wide)
    assert all(len(p.text) <= lines.MAX_LINE_CHARS for p in parts)
    assert " ".join(p.text for p in parts).lower() == " ".join(["wonderful"] * 12)


def test_the_model_is_one_more_reason_to_break_not_an_order():
    song = sing("paper boats are drifting slowly down the river every bridge remembers someone walking home alone")  # no pauses
    assert lines.best_starts(song, [0, 8]) == [0, 8]
    # Scraps of a line and a break after "the" are not taken over.
    assert lines.best_starts(song, [0, 1, 2, 7, 8, 13]) == [0, 8]
    assert lines.best_starts([], []) == []


def test_known_text_takes_the_times_of_misheard_words():
    known = lyrics.lyric_lines("[Chorus]\nPaper boats are drifting slow\n\nEvery bridge remembers someone\nWho forgot the way to go")
    heard = sing("paper boots are drifting slow / a bridge remembers someone / who forgot the way go")
    placed = lyrics.place_lyrics(known, heard)
    assert [line.text for line in placed] == known
    assert placed[0].start == pytest.approx(10.0)
    assert placed[2].start == pytest.approx(heard[9].start)
    assert all(line.matched >= 0.75 for line in placed)


def test_a_repeated_chorus_stays_in_order():
    known = ["hold the lantern steady", "morning finds the river", "hold the lantern steady"]
    placed = lyrics.place_lyrics(known, sing("hold the lantern steady / morning finds the river / hold the lantern steady"))
    assert [round(line.start, 1) for line in placed] == [10.0, 12.6, 15.2]


def test_unheard_lines_sit_between_neighbours_and_ask_for_review():
    known = ["paper boats are drifting", "nobody heard this one", "every bridge remembers someone"]
    placed = lyrics.place_lyrics(known, sing("paper boats are drifting / / / every bridge remembers someone"))
    assert placed[0].end <= placed[1].start < placed[2].start
    assert placed[1].matched == 0
    assert any("not found in the recording" in p for p in pipeline.find_problems(placed, "lrclib", "", 0))


def test_an_instrumental_break_clears_the_screen():
    sung = [lyrics.SungLine("a", 10, 12, 1), lyrics.SungLine("b", 30, 32, 1), lyrics.SungLine("c", 34, 35, 1)]
    assert [(t.start_ms, t.text) for t in pipeline.with_pauses(sung)] == [(10_000, "a"), (13_000, ""), (30_000, "b"), (34_000, "c")]


def test_words_over_silence_are_dropped_and_early_starts_are_moved():
    stem = np.zeros(16_000 * 10, dtype=np.float32)
    stem[16_000 * 4:16_000 * 6] = 0.3 * np.sin(np.arange(16_000 * 2) * 0.1)
    heard = [Word(" thanks", 1.0, 2.0, 0.9), Word(" hello", 3.0, 5.0, 0.9), Word(" there", 5.0, 5.9, 0.9)]
    kept = keep_sung(heard, VocalActivity(stem))
    assert [w.text for w in kept] == [" hello", " there"]
    assert kept[0].start == pytest.approx(4.0, abs=0.03)


def test_the_pause_before_a_phrase_does_not_belong_to_its_first_word():
    heard = [Word(" slow", 1.1, 1.4, 0.9, True), Word(" every", 1.4, 3.2, 0.9), Word(" looong", 3.2, 5.0, 0.9)]
    first, second, held = trim_pauses(heard)
    assert (second.start, second.end) == (pytest.approx(2.75), 3.2)
    assert held == heard[2]  # a long note inside a phrase stays long
    assert first == heard[0]
