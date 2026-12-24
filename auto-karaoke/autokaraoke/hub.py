"""Client of LRC Hub v1. Contract: .sdd/contracts/lrc_hub_api_v1.md (FROZEN v1)."""
from __future__ import annotations

import base64
import hashlib
import json
import os
import secrets
import time
import unicodedata
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass
from pathlib import Path

import regex
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.asymmetric.utils import decode_dss_signature

DEFAULT_HUB = "https://lirix-lrc-hub.lirix-lrc-hub.workers.dev"
MIN_DURATION_MS, MAX_DURATION_MS = 10_000, 3_600_000

# ---- Track fingerprint (contract section 6) -----------------------------------------------------

_NOISE = (r"remaster(?:ed)?|deluxe|bonus|explicit|radio edit|single version|album version|mono|stereo|feat|ft|"
          r"featuring|official|lyric video|lyrics|hd|hq")
_SPACES = regex.compile("[\u0000-\u001f\u007f-\u009f\u00a0\u1680\u2000-\u200b\u2028\u2029\u202f\u205f\u3000\ufeff]")
_BRACKET_NOISE = regex.compile(
    rf"[(\[][^()\[\]]*(?<![\p{{L}}\p{{N}}])(?:{_NOISE})(?![\p{{L}}\p{{N}}])[^()\[\]]*[)\]]")
_DASH_NOISE = regex.compile(
    r" [-–—] +(?:(?:[0-9]{4} +)?(?:digital(?:ly)? +)?remaster(?:ed)?(?: +[0-9]{4})?(?: +(?:version|edition))?"
    r"|(?:single|album|radio) +(?:version|edit)|mono|stereo|bonus track|explicit|deluxe(?: +(?:edition|version))?) *$")
_FEAT_TAIL = regex.compile(r" (?:feat\.?|ft\.|featuring)(?![\p{L}\p{N}]).*$")
_APOSTROPHES = regex.compile("['‘’`ʼ]")
_NON_WORD = regex.compile(r"[^\p{L}\p{N}\p{M}]+")
_MULTI_SPACE = regex.compile(" +")


def normalize_track_field(raw: str) -> str:
    s = unicodedata.normalize("NFKC", raw).lower().replace("ё", "е").replace("ς", "σ")
    s = _MULTI_SPACE.sub(" ", _SPACES.sub(" ", s))
    s = _BRACKET_NOISE.sub(" ", s)
    s = _DASH_NOISE.sub("", s)
    s = _FEAT_TAIL.sub("", s)
    s = _APOSTROPHES.sub("", s)
    return _MULTI_SPACE.sub(" ", _NON_WORD.sub(" ", s)).strip()


def track_fingerprint(artist: str, title: str) -> str:
    norm_artist, norm_title = normalize_track_field(artist), normalize_track_field(title)
    if not norm_artist or not norm_title:
        raise ValueError("The artist and the title must both contain letters or digits")
    return hashlib.sha256(f"{norm_artist}\0{norm_title}".encode()).hexdigest()


# ---- Request signature (contract section 4) -----------------------------------------------------

def default_identity_path() -> Path:
    return Path(os.environ.get("APPDATA") or Path.home() / ".config") / "lirix-auto-karaoke" / "identity.pem"


class Identity:
    """The generator's own anonymous key: everything it publishes carries one author id."""

    def __init__(self, key: ec.EllipticCurvePrivateKey):
        self._key = key
        self.spki = key.public_key().public_bytes(
            serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)
        self.key_id = hashlib.sha256(self.spki).hexdigest()

    @classmethod
    def load_or_create(cls, path: Path) -> "Identity":
        if path.exists():
            return cls(serialization.load_pem_private_key(path.read_bytes(), password=None))
        key = ec.generate_private_key(ec.SECP256R1())
        path.parent.mkdir(parents=True, exist_ok=True)
        with open(path, "xb") as file:
            file.write(key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
                                         serialization.NoEncryption()))
        return cls(key)

    def headers(self, method: str, path: str, body: bytes, timestamp: int, nonce: str) -> dict[str, str]:
        payload = canonical_payload(method, path, timestamp, nonce, body)
        r, s = decode_dss_signature(self._key.sign(payload, ec.ECDSA(hashes.SHA256())))
        raw = r.to_bytes(32, "big") + s.to_bytes(32, "big")
        return {
            "X-Lirix-Key-Id": self.key_id,
            "X-Lirix-PubKey": base64.b64encode(self.spki).decode(),
            "X-Lirix-Timestamp": str(timestamp),
            "X-Lirix-Nonce": nonce,
            "X-Lirix-Signature": base64.urlsafe_b64encode(raw).rstrip(b"=").decode(),
        }


def canonical_payload(method: str, path: str, timestamp: int, nonce: str, body: bytes) -> bytes:
    return f"{method}\n{path}\n{timestamp}\n{nonce}\n{hashlib.sha256(body).hexdigest()}".encode()


# ---- HTTP ---------------------------------------------------------------------------------------

class HubError(RuntimeError):
    def __init__(self, status: int, code: str, detail: str = "", retry_after_sec: int = 0):
        super().__init__(f"{status} {code}" + (f": {detail}" if detail else ""))
        self.status, self.code, self.retry_after_sec = status, code, retry_after_sec


@dataclass(frozen=True)
class Published:
    entry_id: str
    duplicate: bool


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):  # the contract forbids following redirects
        return None


def submission_body(track_fp: str, duration_ms: int, lrc_text: str) -> bytes:
    if not MIN_DURATION_MS <= duration_ms <= MAX_DURATION_MS:
        duration_ms = 0
    return json.dumps({"trackFp": track_fp, "durationMs": duration_ms, "lrcText": lrc_text},
                      ensure_ascii=False, separators=(",", ":")).encode()


class Hub:
    def __init__(self, base_url: str = DEFAULT_HUB, timeout: float = 15):
        parts = urllib.parse.urlsplit(base_url)
        local = parts.hostname in ("127.0.0.1", "localhost")
        if not (parts.scheme == "https" or (parts.scheme == "http" and local)) or parts.path not in ("", "/"):
            raise ValueError("The hub address must look like https://host")
        self.base_url = f"{parts.scheme}://{parts.netloc}"
        self.timeout = timeout
        self._opener = urllib.request.build_opener(_NoRedirect)

    def _call(self, method: str, path: str, body: bytes | None = None, headers: dict[str, str] | None = None) -> dict:
        request = urllib.request.Request(self.base_url + path, data=body, method=method, headers={
            "Accept": "application/json", "User-Agent": "lrc-client/1", **(headers or {})})
        try:
            with self._opener.open(request, timeout=self.timeout) as response:
                return json.loads(response.read(131_072))
        except urllib.error.HTTPError as error:
            try:
                data = json.loads(error.read(131_072))
            except ValueError:
                data = {}
            raise HubError(error.code, str(data.get("error", "http")), str(data.get("reason") or data.get("message") or ""),
                           int(data.get("retryAfterSec") or 0)) from None

    def lookup(self, track_fp: str, duration_ms: int = 0) -> list[dict]:
        if not MIN_DURATION_MS <= duration_ms <= MAX_DURATION_MS:
            duration_ms = 0
        return self._call("GET", f"/v1/lrc?fp={track_fp}&durationMs={duration_ms}&limit=10")["entries"]

    def submit(self, identity: Identity, track_fp: str, duration_ms: int, lrc_text: str) -> Published:
        path, body = "/v1/lrc", submission_body(track_fp, duration_ms, lrc_text)
        headers = identity.headers("POST", path, body, int(time.time()), secrets.token_hex(16))
        result = self._call("POST", path, body, {"Content-Type": "application/json", **headers})
        return Published(result["id"], bool(result["duplicate"]))
