---
worth: yes
added: 2026-11-10
---
# TeachMode 2.0: оставшиеся мелкие замечания ревью

Источник: независимое ревью этапа 4 (`reports/TEACH_MODE_V2_STAGE4_20261101.md`). Блокеров нет; замечания 6, 7, 10, 12 закрыты 2026-11-10; №8 закрыто 2026-12-06 (`29a4751`); №5 закрыто 2026-12-07 (`SaveRuleValidationLogic` в `TeachModeLogic.kt` + `SaveRuleDialog` в `TeachModeScreen.kt`, тест `TeachRuleEngineUnitTest.rule_dialog_locks_fields_during_validation_and_rejects_mismatched_results`).

Открыто:
- №16–19 — косметические; формулировки остались в переписке сессии «Довести TeachMode 2.0» и в этот файл не перенесены. Перед работой поднять их оттуда или повторить ревью.

Приёмка: для каждого пункта — тест, описывающий поведение по спеке SPEC-TEACH-06, без ослабления существующих проверок.
