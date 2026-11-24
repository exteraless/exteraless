"""Public ``elyxcore.localization`` module: Elyx strings (exteraGram layout)."""

from elyx_runtime.localization import (
    DEFAULT_LOCALE,
    Strings,
    get_current_locale,
    load_strings_from_dir,
    load_strings_from_zip,
    locale_from_filename,
    set_locale_override,
)
from elyx_runtime.facade import gen
from elyx_runtime.utils import LazyDict

ELYX_ID = "elyxcore"
_debug_logs = False

_PROXIES = frozenset((
    "Callback",
    "Callback2",
    "Callback3",
    "CallbackReturn",
    "OnClickListener",
    "Runnable",
))

__all__ = (
    "DEFAULT_LOCALE",
    "ELYX_ID",
    "Callback",
    "Callback2",
    "Callback3",
    "CallbackReturn",
    "LazyDict",
    "OnClickListener",
    "Runnable",
    "Strings",
    "dlog",
    "gen",
    "get_current_locale",
    "load_strings_from_dir",
    "load_strings_from_zip",
    "locale_from_filename",
    "set_locale_override",
    "strings",
)


def dlog(msg: str) -> None:
    if not _debug_logs:
        return
    try:
        from android_utils import log
        log(msg)
    except Exception:
        print(msg)


def __getattr__(name):
    if name not in _PROXIES:
        raise AttributeError(f"module {__name__!r} has no attribute {name!r}")
    import elyxcore

    value = getattr(elyxcore, name)
    globals()[name] = value
    return value


strings = Strings(all_strings={
    "en": {
        "allowed_extensions": "Allowed archive extentensions",
        "allowed_extensions_desc": "Comma separated list of allowed archive extentensions. For example: elyx,cactus",
        "archive_password_title": "Archive encryption password",
        "enter_password": "Enter password",
        "decrypt": "Decrypt",
        "failed_validate": "Failed to validate plugin",
        "error_plural": ["error", "errors", "errors"],
        "copy": "Copy",
        "failed_install": "Failed to install plugin",
        "version": "Version",
        "trusted_source": "Trusted source",
        "unknown_source": "Unknown source",
        "update_plugin": "Update plugin",
        "install_plugin": "Install plugin",
        "install_required_plugins": "Required plugins are missing",
        "update_required_plugins": "Required plugins are missing",
        "install_required_desc": "This plugin needs extra plugins to work properly",
        "update_required_desc": "This plugin needs extra plugins to work properly",
        "language": "Force language for plugins locals (en/ru/...)",
        "language_desc": "Set empty to use app language",
        "debug_logs": "Debug logs",
        "debug_logs_desc": "Enable verbose logging for ElyxCore",
        "install_from_file": "Install from file",
    },
    "ru": {
        "allowed_extensions": "Разрешённые расширения архивов",
        "allowed_extensions_desc": "Список разрешённых расширений архивов. Например: elyx,cactus",
        "archive_password_title": "Пароль зашифрованного архива",
        "enter_password": "Введите пароль",
        "decrypt": "Расшифровать",
        "failed_validate": "Не удалось проверить плагин",
        "error_plural": ["ошибка", "ошибки", "ошибок"],
        "copy": "Копировать",
        "failed_install": "Не удалось установить плагин",
        "version": "Версия",
        "trusted_source": "Доверенный источник",
        "unknown_source": "Неизвестный источник",
        "update_plugin": "Обновить плагин",
        "install_plugin": "Установить плагин",
        "install_required_plugins": "Необходимо установить доп. плагины",
        "update_required_plugins": "Необходимо установить доп. плагины",
        "install_required_desc": "Для работы плагина нужны доп. плагины",
        "update_required_desc": "Для работы плагина нужны доп. плагины",
        "language": "Язык для плагинов (en/ru/...)",
        "language_desc": "Оставьте пустым, чтобы использовать язык приложения",
        "debug_logs": "Дебаг логи",
        "debug_logs_desc": "Включить подробное логирование ElyxCore",
        "install_from_file": "Установить из файла",
    },
})
