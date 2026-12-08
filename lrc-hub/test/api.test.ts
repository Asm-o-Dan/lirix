/**
 * The Worker end to end: real request objects, real ECDSA P-256 signatures, the real migration on
 * a real SQLite engine. Expected numbers come from the spec (weights 0.25 / 0.60 / 1.00, hide at
 * reports ≥ 3.0 and > likes, block at 3 hidden entries), not from the code under test.
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { handleRequest } from '../src/index.ts';
import { SqliteD1 } from './helpers/d1-sqlite.ts';
import {
    DAY, FP_A, FP_B, HOUR, HUB, T0, call, lookup, makeLrc, newDevice, report, signedRequest, submit, vote,
} from './helpers/client.ts';

function hub() {
    const db = new SqliteD1();
    return { db, env: { DB: db } };
}

test('health answers with service name and version and is never cached', async () => {
    const { env } = hub();
    const res = await call(env, new Request(`${HUB}/v1/health`), T0);
    assert.equal(res.status, 200);
    assert.deepEqual(res.body, { ok: true, service: 'lirix-lrc-hub', version: 1 });
    assert.equal(res.headers.get('cache-control'), 'no-store');
    assert.equal((await call(env, new Request(`${HUB}/v1/health`, { method: 'POST', body: '{}' }), T0)).status, 405);
    assert.equal((await call(env, new Request(`${HUB}/v2/anything`), T0)).status, 404);
});

test('submit stores the canonical LRC, registers the device and a lookup returns it', async () => {
    const { db, env } = hub();
    const author = await newDevice();
    const raw = '[ar:Someone]\r\n' + makeLrc('first', 6).replace(/\n/g, '   \r\n');
    const res = await submit(env, author, T0, { trackFp: FP_A, durationMs: 200_000, lrcText: raw });
    assert.equal(res.status, 201, JSON.stringify(res.body));
    assert.equal(res.body.duplicate, false);
    assert.equal(res.body.lineCount, 6);
    assert.match(res.body.id, /^[0-9a-f]{32}$/);
    const stored = db.row<any>('SELECT * FROM lrc_entries WHERE id = ?', res.body.id);
    assert.equal(stored.lrc_text, makeLrc('first', 6));
    assert.equal(stored.author_key_id, author.keyId);
    assert.equal(stored.duration_ms, 200_000);
    const device = db.row<any>('SELECT * FROM devices WHERE key_id = ?', author.keyId);
    assert.equal(device.first_seen_at, T0);
    assert.equal(device.submissions_count, 1);
    assert.equal(device.status, 'active');

    const found = await lookup(env, T0, FP_A, { durationMs: '201000' });
    assert.equal(found.status, 200);
    assert.equal(found.body.entries.length, 1);
    const entry = found.body.entries[0];
    assert.deepEqual(Object.keys(entry).sort(), ['author', 'createdAt', 'durationMs', 'id', 'likes', 'lineCount', 'lrcText', 'reports', 'score', 'trackFp']);
    assert.equal(entry.lrcText, makeLrc('first', 6));
    assert.equal(entry.author, author.keyId.slice(0, 8));
    assert.equal((await lookup(env, T0, FP_B)).body.entries.length, 0);
});

test('the same LRC for the same track is a duplicate, for another track it is new', async () => {
    const { db, env } = hub();
    const a = await newDevice();
    const b = await newDevice();
    const first = await submit(env, a, T0, { trackFp: FP_A, lrcText: makeLrc('dup') });
    const again = await submit(env, b, T0 + 1000, { trackFp: FP_A, lrcText: makeLrc('dup').replace(/\n/g, '\r\n') + '\r\n' });
    assert.equal(again.status, 200);
    assert.deepEqual(again.body, { id: first.body.id, duplicate: true, lineCount: 6 });
    const other = await submit(env, b, T0 + 2000, { trackFp: FP_B, lrcText: makeLrc('dup') });
    assert.equal(other.status, 201);
    assert.equal(db.row<any>('SELECT COUNT(*) AS n FROM lrc_entries').n, 2);
});

test('invalid LRC and malformed fields are refused with 400 and nothing is stored', async () => {
    const { db, env } = hub();
    const device = await newDevice();
    const cases: Array<[Record<string, unknown>, string]> = [
        [{ trackFp: FP_A, durationMs: 0, lrcText: makeLrc('x', 4) }, 'TOO_FEW_LINES'],
        [{ trackFp: FP_A, durationMs: 0, lrcText: '[00:09.00]a\n[00:08.00]b\n' + makeLrc('x', 5, 20) }, 'DECREASING_TIMESTAMPS'],
        [{ trackFp: FP_A, durationMs: 0, lrcText: makeLrc('x', 5) + '\n[00:61.00]x' }, 'BAD_TIMESTAMP'],
        [{ trackFp: FP_A, durationMs: 0, lrcText: makeLrc('x', 5) + '\n[00:59.00]a\u202eb' }, 'FORBIDDEN_CHARACTER'],
        [{ trackFp: FP_A, durationMs: 0, lrcText: makeLrc('x', 5) + '\n[00:59.00]nul\u0000' }, 'FORBIDDEN_CHARACTER'],
        [{ trackFp: FP_A, durationMs: 10_000, lrcText: makeLrc('x', 6) }, 'BEYOND_DURATION'],
    ];
    let clock = T0;
    for (const [body, reason] of cases) {
        clock += 1000;
        const res = await call(env, await signedRequest(device, '/v1/lrc', JSON.stringify(body), { nowMs: clock }), clock);
        assert.equal(res.status, 400, reason);
        assert.equal(res.body.error, 'invalid_lrc');
        assert.equal(res.body.reason, reason);
    }
    for (const body of [{ trackFp: 'A'.repeat(64), durationMs: 0, lrcText: makeLrc('x') }, { trackFp: FP_A, durationMs: 5, lrcText: makeLrc('x') },
        { trackFp: FP_A, durationMs: 0, lrcText: 42 }]) {
        clock += 1000;
        const res = await call(env, await signedRequest(device, '/v1/lrc', JSON.stringify(body), { nowMs: clock }), clock);
        assert.equal(res.status, 400);
        assert.equal(res.body.error, 'bad_request');
    }
    clock += 1000;
    assert.equal((await call(env, await signedRequest(device, '/v1/lrc', '[1,2]', { nowMs: clock }), clock)).status, 400);
    clock += 1000;
    assert.equal((await call(env, await signedRequest(device, '/v1/lrc', 'not json', { nowMs: clock }), clock)).status, 400);
    assert.equal(db.row<any>('SELECT COUNT(*) AS n FROM lrc_entries').n, 0);
});

test('a body over 80 KB is refused with 413 before anything else', async () => {
    const { db, env } = hub();
    const device = await newDevice();
    const body = JSON.stringify({ trackFp: FP_A, durationMs: 0, lrcText: 'x'.repeat(82_000) });
    const res = await call(env, await signedRequest(device, '/v1/lrc', body, { nowMs: T0 }), T0);
    assert.equal(res.status, 413);
    assert.equal(db.row<any>('SELECT COUNT(*) AS n FROM devices').n, 0);
});

test('signatures: missing, tampered, wrong key id, stale, future and replayed requests are 401', async () => {
    const { db, env } = hub();
    const device = await newDevice();
    const other = await newDevice();
    const body = JSON.stringify({ trackFp: FP_A, durationMs: 0, lrcText: makeLrc('sig') });

    const unsigned = await call(env, new Request(`${HUB}/v1/lrc`, { method: 'POST', body }), T0);
    assert.equal(unsigned.status, 401);
    assert.equal(unsigned.body.reason, 'missing_auth_headers');

    const tampered = await call(env, await signedRequest(device, '/v1/lrc', body, { nowMs: T0, signedBody: body.replace('sig', 'sog') }), T0);
    assert.equal(tampered.body.reason, 'bad_signature');

    const wrongKey = await call(env, await signedRequest(device, '/v1/lrc', body, { nowMs: T0, keyIdOverride: other.keyId }), T0);
    assert.equal(wrongKey.body.reason, 'key_mismatch');

    const stale = await call(env, await signedRequest(device, '/v1/lrc', body, { nowMs: T0, timestampSec: T0 / 1000 - 301 }), T0);
    assert.equal(stale.body.reason, 'stale_timestamp');
    const future = await call(env, await signedRequest(device, '/v1/lrc', body, { nowMs: T0, timestampSec: T0 / 1000 + 301 }), T0);
    assert.equal(future.body.reason, 'stale_timestamp');
    const edge = await call(env, await signedRequest(device, '/v1/lrc', body, { nowMs: T0, timestampSec: T0 / 1000 - 300 }), T0);
    assert.equal(edge.status, 201);

    // The same signed request (same nonce) twice: the second is a replay, even 4 minutes later.
    const nonce = 'Z'.repeat(32);
    const body2 = JSON.stringify({ trackFp: FP_B, durationMs: 0, lrcText: makeLrc('replay') });
    const original = await signedRequest(device, '/v1/lrc', body2, { nowMs: T0, nonce });
    const copy = original.clone();
    assert.equal((await call(env, original, T0)).status, 201);
    const replay = await call(env, copy, T0 + 4 * 60_000);
    assert.equal(replay.status, 401);
    assert.equal(replay.body.reason, 'replayed_nonce');

    for (const nonceValue of ['short', 'x'.repeat(65), 'has space in it 1234']) {
        const bad = await call(env, await signedRequest(device, '/v1/lrc', body, { nowMs: T0, nonce: nonceValue }), T0);
        assert.equal(bad.body.reason, 'bad_nonce');
    }
    // A signature over another path does not authorise this one.
    const req = await signedRequest(device, '/v1/lrc', body, { nowMs: T0 });
    const moved = new Request(`${HUB}/v1/lrc/${'0'.repeat(32)}/vote`, { method: 'POST', headers: req.headers, body });
    assert.equal((await call(env, moved, T0)).body.reason, 'bad_signature');
    assert.equal(db.row<any>('SELECT COUNT(*) AS n FROM lrc_entries').n, 2);
});

test('lookup validates its parameters', async () => {
    const { env } = hub();
    for (const query of ['fp=xyz', `fp=${FP_A}&durationMs=5`, `fp=${FP_A}&durationMs=abc`, `fp=${FP_A}&limit=0`, `fp=${FP_A}&limit=11`]) {
        assert.equal((await call(env, new Request(`${HUB}/v1/lrc?${query}`), T0)).status, 400, query);
    }
    assert.equal((await call(env, new Request(`${HUB}/v1/lrc?fp=${FP_A}&limit=10&durationMs=0`), T0)).status, 200);
});

test('like and unlike: weight follows the voter key age, counts and Wilson score are recomputed', async () => {
    const { db, env } = hub();
    const author = await newDevice();
    const { body: { id } } = await submit(env, author, T0, { trackFp: FP_A, lrcText: makeLrc('liked') });

    const fresh = await newDevice();
    const liked = await vote(env, fresh, T0 + HOUR, id, 1);
    assert.equal(liked.status, 200);
    assert.equal(liked.body.liked, true);
    assert.equal(liked.body.likes, 1);
    assert.equal(db.row<any>('SELECT weight FROM lrc_votes WHERE voter_key_id = ?', fresh.keyId).weight, 0.25);
    // Wilson lower bound of 1 of 1 at n = 0.25: positive, below the 1/1 bound with full weight (0.2065).
    const scoreFresh = db.row<any>('SELECT wilson_score FROM lrc_entries WHERE id = ?', id).wilson_score;
    assert.ok(scoreFresh > 0 && scoreFresh < 0.2065, String(scoreFresh));

    // Liking twice does not count twice.
    assert.equal((await vote(env, fresh, T0 + 2 * HOUR, id, 1)).body.likes, 1);

    // The same key a week later: unlike, like again → now a mature vote of 1.00.
    const unliked = await vote(env, fresh, T0 + 8 * DAY, id, 0);
    assert.equal(unliked.body.liked, false);
    assert.equal(unliked.body.likes, 0);
    assert.equal(db.row<any>('SELECT wilson_score FROM lrc_entries WHERE id = ?', id).wilson_score, 0);
    await vote(env, fresh, T0 + 8 * DAY + 1000, id, 1);
    assert.equal(db.row<any>('SELECT weight FROM lrc_votes WHERE voter_key_id = ?', fresh.keyId).weight, 1);
    const row = db.row<any>('SELECT likes_weight, likes_count, wilson_score FROM lrc_entries WHERE id = ?', id);
    assert.equal(row.likes_weight, 1);
    assert.equal(row.likes_count, 1);
    assert.ok(Math.abs(row.wilson_score - 0.2065) < 0.0001, String(row.wilson_score));

    // A key first seen 3 days ago votes with 0.60.
    const young = await newDevice();
    await vote(env, young, T0 + DAY, id, 0);
    await vote(env, young, T0 + 4 * DAY, id, 1);
    assert.equal(db.row<any>('SELECT weight FROM lrc_votes WHERE voter_key_id = ?', young.keyId).weight, 0.6);

    // Authors cannot like their own entry; unknown entries are 404.
    const self = await vote(env, author, T0 + 9 * DAY, id, 1);
    assert.equal(self.status, 403);
    assert.equal(self.body.error, 'self_vote');
    assert.equal((await vote(env, fresh, T0 + 9 * DAY, 'f'.repeat(32), 1)).status, 404);
    assert.equal((await vote(env, fresh, T0 + 9 * DAY, id, 2)).status, 400);
});

test('lookup ranks by duration match first, then Wilson score, then likes', async () => {
    const { env } = hub();
    const authors = await Promise.all([newDevice(), newDevice(), newDevice()]);
    const near = (await submit(env, authors[0], T0, { trackFp: FP_A, durationMs: 180_000, lrcText: makeLrc('near') })).body.id;
    const popular = (await submit(env, authors[1], T0 + 1, { trackFp: FP_A, durationMs: 240_000, lrcText: makeLrc('popular') })).body.id;
    const plain = (await submit(env, authors[2], T0 + 2, { trackFp: FP_A, durationMs: 0, lrcText: makeLrc('plain') })).body.id;
    const voters = await Promise.all(Array.from({ length: 4 }, () => newDevice()));
    for (const voter of voters) {
        await vote(env, voter, T0 + 10, popular, 0); // first sighting: becomes mature after a week
        await vote(env, voter, T0 + 8 * DAY, popular, 1);
    }
    await vote(env, voters[0], T0 + 8 * DAY + 1, plain, 1);

    const withoutDuration = await lookup(env, T0 + 9 * DAY, FP_A);
    assert.deepEqual(withoutDuration.body.entries.map((e: any) => e.id), [popular, plain, near]);
    assert.ok(withoutDuration.body.entries[0].score > withoutDuration.body.entries[1].score);

    const matching = await lookup(env, T0 + 9 * DAY, FP_A, { durationMs: '185000' });
    assert.deepEqual(matching.body.entries.map((e: any) => e.id), [near, popular, plain]);
    const limited = await lookup(env, T0 + 9 * DAY, FP_A, { durationMs: '185000', limit: '1' });
    assert.deepEqual(limited.body.entries.map((e: any) => e.id), [near]);
});

test('Sybil-resistant auto-hide: fresh keys need 12 reports, mature ones 3; author blocked at 3 hidden', async () => {
    const { db, env } = hub();
    const author = await newDevice();
    const ids: string[] = [];
    for (let i = 0; i < 4; i++) ids.push((await submit(env, author, T0 + i, { trackFp: FP_A, lrcText: makeLrc(`spam${i}`) })).body.id);

    // Eleven brand-new keys report entry 0: 11 × 0.25 = 2.75 < 3.0 → still visible.
    const sybils = await Promise.all(Array.from({ length: 12 }, () => newDevice()));
    for (let i = 0; i < 11; i++) {
        const res = await report(env, sybils[i], T0 + HOUR, ids[0], 'SPAM');
        assert.equal(res.status, 200);
        assert.equal(res.body.status, 'active');
    }
    assert.equal(db.row<any>('SELECT reports_weight FROM lrc_entries WHERE id = ?', ids[0]).reports_weight, 2.75);
    // Reporting again is idempotent.
    const again = await report(env, sybils[0], T0 + HOUR, ids[0], 'OFFENSIVE');
    assert.equal(again.body.alreadyReported, true);
    assert.equal(again.body.reports, 11);
    // The twelfth fresh report reaches 3.0 > 0 likes → hidden and logged.
    const twelfth = await report(env, sybils[11], T0 + HOUR, ids[0], 'SPAM');
    assert.equal(twelfth.body.status, 'hidden');
    assert.equal((await lookup(env, T0 + HOUR, FP_A)).body.entries.some((e: any) => e.id === ids[0]), false);

    // Likes protect an entry: reports must weigh more than likes.
    const fans = await Promise.all(Array.from({ length: 3 }, () => newDevice()));
    const judges = await Promise.all(Array.from({ length: 3 }, () => newDevice()));
    for (const key of [...fans, ...judges]) await vote(env, key, T0 + 2 * HOUR, ids[2], 0); // first sighting
    for (const fan of fans) await vote(env, fan, T0 + 8 * DAY, ids[1], 1);
    for (const judge of judges) assert.equal((await report(env, judge, T0 + 8 * DAY, ids[1], 'WRONG_TRACK')).body.status, 'active');
    assert.equal(db.row<any>('SELECT reports_weight, likes_weight FROM lrc_entries WHERE id = ?', ids[1]).reports_weight, 3);

    // Three mature judges hide entries 2 and 3; with entry 0 that is three hidden → author blocked.
    for (const judge of judges) await report(env, judge, T0 + 8 * DAY + 1, ids[2], 'BAD_TIMING');
    assert.equal(db.row<any>('SELECT status FROM devices WHERE key_id = ?', author.keyId).status, 'active');
    let last;
    for (const judge of judges) last = await report(env, judge, T0 + 8 * DAY + 2, ids[3], 'OFFENSIVE');
    assert.equal(last!.body.status, 'hidden');
    const device = db.row<any>('SELECT * FROM devices WHERE key_id = ?', author.keyId);
    assert.equal(device.status, 'blocked');
    assert.equal(device.confirmed_reports_count, 3);
    assert.match(device.blocked_reason, /3 hidden/);
    const log = db.rows<any>('SELECT target_type, target_id, action FROM moderation_log ORDER BY id');
    assert.deepEqual(log, [
        { target_type: 'entry', target_id: ids[0], action: 'auto_hide' },
        { target_type: 'entry', target_id: ids[2], action: 'auto_hide' },
        { target_type: 'entry', target_id: ids[3], action: 'auto_hide' },
        { target_type: 'device', target_id: author.keyId, action: 'auto_block' },
    ]);
    // A blocked author's remaining entry disappears from lookups and the author cannot write any more.
    assert.deepEqual((await lookup(env, T0 + 9 * DAY, FP_A)).body.entries, []);
    const blocked = await submit(env, author, T0 + 9 * DAY, { trackFp: FP_B, lrcText: makeLrc('after ban') });
    assert.equal(blocked.status, 403);
    assert.equal(blocked.body.error, 'blocked');
    // Resubmitting a hidden LRC is refused instead of silently reported as a duplicate.
    const resubmit = await submit(env, sybils[0], T0 + 9 * DAY, { trackFp: FP_A, lrcText: makeLrc('spam0') });
    assert.equal(resubmit.status, 409);
});

test('rate limits: 20 submissions a day and 60 votes an hour per key, with Retry-After', async () => {
    const { env } = hub();
    const device = await newDevice();
    for (let i = 0; i < 20; i++) {
        const res = await submit(env, device, T0 + i * 1000, { trackFp: FP_A, lrcText: makeLrc(`n${i}`) });
        assert.equal(res.status, 201, `submission ${i}`);
    }
    const over = await submit(env, device, T0 + 21_000, { trackFp: FP_A, lrcText: makeLrc('n21') });
    assert.equal(over.status, 429);
    assert.equal(over.body.error, 'rate_limited');
    const retry = Number(over.headers.get('retry-after'));
    assert.ok(retry > 86_000 && retry <= 86_400, String(retry));
    // Another key is not affected; the same key is allowed again after the window.
    assert.equal((await submit(env, await newDevice(), T0 + 22_000, { trackFp: FP_A, lrcText: makeLrc('other') })).status, 201);
    assert.equal((await submit(env, device, T0 + DAY + 1, { trackFp: FP_A, lrcText: makeLrc('tomorrow') })).status, 201);

    const author = await newDevice();
    const { body: { id } } = await submit(env, author, T0, { trackFp: FP_B, lrcText: makeLrc('votes') });
    const voter = await newDevice();
    for (let i = 0; i < 60; i++) assert.equal((await vote(env, voter, T0 + i, id, i % 2)).status, 200, `vote ${i}`);
    assert.equal((await vote(env, voter, T0 + 61, id, 1)).status, 429);
    assert.equal((await vote(env, voter, T0 + HOUR + 1, id, 1)).status, 200);
});

test('report validates the reason and 404s an unknown entry', async () => {
    const { env } = hub();
    const author = await newDevice();
    const reporter = await newDevice();
    const { body: { id } } = await submit(env, author, T0, { trackFp: FP_A, lrcText: makeLrc('r') });
    assert.equal((await report(env, reporter, T0, id, 'OTHER')).status, 400);
    assert.equal((await report(env, reporter, T0, 'e'.repeat(32), 'SPAM')).status, 404);
    assert.equal((await call(env, new Request(`${HUB}/v1/lrc/not-an-id/report`, { method: 'POST', body: '{}' }), T0)).status, 404);
    assert.equal((await call(env, new Request(`${HUB}/v1/lrc/${id}/report`), T0)).status, 405);
    const ok = await report(env, reporter, T0, id, 'WRONG_TRACK');
    assert.deepEqual(ok.body, { id, alreadyReported: false, status: 'active', likes: 0, reports: 1 });
});

test('an internal storage failure is a clean 500 JSON error', async () => {
    const broken = { DB: { prepare() { throw new Error('boom'); }, batch() { throw new Error('boom'); } } } as any;
    const res = await handleRequest(new Request(`${HUB}/v1/lrc?fp=${FP_A}`), broken, T0);
    assert.equal(res.status, 500);
    assert.deepEqual(await res.json(), { error: 'internal', message: 'Internal error' });
});
