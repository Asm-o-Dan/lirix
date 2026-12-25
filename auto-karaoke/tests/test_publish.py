"""`publish` against the real Worker code on a local port."""
import sys

import pytest

from autokaraoke import __main__ as cli
from autokaraoke import hub, lyrics, pipeline

LRC = "\n".join(f"[00:{5 + i * 4:02d}.00]generated line {i}" for i in range(6))


def saved(folder, title="Test Song", grade=pipeline.READY, text=LRC):
    karaoke = pipeline.Karaoke("Synthetic Artist", title, 60_000, hub.track_fingerprint("Synthetic Artist", title),
                               grade, [] if grade == pipeline.READY else ["6 of 9 lines were recognised poorly"],
                               "recognised", "pauses", "en")
    return pipeline.save(karaoke, text, folder)


def run(monkeypatch, *args):
    monkeypatch.setattr(sys, "argv", ["autokaraoke", *map(str, args)])
    return cli.main()


@pytest.fixture(autouse=True)
def nothing_on_lrclib(monkeypatch):
    monkeypatch.setattr(lyrics, "fetch_lrclib", lambda *a: None)


def test_publish_then_find_it_by_fingerprint(local_hub, tmp_path, monkeypatch):
    path, identity = saved(tmp_path), tmp_path / "id.pem"
    assert run(monkeypatch, "publish", path, "--hub", local_hub, "--identity", identity, "--yes") == 0
    entries = hub.Hub(local_hub).lookup(hub.track_fingerprint("synthetic artist", "Test Song (Remastered)"), 61_000)
    assert [e["lrcText"] for e in entries] == [LRC]
    report, _ = pipeline.load(path)
    assert report.published["id"] == entries[0]["id"]
    assert report.published["author"] == entries[0]["author"] == hub.Identity.load_or_create(identity).key_id[:8]


def test_nothing_is_sent_without_yes(local_hub, tmp_path, monkeypatch):
    monkeypatch.setattr("builtins.input", lambda _: "no")
    path = saved(tmp_path)
    assert run(monkeypatch, "publish", path, "--hub", local_hub, "--identity", tmp_path / "id.pem") == 1
    assert hub.Hub(local_hub).lookup(pipeline.load(path)[0].track_fp) == []


@pytest.mark.parametrize("why", ["review", "hub", "lrclib", "broken"])
def test_what_is_never_sent(why, local_hub, tmp_path, monkeypatch):
    path, identity = saved(tmp_path, grade=pipeline.REVIEW if why == "review" else pipeline.READY,
                           text="[00:01.00]only one line" if why == "broken" else LRC), tmp_path / "id.pem"
    server, before = hub.Hub(local_hub), []
    if why == "hub":
        person = hub.Identity.load_or_create(tmp_path / "person.pem")
        server.submit(person, pipeline.load(path)[0].track_fp, 60_000, LRC.replace("generated", "human"))
        before = [LRC.replace("generated", "human")]
    if why == "lrclib":
        monkeypatch.setattr(lyrics, "fetch_lrclib", lambda *a: lyrics.KnownLyrics("x", "[00:01.00]x", 60_000))
    run(monkeypatch, "publish", path, "--hub", local_hub, "--identity", identity, "--yes")
    assert [e["lrcText"] for e in server.lookup(pipeline.load(path)[0].track_fp)] == before


def test_the_hub_itself_drops_word_lines(local_hub, tmp_path):
    """Even a client that forgets to remove them gets an ordinary LRC back: old versions of Lirix never see the marks."""
    text = "\n".join(line + f"\n[re:words/1 {len(line) - 10} 0@0-400 10@500-900]" for line in LRC.splitlines())
    server, fingerprint = hub.Hub(local_hub), hub.track_fingerprint("Synthetic Artist", "Words Song")
    server.submit(hub.Identity.load_or_create(tmp_path / "id.pem"), fingerprint, 60_000, text)
    assert [e["lrcText"] for e in server.lookup(fingerprint)] == [LRC]
