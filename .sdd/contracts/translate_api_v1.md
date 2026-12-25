# translate_api_v1 — Lirix ↔ translate-hub

`POST /v1/translate`, `Content-Type: application/json; charset=utf-8` (другой тип — 415).

Запрос: `{"source": "ja" | null, "target": "ru", "lines": ["…"]}`. `source: null` — язык не определён. До 200 непустых строк, до 500 символов в строке, до 12 000 всего. Название, исполнитель и идентификаторы не передаются.

Ответ 200: `{"lines": ["…"]}` — столько же строк в том же порядке.

Ошибки: `{"error": "bad_request" | "payload_too_large" | "rate_limited" | "unavailable", "message": "…"}` с кодами 400, 413, 415, 429, 503. 429 — больше 30 запросов в минуту с одного адреса (для IPv6 — с одной сети /64), 503 — сбой модели или общий дневной лимит. Клиент не повторяет запрос сам.

`GET /v1/health` → `{"ok": true, "service": "lirix-translate", "version": 1}`.
