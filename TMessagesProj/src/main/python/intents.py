"""IntentsManager — global before/after handlers for links and intents
processed by the client (PLUGINS-API.md §8.1).

Matching happens on the Java side (IntentsDispatcher); only matching events
cross into Python. A before-handler returning True aborts the remaining
handlers and the original handling; after-handlers cannot abort.

    from intents import IntentsManager as IM

    def on_chat(id, query_args):
        ...

    handle = IM.new_global_before_handler(IM.HandlerInfo(
        on_chat, scheme="tg", host="chat",
        required_path_args_names=["id"],
    ))
    handle.unhandle()

The callback signature is inspected: parameters named after path template
variables, query arguments or the standard names (intent, scheme, host, path,
query_args, action, flags, type, categories) receive those values; names that
are not available are left to their defaults.
"""

import inspect
import json
import re
import threading
from contextlib import suppress
from dataclasses import dataclass, field
from typing import Any, Callable, Dict, List, Optional, Tuple
from urllib.parse import parse_qsl


_PATH_ARG_RE = re.compile(r"\{([A-Za-z_][A-Za-z0-9_]*)}")

_STANDARD_ORDER = ("intent", "scheme", "host", "path", "query_args",
                   "action", "flags", "type", "categories")

_LEGACY_FILTER_ALIASES = {
    "schemes": "scheme",
    "hosts": "host",
    "path_template": "path",
    "query_args": "required_path_args_names",
    "flags": "whitelist_flags",
}

_HANDLER_INFO_FIELDS = ("scheme", "host", "path", "required_path_args_names", "action",
                        "whitelist_flags", "blacklist_flags", "type", "categories")


def _context_to_dict(context) -> Dict[str, Any]:
    """Accept a java.util.Map (Chaquopy) or a plain dict; return a dict."""
    if context is None:
        return {}
    if isinstance(context, dict):
        return dict(context)
    try:
        return {str(key): context.get(key) for key in context.keySet()}
    except Exception:
        pass
    try:
        return dict(context)
    except Exception:
        return {}


def _plugin_services():
    try:
        from app.exteraless.plugins import PluginServices
        return PluginServices
    except Exception:
        from extera_utils.plugin_loader import engine_java_class
        return engine_java_class("app.exteraless.plugins.PluginServices")


def _as_list(value) -> list:
    if value is None:
        return []
    if isinstance(value, (list, tuple, set, frozenset)):
        return list(value)
    return [value]


def _normalize_path(path: Optional[str]) -> Optional[str]:
    if path is None:
        return None
    path = str(path).strip()
    if not path:
        return None
    if not path.startswith("/"):
        path = "/" + path
    return path


def _build_path_regex(path: Optional[str]) -> Tuple[Optional[str], Tuple[str, ...]]:
    if path is None:
        return None, ()
    result = []
    names = []
    last_index = 0
    for match in _PATH_ARG_RE.finditer(path):
        result.append(re.escape(path[last_index:match.start()]))
        result.append(r"[^/]+")
        names.append(match.group(1))
        last_index = match.end()
    result.append(re.escape(path[last_index:]))
    return "^" + "".join(result) + "$", tuple(names)


def _normalize_names(names) -> Tuple[str, ...]:
    normalized = []
    for name in _as_list(names):
        current = str(name).strip()
        if current and current not in normalized:
            normalized.append(current)
    return tuple(normalized)


def _normalize_flags(flags) -> Tuple[int, ...]:
    normalized = []
    for flag in _as_list(flags):
        current = int(flag)
        if current not in normalized:
            normalized.append(current)
    return tuple(normalized)


def _optional_str(value, lower: bool = False) -> Optional[str]:
    if value is None:
        return None
    value = str(value).strip()
    if not value:
        return None
    return value.lower() if lower else value


def _extract_path_args(path_template: Optional[str], actual_path: Optional[str]) -> Dict[str, str]:
    if not path_template or not actual_path:
        return {}
    template_parts = [part for part in path_template.split("/") if part]
    actual_parts = [part for part in str(actual_path).split("/") if part]
    if len(template_parts) != len(actual_parts):
        return {}
    result = {}
    for template_part, actual_part in zip(template_parts, actual_parts):
        match = _PATH_ARG_RE.fullmatch(template_part)
        if match:
            result[match.group(1)] = actual_part
        elif template_part != actual_part:
            return {}
    return result


def _query_from_string(query: Optional[str]) -> Dict[str, str]:
    if not query:
        return {}
    result = {}
    for key, value in parse_qsl(str(query), keep_blank_values=True):
        if key:
            result[key] = value
    return result


def _intent_data(intent):
    if intent is None:
        return None
    with suppress(Exception):
        return intent.getData()
    return None


def _to_categories(raw) -> set:
    if raw is None:
        return set()
    with suppress(Exception):
        return {str(category) for category in raw if category is not None}
    with suppress(Exception):
        return {str(category) for category in raw.toArray() if category is not None}
    return set()


class _HandlerSpec:
    __slots__ = ("callback", "before", "priority", "scheme", "host", "path", "path_regex",
                 "required_path_args_names", "action", "whitelist_flags",
                 "blacklist_flags", "type", "categories", "extra_filters")

    def __init__(self, info: "IntentsManager.HandlerInfo", before: bool,
                 extra_filters: Optional[Dict[str, Any]] = None):
        self.callback = info.callback
        self.before = bool(before)
        self.priority = 0 if info.priority is None else int(info.priority)
        self.scheme = _optional_str(info.scheme, lower=True)
        self.host = _optional_str(info.host, lower=True)
        self.path = _normalize_path(info.path)
        self.path_regex, _ = _build_path_regex(self.path)
        self.required_path_args_names = _normalize_names(info.required_path_args_names)
        self.action = _optional_str(info.action)
        self.whitelist_flags = _normalize_flags(info.whitelist_flags)
        self.blacklist_flags = _normalize_flags(info.blacklist_flags)
        self.type = _optional_str(info.type)
        self.categories = _normalize_names(info.categories)
        self.extra_filters = dict(extra_filters or {})

    def filters(self) -> Dict[str, Any]:
        out: Dict[str, Any] = {"priority": self.priority}
        if self.scheme is not None:
            out["scheme"] = self.scheme
            out["schemes"] = [self.scheme]
        if self.host is not None:
            out["host"] = self.host
            out["hosts"] = [self.host]
        if self.path is not None:
            out["path"] = self.path
            out["path_regex"] = self.path_regex
            out["path_template"] = self.path
        if self.required_path_args_names:
            out["required_path_args_names"] = list(self.required_path_args_names)
            out["query_args"] = list(self.required_path_args_names)
        if self.action is not None:
            out["action"] = self.action
        if self.whitelist_flags:
            out["whitelist_flags"] = list(self.whitelist_flags)
            out["flags"] = list(self.whitelist_flags)
        if self.blacklist_flags:
            out["blacklist_flags"] = list(self.blacklist_flags)
        if self.type is not None:
            out["type"] = self.type
        if self.categories:
            out["categories"] = list(self.categories)
        for key, value in self.extra_filters.items():
            out.setdefault(key, value)
        return out


def _build_callback_context(spec: _HandlerSpec, raw_context) -> Tuple[Dict[str, Any], list]:
    context = _context_to_dict(raw_context)
    intent = context.get("intent")
    data = _intent_data(intent)

    scheme = context.get("scheme")
    host = context.get("host")
    path = context.get("path")
    if data is not None and scheme is None and host is None and path is None:
        with suppress(Exception):
            scheme = data.getScheme()
            host = data.getHost()
            path = data.getPath()
    scheme = None if scheme is None else str(scheme)
    host = None if host is None else str(host)
    path = None if path is None else str(path)

    action = context.get("action")
    if action is None and intent is not None:
        with suppress(Exception):
            action = intent.getAction()
    action = None if action is None else str(action)

    flags = 0
    raw_flags = context.get("flags")
    if raw_flags is None and intent is not None:
        with suppress(Exception):
            raw_flags = intent.getFlags()
    with suppress(Exception):
        flags = int(raw_flags or 0)

    type_value = context.get("type")
    if type_value is None and intent is not None:
        with suppress(Exception):
            type_value = intent.getType()
    type_value = None if type_value is None else str(type_value)

    raw_categories = context.get("categories")
    if raw_categories is None and intent is not None:
        with suppress(Exception):
            raw_categories = intent.getCategories()
    categories = _to_categories(raw_categories)

    query_args: Dict[str, Any] = {}
    for key in ("query_args", "query"):
        nested = context.get(key)
        if nested is not None:
            query_args = {str(name): value for name, value in _context_to_dict(nested).items()}
            if query_args:
                break
    if not query_args:
        query = None
        with suppress(Exception):
            query = data.getQuery() if data is not None else None
        if not query:
            data_string = context.get("data_string")
            if data_string and "?" in str(data_string):
                query = str(data_string).split("?", 1)[1].split("#", 1)[0]
        query_args = _query_from_string(query)

    path_args: Dict[str, Any] = {}
    for key in ("path_vars", "path_args"):
        nested = context.get(key)
        if nested is not None:
            path_args.update({str(name): value for name, value in _context_to_dict(nested).items()})
    for name, value in _extract_path_args(spec.path, path).items():
        path_args.setdefault(name, value)

    named_context = {
        "intent": intent,
        "scheme": scheme,
        "host": host,
        "path": path,
        "query_args": query_args,
        "action": action,
        "flags": flags,
        "type": type_value,
        "categories": categories,
    }
    extras = {key: value for key, value in context.items()
              if key not in named_context and key not in ("query", "path_vars", "path_args")}
    for name in path_args:
        extras.pop(name, None)
    dynamic_context = {**path_args, **query_args}
    standard_args = [intent, scheme, host, path, query_args, action, flags, type_value, categories]
    return {**extras, **dynamic_context, **named_context}, standard_args


def _invoke(callback: Callable, available: Dict[str, Any], standard_args: list):
    try:
        signature = inspect.signature(callback)
    except (TypeError, ValueError):
        return callback(*standard_args)

    args = []
    kwargs = {}
    consumed_standard = set()
    bound_names = set()
    has_var_args = False
    has_var_kwargs = False
    positional_open = True

    for parameter in signature.parameters.values():
        if parameter.kind == inspect.Parameter.VAR_POSITIONAL:
            has_var_args = True
            continue
        if parameter.kind == inspect.Parameter.VAR_KEYWORD:
            has_var_kwargs = True
            continue

        if parameter.name not in available:
            if parameter.kind != inspect.Parameter.KEYWORD_ONLY:
                positional_open = False
            continue

        value = available[parameter.name]
        bound_names.add(parameter.name)
        if parameter.name in _STANDARD_ORDER:
            consumed_standard.add(parameter.name)

        if parameter.kind == inspect.Parameter.POSITIONAL_ONLY and positional_open:
            args.append(value)
        elif parameter.kind == inspect.Parameter.POSITIONAL_OR_KEYWORD and positional_open:
            args.append(value)
        else:
            kwargs[parameter.name] = value

    if has_var_args and positional_open:
        for name, value in zip(_STANDARD_ORDER, standard_args):
            if name not in consumed_standard:
                args.append(value)

    if has_var_kwargs:
        for key, value in available.items():
            if key not in kwargs and key not in bound_names:
                kwargs[key] = value

    return callback(*args, **kwargs)


class _IntentCallback:
    """PyObject handed to Java; called with the dispatch context Map."""

    def __init__(self, spec: _HandlerSpec):
        self._spec = spec

    def __call__(self, context):
        available, standard_args = _build_callback_context(self._spec, context)
        result = _invoke(self._spec.callback, available, standard_args)
        if self._spec.before:
            return result is True
        return None


class IntentsManager:
    """Registry of global intent/link handlers (see module docstring)."""

    _AS = ["tg", "https", "http"]

    @dataclass
    class HandlerInfo:
        callback: Callable
        scheme: Optional[str] = field(default=None)
        host: Optional[str] = field(default=None)
        path: Optional[str] = field(default=None)
        required_path_args_names: Optional[List[str]] = field(default=None)
        priority: Optional[int] = field(default=0)
        action: Optional[str] = field(default=None)
        whitelist_flags: Optional[List[int]] = field(default=None)
        blacklist_flags: Optional[List[int]] = field(default=None)
        type: Optional[str] = field(default=None)
        categories: Optional[List[str]] = field(default=None)

    @dataclass
    class HandlerHandle:
        handler_id: str
        plugin_id: Optional[str] = None

        def unhandle(self):
            IntentsManager.unhandle(self.handler_id)

    class HandlerNotRegistered(Exception):
        def __init__(self, handler_id: str):
            super().__init__(f"Handler '{handler_id}' is not registered.")

    _lock = threading.RLock()
    _handlers: Dict[str, Dict[str, Any]] = {}
    _by_plugin: Dict[str, set] = {}

    @staticmethod
    def parse(url: str) -> Dict[str, str]:
        url = str(url)
        s1 = url.split("://", 1)
        if "://" not in url or len(s1) == 1:
            raise ValueError(f"Invalid uri: {url}")

        s2 = s1[1].split("/", 1)
        result = {
            "scheme": s1[0],
            "host": s2[0],
        }
        if len(s2) > 1:
            result["path"] = s2[1]
        if "?" in s1[1]:
            result["query"] = s1[1].split("?", 1)[1]
        return result

    @staticmethod
    def new_global_before_handler(info=None, *, priority: Optional[int] = None, **filters):
        """Register a before-handler; usable with a HandlerInfo, a callable or as a decorator."""
        return IntentsManager._register(True, info, priority, filters)

    @staticmethod
    def new_global_after_handler(info=None, *, priority: Optional[int] = None, **filters):
        """Register an after-handler; usable with a HandlerInfo, a callable or as a decorator."""
        return IntentsManager._register(False, info, priority, filters)

    @staticmethod
    def _coerce_info(info, priority: Optional[int],
                     filters: Dict[str, Any]) -> Tuple["IntentsManager.HandlerInfo", Dict[str, Any]]:
        values: Dict[str, Any] = {}
        extra: Dict[str, Any] = {}
        for key, value in filters.items():
            target = _LEGACY_FILTER_ALIASES.get(key, key)
            if target in ("scheme", "host") and isinstance(value, (list, tuple, set)):
                items = [item for item in value if item is not None]
                extra[key if key.endswith("s") else key + "s"] = [str(item).lower() for item in items]
                value = items[0] if len(items) == 1 else None
                if value is None:
                    continue
            if target in _HANDLER_INFO_FIELDS:
                values[target] = value
            elif target != "callback" and target != "priority":
                extra[key] = value
        if "priority" in filters and priority is None:
            priority = filters["priority"]

        if isinstance(info, IntentsManager.HandlerInfo):
            if not values and priority is None:
                return info, extra
            merged = {name: getattr(info, name) for name in _HANDLER_INFO_FIELDS}
            merged.update(values)
            return IntentsManager.HandlerInfo(
                info.callback,
                priority=info.priority if priority is None else priority,
                **merged), extra
        return IntentsManager.HandlerInfo(
            info, priority=0 if priority is None else priority, **values), extra

    @staticmethod
    def _register(before: bool, info, priority: Optional[int], filters: Dict[str, Any]):
        if info is None:
            return lambda real_fn: IntentsManager._register(before, real_fn, priority, filters)
        handler_info, extra = IntentsManager._coerce_info(info, priority, filters)
        if not callable(handler_info.callback):
            raise TypeError("handler must be callable")
        from extera_utils import plugin_loader
        plugin_id = plugin_loader.current_plugin_id()
        if not plugin_id:
            raise RuntimeError(
                "IntentsManager handlers must be registered from a plugin "
                "context (on_plugin_load / a hook callback)")
        spec = _HandlerSpec(handler_info, before, extra)
        PluginServices = _plugin_services()

        filters_json = json.dumps(spec.filters(), ensure_ascii=False)
        handler_id = PluginServices.registerIntentHandler(
            plugin_id, bool(before), filters_json, int(spec.priority),
            _IntentCallback(spec))
        if handler_id is None:
            raise RuntimeError("registerIntentHandler failed on the Java side")
        handler_id = str(handler_id)
        with IntentsManager._lock:
            IntentsManager._handlers[handler_id] = {
                "plugin_id": plugin_id, "before": bool(before),
            }
            IntentsManager._by_plugin.setdefault(plugin_id, set()).add(handler_id)
        return IntentsManager.HandlerHandle(handler_id=handler_id,
                                            plugin_id=plugin_id)

    @staticmethod
    def unhandle(handler_id: str):
        handler_id = str(getattr(handler_id, "handler_id", handler_id))
        with IntentsManager._lock:
            record = IntentsManager._handlers.pop(handler_id, None)
            if record is None:
                raise IntentsManager.HandlerNotRegistered(handler_id)
            bucket = IntentsManager._by_plugin.get(record["plugin_id"])
            if bucket is not None:
                bucket.discard(handler_id)
        try:
            _plugin_services().unregisterIntentHandler(record["plugin_id"], handler_id)
        except Exception:
            pass

    @classmethod
    def _stop(cls, plugin_id: Optional[str] = None):
        if plugin_id:
            _unhandle_all_for_plugin(plugin_id)
            return
        with cls._lock:
            plugin_ids = list(cls._by_plugin)
        for owner in plugin_ids:
            _unhandle_all_for_plugin(owner)


def _unhandle_all_for_plugin(plugin_id: str):
    if not plugin_id:
        return
    with IntentsManager._lock:
        ids = list(IntentsManager._by_plugin.pop(plugin_id, ()))
        for handler_id in ids:
            IntentsManager._handlers.pop(handler_id, None)
    if not ids:
        return
    try:
        PluginServices = _plugin_services()
    except Exception:
        return
    for handler_id in ids:
        try:
            PluginServices.unregisterIntentHandler(plugin_id, handler_id)
        except Exception:
            pass
