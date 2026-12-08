# Контракт: LRC Hub API v1

- **Стороны:** клиент `shared/src/jvmShared/kotlin/com/lirix/app/lrchub` (Android, Desktop) ⇄ сервер `lrc-hub/` (Cloudflare Worker + D1)
- **Версия:** FROZEN v1 (`/v1/…`, `version: 1`)
- **Дата:** 2026-12-08
- **Спека:** `.sdd/specs/lyrics-engine/lrc_hub_v1.md` (SPEC-LRC-HUB-01)
- **Золотые векторы (общие для обеих сторон):** `lrc-hub/test/golden/lrc_hub_golden_v1.json` — значения посчитаны независимо (`sha256sum`, отдельный скрипт Node), проверяются `lrc-hub/test/golden.test.ts` и `shared/src/desktopTest/.../lrchub/*Test.kt`

Любое изменение формата, нормализации или канонической формы — только новой версией `/v2` с новыми золотыми векторами.

## 1. Общее

- Только `https://<хост>`; клиент принимает адрес по `LrcHubUrlPolicy` (порт 443, без userinfo, пути, IP и локальных доменов), не следует редиректам.
- Тело запроса и ответа — UTF-8 JSON. Ответы сервера: `Content-Type: application/json; charset=utf-8`, `Cache-Control: no-store`, `X-Content-Type-Options: nosniff`.
- Лимиты: тело запроса ≤ 81 920 байт (иначе 413); ответ читается клиентом не более 131 072 байт; таймаут клиента 10 с.
- Время в ответах — миллисекунды эпохи Unix.

## 2. Эндпоинты

| Метод и путь | Подпись | Тело запроса | Ответ 2xx |
|---|---|---|---|
| `GET /v1/health` | нет | — | `200 {"ok":true,"service":"lirix-lrc-hub","version":1}` |
| `GET /v1/lrc?fp=<64 hex>&durationMs=<n>&limit=<1..10>` | нет | — | `200 {"entries":[Entry…]}` |
| `POST /v1/lrc` | да | `{"trackFp","durationMs","lrcText"}` | `201 {"id","duplicate":false,"lineCount","contentSha256"}` или `200 {"id","duplicate":true,"lineCount"}` |
| `POST /v1/lrc/{id}/vote` | да | `{"vote":1}` (лайк) или `{"vote":0}` (снять) | `200 {"id","liked","likes","reports","score"}` |
| `POST /v1/lrc/{id}/report` | да | `{"reason":"WRONG_TRACK"\|"BAD_TIMING"\|"SPAM"\|"OFFENSIVE"}` | `200 {"id","alreadyReported","status":"active"\|"hidden","likes","reports"}` |

Параметры поиска: `durationMs` — `0` (неизвестно) или `10000..3600000`, по умолчанию `0`; `limit` по умолчанию `5`. Клиент отправляет длительность вне диапазона как `0`.

### 2.1 Entry

```json
{
  "id": "32 lowercase hex",
  "trackFp": "64 lowercase hex",
  "durationMs": 0,
  "lrcText": "канонический LRC (§5)",
  "lineCount": 12,
  "author": "первые 8 hex ключа автора",
  "createdAt": 1765180800000,
  "likes": 3,
  "reports": 0,
  "score": 0.2065
}
```

Порядок выдачи: при `durationMs > 0` сначала записи с длительностью в пределах ±10 000 мс; затем `score` (нижняя граница Уилсона, z = 1.96, по весам) ↓, `likes` ↓, `createdAt` ↓, `id` ↑. Скрытые записи и записи заблокированных авторов не выдаются.

Клиент обязан отбросить запись, если: `id` не 32 hex; `trackFp` ≠ запрошенному; `durationMs` вне допустимого; `lrcText` не проходит §5 (с `durationMs` записи); при известной длительности трека последняя строка позже длительности + 10 000 мс; `author` не 8 hex.

## 3. Ошибки

Тело: `{"error":"<код>","message":"<текст>",…}`.

| HTTP | `error` | Доп. поля | Клиент (`LrcHubError`) |
|---|---|---|---|
| 400 | `bad_request` | — | `Http(400, "bad_request")` |
| 400 | `invalid_lrc` | `reason` (§5), `line` | `InvalidLrc(reason)` |
| 401 | `unauthorized` | `reason`: `missing_auth_headers`, `bad_key_id`, `bad_timestamp`, `stale_timestamp`, `bad_nonce`, `bad_signature_encoding`, `bad_public_key`, `key_mismatch`, `bad_signature`, `replayed_nonce` | `Unauthorized` |
| 403 | `blocked` | — | `Blocked` |
| 403 | `self_vote` | — | `SelfVote` |
| 404 | `not_found` | — | `NotFound` |
| 405 | `method_not_allowed` | заголовок `Allow` | `Http(405, …)` |
| 409 | `conflict` | — (дубликат снятой модерацией записи) | `Removed` |
| 413 | `payload_too_large` | — | `TooLarge` |
| 429 | `rate_limited` | `retryAfterSec`, заголовок `Retry-After` | `RateLimited(seconds)` |
| 500 | `internal` | — | `Http(500, "internal")` |

Порядок проверок подписанного запроса: размер тела (413) → подпись (401) → nonce одноразовый (401 `replayed_nonce`) → регистрация ключа → блокировка (403) → лимит (429) → JSON (400) → обработчик.

Лимиты на ключ (фиксированное окно): `submit` 20 / 24 ч, `vote` 60 / 1 ч, `report` 20 / 24 ч.

## 4. Подпись запросов

Ключ: ECDSA P-256 (secp256r1), SHA-256.

| Заголовок | Значение |
|---|---|
| `X-Lirix-Key-Id` | `sha256_hex(SPKI DER)` открытого ключа, 64 lowercase hex |
| `X-Lirix-PubKey` | SPKI DER открытого ключа, base64 (стандартный алфавит, с `=`) |
| `X-Lirix-Timestamp` | секунды эпохи Unix, десятичное число; допуск ±300 с от часов сервера |
| `X-Lirix-Nonce` | `^[A-Za-z0-9]{16,64}$`, одноразовый на ключ в течение 600 с (клиент: 32 hex из `SecureRandom`) |
| `X-Lirix-Signature` | подпись в формате IEEE P1363 (`r‖s`, 64 байта), base64url без `=` (86 символов) |

Каноническая строка (UTF-8, разделитель `\n`, без завершающего перевода строки):

```
METHOD\nPATH\nTIMESTAMP\nNONCE\nSHA256_HEX(RAW_BODY)
```

`METHOD` — `POST`; `PATH` — путь без хоста и запроса (`/v1/lrc/<id>/vote`); `RAW_BODY` — ровно отправленные байты тела. Сервер (Web Crypto) проверяет P1363. Клиент на JVM/Android подписывает `SHA256withECDSA` (DER) и переводит DER → P1363: `SEQUENCE { INTEGER r, INTEGER s }`, каждое число без знакового нуля, дополненное слева нулями до 32 байт. Обратное преобразование для проверки: минимальная DER-кодировка (ведущий `0x00`, если старший бит установлен). Неканонический DER отвергается.

Золотой вектор: `signature` в `lrc_hub_golden_v1.json` (ключ PKCS#8, `keyId`, время 1765180800, nonce, SHA-256 тела, P1363 и DER-подписи).

## 5. Канонический LRC и проверка

Проверки по порядку (одинаково в `validation.ts` и `LrcHubValidator.kt`):

1. Запрещённые символы (весь текст): C0 кроме `\t \n \r`, `U+007F–U+009F`, суррогаты, `U+061C`, `U+200B`, `U+200E`, `U+200F`, `U+2028`, `U+2029`, `U+202A–U+202E`, `U+2066–U+2069`, `U+FEFF`, `U+FFFD` → `FORBIDDEN_CHARACTER`.
2. Более 65 536 байт UTF-8 → `TOO_LARGE`.
3. Разбиение на строки по `\r\n`, `\r`, `\n`; у каждой строки справа срезаются пробельные: `U+0020`, `\t`, `U+00A0`, `U+1680`, `U+2000–U+200A`, `U+202F`, `U+205F`, `U+3000`. Пустые строки пропускаются.
4. Более 500 непустых строк → `TOO_MANY_LINES`.
5. Строка `^\[(\d{2}):(\d{2})\.(\d{2,3})\](.*)$` — строка с таймкодом. Иначе: начинается с `[цифра` → `BAD_TIMESTAMP`; метатег `^\[[A-Za-z#][^\]]*\]$` — отбрасывается; прочее → `UNTIMED_LINE`.
6. Секунды ≥ 60 → `BAD_TIMESTAMP`. Время = мм·60000 + сс·1000 + дробь (2 знака ×10, 3 знака как есть).
7. Тело строки начинается с `[цифра` → `MULTIPLE_TIMESTAMPS`; длиннее 500 символов → `LINE_TOO_LONG`; содержит `<[^<>]*>` → `MARKUP`; время меньше предыдущего → `DECREASING_TIMESTAMPS`.
8. Меньше 5 строк с видимым текстом → `TOO_FEW_LINES`.
9. При `durationMs > 0`: последнее время > `durationMs + 10000` → `BEYOND_DURATION`.

Канонический текст — строки с таймкодом после среза справа, соединённые `\n`, без метатегов и пустых строк. `contentSha256` = SHA-256 канонического текста в UTF-8; уникальность записи — пара (`trackFp`, `contentSha256`).

## 6. Отпечаток трека (`trackFp`)

`trackFp = sha256_hex(UTF8(norm(artist) + "\u0000" + norm(title)))`, где `norm`:

1. NFKC, затем нижний регистр (локаль-независимо).
2. `ё → е`, `ς → σ`.
3. Невидимые и пробельные символы (`U+0000–U+001F`, `U+007F–U+009F`, `U+00A0`, `U+1680`, `U+2000–U+200B`, `U+2028`, `U+2029`, `U+202F`, `U+205F`, `U+3000`, `U+FEFF`) → пробел; повторы пробелов схлопываются.
4. Удаляются скобки `(…)` / `[…]`, содержащие отдельное слово: `remaster`, `remastered`, `deluxe`, `bonus`, `explicit`, `radio edit`, `single version`, `album version`, `mono`, `stereo`, `feat`, `ft`, `featuring`, `official`, `lyric video`, `lyrics`, `hd`, `hq` (границы слова — явные `(?<![\p{L}\p{N}])…(?![\p{L}\p{N}])`).
5. Удаляется хвост ` - …` / ` – …` / ` — …` из списка изданий: `[год] [digital(ly)] remaster(ed) [год] [version|edition]`, `single|album|radio version|edit`, `mono`, `stereo`, `bonus track`, `explicit`, `deluxe [edition|version]`.
6. Удаляется хвост ` feat.…`, ` ft.…`, ` featuring…` (перед ним обязателен пробел).
7. Удаляются апострофы `' ‘ ’ \` ʼ`.
8. Всё, кроме букв, цифр и диакритик (`[^\p{L}\p{N}\p{M}]+`), → пробел; пробелы схлопываются, края обрезаются.

Значимые версии (`Live`, `Acoustic`, `Remix`) остаются частью отпечатка. Если `norm(artist)` или `norm(title)` пусты, клиент не ищет и не публикует (`InvalidTrack`). Векторы: `fingerprints` в `lrc_hub_golden_v1.json` (17 случаев: кириллица, `ё`, полноширинные буквы (NFKC), комбинируемое ударение, греческая конечная сигма, лишние пробелы, издания в скобках и после тире, `feat.`/`ft.`, апострофы, сохранение `Live`/`Acoustic`, слово «Featuring» в начале названия).

## 7. Модерация (сервер)

- Вес голоса/жалобы фиксируется в момент действия по возрасту ключа (с первого подписанного запроса): < 24 ч — 0.25, < 7 дней — 0.60, иначе 1.00. Суммы весов округляются до 0.01.
- `score` = нижняя граница Уилсона по `likes_weight` и `likes_weight + reports_weight`.
- Скрытие: `reports_weight ≥ 3.0` и `reports_weight > likes_weight` → `status = hidden`, запись в `moderation_log`. Автор с ≥ 3 скрытыми записями → `devices.status = blocked`, запись в `moderation_log`; его записи исключаются из поиска, новые запросы получают 403 `blocked`.
- Повторная жалоба того же ключа не меняет веса (`alreadyReported: true`). Автор не может лайкать свою запись (403 `self_vote`).
