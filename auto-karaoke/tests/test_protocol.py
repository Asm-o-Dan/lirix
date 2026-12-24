"""The hub's contract: golden vectors shared with the Worker and the Kotlin client."""
import base64
import hashlib

import pytest
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.asymmetric.utils import encode_dss_signature

from autokaraoke import hub
from autokaraoke.lrc import LrcRejected, TimedLine, format_timestamp, parse_lrc, render_lrc, validate_lrc


def lrc(count, start=5):
    return "\n".join(f"[00:{start + i * 4:02d}.00]line {i}" for i in range(count))


def test_fingerprints(golden):
    for v in golden["fingerprints"]:
        assert hub.normalize_track_field(v["artist"]) == v["normArtist"]
        assert hub.normalize_track_field(v["title"]) == v["normTitle"]
        assert hub.track_fingerprint(v["artist"], v["title"]) == v["trackFp"]


def test_fingerprint_needs_both_fields():
    with pytest.raises(ValueError):
        hub.track_fingerprint("!!!", "Song")


def test_canonical_lrc(golden):
    v = golden["lrc"]
    result = validate_lrc(v["raw"])
    assert result.canonical == v["canonical"]
    assert hashlib.sha256(result.canonical.encode()).hexdigest() == v["contentSha256"]
    assert (result.timed_lines, result.last_timestamp_ms) == (v["timedLines"], v["lastTimestampMs"])


def test_signature_of_the_golden_key(golden):
    v = golden["signature"]
    key = serialization.load_der_private_key(base64.b64decode(v["privateKeyPkcs8"]), None)
    identity, body = hub.Identity(key), v["body"].encode()
    assert identity.key_id == v["keyId"]
    assert hub.canonical_payload(v["method"], v["path"], v["timestampSec"], v["nonce"], body).decode() == v["canonicalPayload"]
    headers = identity.headers(v["method"], v["path"], body, v["timestampSec"], v["nonce"])
    raw = base64.urlsafe_b64decode(headers["X-Lirix-Signature"] + "==")
    assert len(raw) == 64
    der = encode_dss_signature(int.from_bytes(raw[:32], "big"), int.from_bytes(raw[32:], "big"))
    key.public_key().verify(der, v["canonicalPayload"].encode(), ec.ECDSA(hashes.SHA256()))


@pytest.mark.parametrize("text, reason", [
    (lrc(4), "TOO_FEW_LINES"),
    (lrc(4) + "\n[00:40.00]\n[00:44.00]   ", "TOO_FEW_LINES"),
    (lrc(5) + "\n[00:01.00]back", "DECREASING_TIMESTAMPS"),
    (lrc(5) + "\n[01:60.00]late", "BAD_TIMESTAMP"),
    (lrc(5) + "\n[1:02.00]short", "BAD_TIMESTAMP"),
    (lrc(5) + "\n[01:02.00][01:30.00]twice", "MULTIPLE_TIMESTAMPS"),
    (lrc(5) + "\nuntimed", "UNTIMED_LINE"),
    (lrc(5) + "\n[00:59.00]a <00:59.10>word", "MARKUP"),
    (lrc(5) + "\n[00:59.00]evil\u202etext", "FORBIDDEN_CHARACTER"),
    (lrc(5) + "\n[00:59.00]" + "x" * 501, "LINE_TOO_LONG"),
])
def test_refused_like_the_server(text, reason):
    with pytest.raises(LrcRejected) as caught:
        validate_lrc(text)
    assert caught.value.reason == reason


def test_last_line_must_fit_the_song():
    validate_lrc(lrc(6), 16_000)  # the last line is at 25 s, ten seconds of tolerance
    with pytest.raises(LrcRejected, match="BEYOND_DURATION"):
        validate_lrc(lrc(6), 14_000)


def test_timestamps_round_trip():
    assert format_timestamp(62_129) == "[01:02.12]"
    lines = [TimedLine(1_000, "раз"), TimedLine(3_599_990, "два")]
    assert parse_lrc(render_lrc(lines)) == lines
