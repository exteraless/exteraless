<div align="center">

<img src="TMessagesProj/src/main/assets/zg_icons/logo_round.png" width="140" height="140" alt="ZetraGram Logo"/>

# ZetraGram

**Индивидуальный Android-клиент Telegram с глубокой визуальной кастомизацией, системой бейджей, баннерами профиля, режимом призрака и поддержкой плагинов.**

[![Telegram](https://shields.io/badge/Telegram-%40ZetraGram-26A5E4?style=for-the-badge&logo=telegram&logoColor=white)](https://t.me/ZetraGram)
[![Source Code](https://shields.io/badge/GitHub-Source_Code-181717?style=for-the-badge&logo=github&logoColor=white)](https://github.com/rowwwex/ZetraGram)
[![Releases](https://shields.io/badge/Releases-Download_APK-3E8E57?style=for-the-badge&logo=github&logoColor=white)](https://github.com/rowwwex/ZetraGram/releases)

</div>

---

## Что это

**ZetraGram** — кастомный форк **[exteraless](https://github.com/exteraless/exteraless)**, созданный для тех, кому не хватает стандартных настроек оформления и приватности. Клиент сохраняет полную совместимость с плагинами и модулями на Python, добавляя собственный движок шрифтов, кастомные иконки, оформление профиля, систему значков и центр новостей разработчика прямо внутри приложения. Основа — Telegram для Android **13.3.1**.

* **Имя пакета:** `com.zetragram.messenger` (устанавливается параллельно с официальным Telegram)
* **Поддерживаемая архитектура:** `arm64-v8a` (современные 64-битные устройства Android 8.0+)
* **Подпись сборок:** постоянный ключ подписи — все обновления устанавливаются поверх без потери чатов и настроек

---

## Что внутри

### Эксклюзивы ZetraGram

* **Продвинутый движок шрифтов:** 7 тщательно подобранных встроенных шрифтов (Euclid Circular, Geoform Heavy, Inter, тонкий, с засечками, моноширинный и рукописный) с мгновенным живым предпросмотром каждой карточки, а также возможность импортировать любой собственный шрифт формата `.ttf`, `.otf` или `.zip` из памяти телефона.
* **Коллекция эксклюзивных иконок:** 11 адаптивных иконок лаунчера в стиле Material You (ZetraGram, Neon Rose, Nothing, Deep Cobalt, Cyber Violet, Sunset, Plasma, Emerald, Azure, Mint Pulse, Light) с переключением в один тап.
* **Кастомизация профиля:** отдельный экран настройки профиля с живым превью шапки, загрузкой собственного баннера из галереи и гибкими переключателями видимости значков.
* **Система бейджей и значков:** фирменный опознавательный знак пользователей ZetraGram рядом с именем, эксклюзивные значки от разработчика и отображение значков сторонних форков (AyuGram, exteraGram, Margy Gram).
* **Центр уведомлений:** встроенная лента важных объявлений и новостей от разработчика прямо в главном выпадающем меню списка чатов.
* **Автообновление с историей изменений:** встроенная проверка новых сборок с автоматической загрузкой списка нововведений и фиксов для каждого релиза.

### Возможности плагинов и приватности

* **Система плагинов exteraGram:** поддержка одиночных файлов `.plugin`, архивов `.elyx` / `.eaf`, DEX-плагинов и Java-хуков (Xposed API), а также встроенный рантайм **Python 3.11 (Chaquopy)**.
* **Модель разрешений и защита от сбоев:** прозрачный контроль доступа плагинов к сети, файлам и сообщениям, журнал активности и автоматическое отключение сбойных плагинов при вылетах.
* **Расширенная приватность:** режим призрака (скрытие статуса онлайн, чтения сообщений и набора текста), локальное сохранение удалённых сообщений и полная история редактирования.
* **Гибкий интерфейс:** настройка нижней панели вкладок и бокового меню, динамические темы Monet (включая стиль Inugram), музыкальный плеер Material 3 с синхронизированными текстами песен и быстрый вход на другие устройства по QR-коду.

---

## Установка и сборка

### Установка готового APK
1. Перейдите на страницу [Releases](https://github.com/rowwwex/ZetraGram/releases) и скачайте свежий файл `ZetraGram-arm64-v8a.apk`.
2. Откройте скачанный файл и подтвердите установку (при обновлении старую версию удалять не нужно).

### Сборка через GitHub Actions
1. Создайте форк репозитория и добавьте в `Settings → Secrets and variables → Actions` свои ключи Telegram API (`APP_ID` и `APP_HASH`, полученные на [my.telegram.org](https://my.telegram.org)).
3. Запустите workflow **Release Build** во вкладке **Actions** — готовый подписанный APK появится в артефактах сборки и в разделе релизов.

---

## Благодарности

* [exteraless](https://github.com/exteraless/exteraless)
* [exteraGram](https://github.com/exteraSquad/exteraGram)
* [AyuGram](https://github.com/AyuGram/AyuGram4A)
* [Cherrygram](https://github.com/arsLan4k1390/Cherrygram)
* [Inugram](https://github.com/teidesu/inugram)
* [Nagram](https://github.com/NextAlone/Nagram) / [NagramX](https://github.com/risin42/NagramX)
* [Nekogram](https://github.com/Nekogram/Nekogram)
* [OctoGram](https://github.com/OctoGramApp/OctoGram)
* [Finegram](https://github.com/Th3Nekit/Finegram)
* Telekit

---

# English

## What this is

**ZetraGram** is a deeply customized Android fork of **[exteraless](https://github.com/exteraless/exteraless)**, built on Telegram **13.3.1**. It combines full plugin and Python scripting support with a custom font engine, adaptive Material You icons, profile banners, a badge system, and enhanced privacy features.

* **Package name:** `com.zetragram.messenger` (installs alongside the official Telegram client)
* **Architecture:** `arm64-v8a` (64-bit Android 8.0+ devices)
* **Build signing:** persistent signing key — updates install cleanly on top without data loss

## What's inside

### ZetraGram Exclusives

* **Custom Font Engine:** 7 built-in presets (Euclid Circular, Geoform Heavy, Inter, Thin, Serif, Monospace, and Script) with instant live card previews, plus full support for importing custom `.ttf`, `.otf`, or `.zip` font files from device storage.
* **Exclusive Launcher Icons:** 11 adaptive Material You app icons (ZetraGram, Neon Rose, Nothing, Deep Cobalt, Cyber Violet, Sunset, Plasma, Emerald, Azure, Mint Pulse, Light) switchable in one tap.
* **Profile Customization:** dedicated profile appearance screen with a live header preview, custom profile banner upload from gallery, and granular badge visibility toggles.
* **Badge System:** ZetraGram user badges next to profile names, custom developer-awarded badges, and support for third-party fork badges (AyuGram, exteraGram, Margy Gram).
* **Developer Announcements:** built-in notification feed accessible right from the main chat list menu.
* **In-App Updater with Changelog:** built-in release checker that automatically fetches structured release notes and fixes for every update.

### Plugins & Privacy

* **exteraGram Plugin Ecosystem:** supports standalone `.plugin` files, `.elyx` / `.eaf` archives, DEX plugins, Java method hooks (Xposed API), and an embedded **Python 3.11 (Chaquopy)** runtime.
* **Permission Model & Crash Protection:** fine-grained plugin permissions for network, files, and messages, full activity logging, and automatic safe-mode isolation for unstable plugins.
* **Enhanced Privacy:** ghost mode (hide online status, read receipts, and typing indicators), local preservation of deleted messages, and complete edit history.
* **Flexible UI:** customizable bottom navigation tabs and side drawer, Monet dynamic theming (including Inugram style), Material 3 music player with synced lyrics, and QR login.

## Building via GitHub Actions

1. Fork this repository and add your Telegram API credentials (`APP_ID` and `APP_HASH` from [my.telegram.org](https://my.telegram.org)) to **Repository Secrets**.
2. Run the **Release Build** workflow in the **Actions** tab to compile the signed `arm64-v8a` APK.
