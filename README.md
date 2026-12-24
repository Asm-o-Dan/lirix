<h1 align="center">Lirix</h1>

<p align="center">
  <img src="./docs/icon.png" width="128" alt="Lirix Logo" /><br/>
  <b>Synced Karaoke & Guitar Chords for Any Music Player on Android.</b><br/>
  Local-first companion capturing media from Spotify, Yandex Music, VK Music, YouTube ReVanced, Telegram, AIMP, and local files.
</p>

<p align="center">
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white">
  <img alt="Version 1.5.2" src="https://img.shields.io/badge/Version-1.5.2-blue">
  <img alt="License: GPL v3" src="https://img.shields.io/badge/License-GPLv3-blue.svg">
  <img alt="Two translation variants" src="https://img.shields.io/badge/translation-private%20%7C%20compact-A855F7">

</p>

---

## ⚡ Highlights

Streaming services frequently gate synchronized lyrics behind subscriptions, lack accurate timing, or omit guitar chords altogether. **Lirix** captures playback from system notifications and provides a dedicated prompter:

- **Karaoke & Synced Lyrics** — Time-synced LRC prompter with tap-to-seek, ±10 s jump controls, millisecond calibration, and live search progress indicator.
- **Guitar Chords with Smart Wrap** — Monospace sheets with tempo-adjusted autoscroll, interactive fingering diagrams (`GuitarChordDictionary`), natural semitone transpose (`[♭] Key [♯]`), and word-boundary syllabic pair wrapping preventing horizontal truncation.
- **Tap-to-Sync Studio** — Built-in 5-step studio to timestamp unsynced lyrics in real-time with ±100 ms micro-adjustments and local database storage.
- **Dynamic 6-Palette Theme Engine** — Real-time switching between Spotify Mood, Yandex Music, Obsidian Pulse, Pastel Serenity, Graphite & Chalk, and Paper & Ink with automated WCAG contrast clamping.
- **Floating Lyrics Overlay** — Compact floating bubble (`SYSTEM_ALERT_WINDOW`) displaying current lyrics line directly over games, navigation, or third-party apps.
- **Interactive Teach Mode** — In-app visual web inspector. Select lyrics or chord blocks from any webpage to save custom DOM extraction rules for future tracks.
- **Offline History & Music Wrapped** — Room v15 database tracking play counts, listening streaks, favorite songs, and shareable 9:16 Stories cards locally without remote accounts.
- **No ads; local library** — Choose the private build for a translation engine without telemetry. The compact build includes Google ML Kit diagnostics; see the comparison below.

---

## Choose an Android build

Both APKs share the application ID and signing configuration. Choose a variant on the [release page](https://github.com/Asm-o-Dan/lirix/releases/latest):

| | Private (recommended) | Compact |
|---|---|---|
| Asset | `lirix-vVERSION-private.apk` | `lirix-vVERSION-compact.apk` |
| Translation engine | Firefox Translations models, run by Lirix itself | Google Translate through ML Kit |
| Language download, separate from APK | 12–34 MB per language, two for pairs without English | About 30 MB per required language |
| SDK diagnostics | None | ML Kit may send Google performance/usage diagnostics at app startup, even with automatic translation off |
| Lyrics processing | On device | On device; lyrics are not sent to Google for translation |

When no published translation is found, Lirix detects the language of the song and translates it by itself into any of 58 languages. A language is downloaded once: by itself on an unmetered network, after a question on mobile data. The download server receives an ordinary file request and never the lyrics. The result is marked as automatic, is kept apart from human translations and never replaces them; automatic translation can be switched off in “Translation and language”. The Windows app uses the same engine as the private build.

Updates retain the current variant and reject opposite/unknown variant metadata. To switch variants, explicitly install the other correctly signed APK over the existing app; do not uninstall. The same package/signature preserves the data directory by design, but physical replacement acceptance is still pending. Older app updaters that expect a single APK will skip dual-APK releases; the first transition requires manual installation.

Google Translate powers translation in the compact build: [ML Kit privacy](https://developers.google.com/ml-kit/terms#privacy), [translation usage guidelines](https://developers.google.com/ml-kit/language/translation/translation-terms), [full translation disclaimer](https://docs.cloud.google.com/translate/attribution#disclaimer). The private and Windows builds use [Firefox Translations](https://github.com/mozilla/translations) models (MPL-2.0) and the [fastText language identification model](https://fasttext.cc/docs/en/language-identification.html) (CC BY-SA 3.0).

---

## 🗺️ Roadmap: Version 2.0.0

- **Lirix Desktop (Windows 10/11)**: Standalone Compose Multiplatform client capturing system audio via native WASAPI Loopback bridge without virtual cables.
- **Lirix Connect**: Direct peer-to-peer device pairing over Iroh QUIC with Ed25519 authentication for queue Handoff and real-time audio casting to PC.

---

## 🔒 Permissions & Privacy

| Permission | Technical Justification |
|---|---|
| `BIND_NOTIFICATION_LISTENER_SERVICE` | Reads now-playing playback metadata (artist, title, player state) directly from Android MediaSession notifications. |
| `INTERNET` | Fetches lyrics and chords on-demand from public web providers ([LRCLIB](https://lrclib.net), [AmDm.ru](https://amdm.ru)). |
| `SYSTEM_ALERT_WINDOW` | Renders the optional floating lyrics overlay bubble over active applications. |
| `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE` | Maintains persistent background capture service without OS killer eviction. |
| `RECEIVE_BOOT_COMPLETED` | Restores background notification listener after device reboot. |

Playback history, favorites, notes, lyrics, translations and source rules are stored in the local SQLite database (`event_engine.db`). The rules hub (Settings → Rules hub) contacts GitHub only when that screen is opened; the catalogue must carry a valid signature, and installing a rule sends the titles and artists of up to three library songs to that rule's own site to check it. "Send to the rules hub" only opens GitHub in the browser — Lirix uploads nothing itself. If the user enables Android system backup, the OS may back up eligible library data and preferences to its configured backup provider or transfer them to another Android device. Device trust/pairing data and derived caches are excluded. Backup timing, encryption capabilities, transport availability and the 25 MB cloud quota are controlled by Android; enabling support does not confirm that a backup exists.

Track data (genre, release year, tempo, key and sound estimates) is off by default. When the user turns it on in Settings, Lirix sends the title and artist of the track that is playing to open catalogues ([iTunes Search](https://performance-partners.apple.com/search-api), [MusicBrainz](https://musicbrainz.org), [ReccoBeats](https://reccobeats.com), [Deezer](https://developers.deezer.com/api)) and, only with the user's own API key, to [Last.fm](https://www.last.fm/api). At most 30 lookups an hour, one track at a time; the library is never uploaded. The profile avatar is drawn locally and is never sent anywhere.

---

## ⚖️ Legal Disclaimer & Terms of Use

1. **Clean Client / Automated Viewer**: Lirix is an independent open-source client utility and does not host, cache, store, scrape in bulk, index, or distribute copyrighted music recordings, lyrics, or chord sheets on any server. All queries are performed **locally and on-demand** by the client device directly from publicly accessible web endpoints.
2. **Personal & Educational Use**: Provided strictly for personal interoperability, accessibility, and educational purposes under the principles of fair use. Users are responsible for compliance with third-party service terms and local copyright legislation.
3. **Non-Affiliation**: Lirix is not affiliated with, endorsed by, or associated with LRCLIB, AmDm, Spotify, Yandex Music, VK, Google, or any artist or record label. All artist names, track titles, and trademarks are property of their respective owners.
4. **Warranty & Liability**: The software is provided "AS IS", without warranty of any kind. Under no circumstances shall the author(s) or copyright holders be liable for any claims or damages (see [LICENSE](LICENSE) GPLv3).
5. **Takedown Requests**: To request removal of a default provider endpoint, contact `dgandapas1@gmail.com` or submit an issue on GitHub.

---

## 🛠️ Building from Source

Requirements:
- JDK 17 or JDK 21 (Eclipse Temurin recommended)
- Android SDK (API 35, Build-Tools 35.0.0)

```bash
# Clone the repository
git clone https://github.com/Asm-o-Dan/lirix.git
cd lirix

# Build release APK
./gradlew :app:assemblePrivateRelease :app:assembleCompactRelease

# Run test suite (160+ unit tests)
./gradlew :shared:desktopTest :app:testDebugUnitTest
```

Compiled APK path: `app/build/outputs/apk/release/app-release-unsigned.apk` (or `app-debug.apk` for development).

---

## 🇷🇺 По-русски

**Lirix («Лирикс»)** — легковесный (~19 МБ) open-source плеер-компаньон для Android. Перехватывает трек из уведомлений любого плеера (**VK Музыка, Яндекс Музыка, Spotify, YouTube ReVanced, Telegram, AIMP**) и открывает:

1. **Синхронное караоке**: точный построчный скролл, перемотка по клику на строчку, калибровка таймингов и экран статуса поиска.
2. **Аккорды с автоскроллом и транспонированием**: сетки аппликатур из словаря, транспонирование тональностей полутонами (`[♭] Key [♯]`), умный перенос пар аккордов по границам слов без обрезания строк.
3. **Студия разметки Tap-to-Sync**: встроенный инструмент расстановки таймкодов песни с точностью до 100 мс в 5 шагов.
4. **6 динамических тем**: Spotify, Яндекс Музыка, Obsidian, Пастель, Графит и Бумага со строгим контролем контрастности WCAG.
5. **Плавающий оверлей**: вывод текущей строки песни поверх игр, навигаторов и других приложений.
6. **Приватность и оффлайн**: без рекламы, без аккаунта Lirix и без сетевой телеметрии. Данные хранятся локально. Если пользователь включил системное резервное копирование Android, ОС может сохранить базу и настройки у выбранного провайдера копирования; доверие Connect и кэш исключены. Срок создания и возможность восстановления копии зависят от Android.

### Установка:
1. Скачайте свежий APK из раздела [Releases](https://github.com/Asm-o-Dan/lirix/releases/latest).
2. Разрешите доступ к уведомлениям: **Настройки → Приложения → Специальный доступ → Доступ к уведомлениям → Lirix**.
3. Запустите музыку в любом плеере — откройте Lirix и текст подтянется автоматически.

---

## 📄 License

Lirix is licensed under the [GNU General Public License v3.0](LICENSE).

## Song translations / Переводы песен

Published translations are looked up for the chosen language: Amalgama and Lyrsense for Russian, Rustoeng for English, LyricsTranslate for these and other languages. Saved translations remain available offline. Without a published translation Lirix translates the song itself.

Additional public sources extend the existing LRCLIB, AmDm and MyChords fallbacks on Android and desktop:

| Source | Content | Selection |
|---|---|---|
| [lyrics.ovh](https://lyrics.ovh/) | Plain original lyrics | Exact artist/title API request; no timing metadata. |
| [KuGou](https://www.kugou.com/) | Synchronized LRC and plain lyrics | Artist/title and available track duration verified before download. |
| [Akkords.pro](https://akkords.pro/) | Chord sheets and separate plain lyrics | Artist/title verified again on the song page; source URL and arranger attribution retained. |
| [Lyrsense](https://lyrsense.com/) | Russian song translations | Search and page identities verified; translation author and source URL retained. |

Translations remain separate from original lyrics. Missing, ambiguous or unavailable results fall through to other sources; saved user edits remain protected. Public-source availability can change. Room v14 adds local source attribution to the existing library cache.

The optional Kotlin network smoke checks two known tracks and one missing track per new source. It prints only metadata and counts, and is skipped unless explicitly enabled. In PowerShell:

```powershell
$env:LIRIX_SOURCE_LIVE = '1'
./gradlew :desktop:test --tests 'com.lirix.app.desktop.SourceExpansionLiveTest'
Remove-Item Env:LIRIX_SOURCE_LIVE
```

Перед переустановкой APK с другой подписью сохраните важные данные. В [заметках к Android 1.5.1](.sdd/releases/v1.5.1.md) описано ограничение обновления с опубликованной 1.4.0.

## Project documentation

See the [documentation index](docs/README.md) for architecture, UI design and archived planning reports. Download packaged applications from [GitHub Releases](https://github.com/Asm-o-Dan/lirix/releases).
