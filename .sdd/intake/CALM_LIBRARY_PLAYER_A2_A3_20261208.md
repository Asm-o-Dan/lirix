# Спокойная медиатека и плеер — ROADMAP A2 + A3 (2026-12-08)

Уровень: 1 (одна зона — Android UI; схема Room, контракты между зонами и формат хранения не меняются).
Основание: `intake/ROADMAP_20261109.md` (этап A, строки A2 и A3), `backlog/library-swipe-semantics.md`, `backlog/duplicate-player-editor-actions.md`.
Статус: IMPLEMENTED / AUTOMATED PASS / DEVICE NOT RUN (локально на `codex/release-1.5.1`).

## Результат
- A2. Первый экран медиатеки: строка 1 — поле поиска и одно меню «⋮» (убранные треки, чёрный список, настройки); строка 2 — «Треки/Исполнители» · фильтр · счётчик. Фрагмент совпадения в тексте песни показывается только при непустом запросе. У строк треков нет свайп-действий (горизонтальный свайп — навигация по вкладкам); действия над треком — через «⋮» строки, долгое нажатие (`TrackActionBottomSheet`) и TalkBack `customActions`. «Убрать из медиатеки» — долговременная запись `LibraryExclusions` с Snackbar «Отменить» и восстановлением из меню; аудио, история, тексты и заметки не удаляются. Фильтры «Караоке»/«Офлайн» и значки строк учитывают кеш текстов (правки редактора, студии и Teach Mode видны сразу); одни заметки пользователя не считаются текстом песни.
- A3. Плеер: для песни без таймингов — значок «без таймингов» и одна заметная кнопка «Синхронизировать»; «Редактировать», «Студия», «Копировать» — в меню «⋮» («Студия» скрыта, пока видна встроенная кнопка синхронизации); одна строка метаданных `Исполнитель, «Альбом» · статус`. Редактор текста: одно действие завершения «Готово»; «Закрыть», dismiss и системный Back закрывают сразу без правок, а при несохранённых правках спрашивают («Продолжить» / «Сбросить»). Редактор заметок: одно действие завершения (подсказка поля больше не дублирует «Готово»). Сохранение всегда идёт в трек, захваченный при открытии редактора (AGENTS 7.2).

## Критерии приёмки
- [x] На первом экране медиатеки: строка поиска + одна строка фильтра; инструменты — в меню (A2).
- [x] Зоны касания интерактивных элементов медиатеки и редактора ≥ 48 dp (A2).
- [x] Фрагмент совпадения только при непустом запросе (A2).
- [x] Удаление из медиатеки долговременное, отменяется «Отменить» и восстанавливается из меню; лайк сохраняется и отражается в фильтре (backlog `library-swipe-semantics`).
- [x] Одно действие завершения в каждом редакторе; понятный Back при несохранённых правках (A3, backlog `duplicate-player-editor-actions`).
- [x] Одна кнопка «Синхронизировать» для песни без таймингов, без повтора в меню; «Редактировать / Копировать» в меню (A3).
- [x] RU/EN, шрифт 100 % и 200 % (в т.ч. 320 dp), портрет и альбом — без обрезки текста (Robolectric Compose).
- [ ] Проверка на физическом устройстве — NOT RUN (см. «Проверки»).

## Границы
- Входит: Android-экран медиатеки, плеер (поверхность чтения и меню «⋮»), редактор текста и заметок, строки RU/EN, тесты.
- Не входит: Desktop; схема Room и миграции; удаление аудиофайлов, истории или баз; Teach Mode (A4).

## Подход и затронутые зоны
Изменения только в UI-слое `app`; API, схема и контракты не меняются. Изменённые файлы (ветка `codex/release-1.5.1`):
- `app/src/main/java/com/lirix/app/ui/LibraryScreen.kt` — `libraryLyricsAvailability`, `trackMatchesLibraryFilter`, тег `library-tools-button`, `heightIn(min = 48.dp)` для пунктов меню и диалога убранных треков, значки по кешу, фрагмент только при запросе.
- `app/src/main/java/com/lirix/app/ui/NowPlayingScreen.kt` — одна строка метаданных, встроенная кнопка «Синхронизировать», «Копировать» в меню со Snackbar, захват трека при открытии редакторов, одно действие завершения заметок.
- `app/src/main/java/com/lirix/app/ui/PlayerDisplayText.kt` — `InlineLyricsActions` без встроенного «Редактировать», `formatPlayerMetadataLine`.
- `app/src/main/java/com/lirix/app/ui/components/EditLyricsDialog.kt` — `BackHandler` + диалог несохранённых правок, элементы ≥ 48 dp.
- `app/src/main/java/com/lirix/app/ui/components/LibrarySearchFields.kt` — пункт «Все поля» меню областей поиска `heightIn(min = 48.dp)`.
- `app/src/main/java/com/lirix/app/ui/components/NowPlayingOverflowMenu.kt` — пункт «Копировать».
- `app/src/main/java/com/lirix/app/ui/components/TrackActionBottomSheet.kt` — `heightIn(min = 52.dp)` (перенос при крупном шрифте), актуальная документация.
- `app/src/main/res/values/strings.xml`, `app/src/main/res/values-ru/strings.xml` — 5 новых строк (`snackbar_lyrics_copied`, `editor_unsaved_*`, `editor_keep_editing`, `editor_discard_changes`).
- Тесты: `app/src/test/java/com/lirix/app/ui/PlayerDisplayTextTest.kt` (изменён), `app/src/test/java/com/lirix/app/ui/CalmLibraryAndPlayerUiTest.kt` (новый, 21 тест Robolectric Compose), `app/src/androidTest/java/com/lirix/app/ui/PlayerContextUiTest.kt`, `app/src/androidTest/java/com/lirix/app/ui/PlayerSurfaceUiTest.kt` (изменены, только компиляция).

## Шаги
- [x] Медиатека: шапка, фильтры, удаление с отменой, зоны касания (A2).
- [x] Плеер и редакторы: одна команда синхронизации, меню, строка метаданных, защита несохранённых правок (A3).
- [x] Robolectric Compose UI-тесты A2/A3 и unit-тесты `PlayerDisplayText`.
- [x] Стабилизация тестов 2026-12-08: ожидание `library_removed_empty` после восстановления (запись `LibraryExclusions` на `Dispatchers.IO`); в `@After` библиотека убирается из композиции и дренируются собственные executors Room до `db.close()` (гонка «connection pool has been closed»).
- [ ] Проверка на устройстве — NOT RUN.

## Проверки
Команда (2026-12-08): `.\gradlew.bat :app:testPrivateDebugUnitTest :app:compileCompactDebugKotlin :app:compilePrivateUitestAndroidTestKotlin --console=plain`
- `BUILD SUCCESSFUL in 2m 14s` — PASS (exit 0).
- `:app:testPrivateDebugUnitTest` — PASS 662/662: 91 файлов `TEST-*.xml`, failures 0, errors 0, skipped 0.
- `CalmLibraryAndPlayerUiTest` — PASS 21/21 (RU/EN, шрифт 100 %/200 %, 360/320 dp, портрет/альбом, ≥ 48 dp, Back/несохранённые правки, удаление + «Отменить» + восстановление).
- `PlayerDisplayTextTest` — PASS 8/8.
- `PlayerContentStatusTest` — PASS 4/4.
- `LocaleResourceParityTest` — PASS 2/2 (паритет строк RU/EN).
- Предыдущий прогон того же дня до стабилизации teardown: 662 теста, 1 FAIL (`lyricsExcerptAppearsOnlyWhileSearching`, `IllegalStateException: connection pool has been closed` из `observeAllLyrics` после `db.close()`) — исправлено в тестовой фикстуре, не в продукте.
- `:app:compileCompactDebugKotlin` — PASS; `:app:compilePrivateUitestAndroidTestKotlin` — PASS (инструментальные тесты только компилируются, эмулятор NOT RUN).
- Физический телефон — NOT RUN: `adb devices` показывает 0 устройств, локальный эмулятор не установлен. Не проверены: TalkBack, реальный шрифт 200 % и альбомная ориентация на устройстве, сохранение удаления после перезапуска процесса.

## Риски и открытые вопросы
- Robolectric (`GraphicsMode.NATIVE`) проверяет вёрстку и семантику, но не реальный рендеринг на устройстве — нужна приёмка на телефоне (с согласия владельца, после `python scripts/lirix_phone_snapshot.py`).
- Предупреждение компилятора `NowPlayingScreen.kt:1159 Condition is always 'true'` — не блокирует, проверить при ревью.
- В консоли Gradle во время `:app:testPrivateDebugUnitTest` (в обоих прогонах 2026-12-08) печатается `Exception in thread "DefaultDispatcher-worker-N" ------- write threw an exception`; ни в одном `TEST-*.xml` этого нет, на результат не влияет. Источник не установлен, нужен отдельный разбор (в рамках этой задачи не исследовался).
