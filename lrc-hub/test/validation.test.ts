import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
    fitsDuration, isDurationMs, isReportReason, isTrackFp, isVote, normalizeTrackField, validateLrc,
} from '../src/validation.ts';
import { makeLrc } from './helpers/client.ts';

function rejected(text: string) {
    const check = validateLrc(text);
    assert.equal(check.ok, false, `expected a rejection for ${JSON.stringify(text.slice(0, 80))}`);
    return check.ok ? null : check;
}

test('a plain studio LRC passes and keeps its lines in order', () => {
    const check = validateLrc(makeLrc('ok', 6));
    assert.ok(check.ok);
    if (check.ok) {
        assert.equal(check.timedLines, 6);
        assert.equal(check.lastTimestampMs, 25_000);
        assert.equal(check.canonical.split('\n')[0], '[00:05.00]ok line 1');
    }
});

test('three-digit fractions are milliseconds and equal timestamps are allowed', () => {
    const text = ['[00:01.005]a', '[00:01.005]b', '[00:01.01]c', '[00:02.999]d', '[59:59.99]e'].join('\n');
    const check = validateLrc(text);
    assert.ok(check.ok);
    if (check.ok) assert.equal(check.lastTimestampMs, 59 * 60_000 + 59_990);
});

test('fewer than five lines with words is refused; empty instrumental marks do not count', () => {
    assert.equal(rejected(makeLrc('x', 4))?.reason, 'TOO_FEW_LINES');
    const padded = makeLrc('x', 4) + '\n[00:40.00]\n[00:44.00]   ';
    assert.equal(rejected(padded)?.reason, 'TOO_FEW_LINES');
    assert.equal(rejected('')?.reason, 'TOO_FEW_LINES');
});

test('decreasing timestamps are refused at the offending line', () => {
    const text = ['[00:10.00]a', '[00:12.00]b', '[00:11.99]c', '[00:14.00]d', '[00:15.00]e', '[00:16.00]f'].join('\n');
    assert.deepEqual(rejected(text), { ok: false, reason: 'DECREASING_TIMESTAMPS', line: 3 });
});

test('seconds of 60 or more and malformed tags are refused', () => {
    assert.equal(rejected(makeLrc('x', 5) + '\n[01:60.00]late')?.reason, 'BAD_TIMESTAMP');
    assert.equal(rejected(makeLrc('x', 5) + '\n[1:02.00]short minutes')?.reason, 'BAD_TIMESTAMP');
    assert.equal(rejected(makeLrc('x', 5) + '\n[01:02:00]colon fraction')?.reason, 'BAD_TIMESTAMP');
    assert.equal(rejected(makeLrc('x', 5) + '\n[01:02.0]one digit')?.reason, 'BAD_TIMESTAMP');
    assert.equal(rejected(makeLrc('x', 5) + '\n[01:02.00][01:30.00]repeated')?.reason, 'MULTIPLE_TIMESTAMPS');
});

test('untimed lyric lines are refused, metadata tags and blank lines are dropped', () => {
    assert.equal(rejected(makeLrc('x', 5) + '\nan untimed lyric')?.reason, 'UNTIMED_LINE');
    const check = validateLrc('[ar:Someone]\n[by:spam.example]\n\n' + makeLrc('x', 5) + '\n[#:comment]');
    assert.ok(check.ok);
    if (check.ok) assert.ok(!check.canonical.includes('['.concat('ar:')) && !check.canonical.includes('spam'));
});

test('bidi overrides, isolates, NUL, C1, BOM and zero-width space are refused', () => {
    for (const bad of ['\u202e', '\u2066', '\u2069', '\u200f', '\u061c', '\u0000', '\u0007', '\u0085', '\ufeff', '\u200b', '\u2028', '\ufffd', '\ud800']) {
        assert.equal(rejected(makeLrc('x', 5) + `\n[00:59.00]evil${bad}text`)?.reason, 'FORBIDDEN_CHARACTER', `U+${bad.codePointAt(0)!.toString(16)}`);
    }
    // Tabs and CR/LF are fine; joiners used by Persian/Indic scripts are fine too.
    assert.ok(validateLrc(makeLrc('x', 5).replace(/\n/g, '\r\n') + '\r\n[00:59.00]tab\there \u200c\u200d').ok);
});

test('HTML-like markup and word-level <mm:ss> tags are refused', () => {
    assert.equal(rejected(makeLrc('x', 5) + '\n[00:59.00]<script>alert(1)</script>')?.reason, 'MARKUP');
    assert.equal(rejected(makeLrc('x', 5) + '\n[00:59.00]<00:59.50>word')?.reason, 'MARKUP');
    assert.ok(validateLrc(makeLrc('x', 5) + '\n[00:59.00]I <3 you').ok);
});

test('size limits: 64 KiB of UTF-8, 500 lines, 500 characters per line', () => {
    const long = 'я'.repeat(500);
    assert.equal(rejected(makeLrc('x', 5) + `\n[00:59.00]${long}x`)?.reason, 'LINE_TOO_LONG');
    assert.ok(validateLrc(makeLrc('x', 5) + `\n[00:59.00]${long}`).ok);
    // 130 lines × 520 bytes of Cyrillic = 67 600 > 65 536 bytes while each line stays legal.
    const lines: string[] = [];
    for (let i = 0; i < 130; i++) lines.push(`[${String(Math.floor(i / 60)).padStart(2, '0')}:${String(i % 60).padStart(2, '0')}.00]${'ж'.repeat(255)}`);
    assert.equal(rejected(lines.join('\n'))?.reason, 'TOO_LARGE');
    assert.equal(rejected(makeLrc('x', 501, 0))?.reason, 'TOO_MANY_LINES');
});

test('duration: 0 or 10 s – 1 h, and the last line may start at most 10 s after the end', () => {
    for (const ok of [0, 10_000, 215_000, 3_600_000]) assert.ok(isDurationMs(ok), String(ok));
    for (const bad of [-1, 1, 9_999, 3_600_001, 1.5, '215000', null]) assert.ok(!isDurationMs(bad), String(bad));
    assert.ok(fitsDuration(62_125, 0));
    assert.ok(fitsDuration(70_000, 60_000));
    assert.ok(!fitsDuration(70_001, 60_000));
});

test('fingerprint, vote and reason formats', () => {
    assert.ok(isTrackFp('0123456789abcdef'.repeat(4)));
    assert.ok(!isTrackFp('0123456789ABCDEF'.repeat(4)));
    assert.ok(!isTrackFp('0'.repeat(63)));
    assert.ok(isVote(1) && isVote(0) && !isVote(2) && !isVote('1') && !isVote(true));
    assert.ok(isReportReason('WRONG_TRACK') && isReportReason('OFFENSIVE'));
    assert.ok(!isReportReason('wrong_track') && !isReportReason('OTHER'));
});

test('normalisation keeps meaningful versions and does not cut words that merely contain "feat"', () => {
    assert.equal(normalizeTrackField('Song (Live) [Remastered]'), 'song live');
    assert.equal(normalizeTrackField('Song (Official Video HD)'), 'song');
    assert.equal(normalizeTrackField('Song (Remix)'), 'song remix');
    assert.equal(normalizeTrackField('Defeated Feathers'), 'defeated feathers');
    assert.equal(normalizeTrackField('Song\u00a0Title\tTab'), 'song title tab');
    assert.equal(normalizeTrackField('!!!'), '');
});
