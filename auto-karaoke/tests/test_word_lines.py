"""Word times: the same vectors are read by Lirix in shared/src/desktopTest/.../LrcWordsGoldenTest.kt."""
import json
import re
from pathlib import Path

import pytest

from autokaraoke import lines, lyrics, pipeline
from autokaraoke.lrc import SungWord, TimedLine, render_lrc, strip_words, validate_lrc, word_tag
from autokaraoke.words import Word
from test_lines import sing

GOLDEN = json.loads((Path(__file__).parent / "golden" / "lrc_words_v1.json").read_text(encoding="utf-8"))


def python_index(text, units):
    return next(n for n in range(len(text) + 1) if len(text[:n].encode("utf-16-le")) // 2 == units)


@pytest.mark.parametrize("vector", GOLDEN["write"], ids=lambda v: v["text"])
def test_written_like_the_contract_says(vector):
    words = tuple(SungWord(python_index(vector["text"], at), start / 1000, end / 1000) for at, _, start, end in vector["words"])
    assert word_tag(TimedLine(vector["lineMs"], vector["text"], words)) == vector["tag"]


def readable(tag, text):
    """The rules Lirix applies before it trusts a tag."""
    match = re.fullmatch(r"\[re:words/1 (\d+)((?: \d+@\d+-\d+)+)\]", tag)
    assert match and int(match[1]) == len(text)
    words = [tuple(map(int, re.split("[@-]", entry))) for entry in match[2].split()]
    ends = [at for at, _, _ in words[1:]] + [len(text)]
    assert all(at < end and text[at:end].strip() for (at, _, _), end in zip(words, ends))
    assert all(begin <= end for _, begin, end in words)
    assert all(a[1] <= b[1] for a, b in zip(words, words[1:]))
    return [text[at:end].strip() for (at, _, _), end in zip(words, ends)]


def test_recognised_words_keep_their_times():
    heard = sing("paper boats are, drifting slow / every bridge,")
    line, second = lines.to_lines([0, 5], heard)
    assert readable(word_tag(TimedLine(10_000, line.text, line.words)), line.text) == ["Paper", "boats", "are,", "drifting", "slow"]
    assert [w.start for w in line.words] == pytest.approx([10.0, 10.4, 10.8, 11.2, 11.6])
    assert second.text == "Every bridge"


def test_a_word_of_a_cut_off_mark_is_left_out():
    heard = [Word("川", 1.0, 1.3, 0.9), Word("の", 1.3, 1.5, 0.9), Word(".", 1.5, 1.6, 0.9)]
    [line] = lines.to_lines([0], heard)
    assert (line.text, [w.at for w in line.words]) == ("川の", [0, 1])


def test_known_text_gets_times_for_misheard_words_too():
    known = ["Paper boats — are drifting slow", "Every bridge remembers someone"]
    heard = sing("paper boats xx drifting slow / qq ww ee rr")
    first, second = lyrics.place_lyrics(known, heard)
    assert readable(word_tag(TimedLine(10_000, first.text, first.words)), first.text) == ["Paper", "boats —", "are", "drifting", "slow"]
    assert first.words[1].end <= first.words[2].start <= first.words[2].end <= first.words[3].start == pytest.approx(11.2)
    assert second.words == ()  # not heard: the line is lit as a whole


def test_the_first_word_starts_with_its_line():
    [line] = lyrics.place_lyrics(["Oh paper boats are drifting"], sing("paper boats are drifting"))
    assert line.words[0].start == line.start <= line.words[1].start


def test_the_hub_gets_plain_lines():
    sung = lines.to_lines([0, 3, 6, 9, 12], sing("a b c d e f g h i j k l m n o"))
    text = render_lrc(pipeline.with_pauses(sung))
    assert text.count("[re:words/1 ") == 5
    plain = strip_words(text)
    assert plain.splitlines() == [line for line in text.splitlines() if not line.startswith("[re:")]
    assert validate_lrc(plain).canonical == validate_lrc(text).canonical == plain
