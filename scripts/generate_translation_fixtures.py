"""Rebuilds the small fixtures of the on-device translator tests (shared/src/desktopTest/resources/translation).

Needs `numpy` and `sentencepiece`. The vocabulary is trained by the SentencePiece library itself on the
invented lines below, and its own answers are the expected ones. The model has random weights in the
Marian file format; its answers come from the independent NumPy implementation in this file.
"""
import gzip
import io
import json
import pathlib
import struct

import numpy as np
import sentencepiece

OUT = pathlib.Path(__file__).resolve().parent.parent / "shared/src/desktopTest/resources/translation"
LINES = [
    "The river keeps a lantern for the ones who walk at night", "Paper boats are sailing over silver streets",
    "Nobody told the morning that we had already gone", "Hold the window open, let the summer in",
    "Река хранит фонарь для тех, кто бродит по ночам", "Бумажные кораблики плывут по серебру",
    "Никто не сказал рассвету, что мы давно ушли", "Открой окно пошире и лето позови",
    "紙の舟が銀の道をゆく", "夜の川に灯りがひとつ", "窓をあけて夏をまつ", "El río guarda un farol para quien camina", "Barcos de papel",
]
CHECKS = LINES[:6] + LINES[8:10] + [
    "  Two   spaces  and a tab\there ", "Ｆｕｌｌ ｗｉｄｔｈ ﬁne ligature ①", "e\u0301 combining, soft\u00adhyphen, zero\u200bwidth", "№ ½ … «кавычки» “quotes” — dash",
    "emoji 🎵 and rare 𝄞 signs", "Ёлка, ёж, й", "ｶﾞｷﾞ half width kana", "", " ", "a", "한국어 가사", "UPPER lower 123,45",
]
PHRASES = ["the river", "paper boats", "summer", "Nobody told", "фонарь", "夜の川", "de papel", "night"]
WIDTH, HEADS, HIDDEN, ENCODER, DECODER = 64, 2, 96, 2, 2
# Layers this strong keep the random model from repeating its own last token.
STRENGTH = 3


def vocabulary():
    model = io.BytesIO()
    sentencepiece.SentencePieceTrainer.train(
        sentence_iterator=iter(LINES * 4), model_writer=model, vocab_size=360, model_type="unigram", character_coverage=1.0,
        normalization_rule_name="nmt_nfkc", byte_fallback=True, bos_id=-1, eos_id=0, unk_id=1, pad_id=-1, minloglevel=2)
    return model.getvalue()


def quantised(values):
    scale = np.float32(127 / np.abs(values).max())
    return np.clip(np.rint(values * scale), -127, 127).astype(np.int8), scale


def tensors(seed, size):
    """Name -> (stored array, multiplier or None). Everything but the embedding is stored transposed."""
    random = np.random.default_rng(seed)
    out = {}

    def matrix(name, inputs, outputs):
        out[name] = quantised(random.normal(0, STRENGTH / np.sqrt(inputs), (outputs, inputs)).astype(np.float32))

    def vector(name, length, spread=0.1, middle=0.0):
        out[name] = (random.normal(middle, spread, (1, length)).astype(np.float32), None)

    def affine(prefix, suffix, inputs, outputs):
        matrix(f"{prefix}_W{suffix}", inputs, outputs)
        vector(f"{prefix}_b{suffix}", outputs)

    def norm(prefix):
        vector(f"{prefix}_ln_scale", WIDTH, 0.1, 1.0)
        vector(f"{prefix}_ln_bias", WIDTH)

    def attention(prefix):
        for part in "qkvo":
            affine(prefix, part, WIDTH, WIDTH)
        norm(f"{prefix}_Wo")

    def feed_forward(prefix):
        affine(prefix, "1", WIDTH, HIDDEN)
        affine(prefix, "2", HIDDEN, WIDTH)
        norm(f"{prefix}_ffn")

    out["Wemb"] = quantised(random.normal(0, 1 / np.sqrt(WIDTH), (size, WIDTH)).astype(np.float32))
    for layer in range(1, ENCODER + 1):
        attention(f"encoder_l{layer}_self")
        feed_forward(f"encoder_l{layer}_ffn")
    for layer in range(1, DECODER + 1):
        rnn = f"decoder_l{layer}_rnn"
        affine(rnn, "f", WIDTH, WIDTH)
        matrix(f"{rnn}_W", WIDTH, WIDTH)
        norm(f"{rnn}_ffn")
        attention(f"decoder_l{layer}_context")
        feed_forward(f"decoder_l{layer}_ffn")
    vector("decoder_ff_logit_out_b", size)
    # One layer with the fixed input multiplier real models carry; the others measure their input.
    out["encoder_l1_self_Wq_QuantMultA"] = (np.array([[24.0]], np.float32), None)
    return out


def serialise(found):
    config = (f"type: transformer\ndim-emb: {WIDTH}\nenc-depth: {ENCODER}\ndec-depth: {DECODER}\ntransformer-heads: {HEADS}\n"
              "transformer-decoder-autoreg: rnn\ndec-cell: ssru\ntransformer-postprocess: dan\ntransformer-ffn-activation: relu\n").encode()
    items = [("special:model.yml", 0x0101, (len(config) + 1,), config + b"\0")]
    for name, (values, scale) in found.items():
        if scale is None:
            items.append((name, 0x0404, values.shape, values.astype("<f4").tobytes()))
        else:
            shape = values.shape if name == "Wemb" else values.shape[::-1]
            items.append((name, 0x4101, shape, values.tobytes() + struct.pack("<f", scale)))
    items = [(name, kind, shape, data + b"\0" * (-len(data) % 256)) for name, kind, shape, data in items]
    head = struct.pack("<QQ", 1, len(items))
    head += b"".join(struct.pack("<QQQQ", len(name) + 1, kind, len(shape), len(data)) for name, kind, shape, data in items)
    head += b"".join(name.encode() + b"\0" for name, *_ in items)
    head += b"".join(struct.pack(f"<{len(shape)}i", *shape) for _, _, shape, _ in items)
    padding = -(len(head) + 8) % 256
    return head + struct.pack("<Q", padding) + b"\0" * padding + b"".join(data for *_, data in items)


class Reference:
    def __init__(self, found):
        self.t = found

    def affine(self, x, name, bias=None):
        weights, scale = self.t[name]
        fixed = self.t.get(f"{name}_QuantMultA")
        factor = np.float32(fixed[0][0, 0]) if fixed else np.float32(127) / np.maximum(np.abs(x).max(), 1e-6)
        scaled = x * factor
        whole = np.clip(np.trunc(scaled + np.where(scaled >= 0, 0.5, -0.5)), -127, 127).astype(np.int64)
        out = (whole @ weights.T.astype(np.int64)).astype(np.float32) / (factor * scale)
        return out if bias is None else out + self.t[bias][0][0]

    def layer(self, x, prefix, suffix):
        return self.affine(x, f"{prefix}_W{suffix}", f"{prefix}_b{suffix}")

    def norm(self, x, prefix):
        centred = x - x.mean(-1, keepdims=True)
        return centred / np.sqrt((centred ** 2).mean(-1, keepdims=True) + 1e-6) * self.t[f"{prefix}_ln_scale"][0][0] + self.t[f"{prefix}_ln_bias"][0][0]

    def attention(self, x, memory, prefix):
        q, k, v = (self.layer(s, prefix, p).reshape(len(s), HEADS, -1).transpose(1, 0, 2) for s, p in ((x, "q"), (memory, "k"), (memory, "v")))
        weights = q @ k.transpose(0, 2, 1) / np.sqrt(q.shape[-1])
        weights = np.exp(weights - weights.max(-1, keepdims=True))
        weights /= weights.sum(-1, keepdims=True)
        mixed = (weights @ v).transpose(1, 0, 2).reshape(len(x), -1)
        return self.norm(x + self.layer(mixed, prefix, "o"), f"{prefix}_Wo")

    def feed_forward(self, x, prefix):
        return self.norm(x + self.layer(np.maximum(self.layer(x, prefix, "1"), 0), prefix, "2"), f"{prefix}_ffn")

    def embed(self, tokens):
        weights, scale = self.t["Wemb"]
        return weights[tokens].astype(np.float32) / scale * np.float32(np.sqrt(WIDTH))

    @staticmethod
    def positions(start, count):
        half = WIDTH // 2
        angles = np.arange(start, start + count)[:, None] * np.exp(-np.log(10000) / (half - 1) * np.arange(half))
        return np.concatenate([np.sin(angles), np.cos(angles)], 1).astype(np.float32)

    def decode(self, tokens):
        """Per step up to the length limit, as if there were no end token: the chosen token and its lead
        over the next one."""
        tokens = tokens + [0]
        memory = self.embed(tokens) + self.positions(0, len(tokens))
        for layer in range(1, ENCODER + 1):
            memory = self.feed_forward(self.attention(memory, memory, f"encoder_l{layer}_self"), f"encoder_l{layer}_ffn")
        cells = [np.zeros((1, WIDTH), np.float32) for _ in range(DECODER)]
        steps, previous = [], None
        for step in range(2 * len(tokens) + 8):
            x = (np.zeros((1, WIDTH), np.float32) if previous is None else self.embed([previous])) + self.positions(step, 1)
            for layer in range(1, DECODER + 1):
                rnn = f"decoder_l{layer}_rnn"
                gate = 1 / (1 + np.exp(-self.layer(x, rnn, "f")))
                cells[layer - 1] = gate * cells[layer - 1] + (1 - gate) * self.affine(x, f"{rnn}_W")
                x = self.norm(x + np.maximum(cells[layer - 1], 0), f"{rnn}_ffn")
                x = self.feed_forward(self.attention(x, memory, f"decoder_l{layer}_context"), f"decoder_l{layer}_ffn")
            scores = self.affine(x, "Wemb", "decoder_ff_logit_out_b")[0]
            second, first = np.argsort(scores)[-2:]
            steps.append((int(first), scores[first] - scores[second]))
            previous = int(first)
        return steps


def case(source, steps):
    """A random model has no end token of its own, so the last new token of the answer plays it.
    None when a decision is too close: float rounding differs between languages."""
    tokens = [token for token, _ in steps]
    end = max(range(len(tokens)), key=lambda index: index if tokens[index] not in tokens[:index] else -1)
    if end < 2 or min(lead for _, lead in steps) < 0.005:
        return None
    return {"source": source, "end": tokens[end], "target": tokens[:end]}


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    vocabulary_bytes = vocabulary()
    pieces = sentencepiece.SentencePieceProcessor(model_proto=vocabulary_bytes)
    texts = [{"text": text, "tokens": pieces.encode(text), "decoded": pieces.decode(pieces.encode(text))} for text in CHECKS]
    sources = [pieces.encode(phrase) for phrase in PHRASES]
    for seed in range(400):
        found = tensors(seed, pieces.get_piece_size())
        reference = Reference(found)
        runs = [reference.decode(source) for source in sources]
        cases = [found_case for found_case in map(case, sources, runs) if found_case]
        if len(cases) >= 4:
            break
    else:
        raise SystemExit("no suitable seed")
    # This token never comes, so the answer does not finish within the limit.
    absent = min(set(range(pieces.get_piece_size())) - {token for token, _ in runs[0]})
    cases.append({"source": sources[0], "end": absent, "target": None})
    for name, data in (("tiny.spm.gz", vocabulary_bytes), ("tiny.model.gz", serialise(found))):
        (OUT / name).write_bytes(gzip.compress(data, 9, mtime=0))
    expected = {"texts": texts, "translations": cases}
    (OUT / "expected.json").write_text(json.dumps(expected, ensure_ascii=False, indent=1) + "\n", encoding="utf-8", newline="\n")
    print("seed", seed, [len(c["target"] or []) for c in cases], {p.name: p.stat().st_size for p in OUT.iterdir()})


if __name__ == "__main__":
    main()
