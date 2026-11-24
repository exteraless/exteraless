"""Public plugin API (BasePlugin, hook/menu contracts) — part of the exteraless plugin SDK.

This module is import-safe without Chaquopy: the Java bridge is resolved at
import time inside try/except, and every bridge call degrades gracefully when
running on a host interpreter.
"""

import functools
import json
import sys
import threading
import types
from abc import ABC
from dataclasses import dataclass, field
from enum import Enum
from typing import Any, Callable, Dict, List, Optional


_internal_modules = {}


def _internal(name):
    module = _internal_modules.get(name)
    if module is None:
        import importlib
        module = importlib.import_module("extera_utils." + name)
        _internal_modules[name] = module
    return module


def _engine_class(name):
    try:
        engine_java_class = _internal("plugin_loader").engine_java_class
    except Exception:
        return None
    return engine_java_class(name)


try:
    from app.exteraless.plugins import PluginServices, PythonBridge
except Exception:  # host interpreter (no Chaquopy) — see fallback paths below
    PluginServices = _engine_class("app.exteraless.plugins.PluginServices")
    PythonBridge = _engine_class("app.exteraless.plugins.PythonBridge")


# Hook contracts

class HookStrategy:
    """Strategy strings returned by event hooks. Java compares them literally."""
    DEFAULT = "DEFAULT"
    CANCEL = "CANCEL"
    MODIFY = "MODIFY"
    MODIFY_FINAL = "MODIFY_FINAL"
    NONE = DEFAULT


class HookResult:
    __slots__ = ("strategy", "request", "response", "update", "updates", "params", "result", "error")

    def __init__(self, strategy: str = HookStrategy.DEFAULT, request=None, response=None,
                 update=None, updates=None, params=None, result=None, error: Any = None):
        self.strategy = strategy
        self.request = request
        self.response = response
        self.update = update
        self.updates = updates
        self.params = params
        self.result = result
        self.error = error

    def __repr__(self):
        return f"HookResult(strategy={self.strategy!r})"


class AppEvent:
    """Application lifecycle events delivered to on_app_event()."""
    START = "START"
    STOP = "STOP"
    PAUSE = "PAUSE"
    RESUME = "RESUME"

    @staticmethod
    def from_java(event: str) -> Optional[str]:
        """Map a Java-side event name ("app_start", ...) to an AppEvent constant."""
        return _APP_EVENT_FROM_JAVA.get(event)


_APP_EVENT_FROM_JAVA = {
    "app_start": AppEvent.START,
    "app_stop": AppEvent.STOP,
    "app_pause": AppEvent.PAUSE,
    "app_resume": AppEvent.RESUME,
}


@dataclass
class PluginMetadata:
    id: str = ""
    name: str = ""
    description: str = ""
    author: str = ""
    version: str = ""
    icon: Optional[str] = None
    min_version: str = ""
    requirements: List[str] = field(default_factory=list)


class PluginError(Exception):
    plugin_id: Optional[str]

    def __init__(self, message: str = "", plugin_id: Optional[str] = None):
        super().__init__(message)
        self.plugin_id = plugin_id


class IntentHookType(Enum):
    BEFORE = 0
    AFTER = 1


# Menus

class MenuItemType(str, Enum):
    """Menu placements; values are exact Java enum names (MenuItemRecord.MenuType)."""
    MESSAGE_CONTEXT_MENU = "MESSAGE_CONTEXT_MENU"
    DRAWER_MENU = "DRAWER_MENU"
    MAIN_MENU = "MAIN_MENU"
    CHAT_ACTION_MENU = "CHAT_ACTION_MENU"
    PROFILE_ACTION_MENU = "PROFILE_ACTION_MENU"
    CHAT_CONTEXT = MESSAGE_CONTEXT_MENU

    def __str__(self):
        return self.value


@dataclass
class MenuItemData:
    """Declaration of a menu item added by a plugin."""
    menu_type: str
    text: str
    on_click: Callable[[Dict[str, Any]], None]
    item_id: Optional[str] = None
    icon: Optional[str] = None
    subtext: Optional[str] = None
    condition: Optional[str] = None  # MVEL visibility expression (stored as-is)
    priority: int = 0
    on_long_click: Optional[Callable[[Dict[str, Any]], None]] = None


# Xposed-style method hooking

def _sdk_log(message: str) -> None:
    try:
        from android_utils import log
        log(message)
    except Exception:
        print(f"[exteraless:sdk] {message}", file=sys.stderr)


class XposedHook(ABC):
    """Common base of MethodHook and MethodReplacement."""


class BaseHook(XposedHook):
    """Base class for Xposed-style hook handlers.

    The Java bridge checks for the attributes below on the handler object
    (``before_hooked_method(param)`` / ``after_hooked_method(param)`` /
    ``replace_hooked_method(param)``); ``param`` is the Xposed
    MethodHookParam Java object (fields ``thisObject``, ``args``, ``method``;
    methods ``getResult()`` / ``setResult(v)`` / ``getThrowable()``).

    Built from ``before=`` / ``after=`` callbacks, it exposes only the phases
    that were given; errors raised by those callbacks are logged, not thrown.
    """

    def __init__(self, plugin: Optional["BasePlugin"] = None, before: Optional[Callable] = None,
                 after: Optional[Callable] = None, before_filters: Optional[List[Any]] = None,
                 after_filters: Optional[List[Any]] = None, *, xposed_hook=None):
        self.plugin = plugin if plugin is not None else xposed_hook
        self.before = before
        self.after = after
        self.before_filters = before_filters
        self.after_filters = after_filters
        self.__dict__["_exteraless_before"] = before
        self.__dict__["_exteraless_after"] = after

    def _exteraless_phase(self, phase: str):
        callback = self.__dict__.get("_exteraless_" + phase)
        if callback is None:
            raise AttributeError(f"{type(self).__name__!r} object has no attribute {phase + '_hooked_method'!r}")
        plugin = self.__dict__.get("plugin")

        def hooked_method(param):
            try:
                return callback(param)
            except Exception:
                import traceback
                plugin_id = getattr(plugin, "id", None) if plugin is not None else None
                prefix = f"{plugin_id}: " if plugin_id else ""
                _sdk_log(f"[{prefix}Hook error] {traceback.format_exc()}")
                return None

        filters = self.__dict__.get(phase + "_filters")
        if filters:
            hooked_method.__hook_filters__ = {"filters": list(filters), "before": [], "after": []}
        return hooked_method

    @property
    def before_hooked_method(self):
        return self._exteraless_phase("before")

    @property
    def after_hooked_method(self):
        return self._exteraless_phase("after")


class MethodHook(BaseHook):
    """Override before/after handlers around an original Java method."""

    def before_hooked_method(self, param):
        pass

    def after_hooked_method(self, param):
        pass


class MethodReplacement(BaseHook):
    """Override to fully replace a Java method."""

    def replace_hooked_method(self, param):
        return None


class _PluginsControllerProxy:
    """``base_plugin.PluginsController`` — handle on the Java plugins controller.

    Published plugins import the controller either from here or straight from
    the reference Java package. This fork's controller lives in
    ``app.exteraless.plugins``, so attribute access is forwarded to it and the
    Java package rename stays invisible to the plugin.
    """

    _java = None

    def _resolve(self):
        if _PluginsControllerProxy._java is None:
            from java import jclass

            _PluginsControllerProxy._java = jclass(
                "app.exteraless.plugins.PluginsController")
        return _PluginsControllerProxy._java

    def getInstance(self):
        return self._resolve().getInstance()

    def __getattr__(self, name):
        return getattr(self._resolve(), name)


PluginsController = _PluginsControllerProxy()


class PluginsConstants:
    """Mirror of the Java PluginsConstants values plugins reference by name.

    Only the string constants are exposed: the Java class itself lives in a
    different package in this fork, so plugins that imported it from Java get
    the values from here instead.
    """

    PYTHON = "python"

    class MenuItemTypes:
        MESSAGE_CONTEXT_MENU = MenuItemType.MESSAGE_CONTEXT_MENU
        DRAWER_MENU = MenuItemType.DRAWER_MENU
        MAIN_MENU = MenuItemType.MAIN_MENU
        CHAT_ACTION_MENU = MenuItemType.CHAT_ACTION_MENU
        PROFILE_ACTION_MENU = MenuItemType.PROFILE_ACTION_MENU

    class Strategy:
        MODIFY = HookStrategy.MODIFY
        CANCEL = HookStrategy.CANCEL
        DEFAULT = HookStrategy.DEFAULT
        MODIFY_FINAL = HookStrategy.MODIFY_FINAL

    class Xposed:
        REPLACE_HOOKED_METHOD = "replace_hooked_method"
        BEFORE_HOOKED_METHOD = "before_hooked_method"
        AFTER_HOOKED_METHOD = "after_hooked_method"
        HOOK_FILTERS = "__hook_filters__"


class _FunctionalHook:
    """Handler wrapper for the functional style: exposes only the attrs
    for which actual callables were supplied (Java probes attribute presence)."""


class UnhookId(str):
    """Unhook id that also answers ``.unhook()``, the way Xposed handles do."""

    __slots__ = ("_owner",)

    def __new__(cls, value, owner=None):
        obj = super().__new__(cls, value)
        obj._owner = owner
        return obj

    def unhook(self):
        owner = self._owner
        if owner is not None:
            owner.unhook_method(str(self))


class UnhookIdList(list):
    """List of unhook ids with a bulk ``.unhook()``."""

    def __init__(self, ids=(), owner=None):
        super().__init__(ids)
        self._owner = owner

    def unhook(self):
        owner = self._owner
        if owner is not None:
            owner.unhook_method(list(self))


class HookParam:
    """Thin proxy over Xposed's MethodHookParam.

    Everything is forwarded to the Java object; only ``result`` and
    ``throwable`` are special-cased, so both the Xposed accessor style
    (``param.getResult()`` / ``param.setResult(v)``) and the attribute style
    (``param.result``, ``param.result = v``) work.
    """

    __slots__ = ("_param",)

    def __init__(self, param):
        object.__setattr__(self, "_param", param)

    @property
    def java(self):
        """The underlying MethodHookParam, for calls into Java."""
        return object.__getattribute__(self, "_param")

    def __getattr__(self, name):
        param = object.__getattribute__(self, "_param")
        if name == "result":
            return param.getResult()
        if name == "throwable":
            return param.getThrowable()
        return getattr(param, name)

    def __setattr__(self, name, value):
        param = object.__getattribute__(self, "_param")
        if name == "result":
            param.setResult(value)
        elif name == "throwable":
            param.setThrowable(value)
        else:
            setattr(param, name, value)

    def __repr__(self):
        return f"HookParam({object.__getattribute__(self, '_param')!r})"


_param_accessors = None


def _install_param_accessors():
    try:
        from java import jclass
        cls = jclass("de.robv.android.xposed.XC_MethodHook$MethodHookParam")
    except Exception:
        return False
    if not isinstance(cls, type) or "_chaquopy_j_klass" not in cls.__dict__:
        return False
    type.__setattr__(cls, "result", property(lambda p: p.getResult(),
                                             lambda p, value: p.setResult(value)))
    type.__setattr__(cls, "throwable", property(lambda p: p.getThrowable(),
                                                lambda p, value: p.setThrowable(value)))
    type.__setattr__(cls, "java", property(lambda p: p))
    return True


def _direct_params():
    global _param_accessors
    if _param_accessors is None:
        _param_accessors = _install_param_accessors()
    return _param_accessors


def bind_hook(handler, attr, stat_id=-1):
    fn = getattr(handler, attr, None)
    if fn is None or not callable(fn):
        return None
    base = getattr(MethodHook, attr, None)
    if base is not None and getattr(fn, "__func__", None) is base:
        return None
    profile = _internal("hook_profile")
    if not _direct_params():
        handler_fn = fn
        fn = lambda param: handler_fn(HookParam(param))

    def call(param):
        if not profile.active:
            return fn(param)
        start = profile.clock()
        try:
            return fn(param)
        finally:
            profile.record(stat_id, profile.clock() - start)

    return call


def _filter_value(value):
    """Make a filter value JSON-safe (primitives pass through, rest str()'d)."""
    if isinstance(value, (str, int, float, bool)) or value is None:
        return value
    return str(value)


def _filter_class_name(cls):
    """Accept a class name, a jclass wrapper or a java.lang.Class; return a name."""
    if isinstance(cls, str):
        return cls
    try:
        return str(cls.getName())
    except Exception:
        pass
    try:
        return str(cls.getClass().getName())
    except Exception:
        return str(cls)


def _condition_object(value):
    if isinstance(value, dict):
        return {str(key): _filter_value(item) for key, item in value.items()}
    return _filter_value(value)


def _filter_dict(item):
    if isinstance(item, dict):
        return item
    to_dict = getattr(item, "to_dict", None)
    if isinstance(item, (HookFilter, HookFilterData)) and callable(to_dict):
        return to_dict()
    return None


@dataclass
class HookFilterData:
    filter_type: str
    arg_index: Optional[int] = None
    or_filters: Optional[Any] = None
    mvel_expression: Optional[str] = None
    instance_of: Optional[Any] = None
    object: Any = None

    @property
    def filter_data(self) -> "HookFilterData":
        return self

    def to_dict(self) -> Dict[str, Any]:
        out: Dict[str, Any] = {"type": str(self.filter_type)}
        if self.arg_index is not None:
            out["index"] = int(self.arg_index)
        if self.or_filters is not None:
            out["filters"] = [d for d in (_filter_dict(f) for f in self.or_filters) if d is not None]
        if self.mvel_expression is not None:
            out["expression"] = str(self.mvel_expression)
        if self.instance_of is not None:
            out["class"] = _filter_class_name(self.instance_of)
        if self.object is not None:
            if self.filter_type == "condition":
                out["object"] = _condition_object(self.object)
            else:
                out["value"] = _filter_value(self.object)
        return out

    def to_java_filter(self) -> Optional[Dict[str, Any]]:
        if not self.filter_type:
            return None
        return self.to_dict()


class HookFilter:
    """Declarative Java-side hook filter descriptor (PLUGINS-API.md §6).

    Static constructors mirror the documented nested-class names
    (``HookFilter.ArgumentIsNull(0)``) as well as snake_case aliases
    (``HookFilter.argument_is_null(0)``). Each descriptor serializes to
    ``{"type": <kind>, ...}`` inside the filters JSON handed to Java.
    """

    __slots__ = ("kind", "data")

    def __init__(self, kind: str, **data):
        self.kind = kind
        self.data = data

    def to_dict(self) -> Dict[str, Any]:
        out = {"type": self.kind}
        out.update(self.data)
        return out

    def to_java_filter(self) -> Dict[str, Any]:
        return self.to_dict()

    @property
    def filter_data(self) -> HookFilterData:
        data = self.data
        return HookFilterData(
            filter_type=self.kind,
            arg_index=data.get("index"),
            or_filters=data.get("filters"),
            mvel_expression=data.get("expression"),
            instance_of=data.get("class"),
            object=data.get("object", data.get("value")),
        )

    def __eq__(self, other):
        return isinstance(other, HookFilter) and self.to_dict() == other.to_dict()

    def __hash__(self):
        return hash((self.kind, repr(sorted(self.data.items()))))

    def __repr__(self):
        args = ", ".join(f"{k}={v!r}" for k, v in self.data.items())
        return f"HookFilter({self.kind}{', ' if args else ''}{args})"

    # ---- argument filters ----

    @staticmethod
    def argument_is_null(index: int) -> "HookFilter":
        return HookFilter("argument_is_null", index=int(index))

    @staticmethod
    def argument_not_null(index: int) -> "HookFilter":
        return HookFilter("argument_not_null", index=int(index))

    @staticmethod
    def argument_is_true(index: int) -> "HookFilter":
        return HookFilter("argument_is_true", index=int(index))

    @staticmethod
    def argument_is_false(index: int) -> "HookFilter":
        return HookFilter("argument_is_false", index=int(index))

    @staticmethod
    def argument_equal(index: int, value) -> "HookFilter":
        return HookFilter("argument_equal", index=int(index), value=_filter_value(value))

    @staticmethod
    def argument_not_equal(index: int, value) -> "HookFilter":
        return HookFilter("argument_not_equal", index=int(index), value=_filter_value(value))

    @staticmethod
    def argument_is_instance_of(index: int, clazz=None, cls=None) -> "HookFilter":
        target = clazz if clazz is not None else cls
        return HookFilter("argument_is_instance_of", index=int(index),
                          **{"class": _filter_class_name(target)})

    # ---- result filters ----

    @staticmethod
    def result_is_null() -> "HookFilter":
        return HookFilter("result_is_null")

    @staticmethod
    def result_not_null() -> "HookFilter":
        return HookFilter("result_not_null")

    @staticmethod
    def result_is_true() -> "HookFilter":
        return HookFilter("result_is_true")

    @staticmethod
    def result_is_false() -> "HookFilter":
        return HookFilter("result_is_false")

    @staticmethod
    def result_equal(value) -> "HookFilter":
        return HookFilter("result_equal", value=_filter_value(value))

    @staticmethod
    def result_not_equal(value) -> "HookFilter":
        return HookFilter("result_not_equal", value=_filter_value(value))

    @staticmethod
    def result_is_instance_of(clazz=None, cls=None) -> "HookFilter":
        target = clazz if clazz is not None else cls
        return HookFilter("result_is_instance_of", **{"class": _filter_class_name(target)})

    # ---- MVEL condition / combinators ----

    @staticmethod
    def condition(condition: Optional[str] = None, object=None, expression: Optional[str] = None) -> "HookFilter":
        text = condition if condition is not None else expression
        if text is None:
            raise TypeError("condition() requires an MVEL expression")
        data: Dict[str, Any] = {"expression": str(text)}
        if object is not None:
            data["object"] = _condition_object(object)
        return HookFilter("condition", **data)

    @staticmethod
    def or_(*filters: "HookFilter") -> Optional["HookFilter"]:
        items = [d for d in (_filter_dict(f) for f in filters) if d is not None]
        if not items:
            return None
        return HookFilter("or", filters=items)


# Documented CamelCase aliases (PLUGINS-API.md §6) and parameterless constants.
HookFilter.ArgumentIsNull = HookFilter.argument_is_null
HookFilter.ArgumentNotNull = HookFilter.argument_not_null
HookFilter.ArgumentIsTrue = HookFilter.argument_is_true
HookFilter.ArgumentIsFalse = HookFilter.argument_is_false
HookFilter.ArgumentEqual = HookFilter.argument_equal
HookFilter.ArgumentNotEqual = HookFilter.argument_not_equal
HookFilter.ArgumentIsInstanceOf = HookFilter.argument_is_instance_of
HookFilter.ResultIsNull = HookFilter.result_is_null
HookFilter.ResultNotNull = HookFilter.result_not_null
HookFilter.ResultIsTrue = HookFilter.result_is_true
HookFilter.ResultIsFalse = HookFilter.result_is_false
HookFilter.ResultEqual = HookFilter.result_equal
HookFilter.ResultNotEqual = HookFilter.result_not_equal
HookFilter.ResultIsInstanceOf = HookFilter.result_is_instance_of
HookFilter.Condition = HookFilter.condition
HookFilter.Or = HookFilter.or_

HookFilter.RESULT_IS_NULL = HookFilter.result_is_null()
HookFilter.RESULT_NOT_NULL = HookFilter.result_not_null()
HookFilter.RESULT_IS_TRUE = HookFilter.result_is_true()
HookFilter.RESULT_IS_FALSE = HookFilter.result_is_false()


def hook_filters(*filters, before=None, after=None):
    """Decorator attaching HookFilter descriptors to a hook handler method.

    Accepts ``@hook_filters(a, b)`` as well as ``@hook_filters([a, b])``.
    Positional filters gate the phase of the decorated method (the
    after-callback for ``after_hooked_method``, the before-callback
    otherwise); ``before=[...]`` / ``after=[...]`` name a phase explicitly.
    When the plugin hooks the method, these are merged into the filters JSON.
    """
    if len(filters) == 1 and isinstance(filters[0], (list, tuple)):
        filters = tuple(filters[0])

    def decorator(fn):
        fn.__hook_filters__ = {
            "filters": list(filters),
            "before": list(before or ()),
            "after": list(after or ()),
        }
        return fn
    return decorator


def fn_hook_filters(field_name: str):
    """Decorator reading the filters of a hook method from ``self.<field_name>`` at hook time."""
    def decorator(fn):
        fn.__hook_filters__ = lambda self: list(getattr(self, field_name, None) or ())
        return fn
    return decorator


def _handler_declared_filters(handler) -> Dict[str, list]:
    """Collect @hook_filters metadata from a handler's hook methods."""
    declared = {"before": [], "after": []}
    for attr, bucket in (("before_hooked_method", "before"),
                         ("replace_hooked_method", "before"),
                         ("after_hooked_method", "after")):
        spec = getattr(getattr(handler, attr, None), "__hook_filters__", None)
        if callable(spec):
            try:
                spec = spec(handler)
            except Exception:
                spec = None
        if not spec:
            continue
        if isinstance(spec, dict):
            declared[bucket].extend(spec.get("filters") or ())
            declared["before"].extend(spec.get("before") or ())
            declared["after"].extend(spec.get("after") or ())
        elif isinstance(spec, (list, tuple)):
            declared[bucket].extend(spec)
    return declared


def _serialize_hook_filters(before, after) -> str:
    def dump(items):
        return [d for d in (_filter_dict(f) for f in (items or ())) if d is not None]
    return json.dumps({"before": dump(before), "after": dump(after)},
                      ensure_ascii=False)


_NO_CLIENT_OVERRIDE = object()


class PartialChain:
    """One interception of a partial hook (needs native hook-core support)."""

    __slots__ = ("java", "threw", "_param_types")

    def __init__(self, chain=None, param_types=()):
        self.java = chain
        self.threw = False
        self._param_types = list(param_types or ())

    @property
    def this_object(self) -> Any:
        return self.java.getThisObject()

    @property
    def caller(self) -> Any:
        return self.java.getCaller()

    @property
    def args(self) -> List[Any]:
        return list(self.java.getArgs())

    def arg(self, index: int) -> Any:
        return self.java.arg(index)

    def proceed(self, *args) -> Any:
        if not args:
            return self.java.proceed()
        return self.java.proceed(list(args))

    def throw_to_caller(self, throwable):
        self.threw = True
        self.java.throwToCaller(throwable)


_PARTIAL_HOOKS_UNSUPPORTED = "Partial hooks require native hook-core support"


def _unload_in_cleanup_context(fn):
    @functools.wraps(fn)
    def on_plugin_unload(self, *args, **kwargs):
        scope = self.__dict__.get("_exteraless_lifecycle")
        if scope is None:
            return fn(self, *args, **kwargs)
        from extera_utils import lifecycle
        with lifecycle.cleanup_context(scope):
            return fn(self, *args, **kwargs)

    on_plugin_unload.__exteraless_cleanup_context__ = True
    return on_plugin_unload


def _intent_hook_is_after(kind) -> bool:
    if isinstance(kind, IntentHookType):
        return kind is IntentHookType.AFTER
    if isinstance(kind, str):
        return kind.strip().lower() == "after"
    return kind == IntentHookType.AFTER.value


# BasePlugin


class BasePlugin:
    """Base class every plugin must subclass exactly once per module."""

    _exteraless_plugin_id: Optional[str] = None
    MenuType = MenuItemType
    _exteraless_send_message_registered = False

    #: Идентификатор плагина. Плагины читают именно `self.id` — так называется
    #: это поле у exteraGram, и без него у них падает всё, что обращается к
    #: контроллеру по id (обновление экрана настроек, поиск себя в реестре).
    id: Optional[str] = None
    enabled: bool = True

    def __init_subclass__(cls, **kwargs):
        super().__init_subclass__(**kwargs)
        unload = cls.__dict__.get("on_plugin_unload")
        if isinstance(unload, types.FunctionType) \
                and not getattr(unload, "__exteraless_cleanup_context__", False):
            try:
                cls.on_plugin_unload = _unload_in_cleanup_context(unload)
            except Exception:
                pass

    # ---- lifecycle (override in the subclass) ----

    def on_plugin_load(self):
        """Called when the plugin is enabled or restored at app start."""

    def on_plugin_unload(self):
        """Called when the plugin is disabled or the app stops."""

    def on_app_event(self, event_type: str):
        """Called with an AppEvent constant on app lifecycle events."""

    def create_settings(self) -> Optional[list]:
        """Return a list of ui.settings items, or None for no settings UI."""
        return None

    # ---- event hook callbacks (override AND register to activate) ----

    def pre_request_hook(self, request_name, account, request):
        return None

    def post_request_hook(self, request_name, account, response, error):
        return None

    def on_send_message_hook(self, account, params):
        return None

    def on_update_hook(self, update_name, account, update):
        return None

    def on_updates_hook(self, container_name, account, updates):
        return None

    # ---- internal state (managed by the loader via _exteraless_attach) ----

    def _exteraless_state(self, name: str, factory):
        value = self.__dict__.get(name)
        if not isinstance(value, factory):
            value = factory()
            self.__dict__[name] = value
        return value

    def _exteraless_attach(self, plugin_id: str):
        """Bind this instance to a plugin id. Called by extera_utils.plugin_loader."""
        self._exteraless_plugin_id = plugin_id
        self.id = plugin_id
        self._exteraless_state("_exteraless_request_hooks", list)
        self._exteraless_state("_exteraless_menu_callbacks", dict)
        if "_exteraless_send_message_registered" not in self.__dict__:
            self.__dict__["_exteraless_send_message_registered"] = False
        stale = self.__dict__.get("_exteraless_stop_event")
        if stale is not None and stale.is_set():
            self.__dict__.pop("_exteraless_stop_event", None)
        try:
            from extera_utils import lifecycle
            self.__dict__["_exteraless_lifecycle"] = lifecycle.begin(plugin_id)
        except Exception:
            self.__dict__.pop("_exteraless_lifecycle", None)

    @property
    def plugin_id(self) -> Optional[str]:
        return self._exteraless_plugin_id

    def _exteraless_bridge_available(self) -> bool:
        return PythonBridge is not None and bool(self._exteraless_plugin_id)

    # ---- logging ----

    @property
    def logger(self):
        custom = self.__dict__.get("_custom_logger")
        if custom is not None:
            return custom
        import log_utils
        if self._exteraless_plugin_id:
            return log_utils._plugin_logger(self._exteraless_plugin_id)
        return log_utils.get_logger(type(self).__name__)

    @logger.setter
    def logger(self, value):
        self.__dict__["_custom_logger"] = value

    def _exteraless_scope(self):
        scope = self.__dict__.get("_exteraless_lifecycle")
        if scope is not None:
            return scope
        plugin_id = self._exteraless_plugin_id or self.__dict__.get("id")
        if not plugin_id:
            return None
        try:
            from extera_utils import lifecycle
            return lifecycle.get_scope(plugin_id)
        except Exception:
            return None

    @property
    def stop_event(self):
        explicit = self.__dict__.get("stop_event")
        if explicit is not None:
            return explicit
        scope = self._exteraless_scope()
        if scope is not None:
            return scope.stop_event
        event = self.__dict__.get("_exteraless_stop_event")
        if event is None:
            event = self.__dict__.setdefault("_exteraless_stop_event", threading.Event())
        return event

    @stop_event.setter
    def stop_event(self, value):
        self.__dict__["stop_event"] = value

    @stop_event.deleter
    def stop_event(self):
        self.__dict__.pop("stop_event", None)

    def register_cleanup(self, cleanup):
        from extera_utils import lifecycle
        scope = self.__dict__.get("_exteraless_lifecycle")
        if scope is None:
            scope = lifecycle.ensure(self._exteraless_plugin_id or type(self).__name__)
        return scope.register_cleanup(cleanup)

    def log_exception(self, msg, exception=None):
        self.log(f"{msg}: {exception!r}" if exception is not None else str(msg))

    def log(self, message=None, msg=None):
        """Write a message to the app's plugin log pipeline."""
        text = str(msg if message is None and msg is not None else message)
        if self._exteraless_bridge_available():
            try:
                PythonBridge.log(self._exteraless_plugin_id, text)
                return
            except Exception:
                pass  # fall through to stderr
        print(f"[plugin:{self._exteraless_plugin_id or '?'}] {text}", file=sys.stderr)

    # ---- settings storage ----

    def _exteraless_settings_cache(self):
        cache = self.__dict__.get("_exteraless_settings_values")
        if cache is None:
            cache = {}
            self.__dict__["_exteraless_settings_values"] = cache
        return cache

    def _exteraless_drop_settings_cache(self):
        self.__dict__.pop("_exteraless_settings_values", None)

    def get_setting(self, key: str, default=None):
        if not self._exteraless_bridge_available():
            return default
        cache = self._exteraless_settings_cache()
        if key in cache:
            raw = cache[key]
        else:
            try:
                raw = PythonBridge.getSetting(self._exteraless_plugin_id, key)
            except Exception as e:
                self.log(f"get_setting({key!r}) failed: {e}")
                return default
            if raw is not None:
                raw = str(raw)
            cache[key] = raw
        if raw is None:
            return default
        try:
            value = json.loads(raw)
        except (ValueError, TypeError):
            return default
        from plugin_settings import coerce_value
        return coerce_value(value, default)

    def set_setting(self, key: str, value, reload_settings: bool = False):
        if not self._exteraless_bridge_available():
            return
        try:
            raw = json.dumps(value, ensure_ascii=False)
            PythonBridge.setSetting(self._exteraless_plugin_id, key, raw, bool(reload_settings))
        except Exception as e:
            self._exteraless_drop_settings_cache()
            self.log(f"set_setting({key!r}) failed: {e}")
            return
        self._exteraless_settings_cache()[key] = raw

    def export_settings(self) -> dict:
        if not self._exteraless_bridge_available():
            return {}
        try:
            raw = PythonBridge.exportSettings(self._exteraless_plugin_id)
            from plugin_settings import decode_values
            return decode_values(raw) if raw else {}
        except Exception as e:
            self.log(f"export_settings() failed: {e}")
            return {}

    def import_settings(self, settings: dict, reload_settings: bool = True):
        if not self._exteraless_bridge_available():
            return
        try:
            from plugin_settings import encode_values
            PythonBridge.importSettings(self._exteraless_plugin_id,
                                        json.dumps(encode_values(settings), ensure_ascii=False),
                                        bool(reload_settings))
        except Exception as e:
            self.log(f"import_settings() failed: {e}")

    # ---- hook registration ----

    def add_hook(self, name: str, match_substring: bool = False, priority: int = 0):
        """Register pre/post request hooks for a TL request name."""
        entry = (str(name), bool(match_substring), int(priority))
        hooks = self._exteraless_state("_exteraless_request_hooks", list)
        if entry not in hooks:
            hooks.append(entry)
        if not self._exteraless_bridge_available():
            return
        try:
            PythonBridge.addRequestHook(self._exteraless_plugin_id, entry[0], entry[1], entry[2])
        except Exception as e:
            self.log(f"add_hook({entry[0]!r}) failed: {e}")

    def remove_hook(self, name: str):
        """Снять хук, поставленный add_hook()/add_on_send_message_hook()."""
        key = str(name)
        if key == "on_send_message_hook":
            self.__dict__["_exteraless_send_message_registered"] = False
            if not self._exteraless_bridge_available():
                return
            try:
                PythonBridge.removeSendMessageHook(self._exteraless_plugin_id)
            except Exception as e:
                self.log(f"remove_hook({key!r}) failed: {e}")
            return
        hooks = self._exteraless_state("_exteraless_request_hooks", list)
        hooks[:] = [entry for entry in hooks if entry[0] != key]
        if not self._exteraless_bridge_available():
            return
        try:
            PythonBridge.removeRequestHook(self._exteraless_plugin_id, key)
        except Exception as e:
            self.log(f"remove_hook({key!r}) failed: {e}")

    def add_on_send_message_hook(self, priority: int = 0):
        """Register the outgoing-message hook (on_send_message_hook)."""
        self.__dict__["_exteraless_send_message_registered"] = True
        if not self._exteraless_bridge_available():
            return
        try:
            PythonBridge.addSendMessageHook(self._exteraless_plugin_id, int(priority))
        except Exception as e:
            self.log(f"add_on_send_message_hook() failed: {e}")

    # ---- menus ----

    def add_menu_item(self, menu_item_data: MenuItemData, text=None, *, on_click=None,
                      condition=None, priority=0, icon=None, subtext=None, item_id=None) -> Optional[str]:
        """Register a menu item; returns its item_id."""
        if isinstance(menu_item_data, str) and text is not None:
            menu_item_data = MenuItemData(menu_item_data, text, on_click, item_id, icon, subtext, condition, priority)
        elif isinstance(menu_item_data, MenuItemData) and (text is not None or on_click is not None
                or condition is not None or priority != 0 or icon is not None or subtext is not None or item_id is not None):
            raise TypeError("Use either MenuItemData or individual menu fields")
        if not isinstance(menu_item_data, MenuItemData):
            raise TypeError("add_menu_item() expects a MenuItemData instance")
        payload = {
            "menu_type": str(menu_item_data.menu_type),
            "text": str(menu_item_data.text),
            "priority": int(menu_item_data.priority),
        }
        for key in ("item_id", "icon", "subtext", "condition"):
            value = getattr(menu_item_data, key)
            if value is not None:
                payload[key] = value
        if self._exteraless_bridge_available():
            try:
                # 3-arg signature: Java stores the PyObject and calls it
                # directly with a java.util.Map context on menu clicks.
                meta_json = json.dumps(payload, ensure_ascii=False)
                on_long_click = getattr(menu_item_data, "on_long_click", None)
                if on_long_click is None:
                    item_id = PythonBridge.addMenuItem(self._exteraless_plugin_id, meta_json,
                                                       menu_item_data.on_click)
                else:
                    item_id = PythonBridge.addMenuItem(self._exteraless_plugin_id, meta_json,
                                                       menu_item_data.on_click, on_long_click)
            except Exception as e:
                self.log(f"add_menu_item({menu_item_data.text!r}) failed: {e}")
                return None
        else:
            # Host fallback: deterministic local id so callbacks remain testable.
            item_id = menu_item_data.item_id or f"local_{abs(hash((menu_item_data.menu_type, menu_item_data.text))) & 0xFFFFFFFF:08x}"
        if menu_item_data.on_click is not None and item_id:
            self._exteraless_state("_exteraless_menu_callbacks", dict)[item_id] = menu_item_data.on_click
        return item_id

    def remove_menu_item(self, item_id: str) -> bool:
        if not item_id:
            return False
        known = self._exteraless_state("_exteraless_menu_callbacks", dict).pop(item_id, None) is not None
        if not self._exteraless_bridge_available():
            return known
        try:
            result = PythonBridge.removeMenuItem(self._exteraless_plugin_id, item_id)
        except Exception as e:
            self.log(f"remove_menu_item({item_id!r}) failed: {e}")
            return False
        return True if result is None else bool(result)

    def _exteraless_dispatch_menu_click(self, item_id: str, context):
        """Called by the loader when the user taps a plugin menu item."""
        callback = self._exteraless_state("_exteraless_menu_callbacks", dict).get(item_id)
        if callback is None:
            self.log(f"no menu callback registered for item {item_id!r}")
            return
        callback(context)


    def add_file_hook(self, file_info):
        """Register a FilesController.FileInfo handler; returns its secret."""
        import file_utils
        if not file_info or not isinstance(file_info, file_utils.FilesController.FileInfo):
            raise ValueError("You must provide a file info (instance of FilesController.FileInfo)")
        secret = file_utils.FilesController.register(file_info)
        ext = str(file_info.ext).lstrip(".").lower()
        self._exteraless_state("_exteraless_file_hooks", list).append((ext, secret))
        return secret

    def remove_file_hook(self, ext, secret=None):
        """Unregister a handler added with add_file_hook()."""
        import file_utils
        if not ext:
            raise ValueError("You must provide a file extension for unregister")
        ext = str(ext).lstrip(".").lower()
        tracked = self._exteraless_state("_exteraless_file_hooks", list)
        if secret is None:
            secret = next((s for e, s in tracked if e == ext), None)
            if secret is None:
                raise ValueError("You must provide a file extension and secret for unregister")
        try:
            file_utils.FilesController.unregister(ext, secret)
        finally:
            tracked[:] = [entry for entry in tracked if entry[0] != ext]

    def add_intent_hook(self, info, type=IntentHookType.BEFORE):
        """Register an IntentsManager.HandlerInfo as a global before/after handler."""
        import intents
        if not info or not isinstance(info, intents.IntentsManager.HandlerInfo):
            raise ValueError("You must provide a handler info (instance of IntentsManager.HandlerInfo)")
        if type is None:
            type = IntentHookType.BEFORE
        if _intent_hook_is_after(type):
            handle = intents.IntentsManager.new_global_after_handler(info)
        else:
            handle = intents.IntentsManager.new_global_before_handler(info)
        self._exteraless_state("_exteraless_intent_hooks", list).append(handle)
        return handle

    def remove_intent_hook(self, handler_id):
        """Remove a handler added with add_intent_hook(), by handle or handler id."""
        import intents
        if not handler_id:
            raise ValueError("You must provide a handler (IntentsManager.HandlerHandle or its id)")
        key = str(getattr(handler_id, "handler_id", handler_id))
        tracked = self._exteraless_state("_exteraless_intent_hooks", list)
        try:
            intents.IntentsManager.unhandle(key)
        finally:
            tracked[:] = [h for h in tracked if str(getattr(h, "handler_id", h)) != key]

    # ---- multi-account client ----

    @property
    def client(self):
        """AccountClient following the current hook scope.

        ``self.client`` inside a hook callback operates on the hook's account
        (falling back to the UI-selected account outside hooks);
        ``self.client(account)`` returns an AccountClient bound to *account*.
        """
        override = self.__dict__.get("_exteraless_client_override", _NO_CLIENT_OVERRIDE)
        if override is not _NO_CLIENT_OVERRIDE:
            return override
        import client_utils
        return client_utils.AccountClient(None)

    @client.setter
    def client(self, value):
        self.__dict__["_exteraless_client_override"] = value

    @client.deleter
    def client(self):
        self.__dict__.pop("_exteraless_client_override", None)

    # ---- Xposed-style method hooking ----

    def _exteraless_build_method_handler(self, handler, before=None, after=None):
        """Normalize the handler argument to a Java hook-protocol object."""
        if isinstance(handler, (MethodHook, MethodReplacement)):
            return handler
        if handler is not None and any(
                hasattr(handler, attr) for attr in
                ("before_hooked_method", "after_hooked_method", "replace_hooked_method")):
            return handler  # any object already speaking the hook protocol
        if handler is not None:
            if not callable(handler):
                raise TypeError(
                    "handler must be a MethodHook/MethodReplacement instance or a callable")
            if before is not None:
                raise TypeError("pass either a handler callable or before=, not both")
            before, handler = handler, None
        if before is None and after is None:
            raise TypeError("hook_method requires a handler or before=/after= callbacks")
        wrapper = _FunctionalHook()
        if before is not None:
            wrapper.before_hooked_method = before
        if after is not None:
            wrapper.after_hooked_method = after
        return wrapper

    def _exteraless_build_filters_json(self, handler_obj, filters, before_filters, after_filters) -> str:
        declared = _handler_declared_filters(handler_obj)
        before = [*declared["before"], *(filters or ()), *(before_filters or ())]
        after = [*declared["after"], *(after_filters or ())]
        return _serialize_hook_filters(before, after)

    def _exteraless_track_unhook_ids(self, ids) -> None:
        tracked = self._exteraless_state("_exteraless_method_hook_ids", list)
        for unhook_id in ids:
            if unhook_id is not None:
                tracked.append(str(unhook_id))

    def _exteraless_hook_all(self, kind: str, clazz, method_name, handler_obj, priority, filters_json):
        """Shared tail for hook_all_methods/hook_all_constructors."""
        if PluginServices is None or not self._exteraless_plugin_id:
            self.log(f"{kind} requires the Android runtime")
            return UnhookIdList((), self)
        try:
            raw = PluginServices.hookAllMethods(self._exteraless_plugin_id, clazz, method_name,
                                                handler_obj, int(priority), filters_json) \
                if kind == "methods" else \
                PluginServices.hookAllConstructors(self._exteraless_plugin_id, clazz, handler_obj,
                                                   int(priority), filters_json)
            ids = [str(x) for x in (json.loads(raw) if raw else [])]
        except Exception as e:
            self.log(f"hook_all_{kind}({method_name or clazz!r}) failed: {e}")
            return UnhookIdList((), self)
        self._exteraless_track_unhook_ids(ids)
        return UnhookIdList(ids, self)

    @staticmethod
    def _exteraless_resolve_class(clazz):
        """Accept a jclass/java.lang.Class or a dotted class name."""
        if isinstance(clazz, str):
            from hook_utils import find_class
            resolved = find_class(clazz)
            if resolved is None:
                raise RuntimeError(f"class not found: {clazz!r}")
            clazz = resolved
        try:
            unwrap = _internal("class_aliases").unwrap
            return unwrap(clazz)
        except Exception:
            return clazz

    def hook_method(self, method=None, handler=None, priority: Optional[int] = 50, filters=None,
                    before=None, after=None, before_filters=None, after_filters=None, *,
                    method_or_constructor=None, xposed_hook=None):
        """Hook a Java method/constructor; returns an unhook id (or list, or None).

        *method* may be a java.lang.reflect.Method/Constructor (e.g. from
        ``hook_utils.find_class(...).getDeclaredMethod(...)``) or a
        ``(clazz, "name")`` pair — a declared method is resolved by name and,
        with multiple overloads, all of them are hooked (a list of unhook ids
        is returned then).
        """
        method = method if method is not None else method_or_constructor
        handler = handler if handler is not None else xposed_hook
        if method is None:
            raise TypeError("hook_method() requires a method or constructor")
        priority = 50 if priority is None else priority
        handler_obj = self._exteraless_build_method_handler(handler, before=before, after=after)
        filters_json = self._exteraless_build_filters_json(handler_obj, filters,
                                                before_filters, after_filters)

        if isinstance(method, (tuple, list)) and len(method) == 2:
            clazz = self._exteraless_resolve_class(method[0])
            name = str(method[1])
            from hook_utils import _as_class
            matches = [m for m in _as_class(clazz).getDeclaredMethods()
                       if str(m.getName()) == name]
            if not matches:
                self.log(f"hook_method: no declared method {name!r} on {clazz}")
                return None
            if len(matches) > 1:
                return self._exteraless_hook_all("methods", clazz, name, handler_obj,
                                      priority, filters_json)
            member = matches[0]
            try:
                member.setAccessible(True)
            except Exception:
                pass
        else:
            member = method

        if PluginServices is None or not self._exteraless_plugin_id:
            self.log("hook_method requires the Android runtime")
            return None
        try:
            unhook_id = PluginServices.hookMethod(self._exteraless_plugin_id, member, handler_obj,
                                                  int(priority), filters_json)
        except Exception as e:
            self.log(f"hook_method({member!r}) failed: {e}")
            return None
        if unhook_id is None:
            return None
        unhook_id = str(unhook_id)
        self._exteraless_track_unhook_ids((unhook_id,))
        return UnhookId(unhook_id, self)

    def hook_all_methods(self, clazz=None, method_name=None, handler=None, priority: Optional[int] = 50,
                         filters=None, before=None, after=None,
                         before_filters=None, after_filters=None, *,
                         hook_class=None, xposed_hook=None) -> list:
        """Hook every overload of *method_name* on *clazz*; returns unhook ids."""
        clazz = clazz if clazz is not None else hook_class
        handler = handler if handler is not None else xposed_hook
        if clazz is None:
            raise TypeError("hook_all_methods() requires a class")
        if method_name is None:
            raise TypeError("method_name cannot be None")
        priority = 50 if priority is None else priority
        handler_obj = self._exteraless_build_method_handler(handler, before=before, after=after)
        filters_json = self._exteraless_build_filters_json(handler_obj, filters,
                                                before_filters, after_filters)
        return self._exteraless_hook_all("methods", self._exteraless_resolve_class(clazz), str(method_name),
                              handler_obj, priority, filters_json)

    def hook_all_constructors(self, clazz=None, handler=None, priority: Optional[int] = 50,
                              filters=None, before=None, after=None,
                              before_filters=None, after_filters=None, *,
                              hook_class=None, xposed_hook=None) -> list:
        """Hook every constructor of *clazz*; returns unhook ids."""
        clazz = clazz if clazz is not None else hook_class
        handler = handler if handler is not None else xposed_hook
        if clazz is None:
            raise TypeError("hook_all_constructors() requires a class")
        priority = 50 if priority is None else priority
        handler_obj = self._exteraless_build_method_handler(handler, before=before, after=after)
        filters_json = self._exteraless_build_filters_json(handler_obj, filters,
                                                before_filters, after_filters)
        return self._exteraless_hook_all("constructors", self._exteraless_resolve_class(clazz), None,
                              handler_obj, priority, filters_json)

    def unhook_method(self, unhook=None, unhook_obj=None):
        """Remove hook(s) by unhook id; accepts a single id or a list of them."""
        unhook_obj = unhook if unhook is not None else unhook_obj
        if unhook_obj is None:
            return
        ids = [unhook_obj] if isinstance(unhook_obj, str) else list(unhook_obj)
        tracked = self._exteraless_state("_exteraless_method_hook_ids", list)
        for unhook_id in ids:
            if unhook_id is None:
                continue
            unhook_id = str(unhook_id)
            if PluginServices is not None:
                try:
                    PluginServices.unhook(unhook_id)
                except Exception as e:
                    self.log(f"unhook_method({unhook_id!r}) failed: {e}")
            try:
                tracked.remove(unhook_id)
            except ValueError:
                pass


    def hook_call_site(self, in_method=None, callee=None, callback=None, occurrence: int = -1,
                       priority: Optional[int] = None):
        raise PluginError(_PARTIAL_HOOKS_UNSUPPORTED, self._exteraless_plugin_id)

    def hook_field_read(self, in_method=None, field=None, callback=None, occurrence: int = -1,
                        priority: Optional[int] = None):
        raise PluginError(_PARTIAL_HOOKS_UNSUPPORTED, self._exteraless_plugin_id)

    def hook_field_write(self, in_method=None, field=None, callback=None, occurrence: int = -1,
                         priority: Optional[int] = None):
        raise PluginError(_PARTIAL_HOOKS_UNSUPPORTED, self._exteraless_plugin_id)

    def hook_string_constant(self, in_method=None, text=None, callback=None, occurrence: int = -1,
                             priority: Optional[int] = None):
        raise PluginError(_PARTIAL_HOOKS_UNSUPPORTED, self._exteraless_plugin_id)

    def hook_return_value(self, in_method=None, callback=None, occurrence: int = -1,
                          priority: Optional[int] = None):
        raise PluginError(_PARTIAL_HOOKS_UNSUPPORTED, self._exteraless_plugin_id)

    def unhook_partial(self, handle):
        return None

    # ---- resource cleanup (driven by the loader on unload) ----

    def _exteraless_cleanup_resources(self):
        """Best-effort release of SDK resources registered by this plugin.

        Called by extera_utils.plugin_loader on unload, after the user's
        on_plugin_unload(); never raises. The Java side performs its own
        per-plugin sweep as well — every call here tolerates duplicates.
        """
        try:
            from extera_utils import lifecycle
            lifecycle.stop(self._exteraless_plugin_id or type(self).__name__)
        except Exception:
            pass
        scope = self.__dict__.get("_exteraless_lifecycle")
        if scope is not None:
            try:
                scope.close()
            except Exception:
                pass
        lazy_event = self.__dict__.get("_exteraless_stop_event")
        if lazy_event is not None:
            lazy_event.set()
        self._exteraless_release_tracked_hooks()
        try:
            import log_utils
            log_utils._reset_plugin_logger(self._exteraless_plugin_id or type(self).__name__)
        except Exception:
            pass
        if PluginServices is not None:
            for unhook_id in list(self._exteraless_state("_exteraless_method_hook_ids", list)):
                try:
                    PluginServices.unhook(str(unhook_id))
                except Exception:
                    pass
        self.__dict__["_exteraless_method_hook_ids"] = []
        for module_name, cleanup in (("file_utils", "_unregister_all_for_plugin"),
                                     ("intents", "_unhandle_all_for_plugin")):
            try:
                module = __import__(module_name)
                getattr(module, cleanup)(self._exteraless_plugin_id)
            except Exception:
                pass

    def _exteraless_release_tracked_hooks(self):
        file_hooks = self.__dict__.pop("_exteraless_file_hooks", None) or ()
        if file_hooks:
            try:
                import file_utils
                for ext, secret in file_hooks:
                    try:
                        file_utils.FilesController.unregister(ext, secret)
                    except Exception:
                        pass
            except Exception:
                pass
        intent_hooks = self.__dict__.pop("_exteraless_intent_hooks", None) or ()
        if intent_hooks:
            try:
                import intents
                for handle in intent_hooks:
                    try:
                        intents.IntentsManager.unhandle(str(getattr(handle, "handler_id", handle)))
                    except Exception:
                        pass
            except Exception:
                pass
