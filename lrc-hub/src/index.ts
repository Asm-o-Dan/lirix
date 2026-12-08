/**
 * LRC Hub v1 — community synced lyrics for Lirix. Cloudflare Worker + D1.
 * Spec: .sdd/specs/lyrics-engine/lrc_hub_v1.md. Wire contract: .sdd/contracts/lrc_hub_api_v1.md.
 *
 * The hub never learns a track title or artist: lookups and submissions carry only the SHA-256
 * track fingerprint. Writes are signed by an anonymous device key (ECDSA P-256).
 */
import type { D1Database } from './d1.ts';
import { NONCE_TTL_MS, sha256Hex, verifyRequestSignature } from './crypto.ts';
import { applyModeration, maturityWeight, rankEntries, recomputeEntry, type EntryRow } from './ranking.ts';
import { fitsDuration, isDurationMs, isReportReason, isTrackFp, isVote, validateLrc } from './validation.ts';

export interface Env {
    DB: D1Database;
}

export const SERVICE = 'lirix-lrc-hub';
export const API_VERSION = 1;
export const MAX_BODY_BYTES = 80 * 1024;
export const DEFAULT_LOOKUP_LIMIT = 5;
export const MAX_LOOKUP_LIMIT = 10;
const LOOKUP_CANDIDATES = 50;

export const RATE_LIMITS = {
    submit: { limit: 20, windowMs: 86_400_000 },
    vote: { limit: 60, windowMs: 3_600_000 },
    report: { limit: 20, windowMs: 86_400_000 },
} as const;

type Action = keyof typeof RATE_LIMITS;

const ENTRY_ID = /^[0-9a-f]{32}$/;
const ENTRY_ACTION = /^\/v1\/lrc\/([^/]+)\/(vote|report)$/;

interface DeviceRow {
    key_id: string;
    first_seen_at: number;
    status: string;
}

interface SignedContext {
    db: D1Database;
    keyId: string;
    device: DeviceRow;
    payload: Record<string, unknown>;
    nowMs: number;
}

const BASE_HEADERS: Record<string, string> = {
    'Content-Type': 'application/json; charset=utf-8',
    'Cache-Control': 'no-store',
    'X-Content-Type-Options': 'nosniff',
};

function json(status: number, body: unknown, extra: Record<string, string> = {}): Response {
    return new Response(JSON.stringify(body), { status, headers: { ...BASE_HEADERS, ...extra } });
}

function fail(status: number, error: string, message: string, extra: Record<string, unknown> = {}, headers: Record<string, string> = {}): Response {
    return json(status, { error, message, ...extra }, headers);
}

export default {
    async fetch(request: Request, env: Env): Promise<Response> {
        return handleRequest(request, env, Date.now());
    },
};

/** The whole API; [nowMs] is a parameter so tests can move the clock. */
export async function handleRequest(request: Request, env: Env, nowMs: number = Date.now()): Promise<Response> {
    let url: URL;
    try {
        url = new URL(request.url);
    } catch {
        return fail(400, 'bad_request', 'Malformed URL');
    }
    const path = url.pathname;
    try {
        if (path === '/v1/health') {
            if (request.method !== 'GET') return methodNotAllowed('GET');
            return json(200, { ok: true, service: SERVICE, version: API_VERSION });
        }
        if (path === '/v1/lrc') {
            if (request.method === 'GET') return await lookup(url, env.DB);
            if (request.method === 'POST') return await signed(request, env.DB, path, nowMs, 'submit', submit);
            return methodNotAllowed('GET, POST');
        }
        const action = ENTRY_ACTION.exec(path);
        if (action !== null) {
            if (request.method !== 'POST') return methodNotAllowed('POST');
            const entryId = action[1];
            if (!ENTRY_ID.test(entryId)) return fail(404, 'not_found', 'No such entry');
            return action[2] === 'vote'
                ? await signed(request, env.DB, path, nowMs, 'vote', (ctx) => vote(ctx, entryId))
                : await signed(request, env.DB, path, nowMs, 'report', (ctx) => report(ctx, entryId));
        }
        return fail(404, 'not_found', 'Unknown endpoint');
    } catch {
        return fail(500, 'internal', 'Internal error');
    }
}

function methodNotAllowed(allow: string): Response {
    return fail(405, 'method_not_allowed', 'Method not allowed', {}, { Allow: allow });
}

/** Reads at most [MAX_BODY_BYTES]; null when the body is larger. */
async function readBody(request: Request): Promise<Uint8Array<ArrayBuffer> | null> {
    const declared = request.headers.get('content-length');
    if (declared !== null && Number(declared) > MAX_BODY_BYTES) return null;
    if (request.body === null) return new Uint8Array(0);
    const reader = request.body.getReader();
    const chunks: Uint8Array[] = [];
    let total = 0;
    for (;;) {
        const { done, value } = await reader.read();
        if (done) break;
        total += value.byteLength;
        if (total > MAX_BODY_BYTES) {
            await reader.cancel();
            return null;
        }
        chunks.push(value);
    }
    const out = new Uint8Array(total);
    let offset = 0;
    for (const chunk of chunks) {
        out.set(chunk, offset);
        offset += chunk.byteLength;
    }
    return out;
}

async function signed(
    request: Request, db: D1Database, path: string, nowMs: number, action: Action,
    handler: (ctx: SignedContext) => Promise<Response>,
): Promise<Response> {
    const body = await readBody(request);
    if (body === null) return fail(413, 'payload_too_large', `The body exceeds ${MAX_BODY_BYTES} bytes`);
    const auth = await verifyRequestSignature(request.headers, request.method, path, body, Math.floor(nowMs / 1000));
    if (!auth.ok) return fail(401, 'unauthorized', 'Request signature rejected', { reason: auth.reason });
    // One transaction: expired nonces go, this nonce is taken, the device is registered on its first valid request.
    const [, nonce] = await db.batch([
        db.prepare('DELETE FROM request_nonces WHERE expires_at < ?').bind(nowMs),
        db.prepare('INSERT INTO request_nonces (key_id, nonce, expires_at) VALUES (?, ?, ?) ON CONFLICT DO NOTHING')
            .bind(auth.keyId, auth.nonce, nowMs + NONCE_TTL_MS),
        db.prepare('INSERT INTO devices (key_id, public_key_spki, first_seen_at) VALUES (?, ?, ?) ON CONFLICT (key_id) DO NOTHING')
            .bind(auth.keyId, auth.spkiBase64, nowMs),
    ]);
    if (!nonce.meta.changes) return fail(401, 'unauthorized', 'Request signature rejected', { reason: 'replayed_nonce' });
    const device = await db.prepare('SELECT key_id, first_seen_at, status FROM devices WHERE key_id = ?').bind(auth.keyId).first<DeviceRow>();
    if (device === null) return fail(500, 'internal', 'Device was not registered');
    if (device.status === 'blocked') return fail(403, 'blocked', 'This device key is blocked');
    const retryAfter = await takeRateLimit(db, `${action}:${auth.keyId}`, RATE_LIMITS[action], nowMs);
    if (retryAfter > 0) {
        return fail(429, 'rate_limited', 'Too many requests', { retryAfterSec: retryAfter }, { 'Retry-After': String(retryAfter) });
    }
    let payload: unknown;
    try {
        payload = JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(body));
    } catch {
        return fail(400, 'bad_request', 'The body must be UTF-8 JSON');
    }
    if (typeof payload !== 'object' || payload === null || Array.isArray(payload)) {
        return fail(400, 'bad_request', 'The body must be a JSON object');
    }
    return handler({ db, keyId: auth.keyId, device, payload: payload as Record<string, unknown>, nowMs });
}

/** Fixed-window counter; returns seconds to wait, or 0 when the request may go on. */
async function takeRateLimit(db: D1Database, bucket: string, rule: { limit: number; windowMs: number }, nowMs: number): Promise<number> {
    const row = await db.prepare(
        `INSERT INTO rate_limits (bucket, count, reset_at) VALUES (?1, 1, ?2)
         ON CONFLICT (bucket) DO UPDATE SET
            count = CASE WHEN rate_limits.reset_at <= ?3 THEN 1 ELSE rate_limits.count + 1 END,
            reset_at = CASE WHEN rate_limits.reset_at <= ?3 THEN ?2 ELSE rate_limits.reset_at END
         RETURNING count, reset_at`,
    ).bind(bucket, nowMs + rule.windowMs, nowMs).first<{ count: number; reset_at: number }>();
    if (row === null || row.count <= rule.limit) return 0;
    return Math.max(1, Math.ceil((row.reset_at - nowMs) / 1000));
}

function entryJson(row: EntryRow): Record<string, unknown> {
    return {
        id: row.id,
        trackFp: row.track_fp,
        durationMs: row.duration_ms,
        lrcText: row.lrc_text,
        lineCount: row.line_count,
        author: row.author_key_id.slice(0, 8),
        createdAt: row.created_at,
        likes: row.likes_count,
        reports: row.reports_count,
        score: Math.round(row.wilson_score * 10_000) / 10_000,
    };
}

async function lookup(url: URL, db: D1Database): Promise<Response> {
    const fp = url.searchParams.get('fp');
    if (!isTrackFp(fp)) return fail(400, 'bad_request', 'fp must be 64 lowercase hex characters');
    const durationRaw = url.searchParams.get('durationMs') ?? '0';
    const durationMs = /^\d{1,7}$/.test(durationRaw) ? Number(durationRaw) : -1;
    if (!isDurationMs(durationMs)) return fail(400, 'bad_request', 'durationMs must be 0 or 10000..3600000');
    const limitRaw = url.searchParams.get('limit') ?? String(DEFAULT_LOOKUP_LIMIT);
    const limit = /^\d{1,2}$/.test(limitRaw) ? Number(limitRaw) : 0;
    if (limit < 1 || limit > MAX_LOOKUP_LIMIT) return fail(400, 'bad_request', `limit must be 1..${MAX_LOOKUP_LIMIT}`);
    const { results } = await db.prepare(
        `SELECT e.* FROM lrc_entries e JOIN devices d ON d.key_id = e.author_key_id
         WHERE e.track_fp = ? AND e.status = 'active' AND d.status = 'active'
         ORDER BY e.wilson_score DESC, e.likes_count DESC, e.created_at DESC
         LIMIT ${LOOKUP_CANDIDATES}`,
    ).bind(fp).all<EntryRow>();
    return json(200, { entries: rankEntries(results, durationMs).slice(0, limit).map(entryJson) });
}

function randomEntryId(): string {
    const bytes = crypto.getRandomValues(new Uint8Array(16));
    let out = '';
    for (const b of bytes) out += b.toString(16).padStart(2, '0');
    return out;
}

async function submit(ctx: SignedContext): Promise<Response> {
    const { trackFp, durationMs, lrcText } = ctx.payload;
    if (!isTrackFp(trackFp)) return fail(400, 'bad_request', 'trackFp must be 64 lowercase hex characters');
    if (!isDurationMs(durationMs)) return fail(400, 'bad_request', 'durationMs must be 0 or 10000..3600000');
    if (typeof lrcText !== 'string') return fail(400, 'bad_request', 'lrcText must be a string');
    const check = validateLrc(lrcText);
    if (!check.ok) return fail(400, 'invalid_lrc', 'The LRC was rejected', { reason: check.reason, line: check.line });
    if (!fitsDuration(check.lastTimestampMs, durationMs)) {
        return fail(400, 'invalid_lrc', 'The LRC was rejected', { reason: 'BEYOND_DURATION', line: 0 });
    }
    const contentSha256 = await sha256Hex(new TextEncoder().encode(check.canonical));
    const existing = await findByContent(ctx.db, trackFp, contentSha256);
    if (existing !== null) return duplicate(existing, check.timedLines);
    const id = randomEntryId();
    try {
        await ctx.db.batch([
            ctx.db.prepare(
                `INSERT INTO lrc_entries (id, track_fp, duration_ms, lrc_text, content_sha256, line_count, author_key_id, created_at)
                 VALUES (?, ?, ?, ?, ?, ?, ?, ?)`,
            ).bind(id, trackFp, durationMs, check.canonical, contentSha256, check.timedLines, ctx.keyId, ctx.nowMs),
            ctx.db.prepare('UPDATE devices SET submissions_count = submissions_count + 1 WHERE key_id = ?').bind(ctx.keyId),
        ]);
    } catch (error) {
        // Two identical submissions racing: the UNIQUE (track_fp, content_sha256) row of the other one wins.
        const raced = await findByContent(ctx.db, trackFp, contentSha256);
        if (raced !== null) return duplicate(raced, check.timedLines);
        throw error;
    }
    return json(201, { id, duplicate: false, lineCount: check.timedLines, contentSha256 });
}

async function findByContent(db: D1Database, trackFp: string, contentSha256: string): Promise<{ id: string; status: string } | null> {
    return db.prepare('SELECT id, status FROM lrc_entries WHERE track_fp = ? AND content_sha256 = ?')
        .bind(trackFp, contentSha256).first<{ id: string; status: string }>();
}

function duplicate(existing: { id: string; status: string }, lineCount: number): Response {
    if (existing.status !== 'active') return fail(409, 'conflict', 'This LRC was removed by moderation');
    return json(200, { id: existing.id, duplicate: true, lineCount });
}

async function vote(ctx: SignedContext, entryId: string): Promise<Response> {
    const value = ctx.payload.vote;
    if (!isVote(value)) return fail(400, 'bad_request', 'vote must be 1 or 0');
    const entry = await ctx.db.prepare('SELECT author_key_id, status FROM lrc_entries WHERE id = ?')
        .bind(entryId).first<{ author_key_id: string; status: string }>();
    if (entry === null || entry.status !== 'active') return fail(404, 'not_found', 'No such entry');
    if (entry.author_key_id === ctx.keyId) return fail(403, 'self_vote', 'Authors cannot like their own LRC');
    if (value === 1) {
        await ctx.db.prepare(
            'INSERT INTO lrc_votes (entry_id, voter_key_id, weight, created_at) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING',
        ).bind(entryId, ctx.keyId, maturityWeight(ctx.device.first_seen_at, ctx.nowMs), ctx.nowMs).run();
    } else {
        await ctx.db.prepare('DELETE FROM lrc_votes WHERE entry_id = ? AND voter_key_id = ?').bind(entryId, ctx.keyId).run();
    }
    const stats = await recomputeEntry(ctx.db, entryId);
    if (stats === null) return fail(404, 'not_found', 'No such entry');
    return json(200, {
        id: entryId, liked: value === 1, likes: stats.likes_count, reports: stats.reports_count,
        score: Math.round(stats.wilson_score * 10_000) / 10_000,
    });
}

async function report(ctx: SignedContext, entryId: string): Promise<Response> {
    const reason = ctx.payload.reason;
    if (!isReportReason(reason)) return fail(400, 'bad_request', 'reason must be WRONG_TRACK, BAD_TIMING, SPAM or OFFENSIVE');
    const entry = await ctx.db.prepare('SELECT id FROM lrc_entries WHERE id = ?').bind(entryId).first<{ id: string }>();
    if (entry === null) return fail(404, 'not_found', 'No such entry');
    const inserted = await ctx.db.prepare(
        'INSERT INTO lrc_reports (entry_id, reporter_key_id, reason, weight, created_at) VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING',
    ).bind(entryId, ctx.keyId, reason, maturityWeight(ctx.device.first_seen_at, ctx.nowMs), ctx.nowMs).run();
    const stats = await recomputeEntry(ctx.db, entryId);
    if (stats === null) return fail(404, 'not_found', 'No such entry');
    const moderation = await applyModeration(ctx.db, entryId, ctx.nowMs);
    return json(200, {
        id: entryId, alreadyReported: !inserted.meta.changes, status: moderation.status,
        likes: stats.likes_count, reports: stats.reports_count,
    });
}
