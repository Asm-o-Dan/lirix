"""Song file -> samples and tags; the vocal stem and where the singing is."""
from __future__ import annotations

import hashlib
import multiprocessing
import re
from dataclasses import dataclass
from pathlib import Path

import numpy as np

AUDIO_SUFFIXES = {".mp3", ".flac", ".m4a", ".ogg", ".opus", ".wav", ".aac", ".wma"}
STEM_RATE = 16_000
SEPARATION_RATE = 44_100
_FRAME = 320  # 20 ms at 16 kHz


@dataclass(frozen=True)
class SongFile:
    path: Path
    artist: str
    title: str
    duration_ms: int


def read_song(path: Path, artist: str | None = None, title: str | None = None) -> SongFile:
    """Tags first, then a file name such as `01 - Artist - Title.mp3`."""
    import mutagen

    media = mutagen.File(path, easy=True)
    if media is None or media.info is None:
        raise ValueError(f"{path.name}: not an audio file")
    tags = media.tags or {}
    name = re.sub(r"^\d{1,3}\s*[-.)]\s*", "", path.stem)
    name_artist, _, name_title = name.partition(" - ")
    artist = artist or (tags.get("artist") or [""])[0].strip() or (name_artist.strip() if name_title else "")
    title = title or (tags.get("title") or [""])[0].strip() or (name_title or name).strip()
    if not artist or not title:
        raise ValueError(f"{path.name}: no artist or title in the tags; pass --artist and --title")
    return SongFile(path, artist, title, round(media.info.length * 1000))


def decode(path: Path, rate: int, channels: int) -> np.ndarray:
    """float32 samples shaped (channels, n). PyAV carries its own FFmpeg, nothing has to be installed."""
    import av

    chunks: list[np.ndarray] = []
    with av.open(str(path)) as container:
        stream = container.streams.audio[0]
        resampler = av.AudioResampler(format="fltp", layout="stereo" if channels == 2 else "mono", rate=rate)
        for frame in container.decode(stream):
            chunks += [part.to_ndarray() for part in resampler.resample(frame)]
        chunks += [part.to_ndarray() for part in resampler.resample(None)]
    if not chunks:
        raise ValueError(f"{path.name}: no audio")
    return np.concatenate(chunks, axis=1)


def file_key(path: Path) -> str:
    digest = hashlib.sha256()
    with open(path, "rb") as file:
        for block in iter(lambda: file.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest()[:24]


def vocal_stem(path: Path, cache_dir: Path) -> np.ndarray:
    """The singing alone, mono 16 kHz (Demucs htdemucs). The slowest step, so its result is cached.

    A process of its own does it: the memory goes back to the system before Whisper is loaded.
    """
    cached = cache_dir / f"{file_key(path)}-vocals.npy"
    if not cached.exists():
        cache_dir.mkdir(parents=True, exist_ok=True)
        worker = multiprocessing.get_context("spawn").Process(target=_separate, args=(path, cached))
        worker.start()
        worker.join()
        if worker.exitcode or not cached.exists():
            raise RuntimeError(f"{path.name}: the voice was not separated (exit code {worker.exitcode})")
    return np.load(cached).astype(np.float32)


def _separate(path: Path, target: Path) -> None:
    import torch
    from demucs.apply import apply_model
    from demucs.pretrained import get_model

    mix = torch.from_numpy(decode(path, SEPARATION_RATE, 2))
    model = get_model("htdemucs")
    model.eval()
    reference = mix.mean(0)
    mean, std = reference.mean(), reference.std() + 1e-8
    with torch.inference_mode():
        stems = apply_model(model, ((mix - mean) / std)[None], shifts=0, split=True, overlap=0.1, progress=False)[0]
    vocals = (stems[model.sources.index("vocals")] * std + mean).mean(0)
    partial = target.with_name(target.stem + ".part.npy")  # a stopped run must not leave half a song
    np.save(partial, _resample(vocals.numpy(), SEPARATION_RATE, STEM_RATE).astype(np.float16))
    partial.replace(target)


def _resample(samples: np.ndarray, source: int, target: int) -> np.ndarray:
    import av

    resampler = av.AudioResampler(format="fltp", layout="mono", rate=target)
    frame = av.AudioFrame.from_ndarray(samples[None].astype(np.float32).copy(), format="fltp", layout="mono")
    frame.rate = source
    parts = [p.to_ndarray() for p in resampler.resample(frame)] + [p.to_ndarray() for p in resampler.resample(None)]
    return np.concatenate(parts, axis=1)[0]


class VocalActivity:
    """Where the vocal stem is loud enough to be singing, in 20 ms frames."""

    def __init__(self, stem: np.ndarray, below_peak_db: float = 30, floor_db: float = -50):
        frames = stem[: len(stem) // _FRAME * _FRAME].reshape(-1, _FRAME)
        level = 20 * np.log10(np.sqrt(np.mean(frames ** 2, axis=1)) + 1e-9) if len(frames) else np.zeros(0)
        threshold = max(floor_db, float(np.percentile(level, 95)) - below_peak_db) if len(level) else 0.0
        self.active = level > threshold

    def _slice(self, start: float, end: float) -> np.ndarray:
        return self.active[max(0, int(start * 50)): max(0, int(end * 50) + 1)]

    def share(self, start: float, end: float) -> float:
        part = self._slice(start, end)
        return float(part.mean()) if len(part) else 0.0

    def onset(self, start: float, end: float) -> float:
        """`start`, or the moment inside the word when the voice really comes in."""
        part = self._slice(start, end)
        if not len(part) or part[0] or not part.any():
            return start
        return min(end, int(start * 50) / 50 + int(part.argmax()) / 50)
