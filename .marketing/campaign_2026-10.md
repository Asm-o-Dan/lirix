# Lirix outreach pack — 2026-10-20

Source of truth: root README.md and public repository/release page. Do not reuse older `.marketing/staged/v1.1.0` copy without correction: it contains stale features and incorrectly says MIT. Current README says GPL-3.0, Android 8+, no telemetry/ads, local history/cache, synced lyrics, chords, floating overlay, chord transpose/fingering, and Tap-to-Sync. Main CTA: https://github.com/Asm-o-Dan/lirix ; releases: https://github.com/Asm-o-Dan/lirix/releases/tag/v1.5.1

## Positioning

Lirix is a free, open-source Android companion for following synced lyrics and guitar chords while music plays in another app. It reads the current track from Android media notifications, looks up lyrics/chords on demand, and can show the current line in a floating overlay. No Lirix account, ads, or telemetry. GPL-3.0.

Avoid claims: “works with every player/song”, “fully offline” (lookups require internet; saved data is local), “100% private” without qualification, or “official lyrics”. Do not link a raw APK in Reddit posts; link the repository/release page.

## Reddit — r/droidappshowcase (English)

**Title:** I built Lirix: synced lyrics and guitar chords in a floating Android overlay — free and open source

**Body:**

Hi! I’m the developer of Lirix, an Android companion for following a song without switching back and forth between your music player and a lyrics/chords page.

Lirix reads track metadata from Android’s media session notifications, looks up lyrics or chord sheets on demand, and can keep the current line in a floating overlay. For guitar practice, it also has chord transposition, fingering diagrams, and autoscroll. There’s a Tap-to-Sync tool for adding timing to unsynced lyrics.

It’s free, GPL-3.0, has no ads or telemetry, and stores your library/history locally. Android 8+.

Repo and install instructions: https://github.com/Asm-o-Dan/lirix

I’d especially like to hear which music players and Android devices work well (or don’t) for you.

## Reddit — r/fossdroid (English; only if moderators accept the current build/source)

**Title:** [Application Release] Lirix — GPL-3.0 Android lyrics and guitar-chords companion

**Body:**

Lirix is a free, open-source Android app for synced lyrics and guitar chords while music plays in another app. It reads track metadata from Android media notifications and looks up lyrics/chords on demand. Optional floating overlay, local library/history, chord transpose and fingering diagrams, and a Tap-to-Sync editor.

No ads or telemetry. GPL-3.0. Source, build instructions, permissions/privacy notes, and releases: https://github.com/Asm-o-Dan/lirix

Feedback and compatibility reports are welcome. Please tell me your Android version and player if something fails.

## Product Hunt draft (English)

**Name:** Lirix

**Tagline:** Synced lyrics and guitar chords over your music player

**Description:** A free, open-source Android companion that shows synced lyrics and guitar chords while you listen, with an optional floating overlay.

**Topics:** Android, Open Source, Music

**Maker comment:**

I built Lirix because following lyrics or guitar chords usually means leaving the music app and juggling another screen. Lirix reads the current track from Android’s media notifications, finds lyrics/chords on demand, and can float the current line over your player. It also includes chord transposition/fingering diagrams and a small Tap-to-Sync editor. It’s GPL-3.0, has no ads or telemetry, and keeps saved history locally.

I’d love feedback on player/device compatibility and where the first-run setup can be clearer.

## Hacker News Show HN (English; conditional)

**Title:** Show HN: Lirix – open-source Android app for synced lyrics and guitar chords over music players

**Body:**

I built Lirix to make it easier to follow lyrics or play guitar without switching away from the music app. It reads track metadata through Android media notifications, fetches lyrics/chords on demand, and can show the current line in a floating overlay. The app also has chord transposition/fingering diagrams and a Tap-to-Sync editor. It’s Kotlin/Compose, GPL-3.0, with no telemetry. Source/build/release: https://github.com/Asm-o-Dan/lirix

I’m looking for feedback on compatibility and first-run setup. (Show HN is a fit only if the live install/demo path is usable by HN readers; otherwise skip.)

## Telegram (Russian)

🎵 **Lirix — тексты и аккорды поверх музыкального плеера на Android**

Lirix подхватывает название трека из системных медиаплееров и помогает следить за синхронным текстом или аккордами, не переключаясь между приложениями. Есть плавающий оверлей, транспонирование аккордов, аппликатуры и инструмент Tap-to-Sync.

Бесплатно, открытый код GPL-3.0, без рекламы и телеметрии. Android 8+.

Код, инструкция и релизы: https://github.com/Asm-o-Dan/lirix

Буду благодарен за отзывы: напишите, какой у вас телефон и музыкальный плеер, и всё ли работает.

## Directory listing — AlternativeTo / Alternative.me

**Name:** Lirix

**Short description:** Free, open-source Android companion for synced lyrics and guitar chords, with an optional floating overlay.

**Platforms:** Android

**License:** GPL-3.0

**Website/source:** https://github.com/Asm-o-Dan/lirix

**Categories/tags:** Lyrics, Music, Guitar, Karaoke, Open Source, Android

## Placement rules / sequencing

- Reddit: start with r/droidappshowcase and r/fossdroid only after checking current subreddit rules and FOSS/license acceptance. Do not copy-paste to many subreddits. r/androidapps currently redirects own-app showcases to the dedicated showcase subreddit; avoid a standalone post there.
- Product Hunt: use a personal maker account. The launch guide asks for visual assets and a demo; prepare those before scheduling. Never solicit upvotes or pay for votes/hunting.
- AlternativeTo/Alternative.me: directory submission is useful evergreen discovery; submit only one accurate listing.
- Telegram: only post where self-promotion is explicitly allowed or the admin gives permission; no unsolicited mass posting.
- Hacker News: post only when the live product is accessible enough for people to try, and be ready to answer technical questions.
- Habr: publish only after a technical article is checked against the actual implementation; existing old draft is based on v1.1.0 and contains claims/code that may be stale.
