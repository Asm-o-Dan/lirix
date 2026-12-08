/**
 * Input rules of LRC Hub v1. Contract: .sdd/contracts/lrc_hub_api_v1.md §5–§6.
 * The Kotlin client (shared/src/jvmShared/.../lrchub/LrcHubValidator.kt, LrcHubFingerprint.kt)
 * implements the same rules; both are checked against test/golden/lrc_hub_golden_v1.json.
 */

export const MAX_LRC_BYTES = 65_536;
export const MAX_LRC_LINES = 500;
export const MIN_TIMED_LINES = 5;
export const MAX_LINE_CHARS = 500;
export const MIN_DURATION_MS = 10_000;
export const MAX_DURATION_MS = 3_600_000;
export const DURATION_TOLERANCE_MS = 10_000;
export const REPORT_REASONS = ['WRONG_TRACK', 'BAD_TIMING', 'SPAM', 'OFFENSIVE'] as const;

export type ReportReason = (typeof REPORT_REASONS)[number];

export type LrcRejection =
    | 'FORBIDDEN_CHARACTER'
    | 'TOO_LARGE'
    | 'TOO_MANY_LINES'
    | 'BAD_TIMESTAMP'
    | 'MULTIPLE_TIMESTAMPS'
    | 'UNTIMED_LINE'
    | 'LINE_TOO_LONG'
    | 'MARKUP'
    | 'DECREASING_TIMESTAMPS'
    | 'TOO_FEW_LINES'
    | 'BEYOND_DURATION';

export type LrcCheck =
    | { ok: true; canonical: string; timedLines: number; lastTimestampMs: number }
    | { ok: false; reason: LrcRejection; line: number };

const TRACK_FP = /^[0-9a-f]{64}$/;
const TIMED = /^\[(\d{2}):(\d{2})\.(\d{2,3})\](.*)$/;
const STARTS_WITH_TIMESTAMP = /^\[\d/;
const METADATA = /^\[[A-Za-z#][^\]]*\]$/;
const MARKUP = /<[^<>]*>/;
const LINE_BREAK = /\r\n|\r|\n/;

export function isTrackFp(value: unknown): value is string {
    return typeof value === 'string' && TRACK_FP.test(value);
}

/** 0 means "unknown"; otherwise a song between 10 s and 1 h. */
export function isDurationMs(value: unknown): value is number {
    return typeof value === 'number' && Number.isInteger(value) &&
        (value === 0 || (value >= MIN_DURATION_MS && value <= MAX_DURATION_MS));
}

export function isReportReason(value: unknown): value is ReportReason {
    return typeof value === 'string' && (REPORT_REASONS as readonly string[]).includes(value);
}

export function isVote(value: unknown): value is 0 | 1 {
    return value === 0 || value === 1;
}

/**
 * Control characters other than tab/CR/LF, C1 controls, bidi overrides and isolates (Trojan Source),
 * zero-width space, BOM, line/paragraph separators, the replacement character and lone surrogates.
 */
export function isForbiddenCodePoint(cp: number): boolean {
    if (cp < 0x20) return cp !== 0x09 && cp !== 0x0a && cp !== 0x0d;
    if (cp >= 0x7f && cp <= 0x9f) return true;
    if (cp >= 0xd800 && cp <= 0xdfff) return true;
    if (cp >= 0x202a && cp <= 0x202e) return true;
    if (cp >= 0x2066 && cp <= 0x2069) return true;
    return cp === 0x061c || cp === 0x200b || cp === 0x200e || cp === 0x200f ||
        cp === 0x2028 || cp === 0x2029 || cp === 0xfeff || cp === 0xfffd;
}

export function hasForbiddenCharacter(text: string): boolean {
    for (const ch of text) {
        if (isForbiddenCodePoint(ch.codePointAt(0) as number)) return true;
    }
    return false;
}

/** Spaces trimmed from line ends: an explicit set, identical in Kotlin (no locale-dependent trim). */
function isLineSpace(code: number): boolean {
    return code === 0x20 || code === 0x09 || code === 0xa0 || code === 0x1680 ||
        (code >= 0x2000 && code <= 0x200a) || code === 0x202f || code === 0x205f || code === 0x3000;
}

export function trimLineEnd(line: string): string {
    let end = line.length;
    while (end > 0 && isLineSpace(line.charCodeAt(end - 1))) end--;
    return line.slice(0, end);
}

function hasVisibleText(text: string): boolean {
    for (let i = 0; i < text.length; i++) if (!isLineSpace(text.charCodeAt(i))) return true;
    return false;
}

/**
 * Validates LRC and returns its canonical form: only the timed lines, right-trimmed, joined with "\n".
 * Metadata tags such as `[ar:…]` and blank lines are dropped; any other untimed line is refused.
 */
export function validateLrc(text: string): LrcCheck {
    if (hasForbiddenCharacter(text)) return { ok: false, reason: 'FORBIDDEN_CHARACTER', line: 0 };
    if (new TextEncoder().encode(text).length > MAX_LRC_BYTES) return { ok: false, reason: 'TOO_LARGE', line: 0 };
    const canonical: string[] = [];
    let nonEmpty = 0;
    let withText = 0;
    let last = -1;
    const lines = text.split(LINE_BREAK);
    for (let index = 0; index < lines.length; index++) {
        const line = trimLineEnd(lines[index]);
        const number = index + 1;
        if (line === '') continue;
        if (++nonEmpty > MAX_LRC_LINES) return { ok: false, reason: 'TOO_MANY_LINES', line: number };
        const match = TIMED.exec(line);
        if (match === null) {
            if (STARTS_WITH_TIMESTAMP.test(line)) return { ok: false, reason: 'BAD_TIMESTAMP', line: number };
            if (METADATA.test(line)) continue;
            return { ok: false, reason: 'UNTIMED_LINE', line: number };
        }
        const minutes = Number(match[1]);
        const seconds = Number(match[2]);
        const fraction = match[3];
        if (seconds >= 60) return { ok: false, reason: 'BAD_TIMESTAMP', line: number };
        const millis = minutes * 60_000 + seconds * 1_000 + (fraction.length === 2 ? Number(fraction) * 10 : Number(fraction));
        const body = match[4];
        if (STARTS_WITH_TIMESTAMP.test(body)) return { ok: false, reason: 'MULTIPLE_TIMESTAMPS', line: number };
        if (body.length > MAX_LINE_CHARS) return { ok: false, reason: 'LINE_TOO_LONG', line: number };
        if (MARKUP.test(body)) return { ok: false, reason: 'MARKUP', line: number };
        if (millis < last) return { ok: false, reason: 'DECREASING_TIMESTAMPS', line: number };
        last = millis;
        if (hasVisibleText(body)) withText++;
        canonical.push(line);
    }
    if (withText < MIN_TIMED_LINES) return { ok: false, reason: 'TOO_FEW_LINES', line: 0 };
    return { ok: true, canonical: canonical.join('\n'), timedLines: canonical.length, lastTimestampMs: last };
}

/** With a known duration the last line may start at most 10 s after the song ends. */
export function fitsDuration(lastTimestampMs: number, durationMs: number): boolean {
    return durationMs <= 0 || lastTimestampMs <= durationMs + DURATION_TOLERANCE_MS;
}

// ---- Track fingerprint ------------------------------------------------------------------------------------

const NOISE_WORDS =
    'remaster(?:ed)?|deluxe|bonus|explicit|radio edit|single version|album version|mono|stereo|feat|ft|featuring|official|lyric video|lyrics|hd|hq';
const SPACES = /[\u0000-\u001f\u007f-\u009f\u00a0\u1680\u2000-\u200b\u2028\u2029\u202f\u205f\u3000\ufeff]/gu;
const BRACKET_NOISE = new RegExp(
    '[(\\[][^()\\[\\]]*(?<![\\p{L}\\p{N}])(?:' + NOISE_WORDS + ')(?![\\p{L}\\p{N}])[^()\\[\\]]*[)\\]]', 'gu');
const DASH_NOISE = new RegExp(
    ' [-–—] +(?:(?:\\d{4} +)?(?:digital(?:ly)? +)?remaster(?:ed)?(?: +\\d{4})?(?: +(?:version|edition))?' +
    '|(?:single|album|radio) +(?:version|edit)|mono|stereo|bonus track|explicit|deluxe(?: +(?:edition|version))?) *$', 'u');
const FEAT_TAIL = new RegExp(' (?:feat\\.?|ft\\.|featuring)(?![\\p{L}\\p{N}]).*$', 'u');
const APOSTROPHES = /['‘’`ʼ]/gu;
const NON_WORD = /[^\p{L}\p{N}\p{M}]+/gu;
const MULTI_SPACE = / +/g;

/**
 * Canonical track field for the fingerprint (contract §6). Steps, in order: NFKC, lower case, ё→е,
 * final sigma→σ, invisible/space characters→space, edition tags in brackets removed, a trailing
 * " - Remastered …" removed, " feat./ft./featuring …" removed, apostrophes removed, anything that is not a
 * letter, digit or mark → space, spaces collapsed. Meaningful versions (Live, Acoustic, Remix) stay.
 */
export function normalizeTrackField(raw: string): string {
    let s = raw.normalize('NFKC').toLowerCase();
    s = s.replace(/ё/g, 'е').replace(/ς/g, 'σ');
    s = s.replace(SPACES, ' ').replace(MULTI_SPACE, ' ');
    s = s.replace(BRACKET_NOISE, ' ');
    s = s.replace(DASH_NOISE, '');
    s = s.replace(FEAT_TAIL, '');
    s = s.replace(APOSTROPHES, '');
    s = s.replace(NON_WORD, ' ');
    return s.replace(MULTI_SPACE, ' ').trim();
}

export async function sha256HexOfString(text: string): Promise<string> {
    const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text));
    return toHex(new Uint8Array(digest));
}

/** SHA-256 hex of `normArtist + "\u0000" + normTitle` (UTF-8). */
export async function computeTrackFingerprint(artist: string, title: string): Promise<string> {
    return sha256HexOfString(normalizeTrackField(artist) + '\u0000' + normalizeTrackField(title));
}

export function toHex(bytes: Uint8Array): string {
    let out = '';
    for (const b of bytes) out += b.toString(16).padStart(2, '0');
    return out;
}
