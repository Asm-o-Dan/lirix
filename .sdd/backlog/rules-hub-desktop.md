---
worth: later
added: 2026-11-18
---
# Хаб правил и режим SYNCED на Desktop

Решение D6 спецификации `specs/lyrics-engine/rules_hub_v1.md`: в первой версии Desktop хаб не поддерживает. На Desktop правила сайтов вообще не выполняются. Клиент каталога, валидатор и разбор пакета уже лежат в общем `shared/src/jvmShared/.../rules/` и на Desktop компилируются. Нет движка правил (`CustomRuleLyricsProvider` живёт в модуле app на org.json + jsoup) и экрана.

Что сделать: ~~перенести выполнение правил в общий код или сделать Desktop-движок с теми же проверками адресов (`RuleUrlPolicy`).~~ **Срез 1 DONE (2026-12-09, `LRX-05` часть 2 / `HUB-DESKTOP` Slice 1, коммит `71c864e`):** `SiteRuleEngine`, `RuleNetwork` (`RuleUrlPolicy`, `RuleHttpClient`) и `RuleCandidateRanker` перенесены в `:shared` (`jvmShared`, `kotlinx.serialization.json` + Jsoup, без Android-зависимостей); Android `CustomRuleLyricsProvider` стал тонким адаптером; Desktop (`DesktopCustomSources` и `DesktopLyricsService`) выполняет активные правила (`LYRICS`, `SYNCED`, `CHORDS`, `MIXED`) через общий движок с `RuleUrlPolicy`, пропускает `DRAFT`/`TRANSLATION` и поддерживает `SYNCED` LRC. **Срез 2 DONE локально (2026-12-10, `LRX-05` / `HUB-DESKTOP` Slice 2):** `HubHttpTransport`, `SiteRuleProbes` и `SharedRulesHubInstaller` вынесены в `:shared` (`jvmShared`, без `org.json`); на Desktop добавлены `DesktopRulesHubWatermarkStore` (монотонная защита от отката каталога в `Preferences`), `DesktopRulesHubController` (установка черновиком `DRAFT`, проверка до 3 песен медиатеки с исключением чёрного списка, запрет перезаписи изменённых пользователем правил и даунгрейда версии) и экран `DesktopRulesHubDialog` (раздел «Хаб правил» в `DesktopSettingsPanel`, RU/EN). Автоматика PASS (`:shared` 342/342, `:desktop` 280/280 + 20 skip, `:app` 737/737); остаётся только живая проверка окна Desktop (`NOT RUN`).

Приёмка: правило из хаба на Desktop ставится черновиком, включается только после проверки. Вредный набор (`fixtures/hub/malicious`) отвергается. Правило, изменённое пользователем, не обновляется.

## Также для хаба (ревью 2026-11-18)

- ~~Защита от отката каталога: запоминать `generatedAt` последнего принятого индекса и не принимать более старый; не ставить версию правила ниже установленной.~~ **DONE (2026-12-09, `LRX-05` часть 1):** `HubWatermarkStore` + `HubError.StaleIndex` / `HubError.VersionDowngrade` в `RulesHubClient`, device-only `RulesHubWatermarkStore` (`lirix_rules_hub`), запрет даунгрейда версии в `RulesHubInstaller.install` и RU/EN сообщения в `RulesHubScreen`. Остаётся перенос движка правил и экрана хаба на Desktop (`HUB-DESKTOP`).
