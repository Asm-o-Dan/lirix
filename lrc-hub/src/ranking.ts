/**
 * Ranking and automatic moderation of LRC Hub v1 (spec SPEC-LRC-HUB-01 §6).
 * Votes and reports are weighted by the age of the voting device key at the moment of the vote,
 * so a burst of freshly minted keys (Sybil) moves little.
 */
import type { D1Database } from './d1.ts';

export const DAY_MS = 86_400_000;
export const WEIGHT_FRESH = 0.25;
export const WEIGHT_YOUNG = 0.6;
export const WEIGHT_MATURE = 1.0;
export const WILSON_Z = 1.96;
export const HIDE_REPORTS_WEIGHT = 3.0;
export const BLOCK_HIDDEN_ENTRIES = 3;
export const DURATION_MATCH_MS = 10_000;

/** Key age < 24 h → 0.25; 1–7 days → 0.60; 7 days and more → 1.00. */
export function maturityWeight(firstSeenAtMs: number, nowMs: number): number {
    const age = nowMs - firstSeenAtMs;
    if (age < DAY_MS) return WEIGHT_FRESH;
    if (age < 7 * DAY_MS) return WEIGHT_YOUNG;
    return WEIGHT_MATURE;
}

/** Lower bound of the Wilson score interval for `positive` of `positive + negative` (weighted) trials. */
export function wilsonLowerBound(positive: number, negative: number, z: number = WILSON_Z): number {
    const n = positive + negative;
    if (n <= 0) return 0;
    const p = positive / n;
    const z2 = z * z;
    const centre = p + z2 / (2 * n);
    const margin = z * Math.sqrt((p * (1 - p) + z2 / (4 * n)) / n);
    return Math.max(0, (centre - margin) / (1 + z2 / n));
}

export interface EntryRow {
    id: string;
    track_fp: string;
    duration_ms: number;
    lrc_text: string;
    content_sha256: string;
    line_count: number;
    author_key_id: string;
    created_at: number;
    likes_weight: number;
    reports_weight: number;
    likes_count: number;
    reports_count: number;
    wilson_score: number;
    status: string;
}

export function matchesDuration(entryDurationMs: number, durationMs: number): boolean {
    return durationMs > 0 && entryDurationMs > 0 && Math.abs(entryDurationMs - durationMs) <= DURATION_MATCH_MS;
}

/**
 * Order of a lookup answer: an entry made for a recording of about the same length (±10 s) first,
 * then Wilson score, likes, newer first; the id keeps the order stable.
 */
export function rankEntries<T extends EntryRow>(rows: T[], durationMs: number): T[] {
    return [...rows].sort((a, b) => {
        const match = Number(matchesDuration(b.duration_ms, durationMs)) - Number(matchesDuration(a.duration_ms, durationMs));
        if (match !== 0) return match;
        if (b.wilson_score !== a.wilson_score) return b.wilson_score - a.wilson_score;
        if (b.likes_count !== a.likes_count) return b.likes_count - a.likes_count;
        if (b.created_at !== a.created_at) return b.created_at - a.created_at;
        return a.id < b.id ? -1 : a.id > b.id ? 1 : 0;
    });
}

export interface EntryStats {
    likes_weight: number;
    reports_weight: number;
    likes_count: number;
    reports_count: number;
    wilson_score: number;
    status: string;
    author_key_id: string;
}

/** Recounts votes and reports of one entry from their tables; weights are rounded to 0.01. */
export async function recomputeEntry(db: D1Database, entryId: string): Promise<EntryStats | null> {
    const row = await db.prepare(
        `UPDATE lrc_entries SET
            likes_weight = ROUND(COALESCE((SELECT SUM(weight) FROM lrc_votes WHERE entry_id = ?1), 0), 2),
            likes_count = (SELECT COUNT(*) FROM lrc_votes WHERE entry_id = ?1),
            reports_weight = ROUND(COALESCE((SELECT SUM(weight) FROM lrc_reports WHERE entry_id = ?1), 0), 2),
            reports_count = (SELECT COUNT(*) FROM lrc_reports WHERE entry_id = ?1)
         WHERE id = ?1
         RETURNING likes_weight, reports_weight, likes_count, reports_count, status, author_key_id`,
    ).bind(entryId).first<Omit<EntryStats, 'wilson_score'>>();
    if (row === null) return null;
    const wilson = wilsonLowerBound(row.likes_weight, row.reports_weight);
    await db.prepare('UPDATE lrc_entries SET wilson_score = ? WHERE id = ?').bind(wilson, entryId).run();
    return { ...row, wilson_score: wilson };
}

export interface ModerationOutcome {
    status: string;
    hidden: boolean;
    authorBlocked: boolean;
}

/**
 * Hides an entry once reports weigh at least 3.0 and more than its likes; blocks its author once
 * three of their entries are hidden. Both steps are written to `moderation_log`. Reversible by hand:
 * nothing is deleted.
 */
export async function applyModeration(db: D1Database, entryId: string, nowMs: number): Promise<ModerationOutcome> {
    const entry = await db.prepare(
        'SELECT status, likes_weight, reports_weight, author_key_id FROM lrc_entries WHERE id = ?',
    ).bind(entryId).first<{ status: string; likes_weight: number; reports_weight: number; author_key_id: string }>();
    if (entry === null) return { status: 'missing', hidden: false, authorBlocked: false };
    if (entry.status !== 'active' || entry.reports_weight < HIDE_REPORTS_WEIGHT || entry.reports_weight <= entry.likes_weight) {
        return { status: entry.status, hidden: false, authorBlocked: false };
    }
    const hide = await db.prepare("UPDATE lrc_entries SET status = 'hidden' WHERE id = ? AND status = 'active'").bind(entryId).run();
    if (!hide.meta.changes) return { status: 'hidden', hidden: false, authorBlocked: false };
    await db.batch([
        db.prepare('INSERT INTO moderation_log (target_type, target_id, action, reason, created_at) VALUES (?, ?, ?, ?, ?)')
            .bind('entry', entryId, 'auto_hide', `reports_weight=${entry.reports_weight} likes_weight=${entry.likes_weight}`, nowMs),
        db.prepare('UPDATE devices SET confirmed_reports_count = confirmed_reports_count + 1 WHERE key_id = ?')
            .bind(entry.author_key_id),
    ]);
    const hiddenCount = await db.prepare(
        "SELECT COUNT(*) AS n FROM lrc_entries WHERE author_key_id = ? AND status = 'hidden'",
    ).bind(entry.author_key_id).first<{ n: number }>();
    let authorBlocked = false;
    if ((hiddenCount?.n ?? 0) >= BLOCK_HIDDEN_ENTRIES) {
        const reason = `auto: ${hiddenCount?.n} hidden entries`;
        const block = await db.prepare(
            "UPDATE devices SET status = 'blocked', blocked_reason = ?, blocked_at = ? WHERE key_id = ? AND status <> 'blocked'",
        ).bind(reason, nowMs, entry.author_key_id).run();
        if (block.meta.changes) {
            await db.prepare('INSERT INTO moderation_log (target_type, target_id, action, reason, created_at) VALUES (?, ?, ?, ?, ?)')
                .bind('device', entry.author_key_id, 'auto_block', reason, nowMs).run();
            authorBlocked = true;
        }
    }
    return { status: 'hidden', hidden: true, authorBlocked };
}
