<div align="center">

<img src="assets/logo.png" width="112" alt="exteraless">

# exteraless

Open-source Telegram client for Android with a permission-gated plugin runtime.

[![Releases](https://img.shields.io/github/v/release/exteraless/exteraless?include_prereleases&label=release&color=2CA5E0)](https://github.com/exteraless/exteraless/releases)
[![Telegram](https://img.shields.io/badge/Telegram-@exteraless-2CA5E0?logo=telegram&logoColor=white)](https://t.me/exteraless)
[![License](https://img.shields.io/badge/license-GPL--3.0-blue)](LICENSE)

**English** · [Русский](README.ru.md) · [Building](BUILDING.md)

</div>

---

Built on **Telegram for Android 13.4.6** (forked from [NagramX](https://github.com/risin42/NagramX)). Package: `com.exteraless.app`. Targets 64-bit devices (`arm64-v8a`, `x86_64`) on Android 7.0+.

Download APKs from [GitHub Releases](https://github.com/exteraless/exteraless/releases) or [@exteraless](https://t.me/exteraless). Report bugs or request features in [Issues](https://github.com/exteraless/exteraless/issues).

## Highlights

**Plugins**
- Python 3.11 runtime (custom [Chaquopy](https://github.com/exteraless/chaquopy) build) supporting `.plugin` (exteraGram-compatible), `.elyx`/`.eaf` archives, DEX plugins, and Java method hooks (Xposed API).
- Per-plugin permission model covering network, storage, reading/sending messages, intents, settings, hooks, and native libraries, reviewed on the install sheet.
- Activity log, plugin+settings export/import, crash watchdog, and automatic safe mode after repeated startup crashes.

**Client**
- Appearance and navigation: Monet themes, icon packs, Pill Stack, customizable drawer and tabs, settings search, local backups, and cloud sync.
- Unified Feed tab: switch between a local subscribed-channels feed (with custom categories) and official Telegram News.
- Material 3 music player with synced lyrics, mini-player, queue, and high-res cover art.
- Privacy & AyuMoments: Ghost mode, deleted/edited message history with per-chat filters, Bot Privacy isolation, and QR login for other devices.
- Multi-provider AI assistant, offline speech recognition, Nothing Glyph support, sending gallery videos as round video messages, and an in-app GitHub updater.

## Building

Requires JDK 21, Android SDK/NDK, CMake, and Python 3.11. See [BUILDING.md](BUILDING.md) for local build setup, ABI flags, signing, and GitHub Actions CI.

## Third-party icon licenses

Built-in icon packs and UI icons are generated from upstream open-source repositories via [`Tools/generate_icon_packs.py`](Tools/generate_icon_packs.py) and [`Tools/icon_packs_manifest.json`](Tools/icon_packs_manifest.json):

- [Solar Icon Set](https://github.com/480-Design/Solar-Icon-Set) by 480 Design ([CC BY 4.0](https://creativecommons.org/licenses/by/4.0/), converted to VectorDrawable; missing variants in [`Tools/icons_custom`](Tools/icons_custom) built via [`Tools/build_custom_icons.py`](Tools/build_custom_icons.py) under CC BY 4.0)
- [Remix Icon](https://github.com/Remix-Design/RemixIcon) by Remix-Design ([Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0))
- [Material Icons / Symbols](https://github.com/google/material-design-icons) (Apache 2.0)
- [Simple Icons](https://github.com/simple-icons/simple-icons) (CC0 1.0)

## Credits

[AyuGram](https://github.com/AyuGram/AyuGram4A) · [Cherrygram](https://github.com/arsLan4k1390/Cherrygram) · [Dr4iv3rNope](https://github.com/Dr4iv3rNope/NotSoAndroidAyuGram) · [exteraGram](https://github.com/exteraSquad/exteraGram) · [Inugram](https://github.com/teidesu/inugram) · [Nagram](https://github.com/NextAlone/Nagram) · [NagramX](https://github.com/risin42/NagramX) · [Nekogram](https://github.com/Nekogram/Nekogram) · [OctoGram](https://github.com/OctoGramApp/OctoGram)

## License

Licensed under [GNU GPL v3.0](LICENSE).
