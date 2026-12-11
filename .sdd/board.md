# SDD Dashboard & Task Board: Lirix (Music & Lyrics Hub)

> **Стандарт SDD (Spec Driven Design):**
> Ни одна задача не берётся в работу без утверждённой спецификации в `.sdd/specs/<zone>/`.
> Любая задача детерминирована (1 функция / 1 компонент = 1 карточка).

---

## 1. Сводный статус проекта (Executive Summary)

| Метрика | Значение | Описание |
|---|---|---|
| **Актуальная версия кода** | **Android 1.5.6** (`vc 24`) | Тег `v1.5.6` (Хаб правил, истории «Итогов», LRC Hub, диагностика), Desktop `1.4.0` |
| **Всего спецификаций в `.sdd/specs/`** | **70** | По 8 зонам (`android-ui`, `lyrics-engine`, `media-connect`, `media-core`, `media-ingress`, `media-ui`, `translations`, `wrapped-analytics`) |
| **В работе (`IN_PROGRESS` / P1)** | **Приёмка 1.5.4 (сборка 2, `ed554ee`)** | Пересобран `app-private-debug.apk` (`c3ea8aca…3e555e4`, 136 456 581 байт). На устройстве `NOT RUN`: каталог `H7`, «Источники текста», `OBS-01`, статус `DRAFT` для импорта (`A5`), `A1`–`A4`, `Н2`, `Н3` (LRC Hub), `LRX-04`/`LRX-05`, TalkBack / шрифт 200 % (чек-лист `.sdd/intake/DEVICE_ACCEPTANCE_TEACH_HUB_20261118.md`, заметки `.sdd/releases/v1.5.4.md`) |
| **Бэклог (`.sdd/backlog/`)** | **6 файлов (5 DONE локально, 1 частично)** | `rules-hub-desktop.md` (`LRX-05` ч.1 + `HUB-DESKTOP` срезы 1–2) и `track-metadata-genre-mood.md` (`LRX-04` срезы 1–2) **DONE локально** (остаётся живая приёмка Desktop/телефон и замер медиатеки); `duplicate-player-editor-actions.md`, `library-swipe-semantics.md`, `teach-rule-bundle-import-validation.md` **DONE локально** (ждут телефон); `teach-mode-review-minor.md` — закрыты №5/№8, остаются косметические №16–19 |
| **Реализовано (unit / автоматика)** | **168+ карточек и релизы 1.4.0–1.5.4** | См. хронологию ниже; часть проверок на физическом устройстве помечена `NOT RUN` |

---

## 2. Реестр спецификаций архитектурных зон (`.sdd/specs/`)

Все спецификации разбиты по зонам ответственности с указанием версий, статусов готовности к кодингу и файлов:

| ID Спецификации | Зона | Документ / Ссылка | Описание и скоуп | Версия | Статус спеки | Статус внедрения |
|---|---|---|---|---|---|---|
| `SPEC-CONNECT-01` | `media-connect` | [.sdd/specs/media-connect/device_playback_connect_spec.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/media-connect/device_playback_connect_spec.md) | Lirix Connect: P2P сопряжение по QR, Handoff, Audio Cast | v1.0 | **APPROVED** | **IN_PROGRESS** |
| `SPEC-UI-MOBILE-2.0` | `media-ui` | [.sdd/specs/media-ui/mobile_screens_redesign_spec.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/media-ui/mobile_screens_redesign_spec.md) | Мобильный редизайн 2.0 (Арифметика 800dp, Фокус, TalkBack) | v2.0 | **APPROVED** | **IN_PROGRESS** (Пакет FIX-01..05) |
| `SPEC-ZONE-A` | `media-ingress` | [.sdd/specs/media-ingress/overview.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/media-ingress/overview.md) | Общая архитектура ингресса сессий и фильтрации | v1.0 | **FROZEN** | **DONE** |
| `SPEC-ZONE-B` | `media-core` | [.sdd/specs/media-core/overview.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/media-core/overview.md) | Ядро плеера, Room v6, сессии и треки | v1.0 | **FROZEN** | **DONE** |
| `SPEC-ZONE-C` | `lyrics-engine` | [.sdd/specs/lyrics-engine/overview.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/lyrics-engine/overview.md) | Каскад источников текста, LRCLIB и AmDm парсер | v1.0 | **FROZEN** | **DONE** |
| `SPEC-ZONE-D` | `wrapped-analytics` | [.sdd/specs/wrapped-analytics/overview.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/wrapped-analytics/overview.md) | Движок аналитики Wrapped, геймификация и ачивки | v1.0 | **FROZEN** | **DONE** |
| `SPEC-ZONE-E` | `media-ui` | [.sdd/specs/media-ui/overview.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/media-ui/overview.md) | 4 AMOLED таба, NowPlayingScreen v1 | v1.0 | **FROZEN** | **DONE** |
| `SPEC-TG-01` | `media-ingress` | [.sdd/specs/media-ingress/telegram_pause_fix.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/media-ingress/telegram_pause_fix.md) | Подавление дублирующих сессий Telegram | v1.0 | **FROZEN** | **DONE** |
| `SPEC-BUG-09A` | `media-ingress` | [.sdd/specs/media-ingress/seek_controller_resolution.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/media-ingress/seek_controller_resolution.md) | Резолвинг MediaController с ACTION_SEEK_TO | v1.0 | **FROZEN** | **DONE** |
| `SPEC-BUG-09B` | `media-core` | [.sdd/specs/media-core/pause_session_lifecycle.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/media-core/pause_session_lifecycle.md) | Жизненный цикл сессий при PAUSED, защита playCount | v1.0 | **FROZEN** | **DONE** |
| `SPEC-ING-03` | `media-ingress` | [.sdd/specs/media-ingress/target_session_arbitration.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/media-ingress/target_session_arbitration.md) | Арбитраж сессий и защита активного плеера | v1.0 | **FROZEN** | **DONE** |
| `SPEC-BUG-11` | `media-ingress` | [.sdd/specs/media-ingress/skip_and_lifecycle_cleanup.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/media-ingress/skip_and_lifecycle_cleanup.md) | Skip-контроллеры и очистка завершенных сессий | v1.0 | **FROZEN** | **DONE** |
| `SPEC-MYCHORDS-01` | `lyrics-engine` | [.sdd/specs/lyrics-engine/mychords_parser_spec.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/lyrics-engine/mychords_parser_spec.md) | Резервный парсер аккордов MyChords.net | v1.0 | **FROZEN** | **DONE** |
| `SPEC-TEACH-03` | `lyrics-engine` | [.sdd/specs/lyrics-engine/teach_mode_inspector_fix.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/lyrics-engine/teach_mode_inspector_fix.md) | Touch Inspector и проброс трека в TeachMode | v1.0 | **FROZEN** | **DONE** |
| `SPEC-TEACH-05` | `lyrics-engine` | [.sdd/specs/lyrics-engine/teach_inspector_v2_spec.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/lyrics-engine/teach_inspector_v2_spec.md) | Touch Inspector v2 (scroll guard, debounce, strip) | v1.0 | **FROZEN** | **DONE** |
| `SPEC-TEACH-06` | `lyrics-engine` | [.sdd/specs/lyrics-engine/teach_mode_v2_spec.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/lyrics-engine/teach_mode_v2_spec.md) | TeachMode 2.0 (Two-Tier Ingestion & Jsoup DOM Engine) | v2.0 | **APPROVED** | **IN_PROGRESS** |
| `SPEC-CORE-SEC-01` | `media-core` | [.sdd/specs/media-core/core_security_and_stability_spec.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/media-core/core_security_and_stability_spec.md) | Устранение уязвимостей FileProvider, Network, Singleton | v1.0 | **FROZEN** | **DONE** |
| `SPEC-CORE-BL-01` | `media-core` | [.sdd/specs/media-core/blacklist_storage_spec.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/media-core/blacklist_storage_spec.md) | Хранилище Blacklist, Room v11, авто-purge | v1.0 | **FROZEN** | **DONE** |
| `SPEC-THEME-01` | `media-ui` | [.sdd/specs/media-ui/theme_palette_system_spec.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/media-ui/theme_palette_system_spec.md) | Система 4 тем и динамическая палитра LirixThemeTokens | v1.0 | **FROZEN** | **DONE** |
| `SPEC-UI-06` | `media-ui` | [.sdd/specs/media-ui/overflow_and_capsule.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/media-ui/overflow_and_capsule.md) | Меню ⋮ и плавающая капсула навигации | v1.0 | **FROZEN** | **DONE** |
| `SPEC-GST-01` | `media-ui` | [.sdd/specs/media-ui/gestures_spec.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/media-ui/gestures_spec.md) | Жесты управления, виниловый свайп, HorizontalPager | v1.0 | **FROZEN** | **DONE** |
| `SPEC-TURNTABLE-01`| `media-ui` | [.sdd/specs/media-ui/analog_turntable.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/media-ui/analog_turntable.md) | Аналоговый винил и тонарм | v1.0 | **FROZEN** | **DONE** |
| `SPEC-TAPSYNC-01` | `media-ui` | [.sdd/specs/media-ui/lrc_tap_sync_studio.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/media-ui/lrc_tap_sync_studio.md) | Tap-to-Sync студия разметки караоке | v1.0 | **FROZEN** | **DONE** |
| `SPEC-UI-BL-01` | `media-ui` | [.sdd/specs/media-ui/blacklist_settings_spec.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/media-ui/blacklist_settings_spec.md) | UI конструктора правил BlacklistSettingsScreen | v1.0 | **FROZEN** | **DONE** |
| `SPEC-DESIGN-RESEARCH-01` | `media-ui` | [.sdd/specs/media-ui/design_research_aimp_yandex.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/media-ui/design_research_aimp_yandex.md) | Исследование и эталоны AIMP vs Яндекс Музыка | v1.0 | **FROZEN** | **DONE** |
| `SPEC-ANIM-POSTER-01` | `media-ui` | [.sdd/specs/media-ui/animated_poster_v1.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/media-ui/animated_poster_v1.md) | Анимированные MP4 постеры: Vinyl Spin, Counter Roll, Pulse Bars | v1.0 | **FROZEN** | **DONE** |
| `SPEC-ROMAN-01` | `lyrics-engine` | [.sdd/specs/lyrics-engine/lyrics_romanization_v1.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/lyrics-engine/lyrics_romanization_v1.md) | Романизация японских и китайских текстов (Hepburn Romaji / Pinyin) | v1.0 | **FROZEN** | **DONE** |
| `SPEC-I18N-01` | `media-ui` | [.sdd/specs/media-ui/i18n_localization_v1.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/media-ui/i18n_localization_v1.md) | Мультиязычная локализация интерфейса (English / Russian) | v1.0 | **FROZEN** | **DONE** |
| `SPEC-LRC-HUB-01` | `lyrics-engine` | [.sdd/specs/lyrics-engine/lrc_hub_v1.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/lyrics-engine/lrc_hub_v1.md) | Хаб LRC сообщества: Cloudflare Worker + D1, общий клиент, публикация из Студии, лайки/жалобы | v1.0 | **APPROVED** | **IMPLEMENTED / DEPLOYED / AUTOMATED PASS** (деплой `workers.dev` PASS) |
| `SPEC-TEACH-TRANS-01` | `lyrics-engine` | [.sdd/specs/lyrics-engine/teach_translation_v1.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/lyrics-engine/teach_translation_v1.md) | ROADMAP A1: Перевод в Teach Mode (`song_translations`, выбор языка, предпросмотр, правила `TRANSLATION`) | v1.0 | **APPROVED** | **IMPLEMENTED / AUTOMATED PASS** (устройство `NOT RUN`) |
| `SPEC-TEACH-H2-01` | `lyrics-engine` | [.sdd/specs/lyrics-engine/teach_auto_generator_h2_v1.md](file:///c:/Users/DaniilTuT/Documents/antigravity/quick-nobel/.sdd/specs/lyrics-engine/teach_auto_generator_h2_v1.md) | ROADMAP Н2 (срезы 1–2): Чистый Jsoup-автодетектор блока + кнопка «Подобрать автоматически» и `EditorialSheet`-предпросмотр в Teach Mode | v1.0 | **APPROVED** | **IMPLEMENTED / AUTOMATED PASS** (устройство `NOT RUN`) |


---

## 3. Активные рабочие стримы (В работе и готовы к взятию)

### Стрим C: Animated Share Posters (Спецификация SPEC-ANIM-POSTER-01)
*MP4 постеры с кинетической типографикой: вращающийся винил, одометр счётчиков, растущие столбики пульса.*

| ID Задачи | Название и функция | Файл реализации | Исполнитель | Статус | DoR / Критерии готовности |
|---|---|---|---|---|---|
| TASK-ANIM-001 | ThemeAnimationPalette + AnimationSpec + springBounce | app/.../share/animation/ThemeAnimationPalette.kt | UI Engineer | **DONE** ✅ | Gate 7/8 PASS, unit-тесты зеленые |
| TASK-ANIM-002 | Mp4FrameEncoder (MediaCodec H.264 + MediaMuxer) | app/.../share/animation/Mp4FrameEncoder.kt | Video Engineer | **DONE** ✅ | Gate 7/8 PASS, unit-тесты зеленые |
| TASK-ANIM-003 | AnimatedPosterPipeline (orchestrator: frames → encode → file) | app/.../share/animation/AnimatedPosterPipeline.kt | Core Engineer | **DONE** ✅ | Dispatchers.Default, progress reporting, cancellation |
| TASK-ANIM-004 | VinylSpinAnimator — вращение обложки + typewriter текста | app/.../share/animation/VinylSpinAnimator.kt | UI Engineer | **DONE** ✅ | Loopable 360°, typewriter text, audio glow (5/5 PASS) |
| TASK-ANIM-005 | CounterRollAnimator — одометр минут/треков/артистов | app/.../share/animation/CounterRollAnimator.kt | UI Engineer | **DONE** ✅ | Multi-speed vertical digit roll, top-3 cascade |
| TASK-ANIM-006 | PulseBarAnimator — столбики пульса суток с spring bounce | app/.../share/animation/PulseBarAnimator.kt | UI Engineer | **DONE** ✅ | Staggered 4-bar spring bounce, gradient fill |
| TASK-ANIM-007 | ShareFormatDialog integration — toggle Статика/Анимация, preview | app/.../ui/components/ShareFormatDialog.kt | Android UI Coder | **DONE** ✅ | Live preview, progress bar, SAF/video share (42/42 PASS) |

### Стрим D: Lyrics Romanization (Спецификация SPEC-ROMAN-01)
*Романизация японских (Хирагана/Катакана/Кандзи → Hepburn Romaji) и китайских (Ханьцзы → Pinyin) текстов песен.*

| ID Задачи | Название и функция | Файл реализации | Исполнитель | Статус | DoR / Критерии готовности |
|---|---|---|---|---|---|
| TASK-ROMAN-001 | Data models and Romanizer contracts | shared/.../lyrics/romanization/RomanizationModels.kt | Lyrics Engineer | **DONE** ✅ | RomanizationLanguage, RomanizationDisplayMode, RomanizedLyricLine |
| TASK-ROMAN-002 | Japanese Kana → Hepburn Romaji engine | shared/.../lyrics/romanization/JapaneseRomajiEngine.kt | Lyrics Engineer | **DONE** ✅ | Hepburn pure Kotlin, sokuon, yoon, J-Pop kanji, 13/13 tests PASS |
| TASK-ROMAN-003 | Chinese Hanzi → Pinyin engine | shared/.../lyrics/romanization/ChinesePinyinEngine.kt | Lyrics Engineer | **DONE** ✅ | CJK Hanzi, tone marks/toneless, segmentation, 8/8 tests PASS |
| TASK-ROMAN-004 | RomanizationCoordinator with cache & auto-detect | shared/.../lyrics/romanization/RomanizationCoordinator.kt | Core Engineer | **DONE** ✅ | Auto-detect JA/ZH, LRU cache, LrcSyncEngine integration, 8/8 tests PASS |
| TASK-ROMAN-005 | Romanized lyrics UI display (Ruby layer in Compose) | app/.../ui/components/RomanizedKaraokeLine.kt | Android UI Coder | **DONE** ✅ | Reading above / toggle mode in NowPlayingScreen (235/235 PASS) |

### Стрим E: Multi-Language Localization (Спецификация SPEC-I18N-01)
*Мультиязычная локализация интерфейса (English по умолчанию + Russian) с поддержкой Per-App Language Preferences.*

| ID Задачи | Название и функция | Файл реализации | Исполнитель | Статус | DoR / Критерии готовности |
|---|---|---|---|---|---|
| TASK-I18N-001 | Locales config (locales_config.xml) & core dictionary | res/xml/locales_config.xml, values/strings.xml | i18n Engineer | **DONE** ✅ | Per-App Language Preferences, 100% RU/EN keys (246 keys) |
| TASK-I18N-002 | Player, transport and tab navigation localization | app/.../NowPlayingScreen.kt, NavigationCapsule.kt | Android UI Coder | **DONE** ✅ | Tabs, player states, overflow menu items |
| TASK-I18N-003 | Library, history and blacklist localization | app/.../LibraryScreen.kt, BlacklistSettingsScreen.kt | Android UI Coder | **DONE** ✅ | Filters, track actions, blacklist dialogs |
| TASK-I18N-004 | Wrapped, share posters and dialogs localization | app/.../WrappedScreen.kt, ShareFormatDialog.kt | Android UI Coder | **DONE** ✅ | Wrapped periods, metrics, achievement badges |
| TASK-I18N-005 | Desktop & Shared strings parity layer | shared/.../ui/i18n/LirixStrings.kt | Desktop Coder | **DONE** ✅ | Cross-platform string accessors in :shared (182/182 PASS) |
| TASK-I18N-006 | LanguageSelectionDialog + LanguageManager (in-app language picker) | app/.../LanguageSelectionDialog.kt | i18n Engineer | **DONE** ✅ | Runtime locale switch, overflow menu item, tests PASS |

### Стрим A: Lirix Connect (Спецификация `SPEC-CONNECT-01`)
*Архитектурный фундамент: P2P Iroh QUIC, Ed25519 Pinning, CBOR протокол, Handoff & Audio Cast.*

| ID Задачи | Название и функция | Файл реализации | Исполнитель | Статус | DoR / Критерии готовности |
|---|---|---|---|---|---|
| `TASK-CON-SEC-01` | Политика сопряжения: TTL 120с, HMAC-proof, TrustStore, «Забыть» | `shared/.../connect/security/*` | Core Engineer | **`DONE`** ✅ | Gate 7/8 PASS, unit-тесты зеленые |
| `TASK-CON-CORE-02` | Iroh-транспорт, ALPN `lirix/connect/1`, кодек PairingPayload, discovery | `shared/.../connect/transport/*` | Core Engineer | **`DONE`** ✅ | Gate 7/8 PASS, unit-тесты зеленые |
| `TASK-CON-PROTO-03` | CBOR-сериализация LirixConnectMsg, ConnectSessionManager, epoch/роли | `shared/.../connect/proto/*` | Core Engineer | **`DONE`** ✅ | Gate 7/8 PASS, unit-тесты зеленые |
| `TASK-CON-TIME-04` | Синхронизация часов (NTP Ping/Pong) и интерполяция позиции (±100мс) | `shared/.../connect/time/*` | Core Engineer | **`DONE`** ✅ | Gate 7/8 PASS, unit-тесты зеленые |
| `TASK-CON-REG-05` | Реестр устройств, присутствие (DeviceHeartbeat, last-seen), Android FG Service | `shared/..., app/...` | Core Engineer | **`DONE`** ✅ | Gate 7/8 PASS, unit-тесты 7/7 зеленые |
| `TASK-CON-HANDOFF-06` | Логика Handoff: TrackRef, очередь, караоке, кроссфейд 300мс, fallback на Cast | `shared/..., desktop/..., app/...` | Core Engineer | **`DONE`** ✅ | Gate 7/8 PASS, unit-тесты 6/6 зеленые |
| `TASK-CON-UI-07` | BottomSheet «Воспроизвести на устройстве» (Android): CameraX, громкость, a11y | `app/.../ui/connect/*` | Android UI Coder | **`DONE`** ✅ | Gate 7/8 PASS, unit-тесты 4/4 зеленые |
| `TASK-CON-UI-08` | Popover и QR-генератор (Desktop): TTL-таймер 120с, подтверждение, переименование | `desktop/.../ui/*` | Desktop UI Coder | **`DONE`** ✅ | Gate 5/5 PASS, компиляция :desktop:compileKotlin OK |
| `TASK-CON-CAST-09` | Cast-приёмник: адаптивный джиттер-буфер 40-80мс, PLC/FEC, отчёт CastStatus | `shared/.../connect/cast/*` | Audio Engineer | **`DONE`** ✅ | Gate 7/8 PASS, unit-тесты 9/9 зеленые |
| `TASK-CON-CAST-10` | Cast-источник Windows: WASAPI Loopback → Opus 192k → QUIC датаграммы | `desktop/.../cast/*` | Audio Engineer | **`DONE`** ✅ | Gate 3/3 PASS, unit-тесты :desktop:test зеленые |
| `TASK-CON-CAST-11` | Cast-источник Android: AudioPlaybackCapture, MediaProjection, FG service | `app/.../connect/cast/*` | Audio Engineer | **`DONE`** ✅ | Gate 7/8 PASS, unit-тесты зеленые |
| `TASK-CON-WIN-12` | Windows: запрос брандмауэра и настройка UDP-правила | `desktop/.../system/*` | Windows Engineer | **`DONE`** ✅ | Gate 3/3 PASS, unit-тесты :desktop:test зеленые |
| `TASK-CON-QA-13` | Автоматизированный тест-стенд CI: потери, джиттер, NAT/relay, смена сети, NFR | `shared/.../connect/qa/*` | QA Engineer | **`DONE`** ✅ | Gate 7/8 PASS, unit-тесты 5/5 NFR зеленые |
| `TASK-CON-FIX-14` | CameraX TextureView (`COMPATIBLE`) + ZXing Y-plane stride fix | `app/.../ui/connect/QrScannerView.kt` | Android UI Coder | **`DONE`** ✅ | Gate 7/8 PASS: видоискатель отображает видеопоток, QR распознан |
| `TASK-CON-FIX-15` | Запрос разрешения RECORD_AUDIO + привязка MediaProjection к Audio Cast | `app/.../DeviceConnectBottomSheet.kt, AudioCastForegroundService.kt` | Audio Engineer | **`DONE`** ✅ | Gate 7/8 PASS: runtime permission + сквозная передача projection |
| `TASK-CON-FIX-16` | Активация DesktopConnectServer на порту 4433 и запуск Desktop | `desktop/.../Main.kt, DesktopConnectServer.kt` | Desktop Engineer | **`DONE`** ✅ | Gate 7/8 PASS: порт 4433 LISTEN, JavaSound SourceDataLine готов |

---

### Стрим B: Устранение замечаний мобильного интерфейса (`SPEC-UI-MOBILE-2.0`)
*Устранение отклонений по ревью коллажа экранов 01–11: честность данных, заметки, аккорды, TapSync, полировка.*

| ID Задачи | Название и функция | Файл реализации | Исполнитель | Статус | DoR / Критерии готовности |
|---|---|---|---|---|---|
| `TASK-UI-MOB-FIX-01` | Данные и честность: фильтрация Unknown Artist, время суток, имена приложений в Blacklist | `app/analytics/*, app/ui/*` | Android UI Coder | **`DONE`** ✅ | Gate 7/8 PASS, unit-тесты зеленые |
| `TASK-UI-MOB-FIX-02` | Контекстная строка сдвига/шрифта и эргономика заметок с клавиатурой (`imePadding`) | `app/.../NowPlayingScreen.kt` | Android UI Coder | **`DONE`** ✅ | Gate 7/8 PASS, unit-тесты зеленые |
| `TASK-UI-MOB-FIX-03` | Слоговое позиционирование аккордов, акцентный слой, тональность Bm и кнопки 48dp | `shared/..., app/...` | Android UI Coder | **`DONE`** ✅ | Gate 7/8 PASS, unit-тесты зеленые |
| `TASK-UI-MOB-FIX-04` | Экран Tap-to-Sync: единый AccentFallback, отказ от неона/градиента, sentence case, insets | `app/.../LrcTapSyncStudioDialog.kt` | Android UI Coder | **`DONE`** ✅ | Gate 7/8 PASS, unit-тесты зеленые |
| `TASK-UI-MOB-FIX-05` | Полировка UI: очистка капса, векторные иконки без эмодзи, отступ дока, контраст | `app/..., assets/...` | Android UI Coder | **`DONE`** ✅ | Gate 7/8 PASS, ADR-037 зафиксирован |
| `TASK-BUG-FLT-04` | Сквозное восстановление FloatingLyricsOverlay (UI привязка, SYSTEM_ALERT_WINDOW диалог, Compose WindowManager fix) | `app/.../ui/*, app/.../service/*` | Android UI Coder | **`DONE`** ✅ | Gate 7/8 PASS, unit-тесты зеленые |
| `TASK-UI-TAPSYNC-REDESIGN` | Полный редизайн Tap-to-Sync Studio: Literata + Golos Text, Insets 16dp, No-Slop Deck | `app/.../LrcTapSyncStudioDialog.kt` | Android UI Coder | **`DONE`** ✅ | Gate 7 PASS: Literata + Golos tnum, insets 16dp, assembleDebug OK |
| `TASK-TEACH-LINEBREAKS-01` | Восстановление переносов строк и двустороннее отлипание аккордов в ядре | `shared/.../LrcSyncEngine.kt` | Core Engineer | **`DONE`** ✅ | Gate 7/8 PASS, 160 unit-тестов зеленые |
| `TASK-UI-TAPSYNC-INSETS-02` | Защита кнопок от перекрытия жестовой навигацией (safeBottomPadding >= 28dp) | `app/.../LrcTapSyncStudioDialog.kt` | Android UI Coder | **`DONE`** ✅ | Gate 7/8 PASS: кнопки полностью видны над баром |
| `TASK-UI-EDIT-LYRICS-01` | Компонент ручного редактирования текста песни (EditLyricsDialog) и интеграция | `app/.../ui/*, app/.../components/*` | Android UI Coder | **`DONE`** ✅ | Gate 7/8 PASS: тулбар помощников, синхронизация с Room |
| `TASK-UI-LYRICS-SEARCH-LIFECYCLE-01` | Индикация поиска текста «Ищем текст песни...» и сброс stale-кэша | `app/.../NowPlayingScreen.kt, EmptyPlayerStateView.kt` | Android UI Coder | **`DONE`** ✅ | Gate 7/8 PASS: stale cache исключен, поиск визуализирован |
| `TASK-UI-LIB-THEME-FIX-01` | Динамическая палитра тем в Медиатеке (устранение хардкода Graphite AccentFallback) | `app/.../LibraryScreen.kt, TrackActionBottomSheet.kt` | Android UI Coder | **`DONE`** ✅ | Gate 7/8 PASS: темы динамически связаны, скриншот подтвержден |



---

## 4. Реестр завершённых задач (Реализовано и принято, Gate 8 PASS)

| ID | Функция | Файл | Зона | Исполнитель | Статус |
|---|---|---|---|---|---|
| `TASK-REL-MOB-E2E` | Сборка и установка APK по ADB на физическое устройство (`creek_p_global`) | `app/.../outputs/apk/debug/app-debug.apk` | release | Release Coder | **`DONE`** ✅ |
| `TASK-REL-DSK-PKG` | Сборка автономных Windows дистрибутивов (Lirix-1.2.1.exe, Lirix-1.2.1.msi) | `desktop/.../binaries/main/exe/*` | release | Windows Engineer | **`DONE`** ✅ |
| `TASK-CON-UI-07` | BottomSheet «Воспроизвести на устройстве» (Android): CameraX/ZXing, громкость, a11y | `app/.../ui/connect/*` | media-connect | Android UI Coder | **`DONE`** |
| `TASK-UI-MOB-FIX-01..05` | Полный пакет фиксов мобильного редизайна (честность, сдвиг, аккорды, TapSync, полировка) | `app/..., shared/...` | media-ui | Android UI Coder | **`DONE`** |
| `TASK-BUG-DSK-CHORDS-01` | Устойчивый поиск аккордов в Desktop (изоляция таблицы AmDm, fallback по title) | `desktop/.../DesktopLyricsService.kt` | lyrics-engine | Desktop UI Coder | **`DONE`** |
| `TASK-UI-PROMPTER-FIX-01` | Устранение дефектов рендера Teleprompter Deck (шрифты, иконки, верстка, idle, DWM) | `desktop/...` | media-ui | Desktop UI Coder | **`DONE`** |
| `TASK-UI-MOB-01` | Внедрение палитр Graphite/Paper и шрифтов Literata/Golos на Android | `app/.../theme/*` | media-ui | Android UI Coder | **`DONE`** |
| `TASK-UI-MOB-02` | Автономный NowPlayingScreen (360x800, скрытый док, режим Фокус по Double-Tap 72%) | `app/.../NowPlayingScreen.kt` | media-ui | Android UI Coder | **`DONE`** |
| `TASK-UI-MOB-03` | Ландшафтный режим NowPlayingScreen (800x360, пульт 280dp + суфлёр 520dp, до 42sp) | `app/.../NowPlayingScreen.kt` | media-ui | Android UI Coder | **`DONE`** |
| `TASK-UI-MOB-04` | Редизайн LibraryScreen (поиск, чип-фильтры, карточки 64dp, Undo Snackbar) | `app/.../LibraryScreen.kt` | media-ui | Android UI Coder | **`DONE`** |
| `TASK-UI-MOB-05` | Редизайн WrappedScreen (книжное эссе Literata, честные факты, монохромный шеринг) | `app/.../WrappedScreen.kt` | media-ui | Android UI Coder | **`DONE`** |
| `TASK-UI-MOB-06` | Разгрузка TeachModeScreen, человеческие имена Blacklist, Tap-to-Sync лаг -200мс | `app/.../ui/*` | media-ui | Android UI Coder | **`DONE`** |
| `TASK-AUD-WASAPI-01` | Честный пик-метр через WASAPI Loopback (IAudioMeterInformation, dBFS -60..0) | `native/lirix-media-bridge/WasapiLoopbackMeter.cs` | win-ingress | Windows Engineer | **`DONE`** |
| `TASK-UI-PROMPTER-01` | Палитры Graphite & Chalk и Paper & Ink с динамическим Contrast Clamp акцента | `shared/.../LirixThemeTokens.kt` | media-ui | UI Coder | **`DONE`** |
| `TASK-UI-PROMPTER-02` | Типографика: Literata Medium (стихи) + Golos Text (интерфейс, табличные tnum) | `shared/.../LirixTypography.kt` | media-ui | UI Coder | **`DONE`** |
| `TASK-UI-PROMPTER-03` | Суфлёрская раскладка: колонка 640dp, левое выравнивание, 3dp маркер, 44dp слот seekTo | `desktop/.../DesktopTeleprompterView.kt` | media-ui | UI Coder | **`DONE`** |
| `TASK-UI-PROMPTER-04` | Панель транспорта с регулятором смещения задержки текста GSMTC (±0.1 с) | `desktop/.../DesktopTransportBar.kt` | media-ui | UI Coder | **`DONE`** |
| `TASK-UI-PROMPTER-05` | Сборка Teleprompter Deck (Studio 1040x680, Mini 380x110, HUD) и дистрибуция | `desktop/.../DesktopDeckScreen.kt` | media-ui | UI Coder | **`DONE`** |
| `TASK-UI-CHORDS-TOOLBAR-COMPACT-01` | Ультра-компактный тулбар аккордов и максимизация суфлёра (>85% экрана) | `shared/ui/player/ChordsTabContent.kt` | media-ui | UI Developer | **`IN_PROGRESS`** |
| `TASK-UI-EDIT-LYRICS-01` | Полноэкранный редактор текста песни EditLyricsDialog с помощниками | `app/ui/components/EditLyricsDialog.kt` | media-ui | UI Developer | **`DONE`** |
| `TASK-UI-TAPSYNC-INSETS-02` | Фикс безопасных отступов кнопок в Tap-to-Sync Studio над жестовой полосой | `app/ui/components/LrcTapSyncStudioDialog.kt` | media-ui | UI Developer | **`DONE`** |
| `TASK-TEACH-LINEBREAKS-01` | Интеллектуальное разбиение строк и отвязка аккордов в LrcSyncEngine | `shared/feature/lyrics/LrcSyncEngine.kt` | lyrics-engine | Core Engineer | **`DONE`** |
| `TASK-UI-TAPSYNC-REDESIGN` | Редизайн TapSync Studio в стиле Lirix 2.0 (Literata, Golos, эргономика тапа) | `app/ui/components/LrcTapSyncStudioDialog.kt` | media-ui | UI Developer | **`DONE`** |
| `TASK-UI-DSK-01..07` | Пакет задач Desktop Deck 2.0 (TopBar, VU-метр, AIMP Compact Widget, дистрибутив EXE) | `desktop/...` | media-ui | UI / Build Coder | **`DONE`** |
| `TASK-KMP-01..13` | Полная KMP-миграция :shared, :desktop, Room KMP 2.7.1, C# Native AOT мост GSMTC | `shared/..., desktop/..., native/...` | kmp-core | KMP Engineers | **`DONE`** |
| `TASK-BLK-01..09` | Полный цикл Черного Списка: Room v11 MIGRATION_10_11, каскадный Purge, UI конструктор | `app/storage/*, app/feature/*, app/ui/*`| media-core/ui | Storage/UI Coders | **`DONE`** |
| `TASK-THEME-01..05` | Система 4 тем (Spotify, Yandex, Obsidian, Pastel), LirixThemeTokens, Dialog, Vinyl | `shared/..., app/...` | media-ui | UI Coder | **`DONE`** |
| `TASK-CORE-01` | Устранение критических уязвимостей аудита (FileProvider, Network, Singleton) | `app/...` | media-core | Core Engineer | **`DONE`** |
| `TASK-GST-01-A..C` | Система жестов: свайпы винила (Next/Prev), дабл-тап (Play/Pause), HorizontalPager | `app/...` | media-ui | UI Coder | **`DONE`** |
| `TASK-BUG-09A..B` | Корректный seekTo контроллер и защита playCount при паузе | `app/...` | media-ingress | Ingress Coder | **`DONE`** |
| `TASK-ING-03..04` | Арбитраж сессий, подавление зомби-сессий, skip-контроллеры | `app/...` | media-ingress | Ingress Coder | **`DONE`** |
| `TASK-TEACH-01..05`| TeachMode Touch Inspector v2 (scroll guard, debounce, составные селекторы, strip) | `assets/teach_inspector.js, app/ui/*` | lyrics-engine | Coder | **`DONE`** |
| `TASK-MYCHORDS-01` | Парсер MyChords.net, интеграция в каскад и гибридный поиск аккордов | `shared/..., app/...` | lyrics-engine | Coder | **`DONE`** |
| `TASK-FLT-01..03` | Плавающий системный виджет FloatingLyricsOverlayView на SYSTEM_ALERT_WINDOW | `service/FloatingLyricsService.kt` | media-ui | Coder | **`DONE`** |
| `TASK-LRC-01` | Движок синхронизации караоке LrcSyncEngine с валидацией таймкодов | `shared/.../LrcSyncEngine.kt` | lyrics-engine | Coder | **`DONE`** |
| `TASK-TG-01` | Скоринг MediaController и детерминированная пауза Telegram | `app/.../MediaSessionCollector.kt` | media-ingress | Coder | **`DONE`** |
| `TASK-WRP-01..02` | WrappedStatsEngine, GamificationEngine, 26 ачивок, Room v8 MIGRATION_7_8 | `app/analytics/*, app/storage/*` | wrapped-analytics | Coder | **`DONE`** |
| `TASK-SHR-01..03` | Генерация карточек шеринга Stories 9:16 и квадратных постеров NowPlaying | `app/feature/share/*` | media-ui | Coder | **`DONE`** |
| `TASK-UI-CHORDS-SMART-WRAP-01` | Умный перенос строк и синхронное разбиение слоговых пар аккордов | `shared/.../ChordsTabContent.kt` | media-ui | UI Coder | **`IN_PROGRESS`** |
| `TASK-UI-LYRICS-SEARCH-LIFECYCLE-01` | Жизненный цикл поиска текстов, мгновенный сброс stale-состояния, индикатор поиска | `app/ui/NowPlayingScreen.kt, app/ui/components/EmptyPlayerStateView.kt` | media-ui | UI Coder | **`DONE`** |
| `TASK-BUG-CHORD-EXTRACT-01` | Фикс усечения знака диеза `#` и ложного артикля `A` | `shared/.../GuitarChordDictionary.kt` | lyrics-engine | Coder | **`DONE`** |
| `TASK-UI-CHORDS-TOOLBAR-COMPACT-01` | Ультра-компактный тулбар аккордов и максимизация суфлёра | `shared/.../ChordsTabContent.kt` | media-ui | UI Coder | **`DONE`** |
| `TASK-UI-EDIT-LYRICS-01` | Полноэкранный редактор текста песен и умные ассистенты (разбивка на строки, удаление аккордов) | `app/ui/components/EditLyricsDialog.kt, NowPlayingScreen.kt` | media-ui | UI Coder | **`DONE`** |
| `TASK-TEACH-LINEBREAKS-01` | Сохранение переносов строк `<br>`/`<p>` в TeachMode Touch Inspector и безопасный отступ снизу | `assets/teach_inspector.js, app/ui/*` | lyrics-engine | Coder | **`DONE`** |
| `TASK-UI-TAPSYNC-INSETS-02` | Исправление системных инсетов и поднятие кнопок TapSync над жестовой полоской | `app/ui/components/LrcTapSyncStudioDialog.kt` | media-ui | UI Coder | **`DONE`** |
| `TASK-UI-TAPSYNC-REDESIGN` | Редизайн TapSync Studio (устранение неона/градиентов, строгие дизайн-токены) | `app/ui/components/LrcTapSyncStudioDialog.kt` | media-ui | UI Coder | **`DONE`** |
| `ARCH-001` | Базовый архитектурный план пивота в Music & Lyrics Hub | `.sdd/architecture.md` | Arch | Архитектор | **`DONE`** |

## Connect PCM repair — 2026-10-16 (новый проверяемый пакет)

Пользователь подтвердил отсутствие звука. Аудит: `.sdd/reports/CONNECT_DIALECTIC_SYNTHESIS.md`. Спецификация: `.sdd/specs/media-connect/lan_pcm_audio_repair_v1.md` v1.0 APPROVED, ADR-047. Старые DONE не доказывают исправность runtime аудио.

| ID | Область | Зависит от | Исполнитель | Статус |
|---|---|---|---|---|
| CON-PCM-QA | Regression tests до реализации | — | Antigravity: Android Cast Audio Source Implementation | IN_PROGRESS |
| CON-PCM-000 | enum CastCodec.PCM_S16LE | QA | Antigravity | TODO |
| CON-PCM-001 | packetizePcm16Stereo | QA | Antigravity | TODO |
| CON-PCM-002 | Android startCast | 000,001 | Antigravity | TODO |
| CON-PCM-003 | Android stopCast | 002 | Antigravity | TODO |
| CON-PCM-004 | Desktop openAudioLine | 000,QA | Antigravity | TODO |
| CON-PCM-005 | Desktop handleMessage | 004 | Antigravity | TODO |
| CON-PCM-006 | Desktop writePcm | 005 | Antigravity | TODO |
| CON-PCM-007 | Desktop startUdpAudioListener | 006 | Antigravity | TODO |
| CON-PCM-REVIEW | Независимая проверка спецификации и diff | 003,007 | Independent reviewer | TODO |
| CON-PCM-SMOKE | Слышимый Android→Windows,stop/restart | REVIEW | Runtime QA + пользователь | TODO |

Отчет исполнителя: `.sdd/reports/CONNECT_PCM_EXECUTION.md`. Gate8 до слышимого звука не пройден. При ошибках отчет BLOCKED/FAIL; без устройства NOT_RUN. Codex продуктовый код не пишет.

## Дополнительные требования сессии
- WRAPPED-POSTER-AUDIT: анализ завершен, .sdd/reports/WRAPPED_POSTER_THEME_AUDIT.md; направление .sdd/specs/media-ui/wrapped_poster_theme_v2_proposal.md DRAFT, реализация не запущена.
- SESSION-COMMITS: пользователь требует clean git status в конце; PENDING.
- SESSION-RELEASE: GitHub Release в конце, .sdd/intake/SESSION_RELEASE_REQUIREMENTS.md; PENDING build/review/штатная авторизация.


## Device smoke — 2026-10-16 23:00
- Android 1.4.0/code17 installed preserving data; actual themed Wrapped export verified on phone.
- Fresh Desktop createDistributable PASS with --no-configuration-cache; running local app, TCP+UDP4433 bound.
- User reports green connection without sound. CR-CON-PCM-03 replaces simulated handoff click with real capture permission flow; physical smoke OPEN.
- Android full unit suite PASS after dispatching test Main via coroutine test scheduler. Desktop full suite has one scheduling-sensitive reverse-cast test; PCM receiver 9 tests PASS. Release HELD for device verification, no tag/push/publication.

- Device smoke PASS: user confirmed audible Android→Windows audio, sustained one minute and stop/start. CR-CON-PCM-03 closes the simulated selection route. Release gate now awaits final packaging/tests.


## Desktop feature parity — 2026-10-17
- IN_PROGRESS: user requests all Android features on Windows. Baseline9ef5bba/v1.4.0; branch codex/desktop-feature-parity.
- Approved scope: .sdd/specs/media-ui/desktop_feature_parity.md. Codex implements directly per existing instruction.
- First dependency: persistent desktop library/session recording; then feature UI and shared-engine integrations.

## HUD drag regression — 2026-10-17

- User report: dragging the desktop overlay sends it outside the screen.
- Status: IN_PROGRESS. Coordinator assigned architecture/specification to `hud_drag_architect`; product fix and independent review follow the specification.
- Architecture/specification gate passed: `.sdd/specs/media-ui/hud_drag_fix.md` v1; implementation card `.sdd/tasks/HUD-DRAG-001.md` assigned to `hud_drag_coder`.
- Implementation and independent static review PASS; `:desktop:compileKotlin :desktop:test` PASS (42 tests, zero failures/errors/skips). Native gate NOT RUN after two capture timeouts. Separate local validation image: `desktop/build/hud-drag-fixed-20261017/Lirix/Lirix.exe`; no running app was terminated or overwritten. See `.sdd/reports/HUD_DRAG_VALIDATION.md`.
- Acceptance: ordinary and repeated dragging track the pointer without runaway movement; header buttons remain clickable; geometry survives hide/reopen; existing reset remains available. Check Windows scaling and secondary monitor origins when the runtime permits.
- User cannot currently perform manual checks. Do not make manual acceptance a prerequisite for implementation or automated regression checks.

## Desktop karaoke missing mode — 2026-10-17

- User clarified that Karaoke tab is absent; only Text is visible. Intake: `.sdd/intake/DESKTOP_KARAOKE_MISSING_MODE.md`.
- Architect: `karaoke_architect`; QA: `karaoke_qa`; implementation: `karaoke_coder`. Root coordinates according to supplied AGENTS.md.
- Specification direction and frozen helper API approved: `.sdd/specs/media-ui/desktop_karaoke_fix.md`. Architect completes exact one-function cards; QA establishes regressions before implementation, then hands build ownership to coder.
- Required behavior: explicit Karaoke/Text modes, honest untimed state with studio action, sampled playback clock, offset-correct seek and shared offset observation. Separate captured-scope hotkey fix addresses observed missing Main dispatcher.
- Status: IN_PROGRESS. Native acceptance remains separate from unit tests. Preserve HUD fix and published release tag.
- Implementation and independent review PASS. Final desktop 51 tests PASS; shared 173 existing tests PASS/up-to-date. Standard fresh distributable created and project jar hashes verified. Native acceptance NOT RUN (capture timeout); current running copies retain old UI. Evidence: `.sdd/reports/DESKTOP_KARAOKE_VALIDATION.md`. No release publication.
- User smoke PASS, 2026-10-17: «работает караоке». Core desktop karaoke accepted by user; detailed native edge cases and broader feature parity remain separate checks.

## Desktop readiness — 2026-10-18

- Audits complete (source-based): architecture, QA and UI/UX reports; consolidated `.sdd/reports/DESKTOP_READINESS_PLAN.md`.
- DSK-READY-001–005 implemented, 11 real service/Room regression tests; full desktop 62 + shared 173 PASS (shared UP-TO-DATE), independent source review no blockers. Native offline acceptance pending.
- Next bounded UI corrections: honest library filters/empty-selection states and six-theme selector; dirty notes must survive navigation before selection changes ship. Broader draft-close protection and merge workflow remain open.
- Isolated DB/cache audit launch succeeded via safe alternative; screenshots still timed out. No visual PASS or release readiness declared.
- DESK-UX-101–105 APPROVED/IN_PROGRESS: honest library states/filters/selection, ephemeral note drafts retained across navigation, exact six-theme selector. QA 8 pure view-state tests written; initial RED missing-API compile only. Product executor desktop_library_ux_coder.
- Static visual audit alternative APPROVED: actual Compose ImageComposeScene CPU previews with real composables/fixtures, no new dependency/Main/native integration startup. Native focus/hotkeys/HUD/audio remain separate. Preview executor offline_lyrics_reviewer (role changed from completed offline review).

- DESK-UX-101–105 and DESK-VIS-201–205: automated checks PASS, desktop 81/shared 173; 61 detached preview frames produced. Native acceptance remains open.

## Live desktop playback regressions — 2026-10-18
- IN_PROGRESS: user reports YouTube seeks successfully from a karaoke line while Lirix timer remains behind; artwork also remains from the previous track.
- Architect playback_sync_architect owns diagnosis, strict specification and delegated regression/fix/review. Preserve existing UI batch and published release.
- SYNC-WIN-001–007: implementation and independent source review PASS; 24 native regression/protocol tests PASS. Fresh NativeAOT bridge published separately; desktop/shared checks and packaging IN_PROGRESS. Live browser acceptance pending.
- SYNC-WIN-001–008: implementation/review/package PASS, 24 native + 81 desktop + 173 shared tests without failures (JVM final run UP-TO-DATE). Fresh NativeAOT bridge included through corrected resource staging; published/resource/packaged SHA256 match. See DESKTOP_PLAYBACK_SYNC_BUILD.md. Physical browser seek/artwork acceptance pending; no release publication.

## Draft safety — 2026-10-19
- IN_PROGRESS: direct implementation authorized; session-scoped drafts, guarded dialog/app exit and retryable saves. Spec desktop_draft_safety.md. No subagents.

- Priority update: user reminded about song translations. After the bounded draft-safety patch, the next feature is Russian translation import/preview/offline display from Amalgama, before database-merge UI. Design exists; translation implementation is not yet shipped.

- Draft safety IMPLEMENTED/AUTOMATED PASS: 87 desktop tests and 173 shared tests without failures, fresh distributable and packaged hash checks PASS. Session retention only; native dialog/tray checks pending. Next priority: translations.

## Russian translations — 2026-10-19
- IN_PROGRESS: shared Amalgama explicit URL import, preview/confirm, additive Room v12 migration on both platforms, offline Original/Russian/Together UI. Direct implementation by root; original proposal narrowed by song_translations_ru_implementation.md. No automatic search or karaoke subtitle mapping in v1.

- Russian translations v1 IMPLEMENTED/AUTOMATED PASS: desktop 95 passed +1 unrelated opt-in skip, shared173, Android198; actual additive migrations on both platforms PASS. Eight shared-panel renders and live packaged-provider import of supplied URL (70 paired rows) verified. Fresh PC distributable/APK built. Physical acceptance, automatic discovery, bilingual karaoke and archive extension remain open. Evidence SONG_TRANSLATIONS_RU_V1.md.

## Automatic translations correction — 2026-10-19
- IN_PROGRESS: user clarified automatic parsing/discovery is the goal. Added catalog discovery + exact page validation, active-track coordinator, automatic save, protected manual selection and explicit ambiguous candidates. Manual import remains fallback. No subagents. Contract song_translations_automatic_v2.md.

- Automatic translations v2 IMPLEMENTED/AUTOMATED PASS:108 desktop +173 shared +198 Android tests passed;1 unrelated optional workspace generator skipped. No-click reader test, real Room protection and live metadata-only discovery Joseph/Hellraiser/Hurricane PASS. Fresh PC/APK and packaged hashes verified. Physical acceptance pending. See SONG_TRANSLATIONS_AUTOMATIC_V2.md.

## LyricsTranslate multilingual discovery — 2026-10-19
- Brief ready: .sdd/LYRICSTRANSLATE_MULTILINGUAL_BRIEF.md. Primary search and sample translation page inspected; no native parser or integration claimed. Architecture/product gate pending role authorization under latest user-supplied AGENTS.md. No agents launched.

- LyricsTranslate prototype: actual browser DOM verified; HTML parser and compatible metadata implemented. Direct HTTP403 prevents live discovery acceptance. Multilingual storage/settings/routing still pending; see reports/LYRICSTRANSLATE_PARSER_PROTOTYPE.md.

## Multilingual translations v3 — 2026-10-19
- IN_PROGRESS: identified HTTP now200 and real POST search verified. LyricsTranslate routing, language-aware DAO/coordinator, persistent target selection and shared reader implemented. Spec song_translations_multilingual_v3.md. Live/test/package validation in progress. No agents.

- Multilingual v3 IMPLEMENTED/AUTOMATED+LIVE PROVIDER PASS:120 desktop +173 shared +198 Android tests passed;2 opt-in checks skipped. Direct five-target search/load and browser-channel metadata fallback verified. Actual narrow/wide panel selection tests and fresh PC/APK packaging pass; jar hashes match. See reports/SONG_TRANSLATIONS_MULTILINGUAL_V3.md. Physical acceptance pending; no release publication.

## Desktop UX audit corrections — 2026-10-20
- User authorized all seven findings in order. First package e94990c: original fallback, persistent transport and compact full-width deck; focused actual Compose checks pass. Second package: honest statuses, snapshot-based poster preview/export, simple source text entry and parsed library LRC. Targeted six-theme/two-size matrix and poster controls pass; final broad tests and packaging in progress. Spec media-ui/desktop_ux_audit_corrections_v1.md. No agents.

- Seven UX findings IMPLEMENTED/AUTOMATED PASS. Final123 desktop +173 shared +198 Android passed (494 total),2 optional network probes skipped. Six-theme/two-size workspace matrix, persistent playback actions and real poster menu switching passed. Final source dialog binds to captured song across playback changes. PC/APK built and packaged jar hashes match. Report DESKTOP_UX_CORRECTIONS_20261020.md. Phone disconnected; native acceptance separate.

## Karaoke studio — 2026-10-20
- IN_PROGRESS / ARCHITECTURE. User approved retaining phone Tap-to-Sync plus a separate precise line-timing studio. Intake: .sdd/intake/KARAOKE_STUDIO_V1.md. Architect karaoke_studio_architect owns source audit, zone specifications and atomic cards. Implementation follows frozen contracts. Existing attachment inputs remain untracked. No release publication.

- Architecture delivered: .sdd/architecture/karaoke_studio_v1.md; model/UI contracts and KST-001..012 drafted. Verified risks: unclamped offset UI, current-track retargeting, premature close/nontransactional apply, ephemeral drafts and duplicate timestamp row keys. Direction approved; exact API/card gate refinement required before coding. Architect coordinates worker and test/build ownership.


### Karaoke priority correction — 2026-10-20
- User explicitly narrowed current delivery: verify/fix text offset, seeking and timing save; correct clipping and duplicated Connect actions FIRST. Studio implementation is DEFERRED until baseline corrections verified. Architect and worker notified immediately; no unfinished studio feature to ship in this package.

- Baseline corrections implementation underway: no offset migration, same returned clamped value for UI/storage, centralized inverse seek, negative pre-vocal lyric time retained, stable reader metrics/occurrence keys, portrait Connect dedup. Captured-target transaction and quick-dialog awaited save in integration. Separate read-only QA review started; architect owns builds. Earlier Studio RED is not acceptance evidence for this narrower package.

- Existing karaoke foundations AUTOMATED/REVIEW PASS: Android204 passed; unchanged shared173 cached, unchanged desktop123 passed/2 optional skips up-to-date (500 passed total). Fresh APK built. Report .sdd/reports/KARAOKE_FOUNDATIONS_20261020.md. No physical/visual acceptance: ADB empty. Studio remains DEFERRED; no publication.

## Repository hygiene — 2026-10-20
- DONE: cleanup PR https://github.com/Asm-o-Dan/lirix/pull/1 merged into main as ea52bc1 after GitHub CI success. Archive docs indexed under docs; APKs, UI/log dumps, unused tunnel binary and private machine helpers untracked with local copies retained. Same cleanup applied to feature branch; orphan local skills gitlink and one-shot scripts untracked here. Published v1.4.0 tag/assets/status unchanged; future prerelease flag derives from tag suffix.

## Android release 1.5.0 — 2026-10-20
- IN_PROGRESS. User explicitly authorizes publication for Android only; no PC build, desktop version edit or Windows release assets. Release engineer android_release_150 owns version18/1.5.0, signed build, certificate continuity, Android/shared tests and notes. Root verifies then commits/pushes fresh v1.5.0 tag; published v1.4.0 unchanged.

- Build/signing VERIFIED: 1.5.0/code18, com.lirix.app, non-debuggable, APK v2/v3 signature valid, permanent private signing material ignored locally. Android204+shared173 previous tests up-to-date without failures; release assembly succeeds. Old public1.4 debug certificate differs; user reported no key then instructed continue, transition/data warning in notes. PC unchanged. Publishing branch/tag and verified local APK through authenticated GitHub UI.

## Android system backup — 2026-10-20
- IN_PROGRESS. User requested system backup and instructed execution. Intake .sdd/intake/ANDROID_SYSTEM_BACKUP.md. Architect/implementer android_system_backup owns manifest/XML allowlist, SQLite consistency and Android verification. Include library/settings; exclude Connect trust/addresses and derived artwork/cache. No PC changes or destructive phone test. Existing1.4 migration and already-created1.5tag are separate constraints; publication remains pending.

- IMPLEMENTED / AUTOMATED+SOURCE REVIEW PASS. Android209 tests pass incl5policy tests; shared173 unchanged up-to-date. DebugAPKassembled with actualmanifestresources checked (allowBackuptrue, bothpolicyreferences, API28encryptedvariant, moderncloud+D2D). Separate reviewerbackup_policy_reviewPASS. No device/cloud roundtrip performed. Old1.4signaturemigration still unresolved; originalv1.5tag/APK not overwritten. Publicationversion clarification requested.

## Android release 1.5.1 — 2026-10-20
- User explicitly selected Android1.5.1 to include systembackup without movingexisting1.5.0tag. Version19, samepermanentprivatekey; Androidonly, Windowsjobs/publicationexcluded. Build/signature/metadata/assetchecks required beforeupload. NoPCsourcechanges.
- Final releasegatePASS:209Androidtests executed,173shared unchanged up-to-date; signedassembleRelease and lintVitalRelease succeed after removinginvalidredundantXMLexclusions. Effectivebackupallowlist unchanged; independentdelta reviewPASS. Sourcefreeze and commit precede finalartifactmetadata refresh/upload.
- PUBLISHED: https://github.com/Asm-o-Dan/lirix/releases/tag/v1.5.1 — stableLatest, AndroidAPK+SHA256SUMS only. Publicdownloadhash2042609e23ae7345db6f5b5e8ef2395c02ea847a977f06a92f8176a199e29b9a verified; code19, permanentcertificate, nondebuggable, compiledbackupresources and commitf21f94e verified. Old1.4metadata/assetsunchanged, Windowsjobskipped. Full209Android+173shared checks and releaselintPASS. Details ANDROID_RELEASE_151_PUBLICATION.md. Physicalbackuprestore remainsuntested; unrelateduntrackedWORKFLOW preserved.

## Android Wrapped motion prototype — 2026-10-20
- WRAPPED-MOTION: IMPLEMENTED / DEVICE ACCEPTANCE PENDING. User authorized direct Codex implementation with minimal process. Native real-data summary (minutes, favorite artist, top 3), themed 900 ms opacity reveal, replay button, explicit loading/empty states. Android APK assembled; 209 unit tests pass. System-scale 0, theme changes, period changes, long titles and scrolling require physical acceptance; ADB device absent. Full lint blocked by unchanged AndroidAudioCaptureService.kt:212 MissingPermission and LibraryScreen.kt:192 NewApi; no Wrapped errors. No desktop/storage/export changes.

## Energy optimization and critical listening-time report — 2026-10-21
- IMPLEMENTED / AUTOMATED PASS: Android Cast disconnect cleanup, UI clock isolation, screen-aware overlay, artwork deduplication and heartbeat cancellation; desktop meter demand, batched persistence and paused clocks. 46 selected Android +174 shared +11 selected desktop +27 native tests pass (258 total, no failures/skips). Final Android compilation PASS. Report: .sdd/reports/ENERGY_OPTIMIZATION_20261021.md. Device power/visual measurements pending; no release publication.
- OPEN / CRITICAL P1: BUG-LISTENING-TIME-01 — incorrect listening-time accounting reported by user (00:03, TODAY shows 8 minutes). Intake: .sdd/intake/CRITICAL_LISTENING_TIME_ACCOUNTING.md. Absolute playback position is used as listened duration; midnight allocation and cumulative-duration cap also require correction. Recorded, not fixed; no history mutation authorized by this entry.

## Listening-time accounting fix — 2026-10-21
- IN_PROGRESS: BUG-LISTENING-TIME-01. Monotonic per-DAO recorder, ordered MediaSession observations, explicit playing intervals (Room13), shared calendar projection, midnight UI refresh and legacy-history policy implemented. Regression coverage includes seek, pause/buffering, duplicates, source switch, process restart, midnight/TZ/DST and v1 archives. Full final Gradle checks pending. ADB has no connected devices; device acceptance requested asynchronously.

- BUG-LISTENING-TIME-01 IMPLEMENTED / AUTOMATED PASS: Android253 + shared200 + desktop120 passed (573),6desktop checks skipped; final Gradle BUILD SUCCESSFUL, debugAPK assembled. Previous OPEN/IN_PROGRESS accounting entries superseded. User waived physical acceptance for this run because phone is unavailable. Evidence: .sdd/reports/LISTENING_TIME_FIX_20261021.md.

## Karaoke studio — verification checkpoint 2026-10-21
- User-selected scope: line studio + real local-audio waveform; keep quick Tap-to-Sync. Word timing excluded; Japanese/Chinese romanization proposal recorded separately.
- Implementation prepared before current coordinator-only instruction. Current role: quality verification, independent review, documentation and isolated Git delivery; no new root product-code edits.
- Final debug APK assembled; Android 260 and shared 200 tests pass. Studio/draft/PCM/duration/backup coverage passes; independent review correction verified. Test artifact and evidence: intake/KARAOKE_STUDIO_IMPLEMENTATION.md.
- Final release lint PASS; independent review passed after duration correction. Phone absent from ADB; device acceptance pending and published release unchanged. See intake/KARAOKE_STUDIO_IMPLEMENTATION.md.

## Source expansion — 2026-10-21
- IN_PROGRESS: user requested additional chord/plain/LRC/translation sources. Existing-provider audit assigned to energy_thesis; web-source feasibility/spec to energy_review. Root coordinates live checks and final acceptance. Intake: .sdd/intake/SOURCE_EXPANSION_20261021.md. No source is called integrated before native search/load and regression checks pass.

## Android player reading surface and context menu — 2026-10-21
- IMPLEMENTED / AUTOMATED PASS, physical acceptance pending: user supplied annotated 3830/3831 screenshots. Remove white explanatory copy, compact green attribution, move red editing/translation controls to contextual overflow/sheet, move Connect to symmetric lower transport.
- Audit confirms popup anchored to entire deck instead of MoreVert; approved bounded contract specs/android-ui/player_context_actions_v1.md. One executor owns UI implementation, preserving existing native themes and source/clock changes. Root owns quality gates and isolated Git delivery.
- Clean 679c37b + UI patch: Android231/shared189 tests PASS, Android APK and instrumentation APK compile PASS, desktop compatibility compile PASS, release lint PASS. Independent review PASS. ADB empty; actual UI tests and physical popup/font/RTL/layout acceptance pending. No release publication.

## Antigravity stream audit — 2026-10-22
- REVIEW FAIL / corrections required. User supplied mixed Latin/Han karaoke screenshot and asked to verify the JA/ZH/MP4/RU-EN session claims.
- Actual four production romanization engines reproduced unknown Han passthrough and per-line language switching. All 29 existing unmodified romanization tests passed in a standalone cached compiler/JUnit run; this is not a full Gradle/phone acceptance result.
- Confirmed core findings: partial reading displayed as complete; Japanese Han-only lines routed to Mandarin; contextual polyphones/particles/normalization gaps. Report: reports/ROMANIZATION_AUDIT_20261022.md.
- Additional read-only findings: Android locale application path disconnected, desktop locale/parity incomplete, encoder silently drops/unreliably finalizes frames, typewriter/long-line export limits. Report: reports/AG_STREAM_CLAIMS_REVIEW_20261022.md. Device codec/locales were not run; static findings are explicitly distinguished from runtime proof.
- No product/test/dependency, phone or release edits made by this audit. Prior green-test/feature-completion claims do not supersede these quality gaps.

## Audit repairs — 2026-10-22
- IN_PROGRESS: user authorized fixing all Romanization/locale/MP4 audit findings. Root coordinates under current AGENTS; owners implement approved v2 contracts and function cards.
- Roman owner: /root/romanization_audit, source-language context, real offline reading backends, qualified incomplete results, normalization and NowPlaying/reading UI. Approved pinned KuromojiIPADIC0.9.0, wanakana-core1.1.1 and houbb/pinyin0.4.0; actual compatibility/size/device gates still required.
- Locale owner: /root/ag_summary_consistency_review, Android lifecycle/resources/prefs, desktop observable/persisted language and UI catalogs, studio and Wrapped caller. Owns XML/catalog and narrowly scoped backup policy for reading preference file.
- MP4 owner: /root/mp4_repair, production backpressure/EOS/failure cleanup, text/grapheme layout, CounterRoll labels data and device codec test. CounterRollLabels(header,minutes,tracks,artists,topTracks,plays) API frozen; locale owner passes caller-localized immutable labels.
- Root owns Gradle/independent review/isolated delivery. MP4 old-code RED snapshot run active. Phone absent from ADB; no physical acceptance or release change claimed.

## Player device regressions — 2026-10-23
- User authorized hands-off ADB verification.
- REPRODUCED: Gold transpose selector changes but structural chord line remains unchanged; owner is preparing chord parsing specification and meaningful fixtures.
- REPRODUCED: heart remains outline while database favorite flag changes 0→1. Observed stored state + transactional toggle repair approved.
- CONFIRMED by source owner: repeated top safe inset; canonical AppScaffold owner handles consumption of parent padding.
- Database14 compatibility prerequisite frozen in build/repairs-baseline/db14-clean; installation gated on rebuilt Room identity.
- MP4 refreshed 26-file freeze under isolated tests. Locale/romanization and player integration pending.
- Acceptance evidence: .sdd/reports/PLAYER_DEVICE_BASELINE_20261023.md. Invalid earlier Library trial excluded.
## Android GitHub updates — 2026-10-24
- IMPLEMENTED / AUTOMATED PASS: GitHub update delivery; seven tests, debug APK and release lint pass. Daily foreground check, manual player menu, verified APK and system consent. Physical update acceptance pending: ADB empty. Contract: specs/android-ui/github_updates_v1.md; report: reports/ANDROID_UPDATES_20261024.md. No release or desktop updater changes.

## Player and precise studio polish — 2026-10-24
- IN_PROGRESS: preserve Material themes and Tap-to-Sync; adaptive player/search/studio layouts, mode transitions, live reduced-motion setting, precise shared ruler geometry and real waveform corpus. Scope: specs/android-ui/player_studio_polish_v1.md. Full Android329/shared249 unit suites pass; final debug/test APK and release lint pass. Native UI/gesture/codec tests compile but have not run: ADB empty, device acceptance requested. Exact-ms export/100+ minute playback fixed. Audit: reports/PLAYER_STUDIO_POLISH_20261024.md. Goal stays active.

## Последовательная очередь Android — 2026-10-25

- Общие настройки Android (Theme/Language/Updates/Blacklist): DELIVERED / пользовательская проверка живого плеера на телефоне ожидается. Source773434b отправлен; debug/test APK и release lint PASS; финальные12 UI-тестов PASS отдельно RU57.412s и EN58.556s; независимое ревью PASS. Реальный Back и восемь состояний системных отступов проверены. Приватная сборка: https://github.com/Asm-o-Dan/lirix-testing/releases/tag/android-preview-2026-10-25-settings (7 файлов проверены по размеру и серверному SHA256). Отчёт: reports/ANDROID_SETTINGS_SCREEN_20261025.md.
- Пользователь потребовал заканчивать предыдущую задачу перед началом следующей. После доставки настроек взят только первый пункт — восстановление поиска после появления интернета. Остальные четыре остаются отложенными.
- Очередь после настроек: 1) offline-lookup-recovery; 2) duplicate-player-editor-actions (/dialectic); 3) library-swipe-semantics; 4) remove-wrapped-replay-action; 5) profile-avatar-summary-dialectic (/dialectic, анализ до решения о реализации).
- Запись backlog в текущую codex/release-1.5.1 явно подтверждена пользователем. Пять файлов в .sdd/backlog/; исходное требование пользователя сохранять собственные изменения коммитами действует. Посторонние незакоммиченные изменения не включать в поставку.

## Восстановление поиска Android — 2026-10-25

- IN_PROGRESS, единственная задача реализации: offline-lookup-recovery. Intake и контракт revision3 утверждены после независимого DoR PASS; разрешена последовательная реализация monitor/gate, защищённого Room merge, трёх автоматических callers и компактного Retry. Спека: specs/android-ui/offline_lookup_recovery_v1.md; review: reports/ANDROID_OFFLINE_LOOKUP_SPEC_REVIEW_20261025.md.
- Сохранить чужие изменения source/clock/учёта прослушиваний в основном дереве; проверяемая поставка собирается из canonical checkout. Backlog-карточка удаляется вместе с принятым исправлением, не при начале работы.
- Общая цель интерфейса/студии остаётся открытой: точный таймлайн, реальная волна, сохранение/повторное открытие и устойчивость черновиков, плавные переходы и оставшиеся обрезания требуют собственных доказательств. Предыдущий ход дал прогресс (настройки, проверки и приватная доставка), а не завершение всей цели.
- Возобновление 2026-10-26: прежнего исполнителя нет в live tree; текущий кодер offline_recovery_finish завершает сохранённые integration/UI slices по той же revision3. Canonical ещё не объявлен READY и не собирается во время правок. QA: reports/ANDROID_OFFLINE_LOOKUP_QA_20261025.md. Эмулятор перезапущен без очистки, sys.boot_completed=1.

- Закрытие 2026-10-26: SOURCE COMPLETE / AUTOMATED + EMULATOR PASS. Android346/shared249, lint/build PASS; native19/19 PASS. Реальный Main с внешней синтетической MediaSession прошёл offline→online для той же песни, запись текста/LRC/аккордов подтверждена. Телефон и визуальная приёмка не заявлены. Пользователь отменил APK и попросил коммит + следующий пункт; новая сборка/публикация не выполняются. Следующая задача: duplicate-player-editor-actions, сначала dialectic-аудит.

## Аудит дублирующихся действий Android — 2026-10-26

- IN_PROGRESS, единственная активная задача: duplicate-player-editor-actions. Предыдущая задача поиска закрыта source-коммитом02b6dc9 и отправлена в GitHub; новая APK-поставка отменена пользователем.
- Ограниченный dialectic-аудит назначен duplicate_actions_thesis / duplicate_actions_antithesis: заметки, редакторы и контекстные меню; точные доказательства HEAD/worktree, поведение сохранения и Back. Изменения продукта до синтеза не выполняются.

- 2026-10-27: source cleanup prepared and independently reviewed; Android production and androidTest Kotlin compile PASS. Two existing UI tests updated and compiled, not executed. User requested no APK; device/visual/save-reopen validation remains open and no runtime PASS is claimed.

- 2026-10-27: user explicitly directed progression to library swipes despite outstanding on-device notes validation. Notes source committed/pushed fa9d36a; runtime/visual check remains pending, no APK requested.

## Свайпы медиатеки Android — 2026-10-27

- IN_PROGRESS: library-swipe-semantics. Audit actual right/left actions, persistence, feedback and undo; preserve user music files and data. No APK creation.

- User correction: remove row actions on swipes; use per-track ⋮ menu for favorite and actual library removal, swipes for navigation. Previous temporary-hide experiment superseded and not committed. Investigate deletion data contract and swipe routing before implementing.

- Menu/removal stage source implementation complete and independently reviewed, 6 targeted unit tests PASS, debug Kotlin compile PASS; no APK/device/UI/backup runtime claim. Next step same request: main-section navigation swipes; previous user explicitly requested no APK. Manual archive does not currently transfer exclusion preferences.

- Navigation source revision: release-triggered swipe between tabs with guards, independently reviewed; assembleDebug PASS, 3 targeted classifier unit tests PASS. APK assembled on request; subsequent user cancelled ADB. Real gestures/Back/scroll/IME and menu UX require later device verification. Broad goal remains active.

## Убрать повтор анимации итогов — 2026-10-27

- IN_PROGRESS: remove-wrapped-replay-action; menu/removal and navigation source commits 48d3580/076e53e pushed. Their device gesture/UI acceptance remains pending; do not claim native PASS. Remove replay button, preserve first animation/period/export, no unrelated changes.

- Source DONE: replay action removed; static diff/search and compileDebugKotlin PASS. Period/export code retained. Device rendering not tested.

## Профиль и расширенные итоги: dialectic — 2026-10-27

- IN_PROGRESS: profile-avatar-summary-dialectic. User goal closes backlog; existing entry requests analysis and a proposed staged scope. Parallel thesis/antithesis validate actual data and metrics; no product changes until synthesis.

- Dialectic analysis DONE: thesis/antithesis independently verified; synthesis PROFILE_ANALYTICS_DIALECTIC_20261027.md. Genre and intentional skip not present; first implementation proposal local avatars and evidence-based metrics gated on delivered time-accounting. Analysis only; profile implementation not claimed.

## Расширение источников переводов — 2026-10-27

- IN_PROGRESS: translation-sources-multilingual-and-ru-en. Проверить фактические существующие реализации/dirty tree и действительные многоязычные источники, включая русский→английский; не утверждать работоспособность автоматического поиска без живой проверки.

- Source implementation complete: LT-first + Rustoeng RU→EN; Android compile and 63 desktop checks PASS, 1 optional live skip; separate 2 real-source searches PASS without lyric logging. UI/phone runtime, source content licensing/release distribution remain separate; originalLineContent Android compatibility restored. No public release or ADB installation.

## Интеграция рабочей копии — 2026-11-01

- IMPLEMENTED / AUTOMATED PASS (intake/WORKTREE_INTEGRATION_20261030.md). Коммиты: 7f0d708 Qodana CI; b61e99d бэкап `lirix_library_exclusions` на API 28–30 + стабилизация тестов; c0dcc73 парсер названий; 6c32fb3 переходы вкладок и меню строки медиатеки; 1bad006 монотонный учёт времени (BUG-LISTENING-TIME-01) + энергия + источники KuGou/lyrics.ovh/Akkords.pro/Lyrsense; 62919bd и dee7321 утечки тестов, устойчивость подписки чёрного списка, ресурсы `commonTest` для Android-тестов `:shared`.
- Проверка на чистом worktree (только закоммиченные файлы): `:app:testDebugUnitTest` 388/388; `:shared` android 263/263, desktop 267/267; `:desktop:test` 224 PASS, 20 опциональных live-проверок пропущены; `dotnet test native/LirixMediaBridge.Tests` 27/27; `:app:compileDebugAndroidTestKotlin` и `:app:assembleDebug` PASS.
- Вне коммитов: TeachMode 2.0 (SPEC-TEACH-06, WIP — ведёт отдельная сессия), пробельный шум в `.sdd/tasks/*`, romanization ×3, strings ×2, личные файлы. Устаревший отчёт LIBRARY_SWIPE_IMPLEMENTATION_20261027 не принят: описывает патч, которого нет в коде.
- NOT RUN: поведение на устройстве и расход батареи для учёта времени/энергии, живая проверка новых источников.
- UI/UX-анализ на телефоне: reports/UI_UX_REVIEW_20261101.md. Редизайн студии по согласованному 01.11 макету — IN PROGRESS: соседние строки и нижние кнопки видны в обоих режимах на телефоне при текущих настройках (PASS); крупный шрифт, альбомная ориентация и TalkBack — NOT RUN. Проверки: сборка, 22 целевых Android-теста и 6 тестов сохранения/перемотки PASS; shared:allTests PASS; desktop:test PASS (20 skipped); Android-набор — 444 теста, 1 FAIL в TeachModeMultiSelectTest (параллельная зона). Приёмка D06: NOT RUN. План: intake/CODEX_STUDIO_AND_ACCEPTANCE_20261101.md.
- Инцидент проверки студии 01.11: `:app:connectedDebugAndroidTest` после успешного теста жеста удалил Lirix с личного телефона. Приложение установлено повторно, Android сообщил `restoreFinished`, база и настройки появились; полнота и дата восстановления ожидают проверки владельцем. Дополнительно найдена и сохранена вне Git копия базы телефона от 11:19 01.11: версия 15, quick_check PASS; на телефон она не записывалась. До проверки сохранности данных дальнейшие тесты на телефоне приостановлены.
- IN_PROGRESS в отдельных сессиях: быстрые UX-правки плеера/медиатеки; TeachMode 2.0; ручное избранное + фильтр мессенджеров (уровень 2, миграция Room 14→15).


## Медиатека, переводы и Teach Mode — 7 ноября 2026
- План: intake/LIRIX_LIBRARY_TEACH_20261107.md. Уточнённый каркас: intake/LIRIX_LOFI_WIREFRAME_20261107.html.
- IN PROGRESS — Android-поиск по названию, исполнителю, тексту и аккордам с несколькими областями поиска в выпадающем списке. Новый наблюдаемый кеш текстов, разбор последовательности аккордов, исправление фильтра «Аккорды», ранжирование и фрагменты выдачи. Проверки выполняются.
- Следом — стабилизация Teach Mode, выбор перевода с сайта и упрощение обучения источника; машинный резерв после проверки модели хранения и приоритетов версий.

- 2026-11-08 — Компактная шапка Android-медиатеки (intake/LIRIX_LIBRARY_TEACH_20261107.md): представление и фильтр объединены со счётчиком в один ряд. Реализация готова, компиляция и тесты поиска PASS; визуальная приёмка, крупный шрифт и TalkBack на устройстве NOT RUN.

- 2026-11-08 — Прогрессивное раскрытие перевода/Teach Mode и «Настроить текст»: реализация готова, компиляция и 35 локальных тестов PASS. План: intake/LIRIX_LIBRARY_TEACH_20261107.md; отчёт: reports/PLAYER_DISCLOSURE_20261108.md. Визуальная Android-приёмка NOT RUN.

- 2026-11-08 — Машинный перевод Android: Level 2, IN PROGRESS (план и код прошли независимое review; финальные тесты выполняются). План/контракт: specs/translations/machine_fallback_android_v1.md. Отдельный кеш, без миграции базы; ML Kit как резерв только при Missing и opt-in.

## Планы развития — 2026-11-09

- APPROVED: краткосрочный (К1–К5, выпуск 1.5.2) и долгосрочный (этапы A–E, до 2.0) планы, фокус — качество Android. Документ: intake/ROADMAP_20261109.md. Первым идёт К1 (защита данных телефона от тестов), затем К2 (TeachMode 2.0). Ничего не закоммичено; сессия TeachMode остановилась на лимите (сброс 12:10).
- 2026-11-10 — К2 (TeachMode 2.0): IMPLEMENTED / AUTOMATED PASS. Негативные тесты ранжирования, запрет включения правил, работающих только через WebView, таймаут чтения страницы, проверки JS-моста. Android private 471/471, compact 466/466, shared 266+270 PASS; desktop 2 FAIL в UnalignedTranslationPanelTest (подпись Google Translate, зона машинного перевода). Устройство NOT RUN. Отчёт: reports/TEACH_MODE_V2_STAGE4_20261101.md; остаток в backlog/teach-*.md.
- 2026-11-12 — К1 (защита данных телефона): IMPLEMENTED / AUTOMATED PASS. UI-тесты ставят отдельный пакет com.lirix.app.uitest, debug остаётся com.lirix.app; на физическом телефоне connected*AndroidTest блокируется без флага; скрипт снимка scripts/lirix_phone_snapshot.py. Android 471/471 + 466/466. Блокировка и снимок на телефоне NOT RUN (телефон не подключён). Отчёт: reports/PHONE_DATA_SAFETY_K1_20261112.md.
- 2026-11-13 — Ревью тяжёлых проблем: IMPLEMENTED / AUTOMATED PASS. Импорт правил даёт черновик под новым id и включается только после проверки; очистка чёрного списка атомарна и отменяется вместе с историей. Отчёт: reports/HARD_PROBLEMS_REVIEW_20261113.md. Дополнение к плану (Н1–Н3): intake/ROADMAP_ADDENDUM_20261113.md, PROPOSED.
- 2026-11-14 — Teach Mode: автоматическое правило сайта после привязки, динамические сайты через скрытую отрисовку с лимитами, предзагрузка следующего трека по очереди плеера: IMPLEMENTED / AUTOMATED (итог прогона — в отчёте) / DEVICE NOT RUN / независимое ревью не проводилось. Отчёт: reports/TEACH_AUTO_RULE_AND_PREFETCH_20261114.md. Ничего не закоммичено.
- 2026-11-14 — Н1 «Не тот текст / Не те аккорды» в меню «⋮» плеера: IMPLEMENTED / AUTOMATED (итог прогона — в отчёте) / DEVICE NOT RUN / независимое ревью не проводилось. Ручное содержимое не отклоняется; аккорды отклоняются отдельно от текста; есть отмена. Отчёт: reports/WRONG_CONTENT_REJECTION_20261114.md. Ничего не закоммичено.
- 2026-11-14 — Ревью зон Codex (машинный перевод, варианты сборки, обновления, CI, студия, поиск): блокирующих дефектов нет; исправлены повтор автопроверки обновлений после сбоя сети, устаревшие подписи в `UnalignedTranslationPanelTest`, добавлены английские тексты ошибок источников перевода (73 строки, в том числе с кодом HTTP). Отчёт: reports/CODEX_ZONES_REVIEW_20261114.md.
- 2026-11-14 — Подготовка 1.5.2: `versionCode 20`, заметки releases/v1.5.2.md, рабочая копия разложена на коммиты (К3). DEVICE NOT RUN. Публикация — по решению владельца.
- 2026-11-14 — Выпуск v1.5.2 опубликован (тег на `4dc086c`): `lirix-v1.5.2-private.apk`, `lirix-v1.5.2-compact.apk`, Windows-установщики 1.4.0. Контрольные суммы и сертификат подписи опубликованных APK сверены (3473248e…bdeb), `versionCode 20`. Первые три запуска сборки упали: не было секретов подписи, затем `sdkmanager` не в PATH. DEVICE: отладочная сборка 1.5.2 установлена поверх на телефон владельца, данные сохранены; функции на экране NOT RUN.
- 2026-11-14 — Данные о треках из каталогов (Room v16, выключено по умолчанию), аватар профиля, блоки звучания в «Итогах», 16 достижений раздела «Звучание»: IMPLEMENTED / AUTOMATED PASS (Android 528 + 523, shared 267 + 271, desktop 282, 20 пропущены) / DEVICE NOT RUN / независимое ревью NOT RUN / не закоммичено. Спеки: specs/media-core/track_metadata_and_avatar_v1.md, specs/wrapped-analytics/sound_summary_and_achievements_v1.md. Отчёт: reports/TRACK_METADATA_AVATAR_WRAPPED_20261114.md.
- 2026-11-14 — Выпуск v1.5.3 опубликован (тег на `b3a37c6`): `lirix-v1.5.3-private.apk`, `lirix-v1.5.3-compact.apk`, Windows 1.4.0. Контрольные суммы и сертификат (3473248e…bdeb) сверены, `versionCode 21`. В меню «⋮» медиатеки добавлен пункт «Настройки». DEVICE NOT RUN.
- 2026-11-14 — Приёмка Lirix 1.5.3 на физическом устройстве (Xiaomi 25062PC34G, Android 15, adb 2440cbe2): отчёт reports/DEVICE_ACCEPTANCE_153_20261114.md. Миграция базы 15→16 PASS (100% данных пользователя, текстов, сессий, заметок и правил сохранены, quick_check: ok). Меню «⋮» медиатеки с пунктом «Настройки», профиль с аватаром (детерминирован по статистике 4-1-6-0, ручной выбор 2-3-1-1 и сохранение при перезапуске), 16 новых достижений раздела «Звучание» (всего 42), чистая английская локализация новых экранов, адаптация под крупный шрифт 200%, альбомную ориентацию и TalkBack — PASS. ОБНАРУЖЕН РЕЛИЗНЫЙ БЛОКЕР P0 (DEFECT-153-01): краш Android-рантайма PatternSyntaxException из-за флага (?iU) в TrackMatch.kt при включении «Данных о треках» и проигрывании трека >20 с. Измерение п. 3.10 дало 7 из 10 найденных русскоязычных треков в каталоге iTunes (70.0%). Код не менялся согласно п. 0.7 правил приёмки.

## Хаб правил (SPEC-RULES-HUB-01) — 2026-11-17

| ID | Задача | Зависит | Исполнитель | Статус |
|---|---|---|---|---|
| RULES-HUB-SPEC | Спецификация `.sdd/specs/lyrics-engine/rules_hub_v1.md` | — | Claude | APPROVED 2026-11-18 |
| TEACH-AUTO-RULE-2 | Подбор правила без ручного ввода, проверка второй песней | — | Claude / Antigravity | DONE (unit). Устройство: ручная привязка, офлайн, смена трека, отказ без проверки — PASS; успешное включение правила — NOT RUN (все попытки остались черновиком, см. OBS-01) |
| HUB-H1 | Общий валидатор `RuleValidator`, `RuleBundleJson`, набор v2 с `mode`, вредные образцы | H0 | Claude | DONE (unit) |
| HUB-H2 | Режим `SYNCED`: движок, Teach Mode (кнопка «LRC»), проверка второй песни | H1 | Claude / Antigravity | DONE (device PASS: валидация LRC) |
| HUB-H3/H8 | Клиент каталога: лимиты, адрес, SHA-256, подпись индекса ECDSA P-256 | H1 | Claude | DONE (unit, проверка подменами); ключ — NOT RUN до H7 |
| HUB-H4 | Экран «Хаб правил» (Настройки), установка черновиком с проверкой на 3 песнях | H3 | Claude | DONE (unit; устройство NOT RUN до сборки 2) |
| HUB-H5 | Обновления: новая версия только после проверки, изменённое пользователем не трогается | H4 | Claude | DONE (unit) |
| HUB-H6 | «Отправить в хаб» в диалоге экспорта: файл в буфер, открывается GitHub | H1 | Claude / Antigravity | DONE (device PASS) |
| HUB-H7 | Репозиторий `lirix-rules`, CI, ключ подписи | H1 | Claude | DONE: https://github.com/Asm-o-Dan/lirix-rules, CI PASS, живой каталог читается приложением (unit); проверка чужого PR (A11) и устройство NOT RUN |
| SITE-RULES-SOURCES | Настройки → «Источники текста»: включить, выключить, проверить, удалить правило | — | Claude | DONE (unit; UI-тест компилируется, эмулятор NOT RUN) |
| HUB-DESKTOP | Хаб и SYNCED на Desktop (D6) | H4 | Gemini | DONE (unit/UI): срез 1 (`71c864e` — общий `SiteRuleEngine` + `RuleUrlPolicy` + выполнение на Desktop) и срез 2 (общий `SharedRulesHubInstaller` + `DesktopRulesHubWatermarkStore` + `DesktopRulesHubController` + `DesktopRulesHubDialog`); живая Desktop-сессия `NOT RUN` |
- 2026-11-18 — Ревью подбора правила Teach Mode и хаба (Sonnet, по расписанию): 12 замечаний, 10 исправлены, 1 отклонено (явное действие пользователя), 1 в backlog хаба. Unit-тесты 565/560 PASS, обе сборки PASS; на устройстве NOT RUN. Отчёт: reports/TEACH_AUTORULE_REVIEW_20261118.md.
- 2026-11-18 — На телефон владельца поставлена отладочная private 1.5.4 (vc 22) с незакоммиченными Teach Mode, LRC и хабом: снимки до и после совпали (`2440cbe2-20261118-071420` / `-071516`). Приёмка на устройстве передана Antigravity: intake/DEVICE_ACCEPTANCE_TEACH_HUB_20261118.md.
- 2026-11-18 — Приёмка на физическом устройстве (Xiaomi 25062PC34G, Android 15, adb 2440cbe2, сборка private 1.5.4 vc 22 sha256 d823cdf8...): автоподбор правила Teach Mode, отказ сохранения не-LRC текста как синхронного (тост `teach_synced_need_lrc`), экспорт в хаб правил (intent GitHub и чистый JSON bundle v2 с `checks: []`), адаптивная вёрстка (шрифт 200%, TalkBack, тёмная/светлая темы), наблюдение prefetch в ru.yandex.music — PASS. Инварианты 7.3 (ручная привязка офлайн) и 7.2 (целостность целевого трека при переключении) строго соблюдены. Разделы 5.1–5.8 и 5А (подключённый каталог H7 и «Источники текста») — NOT RUN (требуется сборка 2, ставится только с согласия владельца). Блокирующих дефектов P0/P1 нет. Отчёт: reports/DEVICE_ACCEPTANCE_TEACH_HUB_20261118.md.
- 2026-11-18 — Ревью отчёта Antigravity (раздел 6 отчёта): статусы 3.3, 3.4 → NOT RUN, 3.6/3.8/5.12 — только unit, TalkBack частично. OBS-01 (P2, запрос к сайту с «(Remaster)»/«feat.») исправлен в `CustomRuleLyricsProvider.searchTitle`, unit + мутация + полный прогон PASS; устройство NOT RUN (сборка 2 `0bca53eb…` не установлена).
- 2026-12-05 — Локально закрыты `A5` (`teach-rule-bundle-import-validation.md`) и №8 (`teach-mode-review-minor.md`, public suffix в `RuleValidator` / `RuleUrlPolicy`): импортируемые правила на Android и Desktop всегда сохраняются со статусом `DRAFT`, шаблоны URL проверяются через `RuleUrlPolicy`, Desktop `DesktopCustomSources.resolve` пропускает `DRAFT` и отключённые правила без `allowDraft`, а `DesktopSourceDialog` переводит `DRAFT` в `ACTIVE` только после успешного пробного прогона; №5 и №16–19 из `teach-mode-review-minor.md` остаются в бэклоге, проверка на устройстве `NOT RUN`. Unit PASS: `:shared:desktopTest` (289 tests), `:shared:testDebugUnitTest` (267 tests), `:desktop:test` (285 tests, 20 pre-existing skipped; `DesktopCustomSourcesTest` 4/4 PASS), `:app:testPrivateDebugUnitTest` filtered (`ScraperRuleBundleCodecTest` 18/18, `TeachRuleEngineUnitTest` 26/26 PASS).
- 2026-12-08 — ROADMAP `A2` (медиатека) и `A3` (плеер и редакторы): локально IMPLEMENTED / AUTOMATED PASS (закоммичено локально на `codex/release-1.5.1`). План: intake/CALM_LIBRARY_PLAYER_A2_A3_20261208.md; статус дописан в backlog/library-swipe-semantics.md и backlog/duplicate-player-editor-actions.md (файлы оставлены до приёмки на устройстве). `:app:testPrivateDebugUnitTest` 662/662 PASS (0 failures, 0 errors), в т.ч. `CalmLibraryAndPlayerUiTest` 21/21, `PlayerDisplayTextTest` 8/8, `PlayerContentStatusTest` 4/4, `LocaleResourceParityTest` 2/2; `:app:compileCompactDebugKotlin` и `:app:compilePrivateUitestAndroidTestKotlin` PASS. Физический телефон NOT RUN (`adb devices` — 0 устройств, эмулятора нет).
- 2026-12-08 — Хаб LRC сообщества (`SPEC-LRC-HUB-01` / `Н3`): IMPLEMENTED / AUTOMATED PASS (локально, деплой и устройство `NOT RUN`). Бэкенд Cloudflare Worker + D1 в `lrc-hub/` (`npm test`: 33/33 PASS, `npx tsc --noEmit`: 0 ошибок; миграция `0001_init.sql`, ECDSA P-256 подпись P1363, лимиты, веса голосов по возрасту ключа, Уилсон, автоскрытие и автоблокировка); общий клиент `shared/src/jvmShared/.../lrchub` (`:shared:desktopTest`: 311/311 PASS, включая 22 кросс-языковых теста `LrcHub*Test` и `lrc_hub_golden_v1.json`); Android-интеграция (strict opt-in `LrcHubSettings` вне бэкапа, каскад `rule:*` → `community:lrc-hub:*` → `LRCLIB`, публикация из Студии с проверкой и подтверждением, лайк/жалоба в «⋮» и `LrcHubReportDialog`; без миграций Room): `:app:testPrivateDebugUnitTest` 678/678 PASS (94 класса, в т.ч. `LrcHubProviderTest` 8/8, `LrcHubUiTest` 4/4, `StudioPublishCheckTest` 3/3, `AndroidBackupPolicyTest` 6/6, `LocaleResourceParityTest` 3/3, `CalmLibraryAndPlayerUiTest` 21/21, `WrappedStoryUiTest` 22/22), `:desktop:test` 285/285 (20 предсущ. live skip), `:app:compileCompactDebugKotlin` и `:app:compilePrivateUitestAndroidTestKotlin` PASS. Физический телефон и деплой на Cloudflare (`wrangler deploy`): `NOT RUN`.
- 2026-12-08 — Хаб LRC, доработка UI после ревью владельца (закоммичено локально поверх `1f000d8`): окна настроек, жалобы и подтверждения публикации переведены на общий `EditorialSheet` в типографике «Итогов» (кикер, заголовок Literata, точечные выноски «Что отправляется», цифры Golos tabular, одна акцентная кнопка; без фонов и свечений). Визуально проверено рендерами Robolectric (NATIVE) в OBSIDIAN_PULSE, PAPER_INK, SPOTIFY_MOOD, PASTEL_SERENITY, YANDEX_MUSIC, RU, 360 dp. Полный прогон: `:shared:desktopTest` 311/311, `:app:testPrivateDebugUnitTest` 678/678 (в т.ч. `WrappedStoryUiTest` 22/22 — прежнее зависание AppNotIdle после тестов хаба ушло вместе с `AlertDialog`; точная причина не доказана), `:desktop:test` 285 (20 skipped, как раньше), компиляция compact и uitest — PASS, 0 failures, 0 errors; `lrc-hub` `npm test` 33/33, typecheck 0. Телефон и деплой — `NOT RUN`.
- 2026-12-08 — «Инфо о треке» и «Итоги» в редакционной типографике (не закоммичено, на ревью координатора): `EditorialSheet` и примитивы (кикер, леджер с точечной выноской, метр, строка ссылки) перенесены в `:shared` commonMain; `TrackInfoDialog` (Android, Desktop) и запасной лист альбомного плеера — кикер «ИНФО О ТРЕКЕ», заголовок-засечка, леджер источников и данных о треке, «Открыть источник» с доменом и путём без схемы, метры с табличными цифрами, одна кнопка «Закрыть»; `community:lrc-hub:*` называется «Хаб LRC» / «LRC hub» с ID ключа. «Итоги»: профиль свёрнут в кнопку-аватар в шапке (редактор аватара — `EditorialSheet`), карточка фактов убрана (осталась строка «С сохранённым текстом … N из M»), 42 строки достижений заменены карточкой-сводкой (`открыто / всего`, ближайшее, лучший раздел) с полным каталогом по разделам в листе. Новые UI-тесты `TrackInfoSheetUiTest` 4/4, `WrappedCompactScreenUiTest` 4/4; `TrackInfoPresentationTest` 12/12. Визуально проверено рендерами Robolectric NATIVE (RU, 360 dp; OBSIDIAN_PULSE, PAPER_INK, SPOTIFY_MOOD). Полный прогон: `:shared:desktopTest` 317/317, `:app:testPrivateDebugUnitTest` 686/686, `:desktop:test` 285 (20 skipped, как раньше), компиляция compact и uitest — PASS, 0 failures, 0 errors (один прогон `:desktop:test` упал по 5-секундному таймауту `DesktopLyricsServiceTest.testTitleOnlySearchResolvesRealArtistForAcronymChannel` при параллельной компиляции, повтор PASS 11/11; код Desktop не менялся). Инструментальные тесты и телефон — `NOT RUN`.
- 2026-12-09 — Обложка альбома в «Инфо о треке» (176 dp над кикером, прокручивается с заголовком, «Закрыть» закреплена) и поиск медиатеки по плану intake/LIRIX_LIBRARY_TEACH_20261107.md §1 (кнопка областей «Всё / поле / Название +1», заметки `note:user` не ищутся как текст, причина совпадения и выделенный фрагмент, аккорды → плеер на вкладке «Аккорды», запрос переживает пересоздание) + редакционное обновление медиатеки (строка поиска, «Треки ▾ · Все ▾ · N», строки треков и исполнителей, «Удалённые» — `EditorialSheet`): IMPLEMENTED / AUTOMATED PASS, закоммичено локально (`189fafa`). Новые тесты: `LibrarySearchUiTest` 7/7, `LibrarySearchTest` +6 (10/10), `TrackInfoSheetUiTest` +2 (6/6); `CalmLibraryAndPlayerUiTest` 21/21 без изменения проверок, `LocaleResourceParityTest` 3/3. Полный прогон: `:shared:desktopTest` 317/317, `:app:testPrivateDebugUnitTest` 701/701 (97 классов), компиляция compact и uitest — PASS, 0 failures, 0 errors; `:desktop:test` 285 (20 skipped, как раньше) — в общем прогоне снова упал по 5-секундному таймауту `DesktopLyricsServiceTest.testTitleOnlySearchResolvesRealArtistForAcronymChannel`, отдельный повтор PASS 11/11, код Desktop не менялся. Визуально проверено рендерами Robolectric NATIVE (RU, 360 dp, OBSIDIAN_PULSE и PAPER_INK, в т.ч. 200 % и альбомная ориентация); временный тест рендеров удалён. Телефон и TalkBack — `NOT RUN`.
- 2026-12-09 — ROADMAP `A4` («Teach Mode: одна главная команда на этап»): IMPLEMENTED / AUTOMATED PASS (локально на `codex/release-1.5.1`, коммит `9b28044`). Нижняя панель вынесена в `TeachStageDock.kt` (`TeachStage`: «Выберите фрагмент» → «Сохранить для песни» → «Проверить сайт» с кнопкой «Готово» без сетевой проверки сайта — AGENTS 7.3), «Сузить / Расширить / Убрать лишнее / Сброс» перенесены в сворачиваемый по умолчанию блок «Изменить выделение», предпросмотр — отдельный `TeachSelectionPreviewSheet` (`EditorialSheet`), `TeachModeScreen.kt` сокращён на ~190 строк. Полный прогон: `:app:testPrivateDebugUnitTest` 707/707 PASS (98 классов, вкл. новый `TeachStageDockUiTest` 6/6 RU/EN + 200 % шрифт), `:shared:desktopTest` 317/317 PASS, `:desktop:test` 285/285 (20 skip), `:app:compileCompactDebugKotlin` и `:app:compilePrivateUitestAndroidTestKotlin` PASS. Реальный WebView на физическом устройстве — `NOT RUN`.
- 2026-12-09 — ROADMAP `A1` («Перевод в Teach Mode», `SPEC-TEACH-TRANS-01`): IMPLEMENTED / AUTOMATED PASS (локально на `codex/release-1.5.1`). Тип `TargetContentType.TRANSLATION` рядом с «Текст / Аккорды / LRC», фиксация `trackKey`/названия/исполнителя/целевого языка при открытии и сохранении (AGENTS 7.2), `TeachTranslationParser` (отделение оригинала на двуколоночных страницах с табуляцией, иначе самостоятельный перевод) + `bindManualTranslationToTrack` в `song_translations` без изменения оригинальных текстов и независимо от правил сайта (AGENTS 7.1, 7.3), предпросмотр с языком и источником, необязательное «Искать переводы на <домен> в следующий раз?» на Шаге 3, режим `TRANSLATION` изолирован от каскада текстов и подключён в `AutomaticSongTranslations` через `CustomRuleTranslationLookup`. Полный прогон: `:app:testPrivateDebugUnitTest` 714/714 PASS (99 классов, вкл. `TeachTranslationTest` 6/6 и `TeachStageDockUiTest` 7/7), `:shared:desktopTest` 317/317 PASS, `:desktop:test` 285/285 (20 skip), `:app:compileCompactDebugKotlin` и `:app:compilePrivateUitestAndroidTestKotlin` PASS. Реальный WebView на устройстве — `NOT RUN`.
- 2026-12-09 — ROADMAP `Н2` срез 1 («Автогенератор правила без ручного выделения», `SPEC-TEACH-H2-01`, коммит `c2e179a`): SLICE 1 IMPLEMENTED / AUTOMATED PASS (локально на `codex/release-1.5.1`). Чистая Jsoup-функция `ContentBlockAutoDetector.detect` (режимы `LYRICS`, `CHORDS`, `SYNCED`, `TRANSLATION`), синтез устойчивых CSS-селекторов без `:nth-child` и хешей CSS-in-JS, автоподбор `stripSelectors`, прогон через реальный `CustomRuleLyricsProvider.extractContentJsoup`, строгие отказы `AutoDetectRejection` на каталогах, длинных комментариях, неразмеченных двуязычных таблицах, SPA-оболочках, чужих заголовках и тексте без аккордов/LRC, сквозная интеграция с 2-песенной проверкой `TeachAutoRule.synthesize`. Полный прогон: `:app:testPrivateDebugUnitTest` 725/725 PASS (100 классов, вкл. `ContentBlockAutoDetectorTest` 11/11), `:shared:desktopTest` 317/317 PASS, `:desktop:test` 285/285 (20 skip), `:app:compileCompactDebugKotlin` и `:app:compilePrivateUitestAndroidTestKotlin` PASS.
- 2026-12-09 — ROADMAP `Н2` срез 2 (UI «Подобрать автоматически» и предпросмотр в `TeachModeScreen`, `SPEC-TEACH-H2-01`, коммит `c484df1`): IMPLEMENTED / AUTOMATED PASS (локально на `codex/release-1.5.1`). Кнопка «Подобрать автоматически» (`teach-auto-detect-button`, ≥ 48 dp) на Шаге 1 `TeachStageDock`, локальное чтение HTML страницы из WebView (0 сетевых запросов), `TeachAutoDetectPreviewSheet` на базе `EditorialSheet` (переключение типа `Текст / Аккорды / LRC / Перевод` и языка перевода на том же HTML, строки селектора/уверенности/вырезанных блоков, предпросмотр текста, «Сохранить для песни» → Шаг 3 «Проверить сайт», «Править выделение» → Шаг 2 с подсветкой `window.highlightTeachSelector` в `teach_inspector.js`, локализованные причины всех 9 отказов и «Выбрать вручную»). Полный прогон: `:app:testPrivateDebugUnitTest` 731/731 PASS (101 класс, вкл. новый `TeachAutoDetectUiTest` 6/6 Robolectric NATIVE на реальных фикстурах `amdm`/`amalgama`/`modern` + «плохой» каталог + EN 200 % шрифт, `TeachStageDockUiTest` 7/7, `ContentBlockAutoDetectorTest` 11/11), `:shared:desktopTest` 317/317 PASS, `:desktop:test` 285/285 (20 skip), `:app:compileCompactDebugKotlin` и `:app:compilePrivateUitestAndroidTestKotlin` PASS. Реальный WebView на физическом устройстве — `NOT RUN`.
- 2026-12-09 — `LRX-05` часть 1 (защита каталога хаба правил от отката из `backlog/rules-hub-desktop.md`, коммит `068a7b2`): IMPLEMENTED / AUTOMATED PASS (локально на `codex/release-1.5.1`). В `RulesHubClient` (`:shared`) добавлены `HubWatermarkStore`, `HubError.StaleIndex` и `HubError.VersionDowngrade`, обязательный `generatedAt > 0`; на Android подключён device-only `RulesHubWatermarkStore` (`SharedPreferences("lirix_rules_hub")`, вне бэкапа, `AndroidBackupPolicyTest` 6/6 PASS); `RulesHubInstaller.install` отказывает в установке версии правила ниже установленной (`VersionDowngrade`) до сетевого запроса и без перезаписи (и для активных правил, и для черновиков); в `RulesHubScreen` и `strings_hub.xml` (RU/EN) добавлены понятные сообщения. Полный прогон: `:shared:desktopTest` 319/319 PASS (вкл. `RulesHubClientTest` 8/8), `:app:testPrivateDebugUnitTest` 733/733 PASS (101 класс, вкл. `RulesHubInstallerTest` 10/10, `AndroidBackupPolicyTest` 6/6), `:desktop:test` 285/285 (20 skip), `:app:compileCompactDebugKotlin` и `:app:compilePrivateUitestAndroidTestKotlin` PASS. Физическое устройство — `NOT RUN`; перенос хаба на Desktop (`HUB-DESKTOP`) остаётся в бэклоге.
- 2026-12-09 — `LRX-04` срез 1 (ручная правка жанра и перенос `track_metadata` в архив, `backlog/track-metadata-genre-mood.md`, коммит `23d58b6`): IMPLEMENTED / AUTOMATED PASS (локально на `codex/release-1.5.1`, без миграций Room v16). Ручной жанр (`genre=user` в `TrackMetadataEntity.sources`, `applyManualGenre` / `mergeWithAutomatic` / `stripAutomaticCatalogData`) защищён от перезаписи в `TrackMetadataCoordinator.lookup` и при очистке кеша каталогов в `TrackDataSettingsDialog` (AGENTS 7.1); `LibraryArchive` экспортирует и сливает `trackMetadata` (`@EncodeDefault(NEVER)` сохраняет SHA-256 старых архивов v1/v2) с приоритетом ручного жанра; в `TrackInfoDialog` / `TrackMetadataSection` (`NowPlayingScreen`, `LyricsViewerDialog`) добавлен inline-редактор жанра с RU/EN строками в `UiMessageCatalog`. Полный прогон: `:shared:desktopTest` 327/327 PASS (вкл. `TrackMetadataArchiveAndManualGenreTest` 8/8, `TrackInfoPresentationTest` 12/12), `:app:testPrivateDebugUnitTest` 737/737 PASS (101 класс, вкл. `TrackMetadataCoordinatorTest` 15/15, `TrackInfoSheetUiTest` 7/7), `:desktop:test` 285/285 (20 skip; `TrackMetadataStorageDesktopTest` 6/6), `:app:compileCompactDebugKotlin` и `:app:compilePrivateUitestAndroidTestKotlin` PASS.
- 2026-12-09 — `LRX-04` срез 2 (Desktop-настройки/загрузка метаданных и ручная правка жанра в `:desktop`, `backlog/track-metadata-genre-mood.md`): IMPLEMENTED / AUTOMATED PASS (локально на `codex/release-1.5.1`). Добавлены `DesktopTrackMetadataSettings` (opt-in по умолчанию `false`, валидация 32-hex ключа Last.fm) и `DesktopTrackMetadataCoordinator` (20 с прослушивания, 30 запросов/час, 7 дней повтора, отзыв согласия в полёте, приоритет ручного жанра AGENTS 7.1, очистка кеша с сохранением ручных жанров), подключены в `Main.kt` (только активно играющий трек) и `DesktopWorkspace.kt` (раздел «Данные о треках» в настройках + `metadata` и `onSaveManualGenre` в `TrackInfoDialog`, RU/EN в `UiMessageCatalog`). Полный прогон: `:shared:desktopTest` 327/327 PASS, `:desktop:test` 292/292 PASS (20 skip; новый `DesktopTrackMetadataTest` 7/7 PASS; при первом запуске под параллельной компиляцией упал сторонний `UnalignedTranslationPanelTest`, повторный полный прогон 292/292 PASS), `:app:testPrivateDebugUnitTest` 737/737 PASS, `:app:compileCompactDebugKotlin` и `:app:compilePrivateUitestAndroidTestKotlin` PASS. Замер на реальной медиатеке, живая Desktop-сессия и телефон — `NOT RUN`.
- 2026-12-09 — `LRX-05` часть 2 / `HUB-DESKTOP` срез 1 (общий движок правил сайтов в `:shared` и выполнение на Desktop, `backlog/rules-hub-desktop.md`): SLICE 1 IMPLEMENTED / AUTOMATED PASS (локально на `codex/release-1.5.1`). `RuleNetwork` (`RuleUrlPolicy`, `RuleHttpClient`), `RuleCandidateRanker` и `SiteRuleEngine` перенесены в `shared/src/jvmShared/kotlin/com/lirix/app/feature/lyrics/` без Android-зависимостей (`kotlinx.serialization.json` + Jsoup, инъектируемый `RuleRenderer`); Android `CustomRuleLyricsProvider` стал тонким адаптером над `SiteRuleEngine`; Desktop (`DesktopCustomSources.resolveOutcome` + `DesktopLyricsService`) выполняет активные правила (`LYRICS`, `SYNCED` с `lrcLines`/`syncedToPlain`, `CHORDS`, `MIXED`) через общий движок с `RuleUrlPolicy`, пропускает `DRAFT`/`TRANSLATION` и защищает локальные однопесенные привязки. Полный прогон: `:shared:desktopTest` 334/334 PASS (49 классов, вкл. новый `SiteRuleEngineTest` 7/7 с вредоносными фикстурами `hub/malicious`), `:shared:rulesCliJar` PASS, `:desktop:test` 276/276 выполненных PASS (296 всего, 20 предсущ. live skip; новый `DesktopSiteRuleExecutionTest` 4/4 PASS), `:app:testPrivateDebugUnitTest` 737/737 PASS (101 класс), `:app:compileCompactDebugKotlin` и `:app:compilePrivateUitestAndroidTestKotlin` PASS. Экран хаба на Desktop (`HUB-DESKTOP` срез 2) и живая Desktop-сессия — `NOT RUN` / в бэклоге.
- 2026-12-10 — `LRX-05` / `HUB-DESKTOP` срез 2 (установщик правил из хаба в `:shared` и экран «Хаб правил» на Desktop, `backlog/rules-hub-desktop.md`, коммит `ed554ee`): IMPLEMENTED / AUTOMATED PASS (локально на `codex/release-1.5.1`). `HubHttpTransport` перенесён в `:shared/jvmShared`, добавлены общие `SiteRuleProbes` и `SharedRulesHubInstaller` (`kotlinx.serialization.json` + Room KMP: установка черновиком `DRAFT`, проверка на 3 песнях медиатеки, отказ при дублирующемся блоке/несовпадении, защита от даунгрейда версии `VersionDowngrade`, защита изменённых пользователем правил `ChangedByUser` и выключенных `UpdatedStaysOff` по AGENTS 7.1). На Desktop реализованы `DesktopRulesHubWatermarkStore` (монотонная защита от отката каталога в `Preferences`), `DesktopRulesHubController` (ленивая загрузка каталога только при открытии окна, `APP_VERSION_CODE = 22`) и `DesktopRulesHubDialog` / `DesktopRulesHubContent` (поиск, чипы режимов, статусы, inline-подтверждение «Включить всё равно?», RU/EN в `UiMessageCatalog`), подключённый в раздел «Хаб правил» настроек `DesktopWorkspace`. Полный прогон: `:shared:desktopTest` 342/342 PASS (50 классов, вкл. новый `SharedRulesHubInstallerTest` 8/8 с отказом всех 25 фикстур `hub/malicious`), `:shared:rulesCliJar` PASS, `:desktop:test` 280/280 выполненных PASS (300 всего, 20 предсущ. live skip; новый `DesktopRulesHubTest` 4/4, вкл. Compose `ImageComposeScene` UI-тест), `:app:testPrivateDebugUnitTest` 737/737 PASS (101 класс), `:app:compileCompactDebugKotlin` и `:app:compilePrivateUitestAndroidTestKotlin` PASS. Живая Desktop-сессия и телефон — `NOT RUN`.
- 2026-12-10 — Пересборка `app-private-debug.apk` с `ed554ee`: `:app:assemblePrivateDebug` **PASS** (41 s). Артефакт: `app/build/outputs/apk/private/debug/app-private-debug.apk`, размер `136 456 581` байт, SHA-256 `c3ea8aca18e7406ced81b09331d8048af5a80eec364a6a3538b6d81733e555e4`. Установка на физический телефон и живая приёмка — `NOT RUN` (ждут ОК владельца).
- 2026-12-10 — `LRX-11` / `ROADMAP B7` (локальная диагностика без телеметрии с ручным экспортом отчёта, коммит `8f259c9`): IMPLEMENTED / AUTOMATED PASS (локально на `codex/release-1.5.1`). В `:shared/jvmShared` добавлены `DiagnosticRedactor` (маскирует тексты песен, LRC, названия треков/артистов, query/userinfo URL, токены, 32-hex ключи, e-mail и локальные пути до записи в память) и кольцевой буфер `DiagnosticBuffer`/`DiagnosticLog` (200 записей `WARN`/`ERROR` без автоотправки); подключены `LirixLog` (Android/Desktop) и `LirixApp.DiagnosticTimberTree`. На Android добавлен `DiagnosticsDialog` (`EditorialSheet`, «Поделиться отчётом» через `FileProvider`, «Очистить журнал», RU/EN в `strings.xml`) в `SettingsScreen`; на Desktop — раздел «Диагностика» в `DesktopSettingsPanel` (сохранение `.txt` через `DesktopFiles.choose`, очистка журнала, RU/EN в `UiMessageCatalog`). Полный прогон: `:shared:desktopTest` 347/347 PASS (`DiagnosticLogTest` 5/5), `:desktop:test` 281/281 выполненных PASS (301 всего, 20 skip; `DesktopDiagnosticsTest` 1/1), `:app:testPrivateDebugUnitTest` 740/740 PASS (102 класса; `DiagnosticsUiTest` 3/3), `:app:compileCompactDebugKotlin` и `:app:compilePrivateUitestAndroidTestKotlin` PASS. Живой Android share-sheet и Desktop UI — `NOT RUN`.
- 2026-12-10 — `LRX-11` / `ROADMAP B4` (еженедельный CI-мониторинг здоровья источников `.github/workflows/source-health.yml`): IMPLEMENTED / VALIDATED LOCALLY (локально на `codex/release-1.5.1`). Добавлен workflow только на `schedule` (`17 4 * * 1` UTC) и `workflow_dispatch` (не блокирует PR/сборки): запускает `:desktop:test --rerun` строго по 15 live-тестам источников (`SourceExpansionLiveTest` 12 с `LIRIX_SOURCE_LIVE=1`, `LiveTranslationSourcesTest` 2 и `MultilingualTranslationTest.liveMetadataOnlySearchAndLoadAllTargetLanguages` 1 с `LIRIX_TRANSLATIONS_LIVE=1`, исключая 5 локальных генераторов превью), формирует санитизированную сводку из JUnit XML без текстов песен/query-параметров и открывает/обновляет (или закрывает при восстановлении) дедуплицированный issue с меткой `source-health`. Локальная проверка: YAML + Python AST **PASS**, self-test парсера и редактора **PASS**, офлайн-прогон точного Gradle-фильтра (`--rerun --tests ...` без live-флагов) **PASS** (`15/15` выбрано и пропущено чисто за 18 s, 0 падений). Живой запуск в GitHub Actions — `NOT RUN` (нет `push`).
- 2026-12-10 — `LRX-11` / `ROADMAP B6` срез 1 (вынесение рендерера телесуфлёра и плеера текста из `NowPlayingScreen.kt`): IMPLEMENTED / AUTOMATED PASS (локально на `codex/release-1.5.1`). `RenderTeleprompterContent`, `HighFidelityKaraokePlayer` и `PlainLyricsReadingView` вынесены без изменения поведения и сигнатур (`package com.lirix.app.ui`) в `app/src/main/java/com/lirix/app/ui/NowPlayingTeleprompter.kt`, а неиспользуемые импорты очищены; `NowPlayingScreen.kt` сокращён с 1964 до 1428 строк (~27%). Проверка: `:app:testPrivateDebugUnitTest` **740/740 PASS** (102 класса, 0 fail, 0 skip), `:app:compileCompactDebugKotlin` **PASS**, `:app:compilePrivateUitestAndroidTestKotlin` **PASS**. Остаётся для следующих срезов `B6`: дальнейшая декомпозиция `NowPlayingScreen.kt` (1428 стр.) и `TeachModeScreen.kt` (1464 стр., например `SaveRuleDialog`).
- 2026-12-10 — `LRX-11` / `ROADMAP B6` срез 2 (вынесение `SaveRuleDialog` из `TeachModeScreen.kt`, коммит `d96bc65`): IMPLEMENTED / AUTOMATED PASS (локально на `codex/release-1.5.1`). `SaveRuleDialog`, `RulePreview`, `outcomeMessage` и `TargetContentType.typeName` вынесены без изменения поведения и сигнатур (`package com.lirix.app.ui`) в `app/src/main/java/com/lirix/app/ui/SaveRuleDialog.kt`, а неиспользуемые импорты очищены; `TeachModeScreen.kt` сокращён с 1464 до 1156 строк (~21%). Проверка: `:app:testPrivateDebugUnitTest` **740/740 PASS** (102 класса, 0 fail, 0 skip), `:app:compileCompactDebugKotlin` **PASS**, `:app:compilePrivateUitestAndroidTestKotlin` **PASS**. Остаётся для следующих срезов `B6`: дальнейшая декомпозиция `NowPlayingScreen.kt` (1428 стр.) и `TeachModeScreen.kt` (1156 стр.).
- 2026-12-10 — `LRX-11` / `ROADMAP B6` срез 3 (вынесение хоста модальных диалогов `NowPlayingDialogs` из `NowPlayingScreen.kt`, коммит `3f24369`): IMPLEMENTED / AUTOMATED PASS (локально на `codex/release-1.5.1`). Все 9 модальных диалогов и bottom sheets (`TrackInfoDialog`, `OverlayPermissionDialog`, `TimingCalibrationDialog`, `KaraokeStudioDialog`, `LrcHubReportDialog`, `EditLyricsDialog`, `ShareFormatDialog`, `DeviceConnectBottomSheet`, `RomanizationModeDialog`) вынесены без изменения поведения и сигнатур (`package com.lirix.app.ui`) в `app/src/main/java/com/lirix/app/ui/NowPlayingDialogs.kt`, неиспользуемые импорты очищены; `NowPlayingScreen.kt` сокращён с 1428 до 1273 строк (~11%, суммарно с 1964 до 1273 — ~35%). Проверка: `:app:testPrivateDebugUnitTest` **740/740 PASS** (102 класса, 0 fail, 0 skip), `:app:compileCompactDebugKotlin` **PASS**, `:app:compilePrivateUitestAndroidTestKotlin` **PASS**. Остаётся для следующих срезов `B6`: дальнейшая декомпозиция `NowPlayingScreen.kt` (1273 стр.) и `TeachModeScreen.kt` (1156 стр.).
- 2026-12-10 — `LRX-11` / `ROADMAP B6` срез 4 (вынесение портретного пульта `NowPlayingPortraitDeck` из `NowPlayingScreen.kt`, коммит `c1a1210`): IMPLEMENTED / AUTOMATED PASS (локально на `codex/release-1.5.1`). Портретный макет `TASK-UI-MOB-02` (верхняя панель, метаданные/избранное, область суфлёра с двойным тапом и TalkBack customAction, трекбар времени, индикатор задержки `player-sync-offset-indicator`, селектор режима и панель транспорта) вынесен без изменения поведения, семантики и захватов `trackKey` (`package com.lirix.app.ui`) в `app/src/main/java/com/lirix/app/ui/NowPlayingPortraitDeck.kt`, неиспользуемые импорты очищены; `NowPlayingScreen.kt` сокращён с 1273 до 977 строк (~23%, суммарно с 1964 до 977 — **~50%**). Проверка: `:app:testPrivateDebugUnitTest` **740/740 PASS** (102 класса, 0 fail, 0 skip), `:app:compileCompactDebugKotlin` **PASS**, `:app:compilePrivateUitestAndroidTestKotlin` **PASS**. Остаётся для следующих срезов `B6`: `TeachModeScreen.kt` (1156 стр.) и при необходимости дальнейшее дробление `NowPlayingScreen.kt` (977 стр.).
- 2026-12-10 — `LRX-11` / `ROADMAP B6` срез 5 (вынесение хоста диалогов и WebView HTML-хелперов `TeachModeDialogs` из `TeachModeScreen.kt`, коммит `85a7556`): IMPLEMENTED / AUTOMATED PASS (локально на `codex/release-1.5.1`). `TeachSelectionPreviewSheet`, `TeachAutoDetectPreviewSheet`, `pendingReplace` `AlertDialog`, `SaveRuleDialog`, `ExportRuleDialog`, `ImportRuleDialog`, `PendingReplace` и хелперы `safePageHtml` / `readPageHtml` / `injectInspector` вынесены без изменения поведения и захватов `boundTrack` (`package com.lirix.app.ui`) в `app/src/main/java/com/lirix/app/ui/TeachModeDialogs.kt`, неиспользуемые импорты очищены; `TeachModeScreen.kt` сокращён с 1156 до 1011 строк (~13%, суммарно с 1464 до 1011 — **~31%**). Проверка: `:app:testPrivateDebugUnitTest` **740/740 PASS** (102 класса, 0 fail, 0 skip), `:app:compileCompactDebugKotlin` **PASS**, `:app:compilePrivateUitestAndroidTestKotlin` **PASS**. Остаётся для следующих срезов `B6`: при необходимости дальнейшее дробление `TeachModeScreen.kt` (1011 стр., напр. `TeachAddressBar`) и `NowPlayingScreen.kt` (977 стр.).
- 2026-12-10 — `LRX-11` / `ROADMAP B6` срез 6 (вынесение шапки, меню действий, баннера устаревшего правила и адресной строки `TeachBrowserHeader` из `TeachModeScreen.kt`, коммит `bb5dff8`): IMPLEMENTED / AUTOMATED PASS (локально на `codex/release-1.5.1`). Верхняя панель, `DropdownMenu`, баннер устаревшего правила и сворачиваемая адресная строка вынесены без изменения поведения и семантики (`package com.lirix.app.ui`) в `app/src/main/java/com/lirix/app/ui/TeachBrowserHeader.kt`, неиспользуемые импорты очищены; `TeachModeScreen.kt` сокращён с 1011 до 745 строк (~26%, суммарно с 1464 до 745 — **~49%**). Проверка: `:app:testPrivateDebugUnitTest` **740/740 PASS** (102 класса, 0 fail, 0 skip), `:app:compileCompactDebugKotlin` **PASS**, `:app:compilePrivateUitestAndroidTestKotlin` **PASS**. Оба крупных экрана (`NowPlayingScreen.kt` 977 стр., `TeachModeScreen.kt` 745 стр.) сокращены примерно вдвое.
- 2026-12-10 — `LRX-11` / `ROADMAP B6` срез 7 (вынесение `TeachJsBridge` и WebView-панели `TeachWebViewPane` из `TeachModeScreen.kt`): IMPLEMENTED / AUTOMATED PASS (локально на `codex/release-1.5.1`). `TeachJsBridge` и встроенный `AndroidView(WebView)` с `WebViewClient` и защитой схем URL вынесены без изменения поведения (`rememberUpdatedState` для живых флагов `isInspectorMode`/`currentUrl`, `package com.lirix.app.ui`) в `app/src/main/java/com/lirix/app/ui/TeachWebViewPane.kt`, неиспользуемые импорты очищены; `TeachModeScreen.kt` сокращён с 745 до 599 строк (~20%, суммарно с 1464 до 599 — **~59%**). Проверка: `:app:testPrivateDebugUnitTest` **740/740 PASS** (102 класса, 0 fail, 0 skip), `:app:compileCompactDebugKotlin` **PASS**, `:app:compilePrivateUitestAndroidTestKotlin` **PASS**.
- 2026-12-11 — Wrapped: слайды историй строго в один экран (без прокрутки, масштаб при нехватке места, отступ под полоску жестов MIUI) и «Поделиться» отправляет сами слайды картинками 9:16 1080×1920 (`f571089`). `:app:testPrivateDebugUnitTest` **740/740 PASS**, компиляция compact/androidTest **PASS**; на телефоне проверена вёрстка слайдов 2–6, отправка NOT RUN.
- 2026-12-11 — Релиз по «да» владельца. Тег `v1.5.5` (`fcdb5de`, vc 23): CI упал на `:shared:desktopTest` (`ListeningIntervalsTest`: будущий переход Гаваны 2026 после обновления tzdata на раннере), релиз не создан, тег оставлен без переписывания. Тест переведён на переход 2019 года; выпуск как **v1.5.6** (`vc 24`, заметки `releases/v1.5.6.md`). DEVICE: приёмка по `intake/DEVICE_ACCEPTANCE_TEACH_HUB_20261118.md` NOT RUN.
- 2026-12-11 — Выпуск **v1.5.6 опубликован** (тег на `c460ea4`, CI `48743176547` success): `lirix-v1.5.6-private.apk`, `lirix-v1.5.6-compact.apk`, Windows 1.4.0, SHA256SUMS. Контрольные суммы сверены, сертификат 3473248e…bdeb (прежний), `versionCode 24`. Перед тегом локально: `:app:testPrivateDebugUnitTest` 740/740, `:app:testCompactDebugUnitTest` 735/735, `:shared:desktopTest` 347/347. DEVICE NOT RUN.
