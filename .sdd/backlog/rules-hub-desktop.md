---
worth: later
added: 2026-11-18
---
# Хаб правил и режим SYNCED на Desktop

Решение D6 спецификации `specs/lyrics-engine/rules_hub_v1.md`: в первой версии Desktop хаб не поддерживает. На Desktop правила сайтов вообще не выполняются. Клиент каталога, валидатор и разбор пакета уже лежат в общем `shared/src/jvmShared/.../rules/` и на Desktop компилируются. Нет движка правил (`CustomRuleLyricsProvider` живёт в модуле app на org.json + jsoup) и экрана.

Что сделать: ~~перенести выполнение правил в общий код или сделать Desktop-движок с теми же проверками адресов (`RuleUrlPolicy`).~~ **Срез 1 DONE (2026-12-09, `LRX-05` часть 2 / `HUB-DESKTOP` Slice 1):** `SiteRuleEngine`, `RuleNetwork` (`RuleUrlPolicy`, `RuleHttpClient`) и `RuleCandidateRanker` перенесены в `:shared` (`jvmShared`, `kotlinx.serialization.json` + Jsoup, без Android-зависимостей); Android `CustomRuleLyricsProvider` стал тонким адаптером; Desktop (`DesktopCustomSources` и `DesktopLyricsService`) выполняет активные правила (`LYRICS`, `SYNCED`, `CHORDS`, `MIXED`) через общий движок с `RuleUrlPolicy`, пропускает `DRAFT`/`TRANSLATION` и поддерживает `SYNCED` LRC. Остаётся срез 2: экран хаба на Desktop, установка черновиком с проверкой на песнях медиатеки и защита изменённых пользователем правил при обновлении из хаба.

Приёмка: правило из хаба на Desktop ставится черновиком, включается только после проверки. Вредный набор (`fixtures/hub/malicious`) отвергается. Правило, изменённое пользователем, не обновляется.

## Также для хаба (ревью 2026-11-18)

- ~~Защита от отката каталога: запоминать `generatedAt` последнего принятого индекса и не принимать более старый; не ставить версию правила ниже установленной.~~ **DONE (2026-12-09, `LRX-05` часть 1):** `HubWatermarkStore` + `HubError.StaleIndex` / `HubError.VersionDowngrade` в `RulesHubClient`, device-only `RulesHubWatermarkStore` (`lirix_rules_hub`), запрет даунгрейда версии в `RulesHubInstaller.install` и RU/EN сообщения в `RulesHubScreen`. Остаётся перенос движка правил и экрана хаба на Desktop (`HUB-DESKTOP`).
