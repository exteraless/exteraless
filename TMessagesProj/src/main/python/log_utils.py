from collections import deque
from collections.abc import Mapping
from enum import Enum, IntEnum
import itertools
import os
import sys
import threading
import time
import traceback
import types
from typing import Any, Callable, Dict, List, Optional, Tuple, Union


ELYX_PLUGIN_NAMESPACE = "ElyxPlugins"
__all__ = ["LogLevel", "LogRecord", "Logger", "get_logger", "dump"]


class LogLevel(IntEnum):
    VERBOSE = 2
    DEBUG = 3
    INFO = 4
    WARNING = 5
    ERROR = 6
    OFF = 100


def _coerce_level(value: Union[LogLevel, int, str]) -> LogLevel:
    if isinstance(value, LogLevel):
        return value
    if isinstance(value, bool):
        raise TypeError(f"Invalid log level type: {type(value).__name__}")
    if isinstance(value, int):
        try:
            return LogLevel(value)
        except ValueError:
            raise ValueError(f"Unknown log level: {value!r}") from None
    if isinstance(value, str):
        key = value.strip().upper()
        if key in LogLevel.__members__:
            return LogLevel[key]
        raise ValueError(f"Unknown log level: {value!r}")
    raise TypeError(f"Invalid log level type: {type(value).__name__}")


_MAX_ENTRY_BYTES = 4000
_DEV_MODE_REFRESH_SECONDS = 5.0

_dev_mode = None
_dev_mode_checked = 0.0


def _read_dev_mode() -> bool:
    try:
        from java import jclass
        config = jclass("com.exteragram.messenger.ExteraConfig")
    except Exception:
        return False
    try:
        return bool(config.getPluginsDevMode())
    except Exception:
        pass
    try:
        return bool(config.pluginsDevMode)
    except Exception:
        return False


def _set_dev_mode(enabled: bool) -> None:
    global _dev_mode, _dev_mode_checked
    _dev_mode = bool(enabled)
    _dev_mode_checked = time.monotonic()


def _is_dev_mode() -> bool:
    global _dev_mode, _dev_mode_checked
    now = time.monotonic()
    if _dev_mode is None or now - _dev_mode_checked > _DEV_MODE_REFRESH_SECONDS:
        _dev_mode = _read_dev_mode()
        _dev_mode_checked = now
    return _dev_mode


def _default_level() -> LogLevel:
    return LogLevel.DEBUG if _is_dev_mode() else LogLevel.INFO


def _split_for_logcat(text: str, limit: int = _MAX_ENTRY_BYTES) -> List[str]:
    limit = max(16, int(limit))
    if len(text) * 4 <= limit:
        return [text]
    data = text.encode("utf-8", "replace")
    if len(data) <= limit:
        return [text]

    chunks = []
    lines = []
    size = 0
    for line in data.split(b"\n"):
        while len(line) > limit:
            if lines:
                chunks.append(b"\n".join(lines))
                lines, size = [], 0
            cut = limit
            while cut > 0 and (line[cut] & 0xC0) == 0x80:
                cut -= 1
            if cut == 0:
                cut = limit
            chunks.append(line[:cut])
            line = line[cut:]
        added = len(line) + (1 if lines else 0)
        if lines and size + added > limit:
            chunks.append(b"\n".join(lines))
            lines, size, added = [], 0, len(line)
        lines.append(line)
        size += added
    if lines:
        chunks.append(b"\n".join(lines))
    return [chunk.decode("utf-8", "replace") for chunk in chunks]


def _plugin_loader():
    import importlib
    module = sys.modules.get("extera_utils.plugin_loader")
    if module is not None:
        return module
    return importlib.import_module("extera_utils.plugin_loader")


_PLUGIN_MODULE_PREFIXES = ("extera_plugin_",)


def _get_caller_module():
    return sys.modules.get("extera_utils.get_caller")


def _plugin_id_from_frame(frame) -> Optional[str]:
    get_caller = _get_caller_module()
    namespace = getattr(get_caller, "ELYX_PLUGIN_NAMESPACE", ELYX_PLUGIN_NAMESPACE)
    prefixes = getattr(get_caller, "PLUGIN_MODULE_PREFIXES", _PLUGIN_MODULE_PREFIXES)
    module_parts = str(frame.f_globals.get("__name__", "") or "").split(".")
    if len(module_parts) > 1 and module_parts[0] == namespace:
        return module_parts[1]
    for prefix in prefixes:
        if module_parts[0].startswith(prefix) and len(module_parts[0]) > len(prefix):
            return module_parts[0][len(prefix):]
    path_parts = str(frame.f_code.co_filename or "").replace("\\", "/").split("/")
    if namespace in path_parts:
        index = path_parts.index(namespace)
        if index + 1 < len(path_parts) - 1:
            return path_parts[index + 1]
    if len(path_parts) >= 2 and path_parts[-2] == "plugins":
        return os.path.splitext(path_parts[-1])[0]
    return None


def _frame_plugin_id() -> Optional[str]:
    try:
        frame = sys._getframe(1)
    except Exception:
        return None
    get_caller = _get_caller_module()
    from_location = getattr(get_caller, "_plugin_id_from_location", None)
    try:
        while frame is not None:
            if frame.f_globals.get("__name__") != __name__:
                plugin_id = _plugin_id_from_frame(frame)
                if plugin_id:
                    if callable(from_location):
                        try:
                            located = from_location(frame.f_code.co_filename,
                                                    frame.f_globals.get("__name__", ""))
                        except Exception:
                            located = None
                        if located:
                            return str(located)
                    return plugin_id
            frame = frame.f_back
        return None
    finally:
        del frame


def _plugin_id() -> Optional[str]:
    try:
        plugin_id = _plugin_loader().caller_plugin_id()
        if plugin_id:
            return plugin_id
    except Exception:
        pass
    try:
        return _frame_plugin_id()
    except Exception:
        return None


def _strip_plugin_prefix(name: str, plugin_id: str) -> str:
    name = str(name).strip(".")
    for prefix in (f"{ELYX_PLUGIN_NAMESPACE}.{plugin_id}", f"plugin.{plugin_id}", str(plugin_id)):
        if name == prefix:
            return ""
        if name.startswith(prefix + "."):
            return name[len(prefix) + 1:]
    return name


def _is_java(obj: Any) -> bool:
    return type(obj).__module__.startswith("java") or hasattr(obj, "getClass") and hasattr(type(obj), "__javaclass__")


_PRIORITIES = {
    LogLevel.VERBOSE: "v",
    LogLevel.DEBUG: "d",
    LogLevel.INFO: "i",
    LogLevel.WARNING: "w",
    LogLevel.ERROR: "e",
}


def _write(rec: "LogRecord") -> None:
    text = rec.text
    plugin_id = None
    if rec.tag.startswith("plugin."):
        plugin_id = rec.tag[len("plugin."):].split(".", 1)[0]
    try:
        from app.exteraless.plugins import PythonBridge
        if plugin_id:
            PythonBridge.log(plugin_id, f"[{rec.level.name}] {text}")
            return
    except Exception:
        pass
    try:
        from android.util import Log
        tag = rec.tag[:23]
        write = getattr(Log, _PRIORITIES.get(rec.level, "i"))
        limit = _MAX_ENTRY_BYTES - len(tag.encode("utf-8", "replace"))
        for chunk in _split_for_logcat(text, limit):
            write(tag, chunk)
    except Exception:
        print(f"{rec.level.name[0]}/{rec.tag}: {text}", file=sys.stderr)


class LogRecord:
    def __init__(self, level: LogLevel, tag: str, message: str, location: Optional[str],
                 tb: Optional[str], created: float):
        self.level = _coerce_level(level)
        self.tag = str(tag)
        self.message = str(message)
        self.location = location
        self.traceback = tb
        self.created = float(created)

    @property
    def text(self) -> str:
        base = f"[{self.location}] {self.message}" if self.location else self.message
        return f"{base}\n{self.traceback}" if self.traceback else base

    def __repr__(self) -> str:
        return f"<LogRecord {self.level.name} {self.tag}: {self.message!r}>"


def _format_message(msg: Any, args: tuple) -> str:
    text = str(msg)
    if not args:
        return text
    try:
        if len(args) == 1 and isinstance(args[0], dict) and args[0]:
            return text % args[0]
        return text % args
    except Exception as e:
        return f"{text} (formatting failed: {e})"


def _format_exc(exc_info: Any) -> Optional[str]:
    if not exc_info:
        return None
    if isinstance(exc_info, BaseException):
        return "".join(traceback.format_exception(type(exc_info), exc_info, exc_info.__traceback__)).rstrip()
    if isinstance(exc_info, tuple) and len(exc_info) == 3:
        if exc_info[0] is None:
            return None
        return "".join(traceback.format_exception(*exc_info)).rstrip()
    ei = sys.exc_info()
    if ei[0] is None:
        return None
    return "".join(traceback.format_exception(*ei)).rstrip()


def _caller_location(stacklevel: int) -> Optional[str]:
    try:
        frame = sys._getframe(max(1, int(stacklevel)))
        fn = os.path.basename(frame.f_code.co_filename or "?")
        return f"{fn}:{frame.f_lineno}"
    except Exception:
        return None


class _Timer:
    def __init__(self, logger: "Logger", label: str, level: LogLevel):
        self._logger = logger
        self._label = label
        self._level = level
        self._t0 = 0.0

    def __enter__(self) -> "_Timer":
        self._t0 = time.perf_counter()
        return self

    def __exit__(self, exc_type, exc, tb) -> bool:
        ms = (time.perf_counter() - self._t0) * 1000.0
        if exc_type is None:
            self._logger.log(self._level, "%s took %.1f ms", self._label, ms, stacklevel=2)
        else:
            self._logger.log(self._level, "%s failed after %.1f ms", self._label, ms,
                             exc_info=(exc_type, exc, tb), stacklevel=2)
        return False


_IN_HANDLER = threading.local()


class Logger:
    def __init__(self, tag: str, *, show_location: bool = True):
        self._tag = str(tag)
        self._show_location = bool(show_location)
        self._level: Optional[LogLevel] = None
        self._parent: Optional["Logger"] = None
        self._children: Dict[str, "Logger"] = {}
        self._handlers: list = []
        self._lock = threading.RLock()

    @property
    def tag(self) -> str:
        return self._tag

    @property
    def level(self) -> Optional[LogLevel]:
        return self._level

    @level.setter
    def level(self, value: Optional[Union[LogLevel, int, str]]) -> None:
        self._level = None if value is None else _coerce_level(value)

    @property
    def effective_level(self) -> LogLevel:
        cur: Optional[Logger] = self
        while cur is not None:
            if cur._level is not None:
                return cur._level
            cur = cur._parent
        return _default_level()

    def is_enabled_for(self, level: Union[LogLevel, int, str]) -> bool:
        lvl = _coerce_level(level)
        eff = self.effective_level
        return eff < LogLevel.OFF and lvl >= eff

    def child(self, name: str) -> "Logger":
        parts = [p for p in str(name).strip(".").split(".") if p]
        cur = self
        for part in parts:
            with cur._lock:
                ch = cur._children.get(part)
                if ch is None:
                    ch = Logger(f"{cur._tag}.{part}" if cur._tag else part, show_location=cur._show_location)
                    ch._parent = cur
                    cur._children[part] = ch
                cur = ch
        return cur

    def add_handler(self, handler: Callable[[LogRecord], Any]) -> None:
        if not callable(handler):
            raise TypeError("handler must be callable")
        with self._lock:
            if handler not in self._handlers:
                self._handlers.append(handler)

    def remove_handler(self, handler: Callable[[LogRecord], Any]) -> bool:
        with self._lock:
            if handler in self._handlers:
                self._handlers.remove(handler)
                return True
        return False

    def _emit(self, lvl: LogLevel, msg: Any, args: tuple, exc_info: Any = None, stacklevel: int = 1) -> None:
        if lvl >= LogLevel.OFF or not self.is_enabled_for(lvl):
            return
        message = _format_message(msg, args)
        tb = _format_exc(exc_info)
        loc = _caller_location(int(stacklevel) + 2) if self._show_location else None
        rec = LogRecord(lvl, self._tag, message, loc, tb, time.time())
        _write(rec)
        if getattr(_IN_HANDLER, "active", False):
            return
        _IN_HANDLER.active = True
        try:
            cur: Optional[Logger] = self
            while cur is not None:
                with cur._lock:
                    handlers = list(cur._handlers)
                for h in handlers:
                    try:
                        h(rec)
                    except Exception:
                        pass
                cur = cur._parent
        finally:
            _IN_HANDLER.active = False

    def verbose(self, msg: Any, *args, exc_info: Any = None, stacklevel: int = 1) -> None:
        self._emit(LogLevel.VERBOSE, msg, args, exc_info, stacklevel)

    def debug(self, msg: Any, *args, exc_info: Any = None, stacklevel: int = 1) -> None:
        self._emit(LogLevel.DEBUG, msg, args, exc_info, stacklevel)

    def info(self, msg: Any, *args, exc_info: Any = None, stacklevel: int = 1) -> None:
        self._emit(LogLevel.INFO, msg, args, exc_info, stacklevel)

    def warning(self, msg: Any, *args, exc_info: Any = None, stacklevel: int = 1) -> None:
        self._emit(LogLevel.WARNING, msg, args, exc_info, stacklevel)

    warn = warning

    def error(self, msg: Any, *args, exc_info: Any = None, stacklevel: int = 1) -> None:
        self._emit(LogLevel.ERROR, msg, args, exc_info, stacklevel)

    def exception(self, msg: Any, *args, exc_info: Any = True, stacklevel: int = 1) -> None:
        self._emit(LogLevel.ERROR, msg, args, exc_info, stacklevel)

    def log(self, level: Union[LogLevel, int, str], msg: Any, *args,
            exc_info: Any = None, stacklevel: int = 1) -> None:
        self._emit(_coerce_level(level), msg, args, exc_info, stacklevel)

    def dump(self, obj: Any, label: Optional[str] = None, *,
             level: Union[LogLevel, int, str] = LogLevel.DEBUG,
             depth: int = 2, max_items: int = 20, stacklevel: int = 1) -> None:
        rendered = dump(obj, depth=depth, max_items=max_items)
        text = f"{label}: {rendered}" if label else rendered
        self._emit(_coerce_level(level), "%s", (text,), None, stacklevel)

    def timed(self, label: str, level: Union[LogLevel, int, str] = LogLevel.DEBUG) -> _Timer:
        return _Timer(self, str(label), _coerce_level(level))

    def __repr__(self) -> str:
        return f"<Logger {self._tag} level={self.effective_level.name}>"


_OPAQUE_PACKAGES = (
    "java.", "javax.", "android.", "androidx.", "kotlin.", "kotlinx.",
    "dalvik.", "libcore.", "sun.", "com.android.", "com.chaquo.",
)
_SPARSE_ARRAYS = frozenset({
    "android.util.SparseArray",
    "android.util.LongSparseArray",
    "android.util.SparseIntArray",
    "android.util.SparseLongArray",
    "android.util.SparseBooleanArray",
    "androidx.collection.SparseArrayCompat",
    "androidx.collection.LongSparseArray",
})
_LEAF_TYPES = (
    type,
    BaseException,
    types.ModuleType,
    types.FunctionType,
    types.BuiltinFunctionType,
    types.MethodType,
)
_INLINE_WIDTH = 100
_LEAF_REPR_LIMIT = 300


class _JavaTypes:
    __slots__ = ("Object", "Enum", "Collection", "Map", "System", "Modifier")

    def __init__(self, jclass):
        self.Object = jclass("java.lang.Object")
        self.Enum = jclass("java.lang.Enum")
        self.Collection = jclass("java.util.Collection")
        self.Map = jclass("java.util.Map")
        self.System = jclass("java.lang.System")
        self.Modifier = jclass("java.lang.reflect.Modifier")


_java_types_cache = []


def _java_types() -> Optional[_JavaTypes]:
    if _java_types_cache:
        return _java_types_cache[0]
    try:
        from java import jclass
        value = _JavaTypes(jclass)
    except Exception:
        value = None
    _java_types_cache.append(value)
    return value


class _Unreadable:
    __slots__ = ("error",)

    def __init__(self, error: BaseException):
        self.error = error

    def __repr__(self):
        return f"<{type(self.error).__name__}: {self.error}>"


def _truncate(text: str, limit: int = _LEAF_REPR_LIMIT) -> str:
    return text if len(text) <= limit else text[:limit] + "…"


def _scalar_repr(obj: Any) -> Optional[str]:
    if obj is None or isinstance(obj, (bool, int, float, complex)):
        return repr(obj)
    if isinstance(obj, str):
        return _truncate(repr(obj))
    if isinstance(obj, (bytes, bytearray)):
        return repr(bytes(obj)) if len(obj) <= 32 else f"{type(obj).__name__}[{len(obj)}]"
    if isinstance(obj, Enum):
        return f"{type(obj).__name__}.{obj.name}"
    if isinstance(obj, _Unreadable):
        return repr(obj)
    return None


def _python_fields(obj: Any) -> Dict[str, Any]:
    result = {}
    try:
        attrs = object.__getattribute__(obj, "__dict__")
    except Exception:
        attrs = None
    if isinstance(attrs, dict):
        for name, value in attrs.items():
            if not str(name).startswith("_chaquopy"):
                result[name] = value

    for cls in type(obj).__mro__:
        slots = cls.__dict__.get("__slots__", ())
        if isinstance(slots, str):
            slots = (slots,)
        for name in slots:
            if name in result or name in ("__dict__", "__weakref__"):
                continue
            try:
                result[name] = object.__getattribute__(obj, name)
            except Exception:
                pass
    return result


def _java_type_name(klass) -> str:
    if klass.isArray() or klass.isPrimitive():
        return str(klass.getSimpleName())
    return str(klass.getName()).rsplit(".", 1)[-1].replace("$", ".")


def _java_iter(iterator):
    while iterator.hasNext():
        yield iterator.next()


class _Dumper:
    def __init__(self, depth: int, max_items: int):
        self._depth = max(0, int(depth))
        self._max_items = max(0, int(max_items))
        self._lines = []
        self._path = set()
        self._java = _java_types()

    def render(self, obj: Any) -> str:
        self._node("", obj, 0)
        return "\n".join(self._lines)

    def _node(self, label: str, obj: Any, level: int) -> None:
        pad = "  " * level
        try:
            header, key, kind, entries = self._inspect(obj)
        except Exception as e:
            self._lines.append(f"{pad}{label}{_Unreadable(e)!r}")
            return

        if entries is None:
            self._lines.append(f"{pad}{label}{header}")
            return
        if key is not None and key in self._path:
            self._lines.append(f"{pad}{label}{header} <cycle>")
            return
        opening, closing = ("[", "]") if kind == "seq" else ("{", "}")
        if level >= self._depth:
            self._lines.append(f"{pad}{label}{header} {opening}…{closing}")
            return

        try:
            items, hidden = entries()
        except Exception as e:
            self._lines.append(f"{pad}{label}{header} {_Unreadable(e)!r}")
            return

        if not items and not hidden:
            self._lines.append(f"{pad}{label}{header} {opening}{closing}")
            return
        if kind != "obj" and not hidden:
            inline = self._inline(items, kind)
            if inline is not None:
                self._lines.append(f"{pad}{label}{header} {inline}")
                return

        self._lines.append(f"{pad}{label}{header}")
        if key is not None:
            self._path.add(key)
        try:
            for item_label, value in items:
                self._node(item_label, value, level + 1)
        finally:
            if key is not None:
                self._path.discard(key)
        if hidden:
            self._lines.append(f"{pad}  … {hidden} more")

    @staticmethod
    def _inline(items: List[Tuple[str, Any]], kind: str) -> Optional[str]:
        parts = []
        for item_label, value in items:
            text = _scalar_repr(value)
            if text is None:
                return None
            parts.append(text if kind == "seq" else f"{item_label}{text}")
        text = ", ".join(parts)
        if len(text) > _INLINE_WIDTH:
            return None
        return f"[{text}]" if kind == "seq" else f"{{{text}}}"

    def _take(self, items, total: int):
        taken = list(itertools.islice(items, self._max_items))
        return taken, max(0, total - len(taken))

    @staticmethod
    def _key(key: Any) -> str:
        text = _scalar_repr(key)
        return text if text is not None else _truncate(str(key), 60)

    def _is_java_object(self, obj: Any) -> bool:
        if self._java is None:
            return False
        try:
            return isinstance(obj, self._java.Object)
        except Exception:
            return False

    def _inspect(self, obj: Any):
        scalar = _scalar_repr(obj)
        if scalar is not None:
            return scalar, None, None, None

        if self._is_java_object(obj):
            obj_fields = _python_fields(obj)
            if not obj_fields:
                return self._inspect_java(obj)
            return type(obj).__name__, id(obj), "obj", \
                lambda: ([(f"{n} = ", v) for n, v in obj_fields.items()], 0)

        if isinstance(obj, _LEAF_TYPES):
            return _truncate(repr(obj)), None, None, None
        if isinstance(obj, Mapping):
            return (
                f"{type(obj).__name__}({len(obj)})", id(obj), "map",
                lambda: self._take(((f"{self._key(k)}: ", v) for k, v in obj.items()), len(obj)),
            )
        if isinstance(obj, tuple) and hasattr(type(obj), "_fields"):
            return type(obj).__name__, id(obj), "obj", \
                lambda: ([(f"{n} = ", v) for n, v in zip(obj._fields, obj)], 0)
        if isinstance(obj, (list, tuple, set, frozenset, deque)):
            return (
                f"{type(obj).__name__}({len(obj)})", id(obj), "seq",
                lambda: self._take(((f"[{i}] = ", v) for i, v in enumerate(obj)), len(obj)),
            )

        obj_fields = _python_fields(obj)
        if obj_fields:
            return type(obj).__name__, id(obj), "obj", \
                lambda: ([(f"{n} = ", v) for n, v in obj_fields.items()], 0)
        return _truncate(repr(obj)), None, None, None

    def _inspect_java(self, obj: Any):
        java = self._java
        klass = obj.getClass()
        name = str(klass.getName())
        short = _java_type_name(klass)
        key = ("java", int(java.System.identityHashCode(obj)))

        if klass.isArray():
            component = klass.getComponentType()
            length = len(obj)
            header = f"{_java_type_name(component)}[{length}]"
            if str(component.getName()) in ("byte", "char"):
                return header, None, None, None
            return header, key, "seq", \
                lambda: self._take(((f"[{i}] = ", obj[i]) for i in range(length)), length)

        if isinstance(obj, java.Enum):
            return f"{short}.{obj.name()}", None, None, None
        if isinstance(obj, java.Collection):
            size = obj.size()
            return (
                f"{short}({size})", key, "seq",
                lambda: self._take(((f"[{i}] = ", v) for i, v in enumerate(_java_iter(obj.iterator()))), size),
            )
        if isinstance(obj, java.Map):
            size = obj.size()
            return (
                f"{short}({size})", key, "map",
                lambda: self._take(
                    ((f"{self._key(e.getKey())}: ", e.getValue()) for e in _java_iter(obj.entrySet().iterator())),
                    size,
                ),
            )
        if name in _SPARSE_ARRAYS:
            size = obj.size()
            return (
                f"{short}({size})", key, "map",
                lambda: self._take(((f"{self._key(obj.keyAt(i))}: ", obj.valueAt(i)) for i in range(size)), size),
            )
        if name.startswith(_OPAQUE_PACKAGES):
            text = str(obj)
            return _truncate(text if text.startswith((name, short)) else f"{short}({text})"), None, None, None

        return f"{short} @{key[1] & 0xFFFFFFFF:x}", key, "obj", lambda: (self._java_fields(obj, klass), 0)

    def _java_fields(self, obj: Any, klass) -> List[Tuple[str, Any]]:
        modifier = self._java.Modifier
        chain = []
        while klass is not None and not str(klass.getName()).startswith(_OPAQUE_PACKAGES):
            chain.append(klass)
            klass = klass.getSuperclass()

        result = []
        for current in reversed(chain):
            for java_field in current.getDeclaredFields():
                if java_field.isSynthetic() or modifier.isStatic(java_field.getModifiers()):
                    continue
                try:
                    java_field.setAccessible(True)
                    value = java_field.get(obj)
                except Exception as e:
                    value = _Unreadable(e)
                result.append((f"{java_field.getName()} = ", value))
        return result


def dump(obj: Any, depth: int = 2, max_items: int = 20) -> str:
    """Multi-line structured rendering of *obj*: Python containers and
    objects, Java arrays, collections, maps, enums, sparse arrays and
    fields, with cycle detection and per-level truncation."""
    try:
        return _Dumper(depth, max_items).render(obj)
    except Exception as e:
        return f"<dump failed: {type(e).__name__}: {e}>"


_PLUGIN_LOGGERS: Dict[str, Logger] = {}
_LOGGERS_LOCK = threading.RLock()


def _plugin_logger(plugin_id: str) -> Logger:
    key = str(plugin_id or "plugin").strip() or "plugin"
    with _LOGGERS_LOCK:
        lg = _PLUGIN_LOGGERS.get(key)
        if lg is None:
            lg = Logger(f"plugin.{key}")
            _PLUGIN_LOGGERS[key] = lg
        return lg


def _reset_plugin_logger(plugin_id: str) -> None:
    key = str(plugin_id or "plugin").strip() or "plugin"
    with _LOGGERS_LOCK:
        _PLUGIN_LOGGERS.pop(key, None)


def get_logger(name: Optional[str] = None) -> Logger:
    pid = _plugin_id()
    if pid:
        base = _plugin_logger(pid)
        name = _strip_plugin_prefix(name, pid) if name else ""
        return base.child(name) if name else base
    return Logger(str(name).strip(".") if name else "python")
