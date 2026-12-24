# Автокараоке

Делает из файла песни построчный синхронный текст (LRC) и отправляет его в хаб LRC, откуда его берёт Lirix.
Спецификация: [`.sdd/specs/lyrics-engine/auto_karaoke_v1.md`](../.sdd/specs/lyrics-engine/auto_karaoke_v1.md).

    голос (Demucs) → слова с таймингами (Whisper) → строки (Gemini Flash-Lite) → проверка → хаб

Нейросети для звука работают на этом компьютере, видеокарта не нужна. В Gemini уходят только слова, без звука и названия.

## Установка

Python 3.13, около 1.5 ГБ пакетов и 2 ГБ моделей (модели скачаются при первом запуске).

```sh
cd auto-karaoke
py -3.13 -m venv .venv
.venv/Scripts/python -m pip install torch torchaudio --index-url https://download.pytorch.org/whl/cpu
.venv/Scripts/python -m pip install -r requirements.txt
```

Ключ Gemini бесплатно создаётся в [Google AI Studio](https://aistudio.google.com/apikey) и передаётся переменной `GEMINI_API_KEY`.
Без ключа всё работает, но строки делятся по паузам.

## Работа

```sh
.venv/Scripts/python -m autokaraoke make "D:/Music/album"      # файлы LRC и отчёты появятся в out/
.venv/Scripts/python -m autokaraoke publish out/*.lrc          # покажет список и спросит перед отправкой
```

- Песня пропускается, если у хаба или LRCLIB уже есть синхронный текст: Lirix спрашивает хаб раньше LRCLIB, и
  машинный вариант вытеснил бы человеческий. `make --force` делает LRC всё равно, `publish` не отправит его никогда.
- Если у LRCLIB есть только обычный текст, берутся его строки, а нейросети ищут их в записи. Свой текст: `--lyrics text.txt`.
- `ready` — можно публиковать. `review` — есть признаки брака; исправьте файл `.lrc` и добавьте `publish --reviewed`.
- Хаб принимает 20 публикаций в сутки с одного ключа. Ключ генератора лежит в `%APPDATA%/lirix-auto-karaoke/identity.pem`.

## Проверка

```sh
.venv/Scripts/python -m pip install pytest
.venv/Scripts/python -m pytest -q                              # нужен Node.js ≥ 22.18: публикация идёт в настоящий код хаба на 127.0.0.1
.venv/Scripts/python tools/evaluate.py "D:/Music/album"        # точность против синхронных текстов LRCLIB
```
