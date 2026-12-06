"""Telegram client helpers: queues, requests, controllers, sending — exteraless plugin SDK.

All Java interop is lazy; importing this module on a host interpreter is
safe, calling into it requires the Android runtime.

Multi-account (PLUGINS-API.md §4.1): every account-scoped helper accepts an
optional ``account`` keyword. Without it the helper works on the UI-selected
account (``UserConfig.selectedAccount``); called from inside a hook callback
without ``account=`` it logs a one-time warning, because the hook's account
is almost always the intended one — take it from ``get_hook_account()`` /
``self.client`` instead. The hook account itself propagates automatically
around hook callbacks, work posted via ``run_on_queue`` from them and
``send_request`` completion callbacks.
"""

import os
import sys
import threading
from contextlib import contextmanager

# Make sibling top-level modules importable regardless of interpreter setup.
_SRC_DIR = os.path.dirname(os.path.abspath(__file__))
if _SRC_DIR not in sys.path:
    sys.path.insert(0, _SRC_DIR)

# DispatchQueue name constants (see the plugin docs).
STAGE_QUEUE = "stageQueue"
GLOBAL_QUEUE = "globalQueue"
CACHE_CLEAR_QUEUE = "cacheClearQueue"
SEARCH_QUEUE = "searchQueue"
PHONE_BOOK_QUEUE = "phoneBookQueue"
THEME_QUEUE = "themeQueue"
EXTERNAL_NETWORK_QUEUE = "externalNetworkQueue"
PLUGINS_QUEUE = "pluginsQueue"

_UTILITIES_QUEUES = (
    STAGE_QUEUE,
    GLOBAL_QUEUE,
    CACHE_CLEAR_QUEUE,
    SEARCH_QUEUE,
    PHONE_BOOK_QUEUE,
    THEME_QUEUE,
    EXTERNAL_NETWORK_QUEUE,
)

_queues = {}


_jclass_cache = {}


def _jclass(name: str):
    cls = _jclass_cache.get(name)
    if cls is not None:
        return cls
    from java import jclass
    cls = jclass(name)
    try:
        from extera_utils.plugin_loader import plain_java_class
        if plain_java_class(name):
            _jclass_cache[name] = cls
    except Exception:
        pass
    return cls


def _log(message):
    try:
        from android_utils import log
        log(message)
    except Exception:
        print(f"[exteraless:client_utils] {message}", file=sys.stderr)


def _require(perm: str, what: str, detail=None):
    """Проверить разрешение плагина.

    Импорт ленивый: plugin_loader импортирует client_utils первым, на уровне
    модуля это был бы цикл. Плагин определяется по стеку, поэтому проверка
    работает и в колбэках из Java, где plugin_context не выставлен.
    """
    require_permission = _internal("plugin_loader").require_permission
    require_permission(perm, what, detail=detail)


# Hook account scope

_hook_state = threading.local()
_MISSING = object()


def get_hook_account():
    """Account of the hook callback running on this thread, or None."""
    return getattr(_hook_state, "account", None)


def get_selected_account() -> int:
    """The account currently selected in the UI."""
    global _user_config_class
    if _user_config_class is None:
        _user_config_class = _jclass("org.telegram.messenger.UserConfig")
    return int(_user_config_class.selectedAccount)


_user_config_class = None


def _enter_hook_account(account):
    previous = getattr(_hook_state, "account", _MISSING)
    _hook_state.account = account
    return previous


def _exit_hook_account(previous):
    if previous is _MISSING:
        try:
            del _hook_state.account
        except AttributeError:
            pass
    else:
        _hook_state.account = previous


@contextmanager
def hook_scope(account):
    """Bind *account* as the hook account for the current thread.

    Used by the plugin loader around hook dispatch and by client_utils
    itself around queued work / request callbacks. Restores the previous
    value on exit; safe to nest.
    """
    previous = getattr(_hook_state, "account", _MISSING)
    _hook_state.account = account
    try:
        yield account
    finally:
        if previous is _MISSING:
            try:
                del _hook_state.account
            except AttributeError:
                pass
        else:
            _hook_state.account = previous


account_scope = hook_scope


_warned_helpers = set()


def _resolve_account(account, helper_name: str = None) -> int:
    """explicit account -> UI-selected account (warn once per helper inside
    a hook scope: the scope account is usually the intended one there)."""
    if account is not None:
        return int(account)
    hook_account = get_hook_account()
    if hook_account is not None and helper_name is not None \
            and helper_name not in _warned_helpers:
        _warned_helpers.add(helper_name)
        _log(f"client_utils.{helper_name}() called without account= inside a hook "
             f"callback (account {hook_account}); helpers default to the UI-selected "
             "account — pass account= explicitly (see PLUGINS-API.md §4.1)")
    return get_selected_account()


def _resolve_scoped_account(account) -> int:
    """AccountClient resolution: explicit -> hook scope -> UI-selected."""
    if account is not None:
        return int(account)
    hook_account = get_hook_account()
    if hook_account is not None:
        return int(hook_account)
    return get_selected_account()


# Dispatch queues

def _queue_field_name(queue_name) -> str:
    key = str(queue_name or "").strip()
    if not key:
        return PLUGINS_QUEUE
    if "_" in key or key.isupper():
        parts = [part for part in key.lower().split("_") if part]
        if not parts:
            return PLUGINS_QUEUE
        key = parts[0] + "".join(part.capitalize() for part in parts[1:])
    return key


def _private_queue(field: str):
    queue = _queues.get(field)
    if queue is None:
        queue = _jclass("org.telegram.messenger.DispatchQueue")(str(field))
        _queues[field] = queue
    return queue


def get_queue_by_name(queue_name: str = PLUGINS_QUEUE, *, name: str = None):
    """Return the DispatchQueue for *queue_name*.

    Telegram's own queues (``stageQueue``, ``globalQueue``, ...) are the
    static fields of ``org.telegram.messenger.Utilities``; both the camelCase
    field names and the legacy ``STAGE_QUEUE`` spelling resolve to them.
    ``pluginsQueue`` and unknown names get a private queue of their own.
    """
    if name is not None:
        queue_name = name
    field = _queue_field_name(queue_name)
    if field in _UTILITIES_QUEUES:
        queue = None
        try:
            queue = getattr(_jclass("org.telegram.messenger.Utilities"), field)
        except Exception as exc:
            _log(f"get_queue_by_name: Utilities.{field} unavailable ({exc})")
        if queue is not None and hasattr(queue, "postRunnable"):
            return queue
    return _private_queue(field)


def show_error_bulletin(message, fragment=None):
    """Ошибка плашкой. Есть в SDK exteraGram и зовётся плагинами из client_utils,
    хотя реализация живёт в ui.bulletin, — без этого имени они не грузятся."""
    from ui.bulletin import BulletinHelper
    BulletinHelper.show_error(message, fragment)


def show_info_bulletin(message, fragment=None):
    """Сообщение плашкой; парная к show_error_bulletin."""
    from ui.bulletin import BulletinHelper
    BulletinHelper.show_info(message, fragment)


def _bind_task(fn, owner=None):
    try:
        lifecycle = _internal("lifecycle")
        return lifecycle.bind_task(fn, once=True, scope=lifecycle.capture_scope(owner or fn))
    except Exception:
        return fn


def _bind_request(fn):
    try:
        return _internal("lifecycle").bind_request(fn, track=False)
    except Exception:
        return fn


def _is_queue2(queue) -> bool:
    try:
        return isinstance(queue, _jclass("org.telegram.messenger.DispatchQueue2"))
    except Exception:
        return False


def run_on_queue(fn, queue_name: str = PLUGINS_QUEUE, delay: int = 0, *,
                 queue: str = None, delay_ms: int = None):
    """Post *fn* to a named DispatchQueue, optionally after *delay* ms.

    The current hook account (if any) is captured now and restored around
    the execution of *fn* (PLUGINS-API.md §4.1). Returns a cancellable
    ``ManagedCallback``: ``.cancel()`` drops the task if it has not run yet.
    """
    from android_utils import R

    if queue is not None:
        queue_name = queue
    if delay_ms is not None:
        delay = delay_ms
    account = get_hook_account()
    # Владельца берём в момент постановки в очередь: исполняться _run будет на
    # чужом потоке, где кадра плагина на стеке уже нет, и Java-гейт без метки
    # пропустил бы обращения плагина к сети и рефлексии.
    _module = _internal("plugin_loader")
    java_runtime_mark = _module.java_runtime_mark
    plugin_frame_owner = _module.plugin_frame_owner
    owner = plugin_frame_owner()
    owner_mark = _internal("lifecycle").owner_mark

    def _run():
        with java_runtime_mark(owner), owner_mark(fn, owner):
            if account is None:
                fn()
            else:
                with hook_scope(account):
                    fn()

    callback = _bind_task(_run, fn)
    dispatch_queue = get_queue_by_name(queue_name)
    services = _plugin_services()
    if services is not None and not _is_queue2(dispatch_queue):
        try:
            services.postRunnable(dispatch_queue, callback, int(delay or 0))
            return callback
        except Exception as exc:
            _log(f"run_on_queue: java runnable unavailable ({exc}), falling back to proxy")
    runnable = R(callback)
    try:
        if delay and int(delay) > 0:
            dispatch_queue.postRunnable(runnable, int(delay))
        else:
            dispatch_queue.postRunnable(runnable)
    except BaseException:
        cancel = getattr(callback, "cancel", None)
        if callable(cancel):
            cancel()
        raise
    set_cancel = getattr(callback, "set_cancel", None)
    if callable(set_cancel):
        set_cancel(lambda: dispatch_queue.cancelRunnable(runnable))
    return callback


# TL requests

def _request_delegate_base():
    try:
        from java import dynamic_proxy
        return dynamic_proxy(_jclass("org.telegram.tgnet.RequestDelegate"))
    except Exception:
        return object


class RequestCallback(_request_delegate_base()):
    """Wrap ``fn(response, error)`` as a Java ``RequestDelegate``.

    Plugins use this in two ways, both supported:

    * handed to :func:`send_request` — which also accepts a bare callable, so
      the wrapper is optional there;
    * handed straight to ``get_connections_manager().sendRequest(req, cb, flags)``,
      where a bare Python callable would not satisfy the Java signature.

    The callback runs inside the hook scope of *account* (the UI-selected
    account when not given), so account-scoped helpers called from within it
    target the account the request was sent on.
    """

    _exteraless_request_delegate = True

    def __init__(self, fn, account=None):
        super().__init__()
        self._fn = _bind_request(fn)
        self._account = _resolve_account(account, "RequestCallback")

    @property
    def _exteraless_fn(self):
        return self._fn

    @property
    def _exteraless_account(self):
        return self._account

    def run(self, response, error):
        from android_utils import safe_call
        with hook_scope(self._account):
            safe_call(self._fn, response, error)

    def __call__(self, response, error):
        return self.run(response, error)


def _is_request_delegate(fn) -> bool:
    """True when *fn* is already a Java RequestDelegate rather than a callable."""
    if getattr(fn, "_exteraless_request_delegate", False):
        return True
    # A dynamic_proxy instance exposes run() but is not callable itself;
    # every plain Python callback is callable. That is the discriminator.
    return not callable(fn) and hasattr(fn, "run")


def send_request(request, fn, account=None) -> int:
    """Send a TL request; fn(response, error) is called on completion.

    *fn* may be a plain callable or an already-built :func:`RequestCallback`
    delegate — plugins in the wild pass both.

    Defaults to the UI-selected account; the completion callback runs with
    the scope of the account the request was sent on. Returns the
    ConnectionsManager request id.
    """
    # TL-запрос из кода плагина — это сетевой запрос из кода плагина, то есть
    # ровно то, что закрывает "network" (PLUGINS-SECURITY.md, набор разрешений).
    _require("network", "send_request")
    resolved = _resolve_account(account, "send_request")
    if _is_request_delegate(fn):
        return int(get_connections_manager(resolved).sendRequest(request, fn))
    services = _plugin_services()
    if services is not None:
        owner = _internal("plugin_loader").plugin_frame_owner()
        owner_mark = _internal("lifecycle").owner_mark

        def _run(response, error):
            from android_utils import safe_call
            with hook_scope(resolved), owner_mark(fn, owner):
                safe_call(fn, response, error)
        try:
            return int(services.sendRequest(resolved, request, _run))
        except Exception as exc:
            _log(f"send_request: java delegate unavailable ({exc}), falling back to proxy")
    return int(get_connections_manager(resolved).sendRequest(
        request, RequestCallback(fn, account=resolved)))


def _plugin_services():
    try:
        from app.exteraless.plugins import PluginServices
        return PluginServices
    except Exception:
        return None


# Core controller accessors

def get_account_instance(account=None):
    """AccountInstance for *account* (default: UI-selected / hook scope rules)."""
    return _account_part(_resolve_account(account, "get_account_instance"), None)


_account_parts = {}


def _account_part(account, getter):
    key = (account, getter)
    part = _account_parts.get(key)
    if part is not None:
        return part
    instance = _account_parts.get((account, None))
    if instance is None:
        instance = _jclass("org.telegram.messenger.AccountInstance").getInstance(account)
        if instance is None:
            return None
        _account_parts[(account, None)] = instance
    part = instance if getter is None else getattr(instance, getter)()
    if part is not None:
        _account_parts[key] = part
    return part


def get_last_fragment():
    """The currently visible BaseFragment, or None when unavailable."""
    try:
        launch = _jclass("org.telegram.ui.LaunchActivity")
    except Exception:
        return None
    try:
        return launch.getLastFragmentIncludeMainTabs()
    except Exception:
        pass
    try:
        return launch.getLastFragment()
    except Exception:
        return None


def get_messages_controller(account=None):
    return _account_part(_resolve_account(account, "get_messages_controller"), "getMessagesController")


def get_contacts_controller(account=None):
    return _account_part(_resolve_account(account, "get_contacts_controller"), "getContactsController")


def get_media_data_controller(account=None):
    return _account_part(_resolve_account(account, "get_media_data_controller"), "getMediaDataController")


def get_connections_manager(account=None):
    return _account_part(_resolve_account(account, "get_connections_manager"), "getConnectionsManager")


def get_location_controller(account=None):
    return _account_part(_resolve_account(account, "get_location_controller"), "getLocationController")


def get_notifications_controller(account=None):
    return _account_part(_resolve_account(account, "get_notifications_controller"), "getNotificationsController")


def get_messages_storage(account=None):
    return _account_part(_resolve_account(account, "get_messages_storage"), "getMessagesStorage")


def get_send_messages_helper(account=None):
    return _account_part(_resolve_account(account, "get_send_messages_helper"), "getSendMessagesHelper")


def get_file_loader(account=None):
    return _account_part(_resolve_account(account, "get_file_loader"), "getFileLoader")


def get_secret_chat_helper(account=None):
    return _account_part(_resolve_account(account, "get_secret_chat_helper"), "getSecretChatHelper")


def get_download_controller(account=None):
    return _account_part(_resolve_account(account, "get_download_controller"), "getDownloadController")


def get_notifications_settings(account=None):
    return get_account_instance(_resolve_account(account, "get_notifications_settings")) \
        .getNotificationsSettings()


def get_notification_center(account=None):
    return _account_part(_resolve_account(account, "get_notification_center"), "getNotificationCenter")


def get_media_controller():
    """Global singleton — intentionally has no account parameter."""
    return _jclass("org.telegram.messenger.MediaController").getInstance()


def get_user_config(account=None):
    return _account_part(_resolve_account(account, "get_user_config"), "getUserConfig")


# Sending messages

def _to_array_list(items):
    array_list = _jclass("java.util.ArrayList")()
    for item in items:
        array_list.add(item)
    return array_list


def _to_hash_map(mapping):
    hash_map = _jclass("java.util.HashMap")()
    for key, value in mapping.items():
        if key is None or value is None:
            continue
        hash_map.put(str(key), str(value))
    return hash_map


def _apply_parse_mode(params, field: str, text, parse_mode):
    """Replace params.message/params.caption with parsed text + entities."""
    if not parse_mode or text is None:
        return
    from extera_utils.text_formatting import parse_text

    parsed = parse_text(str(text), parse_mode, is_caption=(field == "caption"))
    plain = parsed.get(field, str(text))
    setattr(params, field, plain)
    entities = parsed.get("entities") or []
    if entities:
        params.entities = _to_array_list(entities)


def _parse_caption(caption, parse_mode):
    """-> (caption_str | None, entities ArrayList | None) for prepareSending*."""
    if caption is None:
        return None, None
    if not parse_mode:
        return str(caption), None
    from extera_utils.text_formatting import parse_text

    parsed = parse_text(str(caption), parse_mode, is_caption=True)
    plain = parsed.get("caption", str(caption))
    entities = parsed.get("entities") or []
    return plain, (_to_array_list(entities) if entities else None)


def _new_text_params(peer_id, text, parse_mode=None):
    SendMessageParams = _jclass(
        "org.telegram.messenger.SendMessagesHelper$SendMessageParams")
    params = SendMessageParams.of(str(text), int(peer_id))
    _apply_parse_mode(params, "message", text, parse_mode)
    return params


def _pick(primary, legacy, name: str, helper_name: str):
    if primary is None:
        primary = legacy
    if primary is None:
        raise TypeError(f"{helper_name}() missing required argument: {name!r}")
    return primary


def _is_message_object(value) -> bool:
    return hasattr(value, "getId") or hasattr(value, "messageOwner")


def _reply_message(value, key: str, helper_name: str):
    if value is None or _is_message_object(value):
        return value
    _log(f"{helper_name}: {key} must be a MessageObject; "
         "integer ids are not resolvable in this build — ignored")
    return None


def _set_param(send_params, key: str, value, helper_name: str):
    if key in ("replyToMsg", "replyToTopMsg"):
        value = _reply_message(value, key, helper_name)
    if value is None:
        return
    if isinstance(value, (list, tuple)):
        value = _to_array_list(value)
    elif isinstance(value, dict):
        value = _to_hash_map(value)
    try:
        if key == "notify":
            send_params.getClass().getField("notify").setBoolean(send_params, bool(value))
        else:
            setattr(send_params, key, value)
    except Exception as exc:
        _log(f"{helper_name}: cannot set params key {key!r}: {exc}")


def send_text(peer=None, text=None, replyToMsg=None, parse_mode=None, account=None,
              *, peer_id=None, **kwargs):
    """Send a text message to *peer*.

    replyToMsg must be a MessageObject; raw integer message ids cannot be
    resolved without a dialog context in this build and are ignored with a
    warning. parse_mode is 'HTML' or 'Markdown'. Extra keyword arguments are
    SendMessageParams fields (``replyToTopMsg``, ``notify``, ``scheduleDate``,
    ``entities``, ...), set on the params like ``send_message`` does.
    """
    _require("messages.send", "send_text")
    peer = _pick(peer, peer_id, "peer", "send_text")
    if text is None:
        raise TypeError("send_text() missing required argument: 'text'")
    params = _new_text_params(peer, text, parse_mode)
    if replyToMsg is not None:
        kwargs["replyToMsg"] = replyToMsg
    for key, value in kwargs.items():
        if key == "entities" and parse_mode:
            continue
        _set_param(params, key, value, "send_text")
    _send_on_ui_thread(lambda: get_send_messages_helper(
        _resolve_account(account, "send_text")).sendMessage(params))


def send_message(params: dict, parse_mode=None, account=None):
    """Send a message from a dict of SendMessageParams fields.

    Recognized keys: peer, message, caption, replyToMsg, replyToTopMsg,
    replyMarkup, notify, scheduleDate, ttl, hasMediaSpoilers,
    sendingHighQuality, path, photo, document, params, searchLinks.
    Unknown keys are ignored with a warning.
    """
    _require("messages.send", "send_message")
    SendMessageParams = _jclass(
        "org.telegram.messenger.SendMessagesHelper$SendMessageParams")

    params = dict(params or {})
    peer = params.pop("peer", params.pop("peer_id", 0))
    message = params.pop("message", None)
    caption = params.pop("caption", None)

    base_text = message if message is not None else (caption or "")
    send_params = SendMessageParams.of(str(base_text), int(peer))
    if message is not None:
        _apply_parse_mode(send_params, "message", message, parse_mode)
    if caption is not None:
        send_params.caption = str(caption)
        _apply_parse_mode(send_params, "caption", caption, parse_mode)
    if message is None and any(params.get(key) is not None for key in ("photo", "document")):
        send_params.message = None

    for key, value in params.items():
        if value is None:
            continue
        # Списковые поля SendMessageParams — java.util.ArrayList. Питоновский
        # список Chaquopy в него не превращает, setattr падал, а ошибка уходила
        # в лог, и сообщение отправлялось без форматирования: плагин строит
        # entities сам и кладёт их обычным list'ом.
        if isinstance(value, (list, tuple)):
            value = _to_array_list(value)
        elif isinstance(value, dict):
            value = _to_hash_map(value)
        try:
            setattr(send_params, key, value)
        except Exception as exc:
            _log(f"send_message: cannot set params key {key!r}: {exc}")

    _send_on_ui_thread(lambda: get_send_messages_helper(
        _resolve_account(account, "send_message")).sendMessage(send_params))


def _on_ui_thread(fn):
    from android_utils import run_on_ui_thread
    run_on_ui_thread(fn)


def _is_ui_thread() -> bool:
    try:
        Looper = _jclass("android.os.Looper")
        Thread = _jclass("java.lang.Thread")
        return Looper.getMainLooper().getThread() == Thread.currentThread()
    except Exception:
        return False


def _send_on_ui_thread(fn):
    if _is_ui_thread():
        fn()
    else:
        _on_ui_thread(fn)


_MEDIA_OPTION_DEFAULTS = {
    "replyToMsg": None,
    "replyToTopMsg": None,
    "replyToStoryItem": None,
    "replyQuote": None,
    "entities": None,
    "notify": True,
    "scheduleDate": 0,
    "scheduleRepeatPeriod": 0,
    "ttl": 0,
    "hasMediaSpoilers": False,
    "videoEditedInfo": None,
    "forceDocument": None,
    "quick_reply_shortcut": None,
    "quick_reply_shortcut_id": 0,
    "effect_id": 0,
    "payStars": 0,
    "stars": 0,
    "invert_media": False,
}

_MEDIA_OPTION_ALIASES = {
    "storyItem": "replyToStoryItem",
    "quote": "replyQuote",
    "quickReplyShortcut": "quick_reply_shortcut",
    "quickReplyShortcutId": "quick_reply_shortcut_id",
    "effectId": "effect_id",
    "invertMedia": "invert_media",
}

_COMMON_MEDIA_OPTIONS = frozenset((
    "replyToMsg", "replyToTopMsg", "replyToStoryItem", "replyQuote", "notify",
    "scheduleDate", "quick_reply_shortcut", "quick_reply_shortcut_id",
))

_PHOTO_OPTIONS = _COMMON_MEDIA_OPTIONS | frozenset((
    "entities", "ttl", "videoEditedInfo", "forceDocument", "effect_id", "payStars",
))

_VIDEO_OPTIONS = _COMMON_MEDIA_OPTIONS | frozenset((
    "entities", "ttl", "videoEditedInfo", "forceDocument", "scheduleRepeatPeriod",
    "hasMediaSpoilers", "effect_id", "stars", "payStars",
))

_DOCUMENT_OPTIONS = _COMMON_MEDIA_OPTIONS | frozenset((
    "entities", "invert_media",
))


def _media_options(kwargs, supported, helper_name: str) -> dict:
    options = dict(_MEDIA_OPTION_DEFAULTS)
    for key, value in kwargs.items():
        key = _MEDIA_OPTION_ALIASES.get(key, key)
        if key not in supported:
            _log(f"{helper_name}: parameter {key!r} is not supported for this media type — ignored")
            continue
        if value is not None:
            options[key] = value
    options["replyToMsg"] = _reply_message(options["replyToMsg"], "replyToMsg", helper_name)
    options["replyToTopMsg"] = _reply_message(options["replyToTopMsg"], "replyToTopMsg", helper_name)
    return options


def _media_caption(caption, parse_mode, options):
    caption_str, entities = _parse_caption(caption if caption else None, parse_mode)
    if entities is None and options.get("entities"):
        raw = options["entities"]
        entities = _to_array_list(raw) if isinstance(raw, (list, tuple)) else raw
    return caption_str, entities


def send_photo(peer=None, file_path=None, caption="", high_quality=False, parse_mode=None,
               replyToMsg=None, account=None, *, peer_id=None, path=None, **kwargs):
    """Send a photo file to *peer* (high_quality=True sends it as a document).

    Uses SendMessagesHelper.prepareSendingPhoto (24-arg overload:
    accountInstance, imageFilePath, thumbFilePath, imageUri, dialogId,
    replyToMsg, replyToTopMsg, storyItem, quote, entities, stickers,
    inputContent, ttl, editingMessageObject, videoEditedInfo, notify,
    scheduleDate, mode, forceDocument, caption, quickReplyShortcut,
    quickReplyShortcutId, effectId, payStars). Extra keyword arguments use
    the SendMessageParams names (``replyToTopMsg``, ``notify``,
    ``scheduleDate``, ``ttl``, ...).
    """
    _require("messages.send", "send_photo")
    peer = _pick(peer, peer_id, "peer", "send_photo")
    file_path = _pick(file_path, path, "file_path", "send_photo")
    if "sendingHighQuality" in kwargs:
        high_quality = bool(kwargs.pop("sendingHighQuality"))
    if replyToMsg is not None:
        kwargs["replyToMsg"] = replyToMsg
    resolved = _resolve_account(account, "send_photo")
    options = _media_options(kwargs, _PHOTO_OPTIONS, "send_photo")
    caption_str, entities = _media_caption(caption, parse_mode, options)
    force_document = bool(high_quality) if options["forceDocument"] is None \
        else bool(options["forceDocument"])

    def _send():
        _jclass("org.telegram.messenger.SendMessagesHelper").prepareSendingPhoto(
            get_account_instance(resolved), str(file_path), None, None, int(peer),
            options["replyToMsg"], options["replyToTopMsg"], options["replyToStoryItem"],
            options["replyQuote"], entities, None, None, int(options["ttl"]), None,
            options["videoEditedInfo"], bool(options["notify"]), int(options["scheduleDate"]),
            0, force_document, caption_str, options["quick_reply_shortcut"],
            int(options["quick_reply_shortcut_id"]), int(options["effect_id"]),
            int(options["payStars"]))

    _on_ui_thread(_send)


def send_video(peer=None, file_path=None, caption="", parse_mode=None,
               replyToMsg=None, account=None, *, peer_id=None, path=None, **kwargs):
    """Send a video file to *peer*.

    Uses SendMessagesHelper.prepareSendingVideo (23-arg overload:
    accountInstance, videoPath, info, coverPath, coverPhoto, dialogId,
    replyToMsg, replyToTopMsg, storyItem, quote, entities, ttl,
    editingMessageObject, notify, scheduleDate, scheduleRepeatPeriod,
    forceDocument, hasMediaSpoilers, caption, quickReplyShortcut,
    quickReplyShortcutId, effectId, stars).
    """
    _require("messages.send", "send_video")
    peer = _pick(peer, peer_id, "peer", "send_video")
    file_path = _pick(file_path, path, "file_path", "send_video")
    if replyToMsg is not None:
        kwargs["replyToMsg"] = replyToMsg
    resolved = _resolve_account(account, "send_video")
    options = _media_options(kwargs, _VIDEO_OPTIONS, "send_video")
    caption_str, entities = _media_caption(caption, parse_mode, options)
    stars = int(options["stars"] or options["payStars"] or 0)

    def _send():
        _jclass("org.telegram.messenger.SendMessagesHelper").prepareSendingVideo(
            get_account_instance(resolved), str(file_path), options["videoEditedInfo"],
            None, None, int(peer), options["replyToMsg"], options["replyToTopMsg"],
            options["replyToStoryItem"], options["replyQuote"], entities, int(options["ttl"]),
            None, bool(options["notify"]), int(options["scheduleDate"]),
            int(options["scheduleRepeatPeriod"]), bool(options["forceDocument"] or False),
            bool(options["hasMediaSpoilers"]), caption_str, options["quick_reply_shortcut"],
            int(options["quick_reply_shortcut_id"]), int(options["effect_id"]), stars)

    _on_ui_thread(_send)


def _send_document_like(peer_id, path, caption, parse_mode, replyToMsg, resolved,
                        mime, helper_name, replyToTopMsg=None, **kwargs):
    """prepareSendingDocument(accountInstance, path, originalPath, uri,
    caption, mime, dialogId, replyToMsg, replyToTopMsg, storyItem, quote,
    editingMessageObject, notify, scheduleDate, inputContent,
    quickReplyShortcut, quickReplyShortcutId, invertMedia).

    Caption entities cannot ride along in this overload (the plural
    prepareSendingDocuments variants carrying them are ambiguous from
    Python), so parsed captions fall back to plain text here.
    """
    _require("messages.send", helper_name)
    if replyToMsg is not None:
        kwargs["replyToMsg"] = replyToMsg
    if replyToTopMsg is not None:
        kwargs["replyToTopMsg"] = replyToTopMsg
    options = _media_options(kwargs, _DOCUMENT_OPTIONS, helper_name)
    caption_str, entities = _media_caption(caption, parse_mode, options)

    def _send():
        _jclass("org.telegram.messenger.SendMessagesHelper").prepareSendingDocument(
            get_account_instance(resolved), str(path), str(path), None,
            caption_str, mime, int(peer_id), options["replyToMsg"], options["replyToTopMsg"],
            options["replyToStoryItem"], options["replyQuote"], None,
            bool(options["notify"]), int(options["scheduleDate"]), None,
            options["quick_reply_shortcut"], int(options["quick_reply_shortcut_id"]),
            bool(options["invert_media"]))

    if entities is not None:
        _log(f"{helper_name}: caption entities are not supported for "
             "documents in this build — sending plain caption")
    _on_ui_thread(_send)


def send_document(peer=None, file_path=None, caption="", parse_mode=None,
                  replyToMsg=None, account=None, replyToTopMsg=None,
                  *, peer_id=None, path=None, **kwargs):
    """Send an arbitrary file as a document to *peer*."""
    peer = _pick(peer, peer_id, "peer", "send_document")
    file_path = _pick(file_path, path, "file_path", "send_document")
    _send_document_like(peer, file_path, caption, parse_mode, replyToMsg,
                        _resolve_account(account, "send_document"), None,
                        "send_document", replyToTopMsg, **kwargs)


def send_audio(peer=None, file_path=None, caption="", parse_mode=None,
               replyToMsg=None, account=None, *, peer_id=None, path=None, **kwargs):
    """Send an audio file to *peer*.

    There is no path-based audio sender in this tree
    (prepareSendingAudioDocuments takes existing MessageObjects), so audio
    goes through prepareSendingDocument with an audio/* mime type — the
    internal pipeline detects mp3/m4a/opus/ogg/flac and attaches audio
    attributes (duration/performer/title) itself.
    """
    import mimetypes

    peer = _pick(peer, peer_id, "peer", "send_audio")
    file_path = _pick(file_path, path, "file_path", "send_audio")
    mime, _ = mimetypes.guess_type(str(file_path))
    if mime is None or not mime.startswith("audio/"):
        mime = "audio/mpeg"
    _send_document_like(peer, file_path, caption, parse_mode, replyToMsg,
                        _resolve_account(account, "send_audio"), mime,
                        "send_audio", **kwargs)


def _media_services():
    from app.exteraless.plugins import PluginMediaServices
    return PluginMediaServices


def _prepare_document(path, mime_type=None):
    from file_utils import _require_files
    _require_files(path, "prepare document")
    if mime_type is None:
        return _media_services().prepareDocument(os.fspath(path))
    return _media_services().prepareDocument(os.fspath(path), str(mime_type))


def _generate_photo_sizes(path, high_quality=False, account=None):
    from file_utils import _require_files
    _require_files(path, "generate photo sizes")
    return _media_services().generatePhotoSizes(
        _resolve_account(account, "_generate_photo_sizes"), os.fspath(path), bool(high_quality))


def _add_video_attributes(document, path):
    from file_utils import _require_files
    _require_files(path, "read video metadata")
    _media_services().addVideoAttributes(document, os.fspath(path))
    return document


def _add_audio_attributes(document, path):
    from file_utils import _require_files
    _require_files(path, "read audio metadata")
    _media_services().addAudioAttributes(document, os.fspath(path))
    return document


class _LocalFileSystem:
    @classmethod
    def tempdir(cls):
        from file_utils import get_plugin_cache_dir
        path = get_plugin_cache_dir()
        if not path:
            raise RuntimeError("No active plugin cache directory")
        os.makedirs(path, exist_ok=True)
        return path

    @classmethod
    def write_temp_file(cls, filename, content, mode="wb", delete_after=0):
        import tempfile
        if mode not in ("w", "wb"):
            raise ValueError("Temporary files require w or wb mode")
        name = os.path.basename(os.fspath(filename))
        fd, path = tempfile.mkstemp(prefix="plugin-", suffix="-" + name, dir=cls.tempdir())
        try:
            with os.fdopen(fd, mode, encoding=None if "b" in mode else "utf-8") as handle:
                handle.write(content)
        except Exception:
            os.unlink(path)
            raise
        if delete_after > 0:
            def remove():
                try:
                    os.unlink(path)
                except FileNotFoundError:
                    pass
            timer = threading.Timer(delete_after, remove)
            timer.daemon = True
            timer.start()
        return path


_EDIT_TEXT_OPTIONS = ("searchLinks", "scheduleDate", "scheduleRepeatPeriod", "entities")


def edit_message(message_obj, text=None, file_path=None, with_spoiler=False,
                 parse_mode=None, account=None, *, path=None, **kwargs):
    """Edit a message's text in place; returns the ConnectionsManager request id.

    Text edit uses the real SendMessagesHelper.editMessage(MessageObject,
    String, boolean searchLinks, BaseFragment, ArrayList<MessageEntity>,
    int scheduleDate, int scheduleRepeatPeriod). The fragment argument is
    the currently visible BaseFragment (get_last_fragment()). Of the extra
    keyword arguments a text edit honours ``searchLinks``, ``scheduleDate``,
    ``scheduleRepeatPeriod`` and ``entities``; media edits take none.

    """
    _require("messages.send", "edit_message")
    resolved = _resolve_account(account, "edit_message")
    if file_path is None:
        file_path = path
    extra = {key: value for key, value in kwargs.items() if value is not None}
    if file_path is not None:
        if extra:
            _log(f"edit_message: parameters {sorted(extra)} are not supported "
                 "for media edits in this build — ignored")
        from file_utils import _require_files
        _require_files(file_path, "edit message media")
        path = os.fspath(file_path)
        if not os.path.isfile(path):
            raise FileNotFoundError(path)
        caption, entities = _parse_caption(text, parse_mode)
        _send_on_ui_thread(lambda: _media_services().editMedia(
            resolved, message_obj, path, caption, entities, bool(with_spoiler)))
        return None
    if text is None:
        raise ValueError("edit_message requires text= or file_path=")
    if with_spoiler:
        _log("edit_message: with_spoiler only applies to media edits — ignored")
    unknown = sorted(key for key in extra if key not in _EDIT_TEXT_OPTIONS)
    if unknown:
        _log(f"edit_message: parameters {unknown} are not supported for text edits — ignored")

    entities = None
    raw_user_entities = extra.get("entities")
    if raw_user_entities:
        entities = _to_array_list(raw_user_entities) \
            if isinstance(raw_user_entities, (list, tuple)) else raw_user_entities
    message = str(text)
    if parse_mode:
        from extera_utils.text_formatting import parse_text

        parsed = parse_text(message, parse_mode)
        message = parsed.get("message", message)
        raw_entities = parsed.get("entities") or []
        if raw_entities:
            entities = _to_array_list(raw_entities)

    fragment = get_last_fragment()
    if fragment is None:
        raise RuntimeError(
            "edit_message: no visible BaseFragment — the real editMessage API "
            "requires one and returns 0 without it")
    return int(get_send_messages_helper(resolved).editMessage(
        message_obj, message, bool(extra.get("searchLinks", True)), fragment, entities,
        int(extra.get("scheduleDate", 0)), int(extra.get("scheduleRepeatPeriod", 0))))


# AccountClient (PLUGINS-API.md §4.1)

class AccountClient:
    """Per-account view of the client_utils helpers.

    ``AccountClient(None)`` follows the current hook scope (then the
    UI-selected account); ``AccountClient(3)`` is pinned to account 3.
    Calling an instance — ``client(account)`` — returns a pinned client for
    that account, which is what makes ``self.client(account)`` on BasePlugin
    work while ``self.client`` stays a property.
    """

    def __init__(self, account=None):
        self._account = None if account is None else int(account)

    def __call__(self, account=None) -> "AccountClient":
        return get_client(account)

    @property
    def account(self) -> int:
        """The resolved account this client currently targets."""
        return _resolve_scoped_account(self._account)

    # -- controllers --

    def get_account_instance(self):
        return get_account_instance(self.account)

    def get_messages_controller(self):
        return get_messages_controller(self.account)

    def get_contacts_controller(self):
        return get_contacts_controller(self.account)

    def get_media_data_controller(self):
        return get_media_data_controller(self.account)

    def get_connections_manager(self):
        return get_connections_manager(self.account)

    def get_location_controller(self):
        return get_location_controller(self.account)

    def get_notifications_controller(self):
        return get_notifications_controller(self.account)

    def get_messages_storage(self):
        return get_messages_storage(self.account)

    def get_send_messages_helper(self):
        return get_send_messages_helper(self.account)

    def get_file_loader(self):
        return get_file_loader(self.account)

    def get_secret_chat_helper(self):
        return get_secret_chat_helper(self.account)

    def get_download_controller(self):
        return get_download_controller(self.account)

    def get_notifications_settings(self):
        return get_notifications_settings(self.account)

    def get_notification_center(self):
        return get_notification_center(self.account)

    def get_user_config(self):
        return get_user_config(self.account)

    def get_media_controller(self):
        return get_media_controller()

    def get_last_fragment(self):
        return get_last_fragment()

    # -- requests / queues --

    def send_request(self, request, fn) -> int:
        return send_request(request, fn, account=self.account)

    def run_on_queue(self, fn, queue_name: str = PLUGINS_QUEUE, delay: int = 0, *,
                     queue: str = None, delay_ms: int = None):
        return run_on_queue(fn, queue_name, delay, queue=queue, delay_ms=delay_ms)

    # -- sending --

    def send_text(self, peer=None, text=None, replyToMsg=None, parse_mode=None,
                  *, peer_id=None, **kwargs):
        kwargs.pop("account", None)
        return send_text(peer, text, replyToMsg, parse_mode, account=self.account,
                         peer_id=peer_id, **kwargs)

    def send_message(self, params: dict, parse_mode=None):
        return send_message(params, parse_mode=parse_mode, account=self.account)

    def send_photo(self, peer=None, file_path=None, caption="", high_quality=False,
                   parse_mode=None, replyToMsg=None, *, peer_id=None, path=None, **kwargs):
        kwargs.pop("account", None)
        return send_photo(peer, file_path, caption, high_quality, parse_mode, replyToMsg,
                          account=self.account, peer_id=peer_id, path=path, **kwargs)

    def send_video(self, peer=None, file_path=None, caption="", parse_mode=None,
                   replyToMsg=None, *, peer_id=None, path=None, **kwargs):
        kwargs.pop("account", None)
        return send_video(peer, file_path, caption, parse_mode, replyToMsg,
                          account=self.account, peer_id=peer_id, path=path, **kwargs)

    def send_document(self, peer=None, file_path=None, caption="", parse_mode=None,
                      replyToMsg=None, replyToTopMsg=None, *, peer_id=None, path=None,
                      **kwargs):
        kwargs.pop("account", None)
        return send_document(peer, file_path, caption, parse_mode, replyToMsg,
                             account=self.account, replyToTopMsg=replyToTopMsg,
                             peer_id=peer_id, path=path, **kwargs)

    def send_audio(self, peer=None, file_path=None, caption="", parse_mode=None,
                   replyToMsg=None, *, peer_id=None, path=None, **kwargs):
        kwargs.pop("account", None)
        return send_audio(peer, file_path, caption, parse_mode, replyToMsg,
                          account=self.account, peer_id=peer_id, path=path, **kwargs)

    def edit_message(self, message_obj, text=None, file_path=None,
                     with_spoiler=False, parse_mode=None, *, path=None, **kwargs):
        kwargs.pop("account", None)
        return edit_message(message_obj, text, file_path, with_spoiler, parse_mode,
                            account=self.account, path=path, **kwargs)


# Re-exports: some plugins reach for these through client_utils rather than
# android_utils, and an ImportError at module level kills the whole plugin.
from android_utils import log, run_on_ui_thread  # noqa: E402,F401


_internal_modules = {}


def _internal(name):
    module = _internal_modules.get(name)
    if module is None:
        import importlib
        module = importlib.import_module("extera_utils." + name)
        _internal_modules[name] = module
    return module


# Alias used by some plugins for the same "topmost visible fragment" lookup.
get_current_fragment = get_last_fragment


def get_client(account=None) -> AccountClient:
    """AccountClient pinned to *account*.

    Without *account* the client is pinned at call time to the current hook
    account, or to the UI-selected one outside hook callbacks.
    """
    return AccountClient(_resolve_scoped_account(account))


# NotificationCenter

def _notification_delegate_base():
    try:
        from java import dynamic_proxy
        return dynamic_proxy(_jclass(
            "org.telegram.messenger.NotificationCenter$NotificationCenterDelegate"))
    except Exception:
        return object


class NotificationCenterDelegate(_notification_delegate_base()):
    """Python base for NotificationCenter.NotificationCenterDelegate.

    The instance itself is the Java delegate: pass it straight to
    addObserver/removeObserver, like on exteraGram. Override
    didReceivedNotification(id, account, args) in a subclass or assign it on
    the instance. `.java` is kept for plugins written against the old proxy.

    NOTE: the hook-account scope does NOT propagate into
    didReceivedNotification — bind explicitly with get_client(account)
    (PLUGINS-API.md §4.1).
    """

    def didReceivedNotification(self, id, account, args):
        """Override in a subclass. `args` is a Java Object[] array."""

    @property
    def java(self):
        return self

    def start_observing(self, notification_id: int, account=None):
        """addObserver(self) on the account's NotificationCenter."""
        resolved = _resolve_account(account, "get_notification_center")
        nid = int(notification_id)
        get_notification_center(resolved).addObserver(self.java, nid)
        _track_observer(self, resolved, nid)
        return self

    def stop_observing(self, notification_id: int, account=None):
        """removeObserver(self) on the account's NotificationCenter."""
        resolved = _resolve_account(account, "get_notification_center")
        nid = int(notification_id)
        _untrack_observer(self, resolved, nid)
        get_notification_center(resolved).removeObserver(self.java, nid)
        return self


_observer_lock = threading.RLock()


def _observer_handles(delegate):
    handles = delegate.__dict__.get("_exteraless_observers")
    if handles is None:
        handles = delegate.__dict__.setdefault("_exteraless_observers", {})
    return handles


def _remove_observer_on_main(delegate, account, notification_id):
    def remove():
        get_notification_center(account).removeObserver(delegate.java, notification_id)

    try:
        looper = _jclass("android.os.Looper")
        on_main = looper.myLooper() == looper.getMainLooper()
    except Exception:
        on_main = True
    if on_main:
        remove()
        return
    from android_utils import run_on_ui_thread
    run_on_ui_thread(remove)


def _track_observer(delegate, account, notification_id):
    try:
        lifecycle = _internal("lifecycle")
        handler = getattr(delegate, "didReceivedNotification", None)
        scope = lifecycle.capture_scope(handler)
    except Exception:
        return
    if scope is None:
        return
    key = (account, notification_id)
    with _observer_lock:
        handles = _observer_handles(delegate)
        if key in handles:
            return
        handles[key] = None

    def cleanup():
        with _observer_lock:
            _observer_handles(delegate).pop(key, None)
        _remove_observer_on_main(delegate, account, notification_id)

    handle = scope.register_cleanup(cleanup)
    with _observer_lock:
        handles = _observer_handles(delegate)
        if key in handles and handles[key] is None:
            handles[key] = handle


def _untrack_observer(delegate, account, notification_id):
    with _observer_lock:
        handle = _observer_handles(delegate).pop((account, notification_id), None)
    if handle is not None:
        try:
            handle()
        except Exception:
            pass
