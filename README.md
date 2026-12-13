<div align="center">

<img src="TMessagesProj/src/main/assets/zg_icons/1.png" width="128" height="128" style="border-radius: 28px;" alt="ZetraGram Logo"/>

# ZetraGram

**Индивидуальный Android-клиент Telegram с глубокой кастомизацией, системой бейджей, режимом призрака и сохранёнными сообщениями.**

[![Telegram](https://shields.io)](https://t.me)
[![GitHub Release](https://shields.io)](https://github.com)
[![Platform](https://shields.io)](https://github.com)

</div>

---

## Что это

**ZetraGram** — кастомный форк **exteraless / exteraGram**, объединяющий возможности плагинов, тонкую настройку внешнего вида, встроенную систему бейджей и повышенную приватность. Основа — Telegram для Android **13.3.1**.

* **Имя пакета:** `com.zetragram.messenger`
* **Архитектура:** `arm64-v8a` (64-битные устройства Android)

---

## Что внутри

### Эксклюзивы ZetraGram

* **Движок шрифтов:** 7 встроенных пресетов с живым предпросмотром, а также установка любых пользовательских шрифтов (`.ttf`, `.otf`, `.zip`) из памяти устройства.
* **Эксклюзивные иконки:** 11 адаптивных иконок приложения в стиле Material You.
* **Кастомизация профиля:** установка собственного баннера в профиль, живое превью и гибкая настройка отображения значков.
* **Система бейджей:** опознавательный знак пользователей ZetraGram, уникальные значки от разработчика и поддержка значков сторонних форков (AyuGram, exteraGram, Margy Gram).
* **Центр уведомлений:** встроенная лента объявлений и обновлений от разработчика прямо в главном меню списка чатов.
* **Автообновление:** встроенная проверка свежих сборок с автоматической историей изменений.

### Базовые возможности клиента

* **Плагины и скрипты:** полная поддержка плагинов exteraGram (`.plugin`, `.elyx`, `.eaf`, Python 3.11 / Chaquopy и Xposed API) с моделью разрешений и журналом активности.
* **Приватность:** режим призрака (скрытие статуса набора текста и чтения сообщений), сохранение удалённых и отредактированных сообщений.
* **Интерфейс:** настройка нижней панели вкладок, бокового меню, тем Monet (включая стиль Inugram), плеера в стиле Material 3 и входа по QR.

---

## Ссылки

* **Канал:** [@ZetraGram](https://t.me)
* **Исходный код:** [https://github.com](https://github.com)

---

## Установка и сборка

### Готовый APK
1. Перейдите в раздел **[Releases](https://github.com)** и скачайте актуальный `ZetraGram-arm64-v8a.apk`.
2. Установите APK на Android (подпись постоянная — обновления ставятся поверх без потери данных).

### Сборка через GitHub Actions
1. Создайте форк репозитория и добавьте в `Settings → Secrets and variables → Actions` секреты `APP_ID`, `APP_HASH`, `ADMIN_IDS` и `ADMIN_PASS`.
2. Запустите workflow **Release Build** — готовый APK появится в артефактах и релизах.

---

## Благодарности

* [exteraless](https://github.com)
* [exteraGram](https://github.com)
* [AyuGram](https://github.com)
* [Cherrygram](https://github.com)
* [Inugram](https://github.com)
* [Nagram](https://github.com) / [NagramX](https://github.com)
* [Nekogram](https://github.com)
* [OctoGram](https://github.com)

---

# English

## What this is

**ZetraGram** is a customized fork of **exteraless / exteraGram** for Android, built on Telegram **13.3.1** with deep UI personalization, a custom badge system, profile banners, and enhanced privacy.

* **Package name:** `com.zetragram.messenger`
* **Architecture:** `arm64-v8a` (64-bit Android devices)

## What's inside

* **Custom Font Engine:** 7 built-in presets with live preview plus support for importing custom `.ttf`, `.otf`, or `.zip` font files.
* **Exclusive App Icons:** 11 adaptive Material You launcher icons.
* **Profile Customization:** custom profile banners, live header preview, and toggleable badge visibility.
* **Badge System & Admin Control:** ZetraGram user badges, developer-issued custom badges, and third-party fork badges (AyuGram, exteraGram, Margy Gram).
* **Developer Announcements:** built-in notification feed right inside the main chat list menu.
* **Plugins & Privacy:** full exteraGram plugin compatibility (`.plugin`, `.elyx`, `.eaf`, Python 3.11 / Chaquopy, Xposed API), ghost mode, and deleted/edited message history.

## Building via GitHub Actions

1. Fork this repository and configure `APP_ID`, `APP_HASH`, `ADMIN_IDS`, and `ADMIN_PASS` in **Repository Secrets**.
2. Trigger the **Release Build** workflow to compile the signed `arm64-v8a` APK.
