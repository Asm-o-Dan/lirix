import { test } from 'node:test';
import assert from 'node:assert/strict';
import { DAY_MS, maturityWeight, rankEntries, wilsonLowerBound, type EntryRow } from '../src/ranking.ts';

test('key maturity weights at the boundaries of the spec', () => {
    const t = 1_000_000_000_000;
    assert.equal(maturityWeight(t, t), 0.25);
    assert.equal(maturityWeight(t, t + DAY_MS - 1), 0.25);
    assert.equal(maturityWeight(t, t + DAY_MS), 0.6);
    assert.equal(maturityWeight(t, t + 7 * DAY_MS - 1), 0.6);
    assert.equal(maturityWeight(t, t + 7 * DAY_MS), 1);
    assert.equal(maturityWeight(t, t + 400 * DAY_MS), 1);
});

test('Wilson lower bound matches published reference values (z = 1.96)', () => {
    // Reference values of the Wilson score interval lower bound, e.g. Evan Miller,
    // "How Not To Sort By Average Rating": 1/1 → 0.2065, 10/10 → 0.7225, 5/10 → 0.2366, 0/10 → 0.
    const close = (actual: number, expected: number) => assert.ok(Math.abs(actual - expected) < 5e-4, `${actual} ≉ ${expected}`);
    close(wilsonLowerBound(1, 0), 0.2065);
    close(wilsonLowerBound(10, 0), 0.7225);
    close(wilsonLowerBound(5, 5), 0.2366);
    close(wilsonLowerBound(0, 10), 0);
    assert.equal(wilsonLowerBound(0, 0), 0);
    // More evidence at the same ratio ranks higher.
    assert.ok(wilsonLowerBound(50, 50) > wilsonLowerBound(5, 5));
});

function row(id: string, partial: Partial<EntryRow>): EntryRow {
    return {
        id, track_fp: 'a'.repeat(64), duration_ms: 0, lrc_text: '', content_sha256: '', line_count: 5, author_key_id: 'k'.repeat(64),
        created_at: 0, likes_weight: 0, reports_weight: 0, likes_count: 0, reports_count: 0, wilson_score: 0, status: 'active', ...partial,
    };
}

test('ranking: ±10 s duration match beats score; ties fall back to likes, then newer', () => {
    const rows = [
        row('a', { wilson_score: 0.9, duration_ms: 240_000 }),
        row('b', { wilson_score: 0.1, duration_ms: 200_000 }),
        row('c', { wilson_score: 0.1, duration_ms: 210_001 }),
        row('d', { wilson_score: 0.5, likes_count: 2, created_at: 1 }),
        row('e', { wilson_score: 0.5, likes_count: 2, created_at: 2 }),
        row('f', { wilson_score: 0.5, likes_count: 3 }),
    ];
    assert.deepEqual(rankEntries(rows, 200_000).map((r) => r.id), ['b', 'a', 'f', 'e', 'd', 'c']);
    assert.deepEqual(rankEntries(rows, 0).map((r) => r.id), ['a', 'f', 'e', 'd', 'b', 'c']);
    // Exactly 10 s away still matches.
    assert.deepEqual(rankEntries([row('x', { wilson_score: 1 }), row('y', { duration_ms: 210_000 })], 200_000).map((r) => r.id), ['y', 'x']);
});
