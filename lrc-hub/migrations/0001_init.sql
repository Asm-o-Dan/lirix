-- LRC Hub v1 schema (SPEC-LRC-HUB-01, contract .sdd/contracts/lrc_hub_api_v1.md).
-- All *_at columns are Unix epoch milliseconds. Nothing here stores a track title, an artist or an IP address:
-- tracks are known only by their SHA-256 fingerprint, devices only by the SHA-256 of their public key.

CREATE TABLE IF NOT EXISTS devices (
    key_id TEXT PRIMARY KEY NOT NULL CHECK (length(key_id) = 64),
    public_key_spki TEXT NOT NULL,
    first_seen_at INTEGER NOT NULL,
    status TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'blocked')),
    blocked_reason TEXT,
    blocked_at INTEGER,
    submissions_count INTEGER NOT NULL DEFAULT 0,
    confirmed_reports_count INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS lrc_entries (
    id TEXT PRIMARY KEY NOT NULL CHECK (length(id) = 32),
    track_fp TEXT NOT NULL CHECK (length(track_fp) = 64),
    duration_ms INTEGER NOT NULL DEFAULT 0,
    lrc_text TEXT NOT NULL,
    content_sha256 TEXT NOT NULL CHECK (length(content_sha256) = 64),
    line_count INTEGER NOT NULL,
    author_key_id TEXT NOT NULL REFERENCES devices (key_id),
    created_at INTEGER NOT NULL,
    likes_weight REAL NOT NULL DEFAULT 0,
    reports_weight REAL NOT NULL DEFAULT 0,
    likes_count INTEGER NOT NULL DEFAULT 0,
    reports_count INTEGER NOT NULL DEFAULT 0,
    wilson_score REAL NOT NULL DEFAULT 0,
    status TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'hidden')),
    UNIQUE (track_fp, content_sha256)
);

CREATE TABLE IF NOT EXISTS lrc_votes (
    entry_id TEXT NOT NULL REFERENCES lrc_entries (id),
    voter_key_id TEXT NOT NULL,
    weight REAL NOT NULL,
    created_at INTEGER NOT NULL,
    PRIMARY KEY (entry_id, voter_key_id)
);

CREATE TABLE IF NOT EXISTS lrc_reports (
    entry_id TEXT NOT NULL REFERENCES lrc_entries (id),
    reporter_key_id TEXT NOT NULL,
    reason TEXT NOT NULL CHECK (reason IN ('WRONG_TRACK', 'BAD_TIMING', 'SPAM', 'OFFENSIVE')),
    weight REAL NOT NULL,
    created_at INTEGER NOT NULL,
    PRIMARY KEY (entry_id, reporter_key_id)
);

-- Single-use request nonces; a row outlives the ±300 s timestamp window, so a replay is refused either way.
CREATE TABLE IF NOT EXISTS request_nonces (
    key_id TEXT NOT NULL,
    nonce TEXT NOT NULL,
    expires_at INTEGER NOT NULL,
    PRIMARY KEY (key_id, nonce)
);

CREATE TABLE IF NOT EXISTS rate_limits (
    bucket TEXT PRIMARY KEY NOT NULL,
    count INTEGER NOT NULL,
    reset_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS moderation_log (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    target_type TEXT NOT NULL CHECK (target_type IN ('entry', 'device')),
    target_id TEXT NOT NULL,
    action TEXT NOT NULL,
    reason TEXT,
    created_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_lrc_lookup ON lrc_entries (track_fp, status, wilson_score DESC);
CREATE INDEX IF NOT EXISTS idx_lrc_author ON lrc_entries (author_key_id, status);
CREATE INDEX IF NOT EXISTS idx_nonces_exp ON request_nonces (expires_at);
