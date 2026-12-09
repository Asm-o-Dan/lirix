# SPEC-TEACH-TRANS-01 — Перевод в Teach Mode (ROADMAP A1)

- Статус: **IMPLEMENTED / AUTOMATED PASS / DEVICE NOT RUN**
- Уровень: 2 (новый тип привязки в Teach Mode, запись в `song_translations`, режим `TRANSLATION` для правил сайта)
- Дата: 2026-12-09
- Основание: `.sdd/intake/ROADMAP_20261109.md` (строка A1), `.sdd/intake/LIRIX_LIBRARY_TEACH_20261107.md` (§2)
- Миграции Room: **не требуются** (используются существующие `song_translations` и `custom_lyrics_rules` v2).

## 1. Контракт и инварианты

1. **Фиксация цели при открытии (`AGENTS.md` §7.2):** при открытии `TeachModeScreen` фиксируются `trackKey`, название, исполнитель (`boundTrack`) и начальный целевой язык (`boundTargetLanguage`, из `lirix_translations` / `target_language`). При нажатии «Сохранить для песни» целевой трек и выбранный язык захватываются в момент действия — смена трека в плеере или изменение глобального языка во время сохранения не перенаправляют запись.
2. **Независимость ручной привязки (`AGENTS.md` §7.3):** сохранение перевода в `song_translations` (`TeachModeBindingHelper.bindManualTranslationToTrack`) выполняется локально в транзакции Room, не требует сети и никогда не зависит от успеха проверки/создания правила сайта. Оригинальный текст, LRC и аккорды в `lyrics_cache` / `music_tracks` при сохранении перевода не изменяются (`AGENTS.md` §7.1).
3. **Разбор и предпросмотр до сохранения:**
   - В `TeachStageDock` тип «Перевод» стоит рядом с «Текст», «Аккорды» и «LRC» и открывает выбор целевого языка (`ru`, `en`, `es`, `pt`, `zh`).
   - Предпросмотр (`TeachSelectionPreviewSheet`) показывает текст перевода, выбранный язык и домен источника до сохранения.
   - `TeachTranslationParser.buildDocument`: для явных двуколоночных страниц (строки с табуляцией `оригинал\tперевод` не менее чем в 60 % непустых строк) отделяет оригинал (`aligned = true`); при отсутствии достоверного построчного соответствия сохраняет перевод самостоятельным текстом (`original = ""`, `aligned = false`).
4. **Необязательное обучение сайта («Искать на этом сайте в следующий раз»):**
   - После успешного сохранения перевода `TeachStageDock` переходит на Шаг 3 (`CHECK_SITE`), предлагая «Проверить сайт» или «Готово» без сетевых запросов.
   - Правила режима `TRANSLATION` хранят `content.mode = "TRANSLATION"` и `content.targetLanguage` в JSON схемы v2.
   - Изоляция каскада текстов: `CustomRuleLyricsProvider.getLyrics` немедленно возвращает пустой результат для правил с `mode == "TRANSLATION"`, поэтому правила переводов никогда не подменяют оригинальный текст или аккорды.
   - В `AutomaticSongTranslations` (Android `NowPlayingScreen`) активные правила `TRANSLATION` для целевого языка пробуются перед встроенными провайдерами, но никогда не заменяют уже сохранённый перевод пользователя (`AGENTS.md` §7.1).
   - В `TeachAutoRule.judgeProbe` для режима `TRANSLATION` пробный трек проверяется на отличие от обученного блока и минимальную длину (не сравнивается с `knownText` на языке оригинала).

## 2. Критерии приёмки

| № | Сценарий | Проверка |
|---|---|---|
| T1 | Русская песня → английский перевод (`language = "en"`): сохранение в `song_translations` с атрибуцией и URL, оригинальный текст не тронут | `TeachTranslationTest` (Room) |
| T2 | Две песни с одинаковым названием (разные `trackKey` / исполнители): запись идёт строго в захваченный `trackKey` | `TeachTranslationTest` (Room) |
| T3 | Двуязычный блок с табуляцией → `aligned = true` с отделённым оригиналом; обычный блок → `aligned = false` | `TeachTranslationTest` |
| T4 | Ошибка сети / провал проверки правила после успешного ручного сохранения: ручной перевод остаётся сохранённым в `song_translations` | `TeachTranslationTest` + `TeachAutoRule` |
| T5 | Старые правила (`LYRICS`, `CHORDS`, `SYNCED`, `MIXED`) работают без изменений; `TRANSLATION`-правило не срабатывает в каскаде обычных текстов | `TeachTranslationTest`, `TeachRule*Test`, `SyncedRuleTest`, `RuleValidatorTest` |
| T6 | UI Teach Mode: выбор «Перевод», переключение целевого языка, предпросмотр с языком и источником, Шаг 3 «Искать на этом сайте в следующий раз» / «Готово», RU/EN, ≥ 48 dp | `TeachStageDockUiTest` (Robolectric NATIVE) |
| T7 | Проверка в реальном WebView на устройстве | `NOT RUN` (нет подключённого устройства) |
