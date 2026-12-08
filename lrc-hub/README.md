# LRC Hub v1

Сервер общих синхронных текстов (LRC) для Lirix: Cloudflare Worker + D1.
Community synced-lyrics server for Lirix: a Cloudflare Worker with a D1 database.

- Спецификация / spec: [`.sdd/specs/lyrics-engine/lrc_hub_v1.md`](../.sdd/specs/lyrics-engine/lrc_hub_v1.md)
- Контракт API / wire contract: [`.sdd/contracts/lrc_hub_api_v1.md`](../.sdd/contracts/lrc_hub_api_v1.md)

Сервер не знает названий и исполнителей: поиск и публикация идут только по SHA-256-отпечатку трека.
Запись (публикация, лайк, жалоба) подписывается анонимным ключом устройства ECDSA P-256.
The server never sees titles or artists — only a SHA-256 track fingerprint. Writes are signed by an anonymous ECDSA P-256 device key.

## Проверка / Tests

Нужен Node.js ≥ 22.18 (встроенные `node:test`, `node:sqlite`, Web Crypto, запуск `.ts` без сборки).
Requires Node.js ≥ 22.18; no npm packages are needed for the tests.

```sh
npm test            # 33 tests: real SQLite (node:sqlite) + real ECDSA P-256
npm install         # only for the type check (TypeScript, dev only)
npm run typecheck
```

## Развёртывание / Deploy

Только с разрешения владельца. Deploy only with the owner's authorisation.

```sh
npx wrangler@4 login
npx wrangler@4 d1 create lirix-lrc-hub          # copy database_id into wrangler.toml
npx wrangler@4 d1 migrations apply lirix-lrc-hub --remote
npx wrangler@4 deploy
curl https://<worker-host>/v1/health          # {"ok":true,"service":"lirix-lrc-hub","version":1}
```

Затем в Lirix: Настройки → «Хаб LRC» → включить, вписать адрес `https://…`, «Проверить сервер».
Then in Lirix: Settings → “LRC hub” → switch on, enter the `https://…` address, “Check server”.

### Свой домен / Custom domain (RU / CIS)

Адреса `*.workers.dev` часто недоступны у провайдеров России и СНГ. Подключите свой домен к Cloudflare
и добавьте маршрут Worker (Workers & Pages → Settings → Domains & Routes → Custom domain), например
`lrc.example.org`. В приложении указывается только origin: `https://lrc.example.org` без пути и порта.

`*.workers.dev` is often blocked by ISPs in Russia and the CIS. Attach your own domain on Cloudflare and use it as
a Worker custom domain; the app accepts an origin only (`https://host`, no path, no port).

### Рекомендуется / Recommended

- Правило Cloudflare WAF Rate Limiting на `/v1/*` по IP (например 300 запросов в 10 минут): сервер сам IP не хранит.
- Cloudflare WAF rate limiting per IP on `/v1/*`; the Worker itself stores no IP addresses.

## Модерация вручную / Manual moderation

```sh
npx wrangler@4 d1 execute lirix-lrc-hub --remote --command "SELECT * FROM moderation_log ORDER BY id DESC LIMIT 50"
npx wrangler@4 d1 execute lirix-lrc-hub --remote --command "UPDATE lrc_entries SET status='active' WHERE id='<id>'"
npx wrangler@4 d1 execute lirix-lrc-hub --remote --command "UPDATE devices SET status='active', blocked_reason=NULL WHERE key_id='<key>'"
```
