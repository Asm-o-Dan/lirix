/**
 * Shared golden vectors: the same file is read by the Kotlin client tests (LrcHubGoldenVectorTest),
 * so a pass on both sides means the two implementations agree bit for bit.
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { canonicalPayload, sha256Hex, verifyRequestSignature, base64ToBytes, base64UrlToBytes } from '../src/crypto.ts';
import { computeTrackFingerprint, normalizeTrackField, validateLrc } from '../src/validation.ts';
import { handleRequest } from '../src/index.ts';
import { SqliteD1 } from './helpers/d1-sqlite.ts';

const golden = JSON.parse(readFileSync(new URL('./golden/lrc_hub_golden_v1.json', import.meta.url), 'utf8'));
const sig = golden.signature;

test('track fields normalise and fingerprint exactly as the golden vectors say', async () => {
    assert.ok(golden.fingerprints.length >= 15);
    for (const v of golden.fingerprints) {
        assert.equal(normalizeTrackField(v.artist), v.normArtist, `artist of ${JSON.stringify(v)}`);
        assert.equal(normalizeTrackField(v.title), v.normTitle, `title of ${JSON.stringify(v)}`);
        assert.equal(await computeTrackFingerprint(v.artist, v.title), v.trackFp, `fp of ${JSON.stringify(v)}`);
    }
});

test('canonical payload, body hash and key id match the vector', async () => {
    assert.equal(await sha256Hex(new TextEncoder().encode(sig.body)), sig.bodySha256);
    assert.equal(canonicalPayload(sig.method, sig.path, String(sig.timestampSec), sig.nonce, sig.bodySha256), sig.canonicalPayload);
    assert.equal(await sha256Hex(base64ToBytes(sig.publicKeySpki)!), sig.keyId);
});

test('the P1363 vector verifies with Web Crypto and a changed byte does not', async () => {
    const key = await crypto.subtle.importKey('spki', base64ToBytes(sig.publicKeySpki)!, { name: 'ECDSA', namedCurve: 'P-256' }, false, ['verify']);
    const raw = base64UrlToBytes(sig.signatureP1363Base64Url)!;
    assert.equal(raw.length, 64);
    const data = new TextEncoder().encode(sig.canonicalPayload);
    assert.equal(await crypto.subtle.verify({ name: 'ECDSA', hash: 'SHA-256' }, key, raw, data), true);
    const tampered = new Uint8Array(raw);
    tampered[63] ^= 0x01;
    assert.equal(await crypto.subtle.verify({ name: 'ECDSA', hash: 'SHA-256' }, key, tampered, data), false);
});

function goldenHeaders(): Headers {
    return new Headers({
        'X-Lirix-Key-Id': sig.keyId,
        'X-Lirix-PubKey': sig.publicKeySpki,
        'X-Lirix-Timestamp': String(sig.timestampSec),
        'X-Lirix-Nonce': sig.nonce,
        'X-Lirix-Signature': sig.signatureP1363Base64Url,
    });
}

test('the server accepts the golden signed request at its timestamp', async () => {
    const result = await verifyRequestSignature(goldenHeaders(), 'POST', sig.path, new TextEncoder().encode(sig.body), sig.timestampSec + 30);
    assert.deepEqual(result, { ok: true, keyId: sig.keyId, spkiBase64: sig.publicKeySpki, nonce: sig.nonce, timestampSec: sig.timestampSec });
    // End to end: past authentication the one-line LRC of the vector is refused on content, not on signature.
    const db = new SqliteD1();
    const response = await handleRequest(
        new Request('https://hub.test' + sig.path, { method: 'POST', headers: goldenHeaders(), body: sig.body }),
        { DB: db }, sig.timestampSec * 1000 + 30_000);
    assert.equal(response.status, 400);
    assert.deepEqual(await response.json(), { error: 'invalid_lrc', message: 'The LRC was rejected', reason: 'TOO_FEW_LINES', line: 0 });
    assert.equal(db.row<{ n: number }>('SELECT COUNT(*) AS n FROM devices WHERE key_id = ?', sig.keyId)?.n, 1);
});

test('the golden LRC canonicalises to the expected text and hash', async () => {
    const check = validateLrc(golden.lrc.raw);
    assert.ok(check.ok);
    if (!check.ok) return;
    assert.equal(check.canonical, golden.lrc.canonical);
    assert.equal(check.timedLines, golden.lrc.timedLines);
    assert.equal(check.lastTimestampMs, golden.lrc.lastTimestampMs);
    assert.equal(await sha256Hex(new TextEncoder().encode(check.canonical)), golden.lrc.contentSha256);
});
