from contextlib import contextmanager, nullcontext
import contextvars
import functools
import inspect
import os
import threading
from typing import Any, Callable, Dict, Optional

import sys

from extera_utils.get_caller import _get_callable_location, _plugin_id_from_location


_SDK_ROOT = os.path.normcase(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
_STDLIB_ROOT = os.path.normcase(os.path.dirname(os.path.abspath(os.__file__)))


def _loader():
    try:
        import importlib
        return importlib.import_module("extera_utils.plugin_loader")
    except Exception:
        return None


def _current_plugin_id() -> Optional[str]:
    try:
        return _loader().caller_plugin_id()
    except Exception:
        return None


def _report_error(plugin_id: str, error: BaseException) -> None:
    try:
        from app.exteraless.plugins import PythonBridge
        PythonBridge.log(plugin_id, f"[ERROR] cleanup failed: {error!r}")
    except Exception:
        print(f"[plugin:{plugin_id}] cleanup failed: {error!r}", file=sys.stderr)


_current = contextvars.ContextVar("plugin_lifecycle", default=None)
_cleanup_scope = contextvars.ContextVar("plugin_cleanup", default=None)
_cleanup_requests = contextvars.ContextVar("plugin_cleanup_requests", default=None)


class PluginScope:
    def __init__(self, plugin_id: str):
        self.plugin_id = str(plugin_id or "plugin")
        self.stop_event = threading.Event()
        self._callbacks: Dict[int, "ManagedCallback"] = {}
        self._cleanups: list = []
        self._lock = threading.RLock()

    @property
    def stopped(self) -> bool:
        return self.stop_event.is_set()

    def _attach(self, callback: "ManagedCallback") -> bool:
        with self._lock:
            if self.stop_event.is_set():
                return False
            self._callbacks[id(callback)] = callback
            return True

    def _detach(self, callback: "ManagedCallback") -> None:
        with self._lock:
            if self._callbacks.get(id(callback)) is callback:
                del self._callbacks[id(callback)]
            try:
                self._cleanups.remove(callback)
            except ValueError:
                pass

    def register_cleanup(self, cleanup: Callable[[], Any]) -> "ManagedCallback":
        if not callable(cleanup):
            raise TypeError("cleanup must be callable")
        handle = ManagedCallback(None, None, True)
        handle.scope = self
        with self._lock:
            stopped_now = self.stop_event.is_set()
            if not stopped_now:
                self._cleanups.append(handle)

        def run_cleanup() -> None:
            with cleanup_context(self):
                try:
                    with owner_mark(cleanup, self.plugin_id):
                        cleanup()
                except Exception as e:
                    _report_error(self.plugin_id, e)

        def unregister() -> None:
            handle._drop()

        handle.fn = unregister
        handle.allow_stopped = True
        handle.set_cancel(run_cleanup)
        if stopped_now:
            handle.cancel()
        return handle

    def close(self) -> None:
        with self._lock:
            self.stop_event.set()
            callbacks = list(self._callbacks.values())
            self._callbacks.clear()
            cleanups = list(reversed(self._cleanups))
            self._cleanups.clear()
        for callback in callbacks:
            callback.cancel()
        for handle in cleanups:
            handle.cancel()


class ManagedCallback:
    def __init__(self, fn: Optional[Callable], scope: Optional[PluginScope] = None,
                 once: bool = False, allow_stopped: bool = False, cleanup_task: bool = False,
                 track: bool = True):
        self.fn = fn
        self.scope = scope
        self.allow_stopped = bool(allow_stopped)
        self.once = bool(once) or self.allow_stopped
        self.cleanup_task = bool(cleanup_task)
        self._cancelled = False
        self._finished = False
        self._cancel_fn: Optional[Callable[[], Any]] = None
        self._lock = threading.RLock()
        self.tracked = bool(track)
        if scope is not None and not self.allow_stopped:
            attached = scope._attach(self) if self.tracked else not scope.stopped
            if not attached:
                self._cancelled = True
                self.fn = None

    @property
    def cancelled(self) -> bool:
        if self._cancelled:
            return True
        if not self.allow_stopped and self.scope is not None and self.scope.stopped:
            return True
        return False

    def _run_cancel(self, cancel: Callable[[], Any]) -> None:
        token = _current.set(self.scope)
        try:
            with owner_mark(cancel, self.scope.plugin_id if self.scope is not None else None):
                cancel()
        except Exception as e:
            _report_error(self.scope.plugin_id if self.scope is not None else "plugin", e)
        finally:
            _current.reset(token)

    def set_cancel(self, cancel: Optional[Callable[[], Any]]) -> None:
        with self._lock:
            cancelled = self._cancelled
            if not cancelled and not self._finished:
                self._cancel_fn = cancel
        if cancelled and callable(cancel):
            self._run_cancel(cancel)

    def _detach(self) -> None:
        if self.scope is not None and self.tracked:
            self.scope._detach(self)

    def _drop(self) -> None:
        with self._lock:
            self._cancelled = True
            self._cancel_fn = None
        self._detach()

    def cancel(self) -> None:
        with self._lock:
            if self._cancelled and self._cancel_fn is None:
                return
            self._cancelled = True
            self.fn = None
            cancel, self._cancel_fn = self._cancel_fn, None
        self._detach()
        if callable(cancel):
            self._run_cancel(cancel)

    def __call__(self, *args, **kwargs):
        with self._lock:
            if self._cancelled or self._finished:
                return None
            if not self.allow_stopped and self.scope is not None and self.scope.stopped:
                return None
            fn = self.fn
            if self.once:
                self._finished = True
                self.fn = None
                self._cancel_fn = None
        if self.once:
            self._detach()
        if fn is None:
            return None
        token = _current.set(self.scope) if self.scope is not None else None
        cleanup_token = _cleanup_scope.set(None)
        request_token = _cleanup_requests.set(self.scope if self.cleanup_task else None)
        try:
            with owner_mark(fn, self.scope.plugin_id if self.scope is not None else None):
                return fn(*args, **kwargs)
        finally:
            _cleanup_requests.reset(request_token)
            _cleanup_scope.reset(cleanup_token)
            if token is not None:
                _current.reset(token)


def unwrap(fn):
    seen = 0
    while isinstance(fn, ManagedCallback) and seen < 8:
        fn = fn.fn
        seen += 1
    return fn


_SCOPES: Dict[str, PluginScope] = {}
_LOCK = threading.RLock()


def begin(plugin_id: str) -> PluginScope:
    key = str(plugin_id or "plugin")
    with _LOCK:
        old = _SCOPES.pop(key, None)
        scope = PluginScope(key)
        _SCOPES[key] = scope
    if old is not None:
        old.close()
    return scope


def ensure(plugin_id: str) -> PluginScope:
    key = str(plugin_id or "plugin")
    with _LOCK:
        scope = _SCOPES.get(key)
        if scope is not None and not scope.stopped:
            return scope
        scope = PluginScope(key)
        _SCOPES[key] = scope
        return scope


def get_scope(plugin_id: Optional[str] = None) -> Optional[PluginScope]:
    cur = _current.get()
    if plugin_id is None and cur is not None:
        return cur
    key = str(plugin_id or _current_plugin_id() or "")
    if not key:
        return cur
    with _LOCK:
        return _SCOPES.get(key)


def stop(plugin_id: str) -> None:
    key = str(plugin_id or "plugin")
    with _LOCK:
        scope = _SCOPES.pop(key, None)
    if scope is not None:
        scope.close()


def stop_all() -> None:
    with _LOCK:
        scopes = list(_SCOPES.values())
        _SCOPES.clear()
    for scope in scopes:
        scope.stop_event.set()
    for scope in scopes:
        scope.close()


def _scope_for_id(plugin_id) -> Optional[PluginScope]:
    if not plugin_id:
        return None
    with _LOCK:
        return _SCOPES.get(str(plugin_id))


def _is_engine_file(filename) -> bool:
    if not filename or str(filename).startswith("<"):
        return False
    try:
        path = os.path.normcase(os.path.abspath(str(filename)))
    except Exception:
        return False
    return path.startswith(_SDK_ROOT + os.sep)


def _callable_target(fn):
    for _ in range(16):
        if isinstance(fn, ManagedCallback):
            fn = fn.fn
        elif isinstance(fn, functools.partial):
            fn = fn.func
        elif inspect.ismethod(fn):
            fn = fn.__func__
        else:
            break
    return fn


def needs_owner_mark(fn) -> bool:
    target = _callable_target(fn)
    if target is None:
        return False
    if not inspect.isroutine(target) and not inspect.isclass(target):
        call = getattr(type(target), "__call__", None)
        if inspect.isfunction(call):
            target = call
    if not inspect.isfunction(target):
        return True
    if _is_engine_file(target.__code__.co_filename):
        return False
    try:
        return sys.modules["extera_utils.plugin_loader"].owner_of_function(target) is None
    except Exception:
        return True


def owner_mark(fn, owner=None):
    if owner is None and not isinstance(fn, ManagedCallback):
        scope = _current.get()
        owner = scope.plugin_id if scope is not None else None
    if owner is None:
        return nullcontext()
    loader = sys.modules.get("extera_utils.plugin_loader")
    if needs_owner_mark(fn):
        mark = getattr(loader, "_thread_mark", None)
    else:
        mark = getattr(loader, "java_runtime_mark", None)
    return nullcontext() if mark is None else mark(owner)


def _is_sdk_file(filename) -> bool:
    if not filename or str(filename).startswith("<"):
        return False
    try:
        path = os.path.normcase(os.path.abspath(str(filename)))
    except Exception:
        return False
    return path.startswith(_SDK_ROOT + os.sep) or path.startswith(_STDLIB_ROOT + os.sep)


@functools.lru_cache(maxsize=4096)
def _location_plugin_id(filename, module_name) -> Optional[str]:
    if _is_sdk_file(filename):
        return None
    if not filename and not module_name:
        return None
    try:
        return _plugin_id_from_location(filename, module_name) or None
    except Exception:
        return None


def _scope_from_location(filename, module_name="") -> Optional[PluginScope]:
    if not isinstance(filename, str) or not isinstance(module_name, str):
        return None
    return _scope_for_id(_location_plugin_id(filename, module_name))


def _scope_from_globals(namespace) -> Optional[PluginScope]:
    if not isinstance(namespace, dict):
        return None
    spec = namespace.get("__spec__")
    module_name = getattr(spec, "name", None) or ""
    filename = namespace.get("__file__") or getattr(spec, "origin", None) or ""
    if not module_name:
        name = namespace.get("__name__")
        module_name = name if isinstance(name, str) else ""
    return _scope_from_location(filename, module_name)


def _scope_from_owner(fn) -> Optional[PluginScope]:
    loader = _loader()
    owner_of_object = getattr(loader, "owner_of_object", None) or getattr(loader, "owner_of_function", None)
    if owner_of_object is None:
        return None
    try:
        return _scope_for_id(owner_of_object(fn))
    except Exception:
        return None


def _owned_scope(fn) -> Optional[PluginScope]:
    if fn is None:
        return None
    fn = unwrap(fn)
    if fn is None:
        return None
    if inspect.isclass(fn):
        for member in vars(fn).values():
            member = getattr(member, "__func__", member)
            namespace = getattr(member, "__globals__", None)
            if namespace is not None:
                scope = _scope_from_globals(namespace)
                if scope is not None:
                    return scope
        module = sys.modules.get(getattr(fn, "__module__", None) or "")
        if module is not None:
            return _scope_from_globals(vars(module))
        return None
    target = getattr(fn, "__func__", fn)
    namespace = getattr(target, "__globals__", None)
    if isinstance(namespace, dict):
        scope = _scope_from_globals(namespace)
        if scope is not None:
            return scope
    try:
        location = _get_callable_location(fn)
    except Exception:
        location = None
    if location is not None:
        scope = _scope_from_location(location[0], location[3])
        if scope is not None:
            return scope
        module = sys.modules.get(location[3] or "")
        if module is not None:
            scope = _scope_from_globals(vars(module))
            if scope is not None:
                return scope
    module_name = getattr(fn, "__module__", None)
    if isinstance(module_name, str):
        module = sys.modules.get(module_name)
        if module is not None:
            scope = _scope_from_globals(vars(module))
            if scope is not None:
                return scope
    return _scope_from_owner(fn)


def _scope_from_frames() -> Optional[PluginScope]:
    try:
        frame = sys._getframe(1)
    except ValueError:
        return None
    try:
        depth = 0
        while frame is not None and depth < 60:
            scope = _scope_from_location(frame.f_code.co_filename,
                                         getattr(frame.f_globals.get("__spec__"), "name", None) or "")
            if scope is not None:
                return scope
            frame = frame.f_back
            depth += 1
    finally:
        del frame
    return None


def capture_scope(fn: Optional[Callable] = None) -> Optional[PluginScope]:
    scope = _current.get()
    if scope is not None:
        owned = _owned_scope(fn)
        if owned is not None and owned.plugin_id != scope.plugin_id:
            return owned
        return scope
    scope = _owned_scope(fn)
    if scope is not None:
        return scope
    scope = _scope_from_frames()
    if scope is not None:
        return scope
    return get_scope()


def bind(fn: Callable, *, once: bool = False, track: bool = True,
         scope: Optional[PluginScope] = None) -> ManagedCallback:
    if isinstance(fn, ManagedCallback):
        return fn
    if scope is None:
        scope = capture_scope(fn)
    return ManagedCallback(fn, scope, once, track=track)


def owned(fn):
    if fn is None or isinstance(fn, ManagedCallback) or not callable(fn) or not needs_owner_mark(fn):
        return fn
    callback = bind(fn, track=False)
    return callback if callback.scope is not None else fn


def gate(fn: Callable, *, once: bool = False, scope: Optional[PluginScope] = None) -> ManagedCallback:
    return bind(fn, once=once, track=False, scope=scope)


def bind_task(fn: Callable, *, once: bool = False, scope: Optional[PluginScope] = None,
              track: bool = True) -> ManagedCallback:
    if isinstance(fn, ManagedCallback):
        return fn
    if scope is None:
        scope = capture_scope(fn)
    allow_stopped = scope is not None and _cleanup_scope.get() is scope
    return ManagedCallback(fn, scope, once, allow_stopped=allow_stopped, cleanup_task=allow_stopped,
                           track=track)


def bind_request(fn: Callable, *, track: bool = True) -> ManagedCallback:
    if isinstance(fn, ManagedCallback):
        return fn
    scope = capture_scope(fn)
    allow_stopped = scope is not None and _cleanup_requests.get() is scope
    return ManagedCallback(fn, scope, once=True, allow_stopped=allow_stopped, track=track)


@contextmanager
def plugin_context(plugin_id):
    scope = _scope_for_id(plugin_id)
    if scope is None:
        yield None
        return
    token = _current.set(scope)
    try:
        yield scope
    finally:
        _current.reset(token)


@contextmanager
def cleanup_context(scope: Optional[PluginScope]):
    token = _current.set(scope)
    cleanup_token = _cleanup_scope.set(scope)
    request_token = _cleanup_requests.set(scope)
    try:
        yield scope
    finally:
        _cleanup_requests.reset(request_token)
        _cleanup_scope.reset(cleanup_token)
        _current.reset(token)
