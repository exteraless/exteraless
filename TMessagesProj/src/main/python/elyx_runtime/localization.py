"""Localization for Elyx plugins (PLUGINS-ELYX.md §8).

Locale files live at the refmap `strings` path (a single file or a directory).
The locale is the part after the last "_" in the file stem; a stem without an
underscore means English:

    strings_en.yml -> en      strings_ru.json -> ru
    ui_de.yaml     -> de      strings.yml     -> en

Supported formats: .yaml, .yml, .json and .py (a Python locale file is executed
and its simple, non-callable public values are collected).

Lookup fallback chain: selected locale -> English ("en") -> the key itself.
The selected locale is the Elyx language setting when set (integrators and the
dev server can override it via set_locale_override), otherwise the Android
system locale, otherwise the host locale.
"""

from __future__ import annotations

import json
import os
import zipfile
from pathlib import Path
from typing import Any, Dict, Optional, Union

import yaml

from .archive import ElyxArchiveError
from .utils import LazyDict

SUPPORTED_EXTENSIONS = (".yaml", ".yml", ".json", ".py")
DEFAULT_LOCALE = "en"

_MISSING = object()


# Current-locale resolution

_locale_override: Optional[str] = None


def set_locale_override(locale: Optional[str]) -> None:
    """Integrator hook: force the Elyx language setting (None = system)."""
    global _locale_override
    _locale_override = locale or None


def get_current_locale() -> str:
    if _locale_override:
        return _locale_override
    # Android system locale through Chaquopy.
    try:
        from java import jclass

        language = jclass("java.util.Locale").getDefault().getLanguage()
        if language:
            return str(language)
    except Exception:
        pass
    # Host fallback.
    try:
        import locale as locale_module

        loc = locale_module.getlocale()[0] or locale_module.getdefaultlocale()[0]
        if loc:
            return str(loc).split("_")[0].split("-")[0]
    except Exception:
        pass
    return DEFAULT_LOCALE


# Loading locale files

def locale_from_filename(filename: str) -> str:
    stem = os.path.splitext(os.path.basename(filename))[0]
    if "_" in stem:
        tail = stem.rsplit("_", 1)[1]
        if tail:
            return tail
    return DEFAULT_LOCALE


def _parse_locale_bytes(name: str, data: bytes) -> Dict[str, Any]:
    from .metadata import parse_mapping_file

    return parse_mapping_file(name, data, what="localization")


def _load_locale_file(catalog: Dict[str, Dict[str, Any]], name: str, data: bytes) -> None:
    parsed = _parse_locale_bytes(name, data)
    locale = locale_from_filename(name)
    catalog.setdefault(locale, {}).update(parsed)


def load_strings_from_dir(path: Union[str, Path]) -> Dict[str, Dict[str, Any]]:
    """Load a strings file or directory from the filesystem."""
    catalog: Dict[str, Dict[str, Any]] = {}
    target = Path(path)
    if target.is_file():
        if target.suffix.lower() in SUPPORTED_EXTENSIONS:
            _load_locale_file(catalog, target.name, target.read_bytes())
        return catalog
    if not target.is_dir():
        raise ElyxArchiveError(f"strings path {path} does not exist")
    for child in sorted(target.iterdir()):
        if child.is_file() and child.suffix.lower() in SUPPORTED_EXTENSIONS:
            _load_locale_file(catalog, child.name, child.read_bytes())
    return catalog


def load_strings_from_zip(zf: zipfile.ZipFile, prefix: str) -> Optional[Dict[str, Dict[str, Any]]]:
    """Load the strings catalog directly from an open archive (scan time).

    Returns None when the declared path matches nothing (the environment then
    simply omits `strings`).
    """
    prefix = prefix.strip("/")
    catalog: Dict[str, Dict[str, Any]] = {}
    names = zf.namelist()
    if prefix in names:  # single file
        if Path(prefix).suffix.lower() in SUPPORTED_EXTENSIONS:
            _load_locale_file(catalog, os.path.basename(prefix), zf.read(prefix))
        return catalog or None
    dir_prefix = prefix + "/"
    for name in sorted(names):
        if not name.startswith(dir_prefix):
            continue
        rest = name[len(dir_prefix):]
        if "/" in rest or not rest:  # direct children only
            continue
        if Path(rest).suffix.lower() in SUPPORTED_EXTENSIONS:
            _load_locale_file(catalog, rest, zf.read(name))
    return catalog or None


# Strings

class Strings(LazyDict):
    """Locale-aware read-only string catalog.

    strings["title"] / strings.title / strings.get("title") / strings("title")
    are equivalent; calling also formats: strings("hello", name="Alice") and
    positional placeholders strings("coordinates", 10, 20).
    """

    def __init__(self, all_strings: Dict[str, Dict[str, Any]]):
        super().__init__()
        catalog: Dict[str, Dict[str, Any]] = {
            str(locale): dict(values) for locale, values in (all_strings or {}).items()
            if isinstance(values, dict)
        }
        object.__setattr__(self, "_all_strings", catalog)
        dict.__setitem__(self, "all_strings", catalog)

    @property
    def all_strings(self) -> Dict[str, Dict[str, Any]]:
        return self._all_strings

    def __len__(self) -> int:
        return sum(len(values) for values in self._all_strings.values())

    def __contains__(self, key) -> bool:
        return any(key in values for values in self._all_strings.values())

    def __iter__(self):
        seen = []
        for values in self._all_strings.values():
            for key in values:
                if key not in seen:
                    seen.append(key)
        return iter(seen)

    def __bool__(self) -> bool:
        return True

    def __reduce__(self):
        return (type(self), (self._all_strings,))

    def __repr__(self) -> str:
        return f"Strings(locales={self.locales!r})"

    @property
    def locales(self):
        return tuple(sorted(self._all_strings))

    @staticmethod
    def get_current_language() -> str:
        return get_current_locale()

    def _lookup(self, key: str, locale: Optional[str], default: Any = _MISSING) -> Any:
        candidates = (locale or get_current_locale(), DEFAULT_LOCALE)
        for candidate in candidates:
            values = self._all_strings.get(candidate)
            if values is not None and key in values:
                return values[key]
        if default is not _MISSING and default is not None:
            return default
        return key

    def get(self, key: str, default: Any = _MISSING) -> Any:
        return self._lookup(key, None, default)

    def get_with_locale(self, key: str, default: Any = _MISSING,
                        locale: Optional[str] = None) -> Any:
        return self._lookup(key, locale, default)

    def __getitem__(self, key: str) -> Any:
        if key == "all_strings":
            return self._all_strings
        return self._lookup(key, None)

    def __setitem__(self, key, value) -> None:
        raise RuntimeError("Strings are read-only")

    def __delitem__(self, key) -> None:
        raise RuntimeError("Strings are read-only")

    def __setattr__(self, name, value) -> None:
        raise RuntimeError("Strings are read-only")

    def __delattr__(self, name) -> None:
        raise RuntimeError("Strings are read-only")

    def __getattr__(self, name: str) -> Any:
        if name.startswith("_"):
            raise AttributeError(name)
        return self._lookup(name, None)

    def __call__(self, key: str, *args, default: Any = _MISSING,
                 locale: Optional[str] = None, **kwargs) -> Any:
        value = self._lookup(key, locale, default)
        if (args or kwargs) and isinstance(value, str):
            return value.format(*args, **kwargs)
        return value

    @staticmethod
    def pluralization_string(number: int, words) -> str:
        """Three-form (Slavic) pluralization: "<number> <selected form>"."""
        if isinstance(words, str):
            words = [words, words, words]
        words = list(words) if isinstance(words, (list, tuple)) else []
        if not words:
            return str(number)
        n = abs(int(number))
        if n % 10 == 1 and n % 100 != 11:
            form = 0
        elif 2 <= n % 10 <= 4 and (n % 100 < 10 or n % 100 >= 20):
            form = 1
        else:
            form = 2
        return f"{number} {words[min(form, len(words) - 1)]}"

    def pluralize(self, count: int, key: str, locale: Optional[str] = None) -> str:
        """Three-form (Slavic) pluralization: "<count> <selected form>"."""
        forms = self._lookup(key, locale)
        if not isinstance(forms, (list, tuple, str)) or not forms:
            forms = [key, key, key]
        return self.pluralization_string(count, forms)
