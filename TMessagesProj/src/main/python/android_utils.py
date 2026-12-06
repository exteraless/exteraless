"""Android runtime helpers (UI thread, listener proxies, clipboard, log) — exteraless plugin SDK.

All Java interop is resolved lazily so importing this module on a host
interpreter is safe; calling the helpers without a JVM raises the underlying
import error.
"""

import contextlib
import sys


_internal_modules = {}


def _internal(name):
    module = _internal_modules.get(name)
    if module is None:
        import importlib
        module = importlib.import_module("extera_utils." + name)
        _internal_modules[name] = module
    return module


_BRIDGE_UNSET = object()
_bridge_cache = _BRIDGE_UNSET


def _engine_class(name):
    try:
        engine_java_class = _internal("plugin_loader").engine_java_class
    except Exception:
        return None
    return engine_java_class(name)


def _bridge():
    """Resolve app.exteraless.plugins.PythonBridge once, tolerating its absence."""
    global _bridge_cache
    if _bridge_cache is _BRIDGE_UNSET:
        try:
            from app.exteraless.plugins import PythonBridge
            _bridge_cache = PythonBridge
        except Exception:
            _bridge_cache = _engine_class("app.exteraless.plugins.PythonBridge")
    return _bridge_cache


_services_cache = _BRIDGE_UNSET


def _services():
    global _services_cache
    if _services_cache is _BRIDGE_UNSET:
        try:
            from app.exteraless.plugins import PluginServices
            _services_cache = PluginServices
        except Exception:
            _services_cache = _engine_class("app.exteraless.plugins.PluginServices")
    return _services_cache


def log(data):
    """Log a value into the app's plugin pipeline (plugin id "sdk").

    Simple values are stringified; other objects are repr()'d.
    """
    if isinstance(data, (str, int, float, bool)) or data is None:
        message = str(data)
    else:
        try:
            message = repr(data)
        except Exception:
            message = object.__repr__(data)
    bridge = _bridge()
    if bridge is not None:
        try:
            bridge.log("sdk", message)
            return
        except Exception:
            pass
    print(f"[exteraless:sdk] {message}", file=sys.stderr)


@contextlib.contextmanager
def _plugin_mark(fn):
    """Пометить поток на Java-стороне владельцем колбэка.

    Владелец берётся из файла самой функции, а не из стека: в момент вызова
    кадра плагина на стеке ещё нет — колбэк прилетел из Java. Без метки
    Java-гейт (PluginSinkGate) не знает, чей код побежит, и пропускает
    обращения плагина к сети и рефлексии из UI-колбэков.
    """
    try:
        plugin_loader = _internal("plugin_loader")
        owner = plugin_loader.owner_of_function(_unwrap(fn))
        mark = plugin_loader.java_runtime_mark(owner) if owner is not None \
            else _internal("lifecycle").owner_mark(fn)
        mark.__enter__()
    except Exception:
        yield
        return
    try:
        yield
    except BaseException:
        if not mark.__exit__(*sys.exc_info()):
            raise
    else:
        mark.__exit__(None, None, None)


def _unwrap(fn):
    try:
        return _internal("lifecycle").unwrap(fn)
    except Exception:
        return fn


_FAILED = object()


def safe_call(fn, *args, **kwargs):
    """Вызвать колбэк плагина так, чтобы ошибка не убила приложение.

    Колбэки уезжают в Java через dynamic_proxy, и исключение из Python
    поднимается по стеку прямо в UI-поток Android: одна опечатка в плагине
    роняла всё приложение с FATAL EXCEPTION. Здесь ошибка логируется и
    гасится — ровно как это делает Java-сторона на своих точках входа.

    ``fn is None`` — не ошибка: у кнопок диалога это штатный способ сказать
    «просто закрой» (так делают 18 плагинов из публичного каталога).
    """
    result = _guarded_call(fn, *args, **kwargs)
    return None if result is _FAILED else result


def _guarded_call(fn, *args, **kwargs):
    if fn is None:
        return None
    try:
        with _plugin_mark(fn):
            return fn(*args, **kwargs)
    except PermissionError as e:
        # Отказ в разрешении — не поломка плагина, а его собственный выбор не
        # объявлять разрешение (отказ не роняет
        # плагин»). Трассировка тут ничего не объясняет, текст исключения
        # объясняет всё, а сам отказ уже записан на Java-стороне.
        log(f"permission denied: {e}")
        return _FAILED
    except Exception as e:
        import traceback
        log("callback failed:\n" + traceback.format_exc())
        _note_overlay_denied(fn, e)
        return _FAILED


def _note_overlay_denied(fn, error):
    try:
        if "permission denied for window type" not in str(error):
            return
        owner = _internal("plugin_loader").owner_of_function(_unwrap(fn))
        bridge = _bridge()
        if owner is not None and bridge is not None:
            bridge.noteOverlayDenied(owner)
    except Exception:
        pass


_listener_classes = {}


def _listener_class(interface, method, result=None):
    key = (interface, method)
    cls = _listener_classes.get(key)
    if cls is not None:
        return cls
    from java import dynamic_proxy, jclass

    if result is bool:
        def forward(self, *args):
            return bool(safe_call(self._exteraless_fn, *args))
    else:
        def forward(self, *args):
            safe_call(self._exteraless_fn, *args)

    forward.__name__ = method
    cls = type("_" + method + "Proxy", (dynamic_proxy(jclass(interface)),), {method: forward})
    _listener_classes[key] = cls
    return cls


def _listener(interface, method, fn, result=None):
    proxy = _listener_class(interface, method, result)()
    proxy._exteraless_fn = _owned(fn)
    return proxy


def R(fn):
    """Wrap a Python callable as a java.lang.Runnable."""
    return _listener("java.lang.Runnable", "run", fn)


def _bound(fn, task=False, once=False, track=True):
    if fn is None or not callable(fn):
        return fn
    try:
        lifecycle = _internal("lifecycle")
        if isinstance(fn, lifecycle.ManagedCallback):
            return fn
        callback = lifecycle.bind_task(fn, once=once, track=track) if task \
            else lifecycle.bind(fn, once=once, track=track)
    except Exception:
        return fn
    return callback if callback.scope is not None else fn


def _owned(fn):
    try:
        return _internal("lifecycle").owned(fn)
    except Exception:
        return fn


def run_on_ui_thread(func, delay=0):
    """Run *func* on the Android UI thread, optionally after *delay* ms.

    Колбэк уходит в Java как обычный объект, а Runnable создаётся там же. Через
    ``R(func)`` этого делать нельзя: в Handler попадал бы python-прокси, и
    Chaquopy разворачивал бы его обратно в момент срабатывания. Если к этому
    времени плагин успели перезагрузить, разворот падает NotImplementedError
    прямо в UI-потоке и роняет приложение — поймать это из python нечем.

    Returns a callback whose ``cancel()`` drops the pending run; it is also
    dropped when the owning plugin is unloaded.
    """
    if func is None:
        return None
    services = _services()
    if services is None:
        raise ImportError("app.exteraless.plugins.PluginServices is unavailable")
    try:
        lifecycle = _internal("lifecycle")
        callback = func if isinstance(func, lifecycle.ManagedCallback) \
            else lifecycle.bind_task(func, once=True)
    except Exception:
        callback = func
    services.runOnUiThread(lambda: safe_call(callback), int(delay or 0))
    return callback


def _proxy_base(interface):
    try:
        from java import dynamic_proxy, jclass
        return dynamic_proxy(jclass(interface))
    except Exception:
        return object


class OnClickListener(_proxy_base("android.view.View$OnClickListener")):
    """android.view.View.OnClickListener proxy calling fn(view)."""

    def __init__(self, fn=None):
        super().__init__()
        self._exteraless_fn = _bound(fn, track=False)

    def onClick(self, view):
        safe_call(self._exteraless_fn, view)


class OnLongClickListener(_proxy_base("android.view.View$OnLongClickListener")):
    """android.view.View.OnLongClickListener proxy; fn(view) returns whether the click is consumed.

    A callback returning None consumes the click; a failing one does not.
    """

    def __init__(self, fn=None):
        super().__init__()
        self._exteraless_fn = _bound(fn, track=False)

    def onLongClick(self, view):
        result = _guarded_call(self._exteraless_fn, view)
        if result is _FAILED:
            return False
        return True if result is None else bool(result)


def OnTouchListener(fn):
    """android.view.View.OnTouchListener proxy; fn(view, event) must return bool."""
    return _listener("android.view.View$OnTouchListener", "onTouch", _bound(fn, track=False), bool)


def OnKeyListener(fn):
    """android.view.View.OnKeyListener proxy; fn(view, key_code, event) -> bool."""
    return _listener("android.view.View$OnKeyListener", "onKey", _bound(fn, track=False), bool)


_seek_bar_listener_class = None


def OnSeekBarChangeListener(on_progress_changed, on_start=None, on_stop=None):
    """android.widget.SeekBar.OnSeekBarChangeListener proxy.

    Only the progress callback is required; the start/stop tracking callbacks
    default to no-ops, which is how plugins use it.
    """
    global _seek_bar_listener_class
    cls = _seek_bar_listener_class
    if cls is None:
        from java import dynamic_proxy, jclass

        class _Listener(dynamic_proxy(
                jclass("android.widget.SeekBar$OnSeekBarChangeListener"))):
            def onProgressChanged(self, seek_bar, progress, from_user):
                safe_call(self._exteraless_progress, seek_bar, progress, from_user)

            def onStartTrackingTouch(self, seek_bar):
                safe_call(self._exteraless_start, seek_bar)

            def onStopTrackingTouch(self, seek_bar):
                safe_call(self._exteraless_stop, seek_bar)

        cls = _seek_bar_listener_class = _Listener
    listener = cls()
    listener._exteraless_progress = _bound(on_progress_changed, track=False)
    listener._exteraless_start = _bound(on_start, track=False)
    listener._exteraless_stop = _bound(on_stop, track=False)
    return listener


def get_context():
    """The application Context."""
    from java import jclass

    return jclass("org.telegram.messenger.ApplicationLoader").applicationContext


def get_activity():
    """The current LaunchActivity, or None when the UI is not up.

    Plugins pass this to AlertDialog builders, so returning None rather than
    raising lets them fall back to a bulletin.
    """
    from java import jclass

    try:
        activity = jclass("org.telegram.ui.LaunchActivity").instance
        if activity is not None:
            return activity
    except Exception:
        pass
    try:
        from client_utils import get_last_fragment

        fragment = get_last_fragment()
        return fragment.getParentActivity() if fragment is not None else None
    except Exception:
        return None


def copy_to_clipboard(text):
    """Copy text to the system clipboard and show a "copied" bulletin (best-effort)."""
    from java import jclass

    context = jclass("org.telegram.messenger.ApplicationLoader").applicationContext
    ClipData = jclass("android.content.ClipData")
    clipboard = context.getSystemService("clipboard")
    clipboard.setPrimaryClip(ClipData.newPlainText("exteraless", str(text)))
    try:
        from ui.bulletin import BulletinHelper
        BulletinHelper.show_copied_to_clipboard()
    except Exception:
        pass  # the copy itself already succeeded


_JAVA_EXPORTS = {
    "AndroidUtilities": "org.telegram.messenger.AndroidUtilities",
}


def __getattr__(name):
    target = _JAVA_EXPORTS.get(name)
    if target is None:
        raise AttributeError(f"module {__name__!r} has no attribute {name!r}")
    from java import jclass

    return jclass(target)
