# Онлайн-перевод Lirix

Cloudflare Worker с Workers AI для языков, которых нет на устройстве. Контракт: [`.sdd/contracts/translate_api_v1.md`](../.sdd/contracts/translate_api_v1.md).

Сервер получает строки песни и два кода языка. Названия, исполнителя и идентификаторов нет, тексты не хранятся и не пишутся в журнал. Ключей в приложении нет: модель подключена привязкой `AI`.

## Проверка

Node.js ≥ 22.18, пакеты для тестов не нужны.

```sh
npm test
npm run typecheck
```

## Развёртывание

Только с разрешения владельца.

```sh
npx wrangler@4 login
npx wrangler@4 deploy
curl https://<адрес>/v1/health    # {"ok":true,"service":"lirix-translate","version":1}
```

После этого адрес вписывается в `OnlineTranslator.SERVICE` (`shared/src/jvmShared/.../translations/OnlineTranslator.kt`). Пока там `null`, приложение онлайн-перевод не предлагает.

Бесплатный тариф Workers AI даёт 10 000 нейронов в сутки, счётчик сбрасывается в 00:00 UTC. После лимита сервер отвечает 503, и приложение предлагает повторить позже.
