"""File system helpers for plugins — part of the exteraless plugin SDK.

Directory resolution uses the Android Context (filesDir/cacheDir) and
FileLoader media directories. Media directories fall back to subdirectories
of filesDir when the real media storage is unavailable (e.g. no storage
permission); the fallback is documented per function.

Also hosts FilesController: per-extension interception of the client's
file-open flow (PLUGINS-API.md §file-utils).
"""

import json
import os
import threading
from dataclasses import dataclass, field, fields
from enum import Enum
from typing import Any, Callable, Dict, List, Optional, Union


_internal_modules = {}


def _internal(name):
    module = _internal_modules.get(name)
    if module is None:
        import importlib
        module = importlib.import_module("extera_utils." + name)
        _internal_modules[name] = module
    return module


# Имя разрешения на файлы вне своего каталога.
_PERM_FILES = "files"


def _context():
    from java import jclass
    return jclass("org.telegram.messenger.ApplicationLoader").applicationContext


def get_plugins_dir() -> str:
    """Absolute path of the plugin directory (filesDir/plugins)."""
    from app.exteraless.plugins import PythonBridge
    return str(PythonBridge.getPluginsDir())


def _mkdirs(path: str) -> str:
    """Создать каталог без проверки разрешения — для внутренних вызовов SDK."""
    os.makedirs(path, exist_ok=True)
    return path


def _owner_plugin_id() -> Optional[str]:
    """Плагин по стеку вызова: работает и там, где plugin_context не выставлен
    (колбэки из Java), в отличие от _current_plugin_id()."""
    try:
        caller_plugin_id = _internal("plugin_loader").caller_plugin_id
        return caller_plugin_id()
    except Exception:
        return None


def get_plugin_dir(plugin_id: Optional[str] = None) -> Optional[str]:
    """Собственный каталог плагина: <plugins_dir>/.data/<id>, создаётся на месте.

    Он и есть «свой каталог» из PLUGINS-SECURITY.md: читать и писать здесь
    можно без разрешения ``files``. Имя с точки — движок при сканировании
    берёт только файлы (PluginsController.rescanPlugins: `if (!f.isFile())`),
    так что подкаталог его не смущает.
    """
    plugin_id = plugin_id or _owner_plugin_id()
    if not plugin_id:
        return None
    try:
        return _mkdirs(os.path.join(get_plugins_dir(), ".data", str(plugin_id)))
    except Exception:
        return None


def get_plugin_cache_dir(plugin_id: Optional[str] = None) -> Optional[str]:
    """Свой временный каталог плагина: <cache_dir>/plugins/<id>.

    Тоже «свой»: разрешение ``files`` не нужно. Систему устраивает чистить
    кэш — постоянные данные класть в get_plugin_dir().
    """
    plugin_id = plugin_id or _owner_plugin_id()
    if not plugin_id:
        return None
    cache = get_cache_dir()
    if not cache:
        return None
    try:
        return _mkdirs(os.path.join(cache, "plugins", str(plugin_id)))
    except Exception:
        return None


# Разрешение "files": доступ вне своего каталога (PLUGINS-SECURITY.md)

_own_roots_cache = {}


def _real(path) -> str:
    # realpath, а не abspath: иначе символьная ссылка из своего каталога
    # наружу обходила бы проверку.
    return os.path.normcase(os.path.realpath(str(path)))


def _encloses(root: str, path: str) -> bool:
    return path == root or path.startswith(root.rstrip(os.sep) + os.sep)


def _own_roots(plugin_id: str):
    """Каталоги, которые плагин считает своими (см. get_plugin_dir)."""
    roots = _own_roots_cache.get(plugin_id)
    if roots is not None:
        return roots
    roots = []
    private = None
    if plugin_id and os.path.basename(plugin_id) == plugin_id and plugin_id not in (".", ".."):
        try:
            private = _real(str(_context().getDir(plugin_id, 0).getAbsolutePath()))
            roots.append(private)
        except Exception:
            private = None
    try:
        plugins_dir = get_plugins_dir()
    except Exception:
        plugins_dir = None
    if plugins_dir:
        for parent in (".data", ".elyx_extracted", "elyx_local_libs"):
            # .elyx_extracted / elyx_local_libs — распакованный код самого
            # плагина (elyx_runtime/archive.py:38-39): читать себя он вправе.
            roots.append(_real(os.path.join(plugins_dir, parent, plugin_id)))
    media_cache = _media_cache_dir()
    app_cache = _app_cache_dir()
    for cache in (media_cache, app_cache):
        if cache:
            roots.append(_real(os.path.join(cache, "plugins", plugin_id)))
    tmpdir = os.environ.get("TMPDIR")
    if not tmpdir and app_cache:
        tmpdir = os.path.join(app_cache, "chaquopy", "tmp")
    if tmpdir:
        roots.append(_real(tmpdir))
    if private:
        base = os.path.dirname(private)
        roots = [root for root in roots if root == private or not _encloses(root, base)]
    _own_roots_cache[plugin_id] = roots
    return roots


_own_files_cache = {}


def _own_files(plugin_id: str):
    """Файлы самого плагина: читать собственный исходник — не «вне каталога»."""
    try:
        plugin_files = _internal("plugin_loader").plugin_files
        raw = tuple(sorted(plugin_files(plugin_id)))
    except Exception:
        return set()
    cached = _own_files_cache.get(plugin_id)
    if cached is not None and cached[0] == raw:
        return cached[1]
    resolved = frozenset(_real(path) for path in raw)
    _own_files_cache[plugin_id] = (raw, resolved)
    return resolved


def _is_own_path(plugin_id: str, path, canonical: bool = False) -> bool:
    target = os.path.normcase(str(path)) if canonical else _real(path)
    if target in _own_files(plugin_id):
        return True
    for root in _own_roots(plugin_id):
        if target == root or target.startswith(root + os.sep):
            return True
    return False


def _require_files(path, what: str) -> None:
    """PermissionError, если плагин лезет по *path* вне своего каталога.

    Проверка стоит ДО try/except в вызывающей функции: read_file и подобные
    гасят любые ошибки и возвращают None/False, а отказ должен долететь до
    safe_call и попасть в лог, а не притвориться «файла нет».
    """
    _module = _internal("plugin_loader")
    caller_plugin_id = _module.caller_plugin_id
    require_permission = _module.require_permission
    plugin_id = caller_plugin_id()
    if plugin_id is None:
        return  # не код плагина (SDK, движок) — гейтить нечего
    if _is_own_path(plugin_id, path):
        return
    require_permission(_PERM_FILES, what, detail=str(path), plugin_id=plugin_id)


def get_files_dir() -> Optional[str]:
    """Absolute path of the app-private files directory."""
    try:
        return str(_context().getFilesDir().getAbsolutePath())
    except Exception:
        try:
            return os.path.dirname(get_plugins_dir())
        except Exception:
            return None


def get_cache_dir() -> Optional[str]:
    """Absolute path of Telegram's cache directory (FileLoader.MEDIA_DIR_CACHE),
    falling back to the app-private cache directory."""
    return _media_cache_dir() or _app_cache_dir()


def _media_cache_dir() -> Optional[str]:
    try:
        from java import jclass
        FileLoader = jclass("org.telegram.messenger.FileLoader")
        directory = FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE)
        if directory is not None:
            return str(directory.getAbsolutePath())
    except Exception:
        pass
    return None


def _app_cache_dir() -> Optional[str]:
    try:
        return str(_context().getCacheDir().getAbsolutePath())
    except Exception:
        return None


def _media_dir(constant_name: str, fallback_name: str) -> Optional[str]:
    """Resolve a FileLoader media directory, falling back to filesDir/<fallback_name>."""
    try:
        from java import jclass
        FileLoader = jclass("org.telegram.messenger.FileLoader")
        directory = FileLoader.getDirectory(getattr(FileLoader, constant_name))
        if directory is not None:
            path = str(directory.getAbsolutePath())
            _mkdirs(path)
            return path
    except Exception:
        pass
    base = get_files_dir()
    if base is None:
        return None
    path = os.path.join(base, fallback_name)
    _mkdirs(path)
    return path


def get_images_dir() -> Optional[str]:
    """Telegram images directory (fallback: filesDir/images)."""
    return _media_dir("MEDIA_DIR_IMAGE", "images")


def get_videos_dir() -> Optional[str]:
    """Telegram videos directory (fallback: filesDir/videos)."""
    return _media_dir("MEDIA_DIR_VIDEO", "videos")


def get_audios_dir() -> Optional[str]:
    """Telegram audios directory (fallback: filesDir/audios)."""
    return _media_dir("MEDIA_DIR_AUDIO", "audios")


def get_documents_dir() -> Optional[str]:
    """Telegram documents directory (fallback: filesDir/documents)."""
    return _media_dir("MEDIA_DIR_DOCUMENT", "documents")


def _path_arg(primary, alias, what: str) -> str:
    value = primary if primary is not None else alias
    if value is None:
        raise TypeError(f"{what}() missing required argument: path")
    return value


def ensure_dir_exists(dir_path: Optional[str] = None, *, path: Optional[str] = None) -> str:
    """Create *dir_path* (and parents) if missing; returns *dir_path*."""
    dir_path = _path_arg(dir_path, path, "ensure_dir_exists")
    _require_files(dir_path, "create a directory")
    os.makedirs(dir_path, exist_ok=True)
    return dir_path


def list_dir(path: str, recursive: bool = False, include_files: bool = True,
             include_dirs: bool = False,
             extensions: Optional[List[str]] = None) -> List[str]:
    """List directory contents as sorted absolute paths.

    extensions, when given, filters files by suffix (with or without the dot,
    case-insensitive).
    """
    _require_files(path, "list a directory")
    result: List[str] = []
    if not path or not os.path.isdir(path):
        return result

    allowed = None
    if extensions:
        allowed = {
            ext.lower() if ext.startswith(".") else "." + ext.lower()
            for ext in extensions
        }

    def _extension_ok(name: str) -> bool:
        if allowed is None:
            return True
        return os.path.splitext(name)[1].lower() in allowed

    if recursive:
        for root, dirs, files in os.walk(path):
            if include_dirs:
                result.extend(os.path.join(root, d) for d in dirs)
            if include_files:
                result.extend(
                    os.path.join(root, f) for f in files if _extension_ok(f)
                )
    else:
        for name in os.listdir(path):
            full = os.path.join(path, name)
            if os.path.isdir(full):
                if include_dirs:
                    result.append(full)
            elif include_files and _extension_ok(name):
                result.append(full)
    return sorted(result)


def write_file(file_path: Optional[str] = None, content=None, *,
               path: Optional[str] = None) -> bool:
    """Write str (UTF-8) or bytes to *file_path*. Does NOT create parent directories."""
    file_path = _path_arg(file_path, path, "write_file")
    _require_files(file_path, "write a file")
    try:
        if isinstance(content, (bytes, bytearray)):
            with open(file_path, "wb") as handle:
                handle.write(bytes(content))
        else:
            with open(file_path, "w", encoding="utf-8") as handle:
                handle.write("" if content is None else str(content))
        return True
    except Exception:
        return False


def read_file(file_path: Optional[str] = None, *, path: Optional[str] = None) -> Optional[str]:
    """Read *file_path* as UTF-8 text; None on any error."""
    file_path = _path_arg(file_path, path, "read_file")
    _require_files(file_path, "read a file")
    try:
        with open(file_path, "r", encoding="utf-8") as handle:
            return handle.read()
    except Exception:
        return None


def delete_file(file_path: Optional[str] = None, *, path: Optional[str] = None) -> bool:
    """Delete a single file (not a directory); True on success."""
    file_path = _path_arg(file_path, path, "delete_file")
    _require_files(file_path, "delete a file")
    try:
        os.remove(file_path)
        return True
    except Exception:
        return False


def write_file_bytes(file_path: Optional[str] = None, content: bytes = b"", *,
                     path: Optional[str] = None) -> bool:
    """Write bytes to *file_path*. Does NOT create parent directories."""
    file_path = _path_arg(file_path, path, "write_file_bytes")
    _require_files(file_path, "write a file")
    try:
        with open(file_path, "wb") as handle:
            handle.write(bytes(content))
        return True
    except Exception:
        return False


def read_file_bytes(file_path: Optional[str] = None, *, path: Optional[str] = None) -> Optional[bytes]:
    """Read *file_path* as bytes; None on any error."""
    file_path = _path_arg(file_path, path, "read_file_bytes")
    _require_files(file_path, "read a file")
    try:
        with open(file_path, "rb") as handle:
            return handle.read()
    except Exception:
        return None


# FilesController (per-extension file-open interception, PLUGINS-API.md §8)

def _plugin_services():
    from app.exteraless.plugins import PluginServices
    return PluginServices


def _current_plugin_id() -> Optional[str]:
    try:
        plugin_loader = _internal("plugin_loader")
        return plugin_loader.current_plugin_id()
    except Exception:
        return None


def _context_to_dict(context) -> dict:
    """Accept a java.util.Map (Chaquopy) or a plain dict; return a dict."""
    if context is None:
        return {}
    if isinstance(context, dict):
        return dict(context)
    try:  # java.util.Map
        return {str(key): context.get(key) for key in context.keySet()}
    except Exception:
        pass
    try:
        return dict(context)
    except Exception:
        return {}


class staticproperty:
    def __init__(self, fget):
        self.fget = fget.__get__(None, object) if isinstance(fget, staticmethod) else fget

    def __get__(self, obj, owner):
        return self.fget()


class _FileOpenCallback:
    """PyObject handed to Java; called with the OnClickArgs context Map."""

    def __init__(self, file_info: "FilesController.FileInfo"):
        self._file_info = file_info

    def __call__(self, args) -> bool:
        context = _context_to_dict(args)
        place = FilesController.Place._lookup(context.get("place"))
        if not self._file_info._accepts(place):
            return False
        file_name = context.get("file_name")
        if file_name is None:
            file_name = ""
        self._file_info.on_click(FilesController.OnClickArgs(
            place=place,
            file=context.get("file"),
            file_name=str(file_name),
            message=context.get("message"),
            activity=context.get("activity"),
            parent_fragment=context.get("parent_fragment"),
            _extra=context,
        ))
        return True


class FilesController:
    """Interception of file opening by extension (see PLUGINS-API.md).

        secret = FilesController.register(FilesController.FileInfo(
            "zip", on_zip_click,
            whitelist_places=[FilesController.Place.ChatActivity],
            get_icon=make_drawable,
        ))
        FilesController.unregister("zip", secret)

    The legacy form ``register("zip", on_click=..., whitelist_places=[...])``
    is accepted as well. The callback receives a FilesController.OnClickArgs
    (attribute access ``args.file`` and dict-style ``args["file"]`` both work)
    and replaces the default open flow.
    """

    @staticproperty
    @staticmethod
    def DIRECT_FILE_ICONS() -> bool:
        return False

    @staticproperty
    @staticmethod
    def SUPPORT_ICONS() -> bool:
        return FilesController.icons_supported()

    class Place(Enum):
        UNKNOWN = 1
        ChatActivity = 2
        FilteredSearchView = 3
        SharedMediaLayout = 4
        SearchDownloadsContainer = 5
        ChannelAdminLogActivity = 6

        @classmethod
        def _lookup(cls, value) -> "FilesController.Place":
            if isinstance(value, cls):
                return value
            if value is None:
                return cls.UNKNOWN
            if isinstance(value, bool):
                return cls.UNKNOWN
            if isinstance(value, int):
                try:
                    return cls(value)
                except ValueError:
                    return cls.UNKNOWN
            name = getattr(value, "name", None)
            text = str(name() if callable(name) else name) if name is not None else str(value)
            text = text.strip()
            if text.startswith("Place."):
                text = text[len("Place."):]
            if text.isdigit():
                return cls._lookup(int(text))
            member = cls.__members__.get(text)
            if member is not None:
                return member
            lowered = text.lower()
            for member_name, member in cls.__members__.items():
                if member_name.lower() == lowered:
                    return member
            return cls.UNKNOWN

    @dataclass
    class FileInfo:
        ext: str
        on_click: Callable[["FilesController.OnClickArgs"], None] = field(compare=False, repr=False)
        whitelist_places: List["FilesController.Place"] = field(default_factory=list, kw_only=True)
        blacklist_places: List["FilesController.Place"] = field(default_factory=list, kw_only=True)
        get_icon: Optional[Callable[[], Any]] = field(default=None, compare=False, repr=False, kw_only=True)
        _icid: int = field(default=-1, init=False, repr=False, compare=False)

        def __post_init__(self):
            if self.whitelist_places and self.blacklist_places:
                raise ValueError("Cannot use whitelist_places with blacklist_places together")

            if self.get_icon and not FilesController.SUPPORT_ICONS:
                raise ValueError("Custom file icons are not supported by this app version")

            self.whitelist_places = [FilesController.Place._lookup(place)
                                     for place in (self.whitelist_places or ())]
            self.blacklist_places = [FilesController.Place._lookup(place)
                                     for place in (self.blacklist_places or ())]

        def _accepts(self, place: "FilesController.Place") -> bool:
            if self.whitelist_places:
                return place in self.whitelist_places
            if self.blacklist_places:
                return place not in self.blacklist_places
            return True

    @dataclass
    class OnClickArgs:
        place: "FilesController.Place"
        file: Any = field(compare=False, repr=False)
        file_name: str
        message: Any = field(compare=False, repr=False)
        activity: Any = field(compare=False, repr=False)
        parent_fragment: Optional[Any] = field(default=None, compare=False, repr=False)
        _extra: Dict[str, Any] = field(default_factory=dict, compare=False, repr=False)

        def _field_names(self):
            return [item.name for item in fields(self) if not item.name.startswith("_")]

        def __getitem__(self, key):
            if key in self._field_names():
                return getattr(self, key)
            if key in self._extra:
                return self._extra[key]
            raise KeyError(key)

        def get(self, key, default=None):
            try:
                return self[key]
            except KeyError:
                return default

        def __contains__(self, key) -> bool:
            return key in self._field_names() or key in self._extra

        def keys(self):
            names = self._field_names()
            return names + [key for key in self._extra if key not in names]

    class ExtensionAlreadyRegistered(Exception):
        def __init__(self, ext: str):
            super().__init__(f"The file extension '{ext}' is already in use.")

    class ExtensionNotRegistered(Exception):
        def __init__(self, ext: str):
            super().__init__(f"The file extension '{ext}' is not registered.")

    class SecretInvalid(Exception):
        def __init__(self, ext: str, secret: str):
            super().__init__(f"Provided secret '{secret}' for extension '{ext}' is invalid.")

    InvalidSecret = SecretInvalid

    _lock = threading.RLock()
    _registrations = {}

    @classmethod
    def _coerce_file_info(cls, file_info, on_click, whitelist_places, blacklist_places,
                          get_icon, whitelist, blacklist, ext) -> "FilesController.FileInfo":
        if isinstance(file_info, FilesController.FileInfo):
            if on_click is None and whitelist_places is None and blacklist_places is None \
                    and get_icon is None and whitelist is None and blacklist is None:
                return file_info
            on_click = file_info.on_click if on_click is None else on_click
            whitelist_places = file_info.whitelist_places if whitelist_places is None else whitelist_places
            blacklist_places = file_info.blacklist_places if blacklist_places is None else blacklist_places
            get_icon = file_info.get_icon if get_icon is None else get_icon
            ext = file_info.ext
        elif file_info is not None:
            ext = file_info
        whitelist_places = whitelist if whitelist is not None else whitelist_places
        blacklist_places = blacklist if blacklist is not None else blacklist_places
        if not ext:
            raise ValueError("register() requires a file extension")
        if not callable(on_click):
            raise ValueError("register() requires an on_click callback")
        if get_icon is not None and not FilesController.SUPPORT_ICONS:
            get_icon = None
        return FilesController.FileInfo(
            str(ext), on_click,
            whitelist_places=list(whitelist_places or ()),
            blacklist_places=list(blacklist_places or ()),
            get_icon=get_icon,
        )

    @classmethod
    def register(cls, file_info: Union["FilesController.FileInfo", str, None] = None,
                 on_click: Optional[Callable] = None,
                 whitelist_places: Optional[List] = None,
                 blacklist_places: Optional[List] = None,
                 get_icon: Optional[Callable] = None,
                 whitelist: Optional[List] = None, blacklist: Optional[List] = None,
                 icon: bool = False, *, info=None, ext: Optional[str] = None) -> str:
        """Register a handler for ``file_info.ext``; returns the handler secret (keep it)."""
        if file_info is None:
            file_info = info
        file_info = cls._coerce_file_info(file_info, on_click, whitelist_places, blacklist_places,
                                          get_icon, whitelist, blacklist, ext)
        normalized = str(file_info.ext).lstrip(".").lower()
        if not normalized:
            raise ValueError("register() requires a file extension")
        file_info.ext = normalized

        plugin_id = _current_plugin_id()
        if not plugin_id:
            raise RuntimeError(
                "FilesController.register must be called from a plugin context "
                "(on_plugin_load / a hook callback)")

        require_permission = _internal("plugin_loader").require_permission
        require_permission(_PERM_FILES, "intercept file opening",
                           detail=normalized, plugin_id=plugin_id)

        with cls._lock:
            if any(key[1] == normalized for key in cls._registrations):
                raise FilesController.ExtensionAlreadyRegistered(normalized)

        has_icon = bool(icon) or file_info.get_icon is not None
        callback = _FileOpenCallback(file_info)

        services = _plugin_services()
        try:
            secret = services.registerFileHandler(plugin_id, normalized, None,
                                                  None, has_icon, callback)
        except Exception:
            secret = services.registerFileHandler(plugin_id, normalized, None,
                                                  None, has_icon)
        if secret is None:
            raise FilesController.ExtensionAlreadyRegistered(normalized)
        secret = str(secret)
        with cls._lock:
            cls._registrations[(plugin_id, normalized)] = {
                "secret": secret, "file_info": file_info,
                "on_click": file_info.on_click, "get_icon": file_info.get_icon,
            }
        return secret

    @classmethod
    def unregister(cls, ext: str, secret: str) -> None:
        """Remove the handler for *ext*; the secret from register() is required."""
        ext = str(ext).lstrip(".").lower()
        plugin_id = _current_plugin_id()
        with cls._lock:
            key = (plugin_id, ext)
            entry = cls._registrations.get(key)
            if entry is None and plugin_id is None:
                matches = [k for k in cls._registrations if k[1] == ext]
                if len(matches) == 1:
                    key = matches[0]
                    entry = cls._registrations.get(key)
            if entry is None:
                raise FilesController.ExtensionNotRegistered(ext)
            if entry["secret"] != str(secret):
                raise FilesController.SecretInvalid(ext, secret)
            del cls._registrations[key]
        try:
            _plugin_services().unregisterFileHandler(key[0], ext, str(secret))
        except Exception:
            pass

    @staticmethod
    def icons_supported() -> bool:
        """Whether custom file icons are supported by this build."""
        try:
            return bool(_plugin_services().fileIconsSupported())
        except Exception:
            return False

    @classmethod
    def _stop(cls, plugin_id: Optional[str] = None) -> None:
        if plugin_id:
            _unregister_all_for_plugin(plugin_id)
            return
        with cls._lock:
            plugin_ids = {key[0] for key in cls._registrations}
        for owner in plugin_ids:
            _unregister_all_for_plugin(owner)


def _unregister_all_for_plugin(plugin_id: str):
    if not plugin_id:
        return
    with FilesController._lock:
        entries = [(key, entry) for key, entry in FilesController._registrations.items()
                   if key[0] == plugin_id]
        for key, _ in entries:
            del FilesController._registrations[key]
    for (pid, ext), entry in entries:
        try:
            _plugin_services().unregisterFileHandler(pid, ext, entry["secret"])
        except Exception:
            pass
