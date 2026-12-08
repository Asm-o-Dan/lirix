/**
 * A test device: a real ECDSA P-256 key pair and a signer written from the contract text
 * (.sdd/contracts/lrc_hub_api_v1.md §3), independent of src/crypto.ts.
 */
import { createHash, randomBytes } from 'node:crypto';
import { handleRequest, type Env } from '../../src/index.ts';

export const HUB = 'https://hub.test';

export interface Device {
    keyId: string;
    spkiBase64: string;
    privateKey: CryptoKey;
}

export async function newDevice(): Promise<Device> {
    const pair = await crypto.subtle.generateKey({ name: 'ECDSA', namedCurve: 'P-256' }, true, ['sign', 'verify']);
    const spki = Buffer.from(await crypto.subtle.exportKey('spki', pair.publicKey));
    return { keyId: createHash('sha256').update(spki).digest('hex'), spkiBase64: spki.toString('base64'), privateKey: pair.privateKey };
}

export interface SignOptions {
    nowMs: number;
    nonce?: string;
    timestampSec?: number;
    /** Signs these bytes but sends [body] (tampering). */
    signedBody?: string;
    keyIdOverride?: string;
    method?: string;
}

export async function signedRequest(device: Device, path: string, body: string, options: SignOptions): Promise<Request> {
    const method = options.method ?? 'POST';
    const timestamp = String(options.timestampSec ?? Math.floor(options.nowMs / 1000));
    const nonce = options.nonce ?? randomBytes(16).toString('hex');
    const bodySha = createHash('sha256').update(options.signedBody ?? body, 'utf8').digest('hex');
    const payload = [method, path, timestamp, nonce, bodySha].join('\n');
    const signature = Buffer.from(await crypto.subtle.sign({ name: 'ECDSA', hash: 'SHA-256' }, device.privateKey, new TextEncoder().encode(payload)));
    return new Request(HUB + path, {
        method,
        headers: {
            'Content-Type': 'application/json',
            'X-Lirix-Key-Id': options.keyIdOverride ?? device.keyId,
            'X-Lirix-PubKey': device.spkiBase64,
            'X-Lirix-Timestamp': timestamp,
            'X-Lirix-Nonce': nonce,
            'X-Lirix-Signature': signature.toString('base64url'),
        },
        body,
    });
}

export async function call(env: Env, request: Request, nowMs: number): Promise<{ status: number; body: any; headers: Headers }> {
    const response = await handleRequest(request, env, nowMs);
    const text = await response.text();
    return { status: response.status, body: text ? JSON.parse(text) : null, headers: response.headers };
}

export async function submit(env: Env, device: Device, nowMs: number, fields: { trackFp: string; durationMs?: number; lrcText: string }) {
    const body = JSON.stringify({ trackFp: fields.trackFp, durationMs: fields.durationMs ?? 0, lrcText: fields.lrcText });
    return call(env, await signedRequest(device, '/v1/lrc', body, { nowMs }), nowMs);
}

export async function vote(env: Env, device: Device, nowMs: number, id: string, value: number) {
    return call(env, await signedRequest(device, `/v1/lrc/${id}/vote`, JSON.stringify({ vote: value }), { nowMs }), nowMs);
}

export async function report(env: Env, device: Device, nowMs: number, id: string, reason: string) {
    return call(env, await signedRequest(device, `/v1/lrc/${id}/report`, JSON.stringify({ reason }), { nowMs }), nowMs);
}

export async function lookup(env: Env, nowMs: number, fp: string, query: Record<string, string> = {}) {
    const params = new URLSearchParams({ fp, ...query });
    return call(env, new Request(`${HUB}/v1/lrc?${params}`), nowMs);
}

/** Original synthetic lyrics: N timed lines starting at [startSec], one every 4 s. */
export function makeLrc(tag: string, lines = 6, startSec = 5): string {
    const out: string[] = [];
    for (let i = 0; i < lines; i++) {
        const total = startSec + i * 4;
        const mm = String(Math.floor(total / 60)).padStart(2, '0');
        const ss = String(total % 60).padStart(2, '0');
        out.push(`[${mm}:${ss}.00]${tag} line ${i + 1}`);
    }
    return out.join('\n');
}

export const T0 = Date.UTC(2026, 11, 8, 12, 0, 0);
export const HOUR = 3_600_000;
export const DAY = 86_400_000;
export const FP_A = 'a'.repeat(64);
export const FP_B = 'b'.repeat(64);
