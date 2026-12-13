<div align="center">

<img src="assets/logo.png" width="112" alt="exteraless">

# exteraless

Открытый Telegram-клиент для Android с системой разрешений для плагинов.

[![Releases](https://img.shields.io/github/v/release/exteraless/exteraless?include_prereleases&label=release&color=2CA5E0)](https://github.com/exteraless/exteraless/releases)
[![Telegram](https://img.shields.io/badge/Telegram-@exteraless-2CA5E0?logo=telegram&logoColor=white)](https://t.me/exteraless)
[![License](https://img.shields.io/badge/license-GPL--3.0-blue)](LICENSE)

[English](README.md) · **Русский** · [Сборка](BUILDING.md)

</div>

---

Построен на базе **Telegram для Android 13.4.6** (форк [NagramX](https://github.com/risin42/NagramX)). Пакет: `com.exteraless.app`. Только 64-битные устройства (`arm64-v8a`, `x86_64`), Android 7.0+.

Сборки выходят в [GitHub Releases](https://github.com/exteraless/exteraless/releases) и канале [@exteraless](https://t.me/exteraless). Баги и предложения — в [Issues](https://github.com/exteraless/exteraless/issues).

## Возможности

**Плагины**
- Среда Python 3.11 (своя сборка [Chaquopy](https://github.com/exteraless/chaquopy)) с поддержкой `.plugin` (совместимы с exteraGram), архивов `.elyx`/`.eaf`, DEX-плагинов и хуков Java-методов (Xposed API).
- Модель разрешений: сеть, файлы, чтение и отправка сообщений, интенты, настройки, хуки и нативные библиотеки настраиваются отдельно для каждого плагина и видны при установке.
- Журнал активности, экспорт и импорт плагинов с настройками, отключение падающих плагинов и автоматический безопасный режим при сбоях запуска.

**Клиент**
- Оформление и навигация: темы Monet, наборы иконок, «Плашки», настройка меню и вкладок, поиск по настройкам, локальные бэкапы и облачная синхронизация.
- Единая вкладка ленты: переключение между локальной лентой по подпискам (с категориями) и официальными «Новостями Telegram».
- Плеер Material 3 с синхронизированными текстами песен, мини-плеером, очередью и обложками в высоком качестве.
- Приватность и AyuMoments: режим призрака, история удалённых и изменённых сообщений с исключениями, изоляция ботов (Bot Privacy), вход на другие устройства по QR.
- ИИ-ассистент с выбором провайдеров и ролей, офлайн-распознавание речи, поддержка Nothing Glyph, отправка видео из галереи как кружка и автообновление с GitHub.

## Сборка

Нужны JDK 21, Android SDK/NDK, CMake и Python 3.11. Инструкция по локальной сборке, подписи, `NATIVE_TARGET` и GitHub Actions вынесена в [BUILDING.md](BUILDING.md).

## Лицензии сторонних иконок

Встроенные наборы и UI-иконки собираются из официальных открытых репозиториев скриптом [`Tools/generate_icon_packs.py`](Tools/generate_icon_packs.py) по манифесту [`Tools/icon_packs_manifest.json`](Tools/icon_packs_manifest.json):

- [Solar Icon Set](https://github.com/480-Design/Solar-Icon-Set) от 480 Design ([CC BY 4.0](https://creativecommons.org/licenses/by/4.0/), конвертированы в VectorDrawable; недостающие иконки в [`Tools/icons_custom`](Tools/icons_custom) собираются [`Tools/build_custom_icons.py`](Tools/build_custom_icons.py) на тех же условиях CC BY 4.0)
- [Remix Icon](https://github.com/Remix-Design/RemixIcon) от Remix-Design ([Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0))
- [Material Icons / Symbols](https://github.com/google/material-design-icons) (Apache 2.0)
- [Simple Icons](https://github.com/simple-icons/simple-icons) (CC0 1.0)

## Благодарности

[AyuGram](https://github.com/AyuGram/AyuGram4A) · [Cherrygram](https://github.com/arsLan4k1390/Cherrygram) · [Dr4iv3rNope](https://github.com/Dr4iv3rNope/NotSoAndroidAyuGram) · [exteraGram](https://github.com/exteraSquad/exteraGram) · [Inugram](https://github.com/teidesu/inugram) · [Nagram](https://github.com/NextAlone/Nagram) · [NagramX](https://github.com/risin42/NagramX) · [Nekogram](https://github.com/Nekogram/Nekogram) · [OctoGram](https://github.com/OctoGramApp/OctoGram)

## Лицензия

Распространяется по лицензии [GNU GPL v3.0](LICENSE).
