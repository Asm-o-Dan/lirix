# SPEC-TEACH-H2-01 — Автоопределение блока текста и аккордов (ROADMAP Н2, срезы 1–2)

- Статус: **IMPLEMENTED (Slice 1: pure Jsoup detector + Slice 2: TeachMode UI & preview) / DEVICE NOT RUN**
- Уровень: 2 (генерация селекторов для недоверенных страниц, риск ложных правил — AGENTS §7.4, §9)
- Дата: 2026-12-09
- Основание: `.sdd/intake/ROADMAP_ADDENDUM_20261113.md` (§Н2)
- Модули / файлы:
  - `app/src/main/java/com/lirix/app/feature/lyrics/ContentBlockAutoDetector.kt`
  - `app/src/main/java/com/lirix/app/ui/TeachAutoDetectSheet.kt`
  - `app/src/main/java/com/lirix/app/ui/TeachStageDock.kt`
  - `app/src/main/java/com/lirix/app/ui/TeachModeScreen.kt`
  - `app/src/main/assets/teach_inspector.js`
- Миграции Room: **не требуются**.

## 1. Назначение (срез 1)

Чистая детерминированная функция на Jsoup без сетевых запросов (`ContentBlockAutoDetector.detect(html, mode, trackTitle, trackArtist)`), которая по HTML страницы песни:
1. Оценивает кандидаты по плотности строк, длине строк, доле ссылок, переносам (`<br>`, `<pre>`, блочные строки), совпадению с названием песни в заголовке страницы; для `CHORDS` — по доле строк с музыкальными аккордами и предпочтению `<pre>` / моноширинных блоков; для `SYNCED` — через строгую проверку `CustomRuleLyricsProvider.normalizeSynced`.
2. Синтезирует **устойчивый CSS-селектор** (по семантическому атрибуту `itemprop`/`data-*`, стабильному `id`, стабильному классу без CSS-in-JS хэшей или связке `<родитель с классом> > <тег>:not([class])` — без хрупких позиционных `:nth-child` / `:nth-of-type`), валидный по `RuleValidator` и `CustomRuleLyricsProvider.isParsableSelector`.
3. Находит вложенные шумовые элементы (реклама, баннеры, подсказки, кнопки, формы) и формирует список `stripSelectors`.
4. Прогоняет найденные `contentSelector` и `stripSelectors` через реальный `CustomRuleLyricsProvider.extractContentJsoup(...)`, чтобы оценка строилась по фактическому выходу движка правил.
5. **Отказывается с типизированной причиной (`AutoDetectRejection`)** вместо создания мусорного правила (AGENTS §7.4):
   - `EMPTY_PAGE` — пустой HTML или страница без текста (в т.ч. SPA-оболочка до скриптов).
   - `TITLE_MISMATCH` — название целевой песни не найдено в `<title>` / заголовках страницы.
   - `SONG_LIST_PAGE` — страница похожа на каталог/выдачу поиска (высокая доля ссылок `linkTextRatio >= 0.45` или `linkLineRatio >= 0.50`).
   - `COMMENTS_DOMINANT` — области комментариев/отзывов исключены из кандидатов, а отдельного песенного блока на странице нет.
   - `BILINGUAL_AMBIGUOUS` — двухколоночная таблица/строки «оригинал + перевод», когда для `LYRICS` (или неразмеченного `TRANSLATION`) нельзя однозначно выделить одну колонку без смешивания двух языков.
   - `NO_CHORDS_FOUND` — запрошен режим `CHORDS`, но на странице нет блока с достаточной долей строк аккордов.
   - `NO_SYNCED_LRC_FOUND` — запрошен режим `SYNCED`, но на странице нет валидного монотонного LRC-блока.
   - `UNSTABLE_SELECTOR` — найденный блок не имеет устойчивого селектора без позиционных индексов.
   - `LOW_CONFIDENCE` — ни один кандидат не преодолел порог уверенности.

## 2. Критерии приёмки среза 1

| № | Сценарий | Ожидаемый результат | Проверка |
|---|---|---|---|
| H2-1 | `fixtures/rules/amdm/song.html` (`CHORDS`) | Селектор `pre.b-podbor__text`, `stripSelectors` включает `.podbor-tip`, извлечённый текст равен `amdm/expected.txt` | `ContentBlockAutoDetectorTest` |
| H2-2 | `fixtures/rules/modern/song.html` (`LYRICS`, 2 контейнера с рекламой между ними и внутри) | Селектор `div[data-lyrics-container="true"]`, `stripSelectors` включает `.SidebarAd`, извлечённый текст равен `modern/expected.txt` | `ContentBlockAutoDetectorTest` |
| H2-3 | `fixtures/rules/international/song.html` (`LYRICS`, голый `<div>` внутри колонки) | Устойчивый селектор без `:nth-child` (`div.col-xs-12.col-lg-8 > div:not([class])`), извлечённый текст равен `international/expected.txt` | `ContentBlockAutoDetectorTest` |
| H2-4 | `fixtures/rules/amalgama/song.html` (`TRANSLATION` vs `LYRICS`) | Для `TRANSLATION` — `#click_area` + `stripSelectors` включает `.original`, текст равен `amalgama/expected.txt`; для `LYRICS` — отказ `BILINGUAL_AMBIGUOUS` (не смешивает две колонки) | `ContentBlockAutoDetectorTest` |
| H2-5 | `fixtures/rules/lrcsite/song.html` (`SYNCED`) | Селектор `pre.lrc`, валидный LRC, равен `lrcsite/expected.lrc` | `ContentBlockAutoDetectorTest` |
| H2-6 | Плохая страница: список песен вместо текста | `Rejected(SONG_LIST_PAGE)` | `ContentBlockAutoDetectorTest` |
| H2-7 | Плохая страница: комментарии длиннее текста (без блока текста) | `Rejected(COMMENTS_DOMINANT)` | `ContentBlockAutoDetectorTest` |
| H2-8 | Плохая страница: две безымянные колонки «оригинал + перевод» | `Rejected(BILINGUAL_AMBIGUOUS)` | `ContentBlockAutoDetectorTest` |
| H2-9 | Плохая страница: динамическая пустая SPA (`modern/song_dynamic.html`), чужое название, обычный текст при запросе `CHORDS` | Типизированный отказ (`EMPTY_PAGE` / `LOW_CONFIDENCE`, `TITLE_MISMATCH`, `NO_CHORDS_FOUND`) | `ContentBlockAutoDetectorTest` |
| H2-10 | Связка с `TeachAutoRule.synthesize`: найденный без ручного выделения селектор + проверка на второй песне | Правило активируется при прохождении 2 песен и остаётся черновиком при сбое второй песни | `ContentBlockAutoDetectorTest` |

## 3. UI-срез (срез 2 — `TeachStageDock`, `TeachAutoDetectSheet`, `TeachModeScreen`)

1. На Шаге 1 (`TeachStage.SELECT`) рядом с кнопкой ручного выбора «Выберите фрагмент» отображается кнопка **«Подобрать автоматически»** (`teach-auto-detect-button`, зона касания ≥ 48 dp, активна, когда открыта страница целевого сайта с непустым доменом).
2. По нажатию экран локально читает HTML текущей открытой страницы из WebView (0 сетевых запросов) и вызывает `ContentBlockAutoDetector.detect(html, contentType.ruleMode, boundTrack?.title, boundTrack?.artist)` на `Dispatchers.Default`.
3. Результат открывается в редакционном листе **`TeachAutoDetectPreviewSheet`** (`EditorialSheet`):
   - Переключатель типа (`Текст` / `Аккорды` / `LRC` / `Перевод` + чипы языка для `Перевод`) позволяет мгновенно пересчитать автоподбор на том же HTML без повторной загрузки страницы.
   - При `Detected`: показываются домен, число строк, уверенность, CSS-селектор, число убранных шумовых блоков (`stripSelectors`) и предпросмотр извлечённого текста. Главная кнопка «Сохранить для песни» (или «Использовать блок» без целевого трека) применяет выделение (подсвечивая блок на странице через `window.highlightTeachSelector`), запускает стандартную ручную привязку с сохранением инвариантов 7.1–7.3 и переходит на Шаг 3 («Проверить сайт» → 2-песенная проверка `TeachAutoRule`). Кнопка «Править выделение» переносит найденный блок на Шаг 2 для ручной доводки («Сузить / Расширить / Убрать лишнее»).
   - При `Rejected(reason)`: показывается понятное локализованное объяснение причины отказа (покрыты все 9 значений `AutoDetectRejection`), кнопка сохранения скрыта, главная кнопка «Выбрать вручную» переводит в ручной инспектор.

| № | Сценарий UI-среза | Ожидаемый результат | Проверка |
|---|---|---|---|
| H2-UI-1 | Шаг 1 (`TeachStageDock`): домен пуст / задан / идёт подбор | Кнопка «Подобрать автоматически» ≥ 48 dp отключена без домена, активна на сайте, показывает индикатор во время подбора | `TeachAutoDetectUiTest` |
| H2-UI-2 | Реальная фикстура `amdm/song.html` (`CHORDS`) | Предпросмотр показывает `pre.b-podbor__text`, убранный блок `.podbor-tip` и текст `amdm/expected.txt`; «Сохранить для песни» и «Править выделение» вызывают нужные колбэки | `TeachAutoDetectUiTest` |
| H2-UI-3 | Интерактивная смена типа на `amalgama/song.html` | В `LYRICS` — отказ `BILINGUAL_AMBIGUOUS` + «Выбрать вручную»; переключение чипа на «Перевод» сразу находит `#click_area` и текст `amalgama/expected.txt` | `TeachAutoDetectUiTest` |
| H2-UI-4 | Реальная фикстура `modern/song.html` (`LYRICS` ↔ `CHORDS`) | В `CHORDS` — отказ `NO_CHORDS_FOUND`; возврат на `LYRICS` показывает `div[data-lyrics-container="true"]` и `modern/expected.txt` | `TeachAutoDetectUiTest` |
| H2-UI-5 | Плохие страницы (список песен, комментарии, пустой HTML) | Понятная причина отказа без кнопки сохранения, «Выбрать вручную» ≥ 48 dp запускает ручной выбор | `TeachAutoDetectUiTest` |
| H2-UI-6 | EN-локаль и крупный шрифт 200 % + полнота всех 9 отказов | Все действия доступны и ≥ 48 dp; все 9 `AutoDetectRejection` имеют непустые локализованные тексты RU/EN | `TeachAutoDetectUiTest` |

## 4. Вне рамок автоматических проверок

Проверка реального WebView и живых сайтов на физическом устройстве (помечено `NOT RUN`).
