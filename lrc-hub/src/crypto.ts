/**
 * Request signatures of LRC Hub v1 (contract .sdd/contracts/lrc_hub_api_v1.md §3).
 * Pure Web Crypto: ECDSA P-256 with SHA-256, signature in IEEE P1363 form (64 bytes r||s),
 * which is what `crypto.subtle.verify` expects. Android signs in DER and converts (LrcHubCrypto.kt).
 */
import { toHex } from './validation.ts';

export const CLOCK_SKEW_SEC = 300;
/** Longer than the whole ±300 s window: a replayed nonce is refused while its timestamp is still accepted. */
export const NONCE_TTL_MS = 600_000;

export const HEADER_KEY_ID = 'x-lirix-key-id';
export const HEADER_PUBLIC_KEY = 'x-lirix-pubkey';
export const HEADER_TIMESTAMP = 'x-lirix-timestamp';
export const HEADER_NONCE = 'x-lirix-nonce';
export const HEADER_SIGNATURE = 'x-lirix-signature';

const KEY_ID = /^[0-9a-f]{64}$/;
const TIMESTAMP = /^\d{1,12}$/;
const NONCE = /^[A-Za-z0-9]{16,64}$/;
const SIGNATURE = /^[A-Za-z0-9_-]{86}$/;
const PUBLIC_KEY = /^[A-Za-z0-9+/]{40,256}={0,2}$/;

export type AuthResult =
    | { ok: true; keyId: string; spkiBase64: string; nonce: string; timestampSec: number }
    | { ok: false; reason: string };

export async function sha256Hex(bytes: Uint8Array<ArrayBuffer>): Promise<string> {
    return toHex(new Uint8Array(await crypto.subtle.digest('SHA-256', bytes)));
}

/** `METHOD\nPATH\nTIMESTAMP\nNONCE\nSHA256_HEX(RAW_BODY)`; PATH is the URL path without the query. */
export function canonicalPayload(method: string, path: string, timestamp: string, nonce: string, bodySha256Hex: string): string {
    return `${method.toUpperCase()}\n${path}\n${timestamp}\n${nonce}\n${bodySha256Hex}`;
}

export function base64ToBytes(value: string): Uint8Array<ArrayBuffer> | null {
    try {
        const binary = atob(value);
        const out = new Uint8Array(binary.length);
        for (let i = 0; i < binary.length; i++) out[i] = binary.charCodeAt(i);
        return out;
    } catch {
        return null;
    }
}

export function base64UrlToBytes(value: string): Uint8Array<ArrayBuffer> | null {
    const padded = value.replace(/-/g, '+').replace(/_/g, '/') + '='.repeat((4 - (value.length % 4)) % 4);
    return base64ToBytes(padded);
}

/**
 * Checks the five signature headers against the exact body bytes. It does not touch storage:
 * the single-use nonce and the device record are the caller's step (index.ts).
 */
export async function verifyRequestSignature(
    headers: Headers, method: string, path: string, body: Uint8Array<ArrayBuffer>, nowSec: number,
): Promise<AuthResult> {
    const keyId = headers.get(HEADER_KEY_ID);
    const publicKey = headers.get(HEADER_PUBLIC_KEY);
    const timestamp = headers.get(HEADER_TIMESTAMP);
    const nonce = headers.get(HEADER_NONCE);
    const signature = headers.get(HEADER_SIGNATURE);
    if (!keyId || !publicKey || !timestamp || !nonce || !signature) return { ok: false, reason: 'missing_auth_headers' };
    if (!KEY_ID.test(keyId)) return { ok: false, reason: 'bad_key_id' };
    if (!TIMESTAMP.test(timestamp)) return { ok: false, reason: 'bad_timestamp' };
    const timestampSec = Number(timestamp);
    if (Math.abs(nowSec - timestampSec) > CLOCK_SKEW_SEC) return { ok: false, reason: 'stale_timestamp' };
    if (!NONCE.test(nonce)) return { ok: false, reason: 'bad_nonce' };
    if (!SIGNATURE.test(signature)) return { ok: false, reason: 'bad_signature_encoding' };
    if (!PUBLIC_KEY.test(publicKey)) return { ok: false, reason: 'bad_public_key' };
    const spki = base64ToBytes(publicKey);
    if (spki === null || spki.length > 192) return { ok: false, reason: 'bad_public_key' };
    if ((await sha256Hex(spki)) !== keyId) return { ok: false, reason: 'key_mismatch' };
    let key: CryptoKey;
    try {
        key = await crypto.subtle.importKey('spki', spki, { name: 'ECDSA', namedCurve: 'P-256' }, false, ['verify']);
    } catch {
        return { ok: false, reason: 'bad_public_key' };
    }
    const raw = base64UrlToBytes(signature);
    if (raw === null || raw.length !== 64) return { ok: false, reason: 'bad_signature_encoding' };
    const payload = new TextEncoder().encode(canonicalPayload(method, path, timestamp, nonce, await sha256Hex(body)));
    const valid = await crypto.subtle.verify({ name: 'ECDSA', hash: 'SHA-256' }, key, raw, payload);
    if (!valid) return { ok: false, reason: 'bad_signature' };
    return { ok: true, keyId, spkiBase64: publicKey, nonce, timestampSec };
}
