"""Bulletin (in-app notification) helpers — part of the exteraless plugin SDK.

Everything is posted onto the UI thread automatically. If BulletinFactory
cannot serve a request, the helper degrades to an Android Toast.
"""

import os
import sys

# Make sibling top-level modules importable regardless of interpreter setup.
_SRC_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
if _SRC_DIR not in sys.path:
    sys.path.insert(0, _SRC_DIR)

DURATION_SHORT = 1500
DURATION_LONG = 2750
DURATION_PROLONG = 5000


def _jclass(name: str):
    from java import jclass
    return jclass(name)


def _raw_icon(name: str):
    """org.telegram.messenger.R.raw.<name> (Lottie res id), 0 when missing."""
    try:
        return getattr(_jclass("org.telegram.messenger.R$raw"), name)
    except Exception:
        return 0


def _factory(fragment=None):
    """BulletinFactory for *fragment*, the last visible fragment, or global()."""
    return BulletinHelper._get_factory_and_provider(fragment)[0]


def _last_fragment():
    LaunchActivity = _jclass("org.telegram.ui.LaunchActivity")
    for getter in ("getSafeLastFragment", "getLastFragment"):
        try:
            fragment = getattr(LaunchActivity, getter)()
        except Exception:
            continue
        if fragment is not None:
            return fragment
    return None


def _resource_provider(fragment):
    try:
        return fragment.getResourceProvider()
    except Exception:
        return None


def _dialog_container(fragment):
    """Container of the bottom sheet shown over *fragment*, if any."""
    try:
        dialog = fragment.visibleDialog
    except Exception:
        return None
    if dialog is None:
        return None
    for name in ("org.telegram.ui.Components.Bulletin$BottomSheet",
                 "org.telegram.ui.ActionBar.BottomSheet"):
        try:
            if isinstance(dialog, _jclass(name)):
                return dialog.container
        except Exception:
            continue
    return None


def _is_fragment(value) -> bool:
    if value is None or isinstance(value, (str, bool, int, float)):
        return False
    try:
        return isinstance(value, _jclass("org.telegram.ui.ActionBar.BaseFragment"))
    except Exception:
        return hasattr(value, "getParentActivity") and hasattr(value, "getResourceProvider")


def _locale_string(key: str, fallback: str) -> str:
    try:
        LocaleController = _jclass("org.telegram.messenger.LocaleController")
    except Exception:
        return fallback
    try:
        res_id = getattr(_jclass("org.telegram.messenger.R$string"), key)
        text = LocaleController.getString(key, res_id)
    except Exception:
        try:
            text = LocaleController.getString(key)
        except Exception:
            text = None
    return str(text) if text else fallback


def _file_type(name: str, amount: int):
    FileType = _jclass("org.telegram.ui.Components.BulletinFactory$FileType")
    try:
        file_type_enum = getattr(FileType, name)
    except AttributeError:
        file_type_enum = None
    if file_type_enum is None:
        return FileType.UNKNOWNS if amount > 1 else FileType.UNKNOWN
    if amount > 1:
        plural = getattr(FileType, str(file_type_enum.name()) + "S", None)
        if plural is not None:
            file_type_enum = plural
    return file_type_enum


def _toast(text):
    """Last-resort fallback when BulletinFactory is unavailable."""
    try:
        Toast = _jclass("android.widget.Toast")
        context = _jclass("org.telegram.messenger.ApplicationLoader").applicationContext
        Toast.makeText(context, str(text), Toast.LENGTH_SHORT).show()
    except Exception:
        pass


def _runnable(fn):
    try:
        from app.exteraless.plugins import PluginServices
        return PluginServices.runnable(fn)
    except Exception:
        from android_utils import R
        return R(fn)


def _owned(fn):
    try:
        from extera_utils import lifecycle
        return lifecycle.owned(fn)
    except Exception:
        return fn


def _safe(fn):
    """Wrap a user callback so exceptions never escape into Java."""
    fn = _owned(fn)

    def _wrapped(*args):
        try:
            return fn(*args)
        except Exception as e:
            try:
                from android_utils import log
                log(f"bulletin callback failed: {type(e).__name__}: {e}")
            except Exception:
                pass
    return _wrapped


def _show(make_bulletin, fallback_text):
    """Post bulletin creation+show onto the UI thread; Toast on failure."""
    from android_utils import run_on_ui_thread

    def _do():
        try:
            bulletin = make_bulletin()
            if bulletin is not None:
                bulletin.show()
                return
        except Exception:
            pass
        _toast(fallback_text)

    try:
        run_on_ui_thread(_do)
    except Exception:
        _toast(fallback_text)


class BulletinHelper:
    """Static bulletin helpers; all calls are marshalled to the UI thread."""

    DURATION_SHORT = DURATION_SHORT
    DURATION_LONG = DURATION_LONG
    DURATION_PROLONG = DURATION_PROLONG

    @classmethod
    def _get_factory_and_provider(cls, fragment=None):
        """(BulletinFactory, Theme.ResourcesProvider | None) for *fragment*.

        Without *fragment* the last visible fragment is used; when a bottom
        sheet is shown over it the bulletin goes into the sheet's container.
        """
        BulletinFactory = _jclass("org.telegram.ui.Components.BulletinFactory")
        if fragment is not None:
            try:
                return BulletinFactory.of(fragment), _resource_provider(fragment)
            except Exception:
                pass
        safe_fragment = _last_fragment()
        if safe_fragment is not None:
            provider = _resource_provider(safe_fragment)
            container = _dialog_container(safe_fragment)
            if container is not None:
                try:
                    return BulletinFactory.of(container, provider), provider
                except Exception:
                    pass
            try:
                return BulletinFactory.of(safe_fragment), provider
            except Exception:
                pass
        return getattr(BulletinFactory, "global")(), None

    @staticmethod
    def show_info(message, fragment=None):
        _show(lambda: _factory(fragment).createSimpleBulletin(
            _raw_icon("info"), str(message)), message)

    @staticmethod
    def show_error(message, fragment=None):
        _show(lambda: _factory(fragment).createErrorBulletin(str(message)), message)

    @staticmethod
    def show_success(message, fragment=None):
        _show(lambda: _factory(fragment).createSuccessBulletin(str(message)), message)

    @staticmethod
    def show_simple(text, icon_res_id, fragment=None, duration=None):
        def make():
            bulletin = _factory(fragment).createSimpleBulletin(
                int(icon_res_id), str(text))
            if duration is not None:
                bulletin = bulletin.setDuration(int(duration))
            return bulletin
        _show(make, text)

    @staticmethod
    def show_two_line(title, subtitle, icon_res_id, fragment=None, duration=None):
        def make():
            bulletin = _factory(fragment).createSimpleBulletin(
                int(icon_res_id), str(title), str(subtitle))
            if duration is not None:
                bulletin = bulletin.setDuration(int(duration))
            return bulletin
        _show(make, title)

    @staticmethod
    def show_with_button(text, icon_res_id, button_text, on_click,
                         fragment=None, duration=DURATION_PROLONG):
        def make():
            from android_utils import R
            runnable = _runnable(_safe(on_click)) if on_click is not None else _runnable(lambda: None)
            return _factory(fragment).createSimpleBulletin(
                int(icon_res_id), str(text), str(button_text), int(duration), runnable)
        _show(make, text)

    @staticmethod
    def show_undo(text, on_undo, on_action=None, subtitle=None, fragment=None):
        def make():
            from android_utils import R
            undo_runnable = _runnable(_safe(on_undo)) if on_undo is not None else _runnable(lambda: None)
            action_runnable = _runnable(_safe(on_action)) if on_action is not None else _runnable(lambda: None)
            factory = _factory(fragment)
            if subtitle is not None:
                return factory.createUndoBulletin(
                    str(text), str(subtitle), undo_runnable, action_runnable)
            return factory.createUndoBulletin(str(text), undo_runnable, action_runnable)
        _show(make, text)

    @classmethod
    def show_copied_to_clipboard(cls, message=None, fragment=None):
        """Shows a "Copied to clipboard" bulletin (*message* overrides the text)."""
        if fragment is None and _is_fragment(message):
            fragment, message = message, None
        text = str(message) if message is not None \
            else _locale_string("TextCopied", "Text copied to clipboard")

        def make():
            factory, provider = cls._get_factory_and_provider(fragment)
            return factory.createCopyBulletin(text, provider)
        _show(make, text)

    @classmethod
    def show_link_copied(cls, is_private_link_info=False, fragment=None):
        """Shows a "Link copied" bulletin."""
        if fragment is None and _is_fragment(is_private_link_info):
            fragment, is_private_link_info = is_private_link_info, False

        def make():
            factory, _ = cls._get_factory_and_provider(fragment)
            return factory.createCopyLinkBulletin(bool(is_private_link_info))
        _show(make, _locale_string("LinkCopied", "Link copied to clipboard"))

    @classmethod
    def show_file_saved_to_gallery(cls, is_video=False, amount=1, fragment=None):
        """Shows "Photo/Video saved to gallery" or its plural version."""
        if fragment is None and _is_fragment(is_video):
            fragment, is_video = is_video, False
        amount = int(amount or 1)
        name = "VIDEO" if is_video else "PHOTO"

        def make():
            factory, provider = cls._get_factory_and_provider(fragment)
            return factory.createDownloadBulletin(_file_type(name, amount), amount, provider)
        if is_video:
            fallback = _locale_string("VideoSavedHint", "Video saved to gallery")
        else:
            fallback = _locale_string("PhotoSavedHint", "Photo saved to gallery")
        _show(make, fallback)

    @classmethod
    def show_file_saved_to_downloads(cls, file_type_enum_name="UNKNOWN", amount=1,
                                     fragment=None, *, file_type=None):
        """Shows "File saved to downloads" or similar.

        *file_type_enum_name* is a BulletinFactory.FileType enum name (e.g.
        "UNKNOWN", "PHOTO_TO_DOWNLOADS"); the plural variant is picked when
        *amount* > 1. ``file_type=`` is accepted as an alias.
        """
        if file_type is not None:
            file_type_enum_name = file_type
        if fragment is None and _is_fragment(file_type_enum_name):
            fragment, file_type_enum_name = file_type_enum_name, "UNKNOWN"
        if file_type_enum_name is not None and not isinstance(file_type_enum_name, str):
            try:
                file_type_enum_name = file_type_enum_name.name()
            except Exception:
                pass
        name = str(file_type_enum_name or "UNKNOWN").upper()
        amount = int(amount or 1)

        def make():
            factory, provider = cls._get_factory_and_provider(fragment)
            return factory.createDownloadBulletin(_file_type(name, amount), amount, provider)
        fallback = _locale_string("FileSavedHintLinked", "File saved to downloads.").replace("**", "")
        _show(make, fallback)
