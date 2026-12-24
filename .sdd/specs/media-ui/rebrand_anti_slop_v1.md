# SPEC-REBRAND-01: Ребрендинг Lirix (Anti-Slop Design System)

> **Уровень процесса:** Level 2 (затрагивает `:shared`, `:app` Android и `:desktop` Windows, меняет дизайн-систему, тему по умолчанию, типографику, иконографику, тексты и движение).  
> **Источники и опора:** каталог [инфа_по_дизайну.xlsx](file:///C:/Users/DaniilTuT/.t3/userdata/providers/antigravity/e4d159578bfd4c4da9949167df4730be5445e9008f07cc8bcea17d4f34238ecc/antigravity-acp/brain/5a79c2cb-7989-4d25-9652-a976bdce8bfe/scratch/tg_portfolio/%D0%B8%D0%BD%D1%84%D0%B0_%D0%BF%D0%BE_%D0%B4%D0%B8%D0%B7%D0%B0%D0%B8%CC%86%D0%BD%D1%83.xlsx) (Radix Colors / OKLCH, Golos Text / Onest / Literata OFL, Butterick + Бирман + Типограф Лебедева, Vercel Web Interface Guidelines, Rauno Interaction Details, Emil Kowalski 100–300 ms, линейные иконки) + методология `unslop` (9 проходов).

---

## 1. Аудит текущего кода: найденные признаки AI UI

Проверка выполнена по `:shared/commonMain`, `:app/main/java` и `:desktop/main/kotlin`:

### A. Цвет и поверхности (тяжёлый AI-слоп)
1. **Тема по умолчанию — фиолетово-циановый киберпанк:** [AppThemeType.kt:39-77](file:///C:/Users/DaniilTuT/Documents/antigravity/quick-nobel/shared/src/commonMain/kotlin/com/lirix/app/ui/theme/AppThemeType.kt#L39-L77) задаёт `DEFAULT = OBSIDIAN_PULSE` (`#000000` + `#B388FF` фиолетовый + `#00E5FF` циан + свечение `#33B388FF`).
2. **Градиентная рамка нижней навигации:** [NavigationCapsule.kt:67-78](file:///C:/Users/DaniilTuT/Documents/antigravity/quick-nobel/app/src/main/java/com/lirix/app/ui/components/NavigationCapsule.kt#L67-L78) — `Brush.horizontalGradient(accentPrimary, accentSecondary)` вокруг плавающей таблетки + `FontWeight.ExtraBold` на 12sp подписи.
3. **32 градиента и 18 мест с `accentGlow` / `shadow()`:**
   - Двухцветные градиенты в хромировке и графиках: `NavigationCapsule.kt`, `FloatingLyricsOverlayView.kt`, `NotificationPermissionDialog.kt`, `HistoryScreen.kt`, `WrappedSoundSection.kt`, `WrappedLeaderboardCard.kt`, `WrappedRhythmCharts.kt`, `WrappedSoundSlide.kt`, `WrappedFinaleSlide.kt`.
   - Цветные подложки `accentGlow` в `PermissionsDialog.kt`, `ThemeSelectionDialog.kt`, `BlacklistRuleConstructorSheet.kt`, `BlacklistSettingsScreen.kt`, `AnalogTurntable.kt`.
   - Подражание чужим брендам в списке тем (`Spotify Mood`, `Yandex Music`) вместо самостоятельных, перцептивно выверенных шкал Radix/OKLCH.

### B. Типографика и шрифты
4. **Поддельные шрифты на Android:** [Type.kt:17-18](file:///C:/Users/DaniilTuT/Documents/antigravity/quick-nobel/app/src/main/java/com/lirix/app/ui/theme/Type.kt#L17-L18) объявляет `LiterataFontFamily = FontFamily.Serif` (системный Droid Serif) и `GolosTextFontFamily = FontFamily.SansSerif` (системный Roboto), хотя реальные `GolosText-Variable.ttf` и `Literata-Variable.ttf` уже лежат в `desktop/src/main/resources/fonts/`.
5. **10 мест с `FontWeight.Black` / `ExtraBold`:** `EditorialSheet.kt`, `HistoryScreen.kt`, `NavigationCapsule.kt`, `NotificationPermissionDialog.kt`, `NowPlayingOverflowMenu.kt`, `GuitarFretboardDiagram.kt`, `AnalogVuMeter.kt`.
6. **КАПС-метки с разрядкой (`.uppercase()`):** `EditorialSheet.kt:144,251`, `LibraryScreen.kt:778`, `WrappedAchievements.kt:114`, `WrappedEditorial.kt:129`, `WrappedFinaleSlide.kt:121,130,155`, `WrappedHeroBanner.kt:156,169`, `ShareCardGenerator.kt`.

### C. Иконки и эмодзи
7. **Эмодзи в UI и карточках:**
   - [ChordsTabContent.kt:347](file:///C:/Users/DaniilTuT/Documents/antigravity/quick-nobel/shared/src/commonMain/kotlin/com/lirix/app/ui/player/ChordsTabContent.kt#L347) (`🎸`), `LyricsScrollPanel.kt:68` (`🎤`), `HistoryScreen.kt:242` (`⚡`), `FloatingLyricsService.kt:322` (`📜`), `MusicLyricsNotificationManager.kt:104` (`🎵`), `GamificationEngine.kt:13-16` (`🥉🥈🥇💎`).
   - Постеры и `UiMessageCatalog.kt`: `✦ MUSIC TRACKER // REPLAY '26`, `★`, `🔥`, `🧭`, `⚡`, `🌙`, `🌅`.

### D. Радиусы, сетка и движение
8. **16 разных радиусов скругления (`1..28.dp`):** вместо строгой 4-ступенчатой шкалы и вложенной арифметики `inner = outer - padding`.
9. **Нарушение таймингов Эмиля Ковальски (100–300 мс) и лишние циклы:**
   - `WrappedScreen.kt`: `1500 ms` линейная анимация появления.
   - `WrappedBackdrops.kt`: бесконечный 26-секундный цикл цветных пятен на фоне.
   - `WrappedStoryDeck.kt`: `420 ms` смена слайдов.
   - `AnalogTurntable.kt`: `Spring.DampingRatioMediumBouncy`.
   - Мёртвый файл `LrcTapSyncStudioDialog.kt` с бесконечной пульсацией.

---

## 2. Направление бренда (Direction — 5 строк по `unslop`)

- **Продукт:** Локальный песенник-суфлёр для Android и Windows, который синхронно ведёт текст, переводы и гитарные аккорды к любому музыкальному плееру без аккаунтов и рекламы.
- **Характер:** Спокойный, точный, тактильный (как студийный пюпитр и бумажный песенник).
- **Мир:** Типографика нотного издания и матовый студийный монитор — графит, тёплая бумага, чёткие тонкие линейки (`hairlines`), тёплый янтарно-медный или кобальтовый акцент, который никогда не спорит с обложкой альбома.
- **Моменты (1–2 выразительных фокуса на экран):**
  1. На экране плеера — крупная книжная строка поэзии `Literata` с живой обложкой альбома (единственный источник богатого цвета на экране).
  2. На экране «Итоги» — один главный график ритма/прослушиваний с выверенной иерархией и реальная обложка трека №1 (без цветных «небул» и градиентных столбиков).
- **Фирменная деталь (Signature):** Вертикальная 3dp линейка-указатель активной строки (фокусный маркер суфлёра) + табличные моноширинные таймкоды (`tnum`), единые на Android, Desktop и HUD.

---

## 3. План 9 проходов ребрендинга (из `инфа_по_дизайну.xlsx` + `unslop`)

1. **Проход 1 — Фундамент шрифтов и типографики (OFL Cyrillic + Butterick / Бирман):**
   - Подключить реальные `.ttf` шрифты в `app/src/main/res/font/` (`Golos Text` или `Onest` для UI + `Literata` для текстов песен + моноширинные цифры `tnum`) вместо системных заглушек `FontFamily.SansSerif`/`Serif`.
   - Ограничить веса `400 / 500 / 600` (убрать все `ExtraBold` и `Black`).
   - Перевести UI-метки из `.uppercase()` с разрядкой в спокойный Sentence case.
   - Привести русские строки (`values-ru/strings.xml`, `UiMessageCatalog.kt`) к правилам Бирмана и Типографа Лебедева (`«»`, `—`, `…`, без восклицательных знаков в спокойном интерфейсе).
2. **Проход 2 — Цветовая система (Radix Colors / OKLCH):**
   - Сменить тему по умолчанию с `OBSIDIAN_PULSE` на выверенную студийную тёмную тему (**Graphite & Chalk** с Radix/OKLCH нейтральной шкалой) и светлую пару (**Paper & Ink**).
   - Убрать `accentGlow` с кнопок/чипов/диалогов, заменить на шаги поверхностей (`surfacePrimary → surfaceCard → surfaceElevated`) + тонкие 1dp границы (`textPrimary` 8–10% прозрачности).
   - Перевести `Obsidian Pulse` / остальные темы на спокойные нейтральные поверхности без кислотного фиолетово-цианового свечения (сохранив `id` тем в настройках для совместимости с сохранённым выбором пользователя!).
3. **Проход 3 — Иконки (0 эмодзи в UI):**
   - Заменить все UI-эмодзи (`🎸`, `🎤`, `⚡`, `📜`, `🎵`, `🥉🥈🥇💎`, `✦★🔥🧭`) на единый линейный набор векторных иконок (18dp/20dp, цвет текстовой роли) или чистую типографику.
4. **Проход 4 — Хром и навигация (`NavigationCapsule`, `PlayerModeSelector`, `EditorialSheet`, диалоги):**
   - Убрать градиентную рамку в `NavigationCapsule.kt`, сделать тихую поверхность с 1dp hairline и чётким состоянием активной вкладки.
   - Убрать градиенты и `ExtraBold` в `NotificationPermissionDialog`, `FloatingLyricsOverlayView`, `PermissionsDialog`, `NowPlayingOverflowMenu`, `HistoryScreen`.
   - Унифицировать радиусы по 4-ступенчатой шкале (`6 / 8 / 12 / 16 dp`) с формулой вложенности `inner = outer - padding`.
5. **Проход 5 — Графики, «Итоги» и постеры (`Wrapped*`, `ShareCardGenerator`):**
   - Убрать двухцветные градиентные бары и «небулы» (`WrappedSoundSection`, `WrappedLeaderboardCard`, `WrappedRhythmCharts`, `WrappedFinaleSlide`, `WrappedSoundSlide`, `WrappedBackdrops`).
   - Один акцент на график (главное значение), остальные элементы в нейтральных ступенях шкалы, `tabular-nums`.
   - Очистить `ShareCardGenerator.kt` от киберпанк-штампов (`✦ MUSIC TRACKER // REPLAY '26`, `🔥`, `⚡`, `[ МЕСЯЦ ]`).
6. **Проход 6 — Движение (Emil Kowalski 100–300 ms + `fixing-motion-performance`):**
   - Сжать тайминги: микро-отклик `120–150 ms`, переходы вкладок/диалогов `200–260 ms`, единая ease-out кривая `CubicBezierEasing(0.22f, 1f, 0.36f, 1f)`.
   - Убрать `1500 ms` линейный reveal в `WrappedScreen`, убрать бесконечный `26s` цикл фоновых пятен в `WrappedBackdrops`, заменить `DampingRatioMediumBouncy` в `AnalogTurntable` на сдержанный `NoBouncy`.
   - Удалить мёртвый файл `LrcTapSyncStudioDialog.kt`.
7. **Проход 7 — Desktop паритет (`DesktopTheme`, `DesktopWorkspace`, `DesktopDeckScreen`, `DesktopTopBar`):**
   - Привести Desktop-палитру, шрифты, радиусы и сдержанные состояния hover/active к тем же токенам `:shared`, чтобы Android и Windows ощущались одним продуктом.

---

## 4. Критерии приёмки и проверки

- [ ] В коде UI (`:shared`, `:app`, `:desktop`) нет декоративных эмодзи, градиентных рамок/кнопок/баров, цветных `accentGlow`-подложек и `FontWeight.ExtraBold`/`Black` (кроме явной музыкальной семантики вроде `♭`/`♯`).
- [ ] На Android реально загружаются и отображаются подключённые `.ttf` шрифты (`res/font/`), а не системные `Serif`/`SansSerif`.
- [ ] Тема по умолчанию не использует фиолетово-циановый киберпанк; сохранённые пользовательские `id` тем мигрируют/работают без падений.
- [ ] Все тексты UI на русском без `!`, `...`, `//` и машинных штампов; контраст WCAG AA (`≥ 4.5:1`) подтверждён автотестами `ContrastClampHelper` / темами.
- [ ] Все автотесты зелёные: `:shared:desktopTest`, `:desktop:test`, `:app:testPrivateDebugUnitTest`, `:app:testCompactDebugUnitTest`.
- [ ] Визуальная проверка на физическом устройстве Android и на Windows Desktop зафиксирована честно (`DEVICE NOT RUN` до живой приёмки).

---

## 5. Утверждённые решения (`/grill-me` + 4 независимых аудита по 10 эвристикам Нильсена)

1. **Матовые 3D-поверхности без градиентного шума:** плоские матовые слои (`#111215` / `#181A1F` / `#21242B` в `Graphite & Chalk` и `#F4EFE6` / `#EAE3D5` / `#FAF7F1` в `Paper & Ink`), тонкий 1dp specular hairline, сдержанное локальное свечение от обложки (`≤13%` dark / `≤6%` light).
2. **WCAG AA / 1.4.11 в обеих темах:**
   - `textMuted` поднят до `#8F94A1` (`6.1:1` на `#111215`, `5.0:1` на elevated) и `#646058` (`5.4:1` на `#F4EFE6`, `4.6:1` на card).
   - В караоке **убран blur** с дальних строк; иерархия держится за счёт масштаба и читаемого контраста (`0.84f` ближние / `0.62f` дальние).
3. **Эргономика плеера (`NowPlayingPortraitDeck`):**
   - В обычном режиме в зоне большого пальца над скраббером выведены **фиксированные по ширине степперы без сдвига геометрии (`CLS = 0`)**: слева `Шрифт (A− / A+)`, справа контекстный контрол (`Сдвиг` в караоке, `Тон ±` в аккордах, `Перевод` в тексте, `Сохранить` в заметках). При изменении значения центральная подпись меняется на `↺ сброс` в тех же габаритах — кнопки не прыгают.
   - **Режим «Фокус» по двойному тапу на тексте:** скрывает шапку, метаданные, степперы, скраббер, переключатель режимов и крайние кнопки (`Connect` / `Share`), **оставляя внизу только центрированное управление `⏮ · ⏸/▶ · ⏭`** (и верхний компактный выход из фокуса + повторный двойной тап / Back).
4. **Навигация и хром:** `NavigationCapsule` переводится на матовую M3-поверхность с тонким hairline и active pill без градиентной рамки и `ExtraBold`; `PlayerModeSelector` — чистая нижняя линейка акцента (без тяжёлой кислотной плашки), все тач-таргеты `≥48dp`.

