"""AlertDialog builder wrapper — part of the exteraless plugin SDK.

Wraps org.telegram.ui.ActionBar.AlertDialog.Builder. All UI operations are
executed on the Android UI thread; mutating builder calls can be chained.
Button/item listeners receive (builder, which); dismiss/cancel listeners
receive (builder); the back button listener receives (builder, which) or
(builder), depending on how many arguments it takes.
"""

import os
import sys
import threading

# Make sibling top-level modules importable regardless of interpreter setup.
_SRC_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
if _SRC_DIR not in sys.path:
    sys.path.insert(0, _SRC_DIR)

from android_utils import safe_call


def _owned(listener):
    try:
        from extera_utils import lifecycle
        return lifecycle.owned(listener)
    except Exception:
        return listener


def _jclass(name: str):
    from java import jclass
    return jclass(name)


def _is_ui_thread() -> bool:
    try:
        Looper = _jclass("android.os.Looper")
        Thread = _jclass("java.lang.Thread")
        return Looper.getMainLooper().getThread() == Thread.currentThread()
    except Exception:
        return False


def _run_sync(fn):
    """Run fn on the UI thread and wait for its result."""
    if _is_ui_thread():
        return fn()
    from android_utils import R

    done = threading.Event()
    box = {}

    def _wrap():
        try:
            box["result"] = fn()
        except Exception as e:  # propagated to the waiting thread
            box["error"] = e
        finally:
            done.set()

    try:
        from app.exteraless.plugins import PluginServices
        PluginServices.runOnUiThread(_wrap, 0)
    except Exception:
        _jclass("org.telegram.messenger.AndroidUtilities").runOnUIThread(R(_wrap))
    if not done.wait(10.0):
        raise TimeoutError("UI thread did not respond within 10 seconds")
    if "error" in box:
        raise box["error"]
    return box.get("result")


def _post(fn):
    """Run fn on the UI thread without waiting."""
    if _is_ui_thread():
        fn()
    else:
        from android_utils import run_on_ui_thread
        run_on_ui_thread(fn)


def _positional_arity(fn):
    import inspect
    try:
        parameters = inspect.signature(fn).parameters.values()
    except (TypeError, ValueError):
        return None
    count = 0
    for parameter in parameters:
        if parameter.kind == parameter.VAR_POSITIONAL:
            return None
        if parameter.kind in (parameter.POSITIONAL_ONLY, parameter.POSITIONAL_OR_KEYWORD):
            count += 1
    return count


class _Weak:
    __slots__ = ("ref",)

    def __init__(self, obj):
        self.ref = _jclass("java.lang.ref.WeakReference")(obj)

    def get(self):
        return self.ref.get()


def _int_map(mapping):
    from java import jint
    Integer = _jclass("java.lang.Integer")
    java_map = _jclass("java.util.HashMap")()
    for key, value in mapping.items():
        java_map.put(str(key), Integer.valueOf(jint(int(value), truncate=True)))
    return java_map


_RELEASED_MESSAGE = ("AlertDialogBuilder: this dialog was dismissed and released, so it can't be "
                     "shown again. Create a new AlertDialogBuilder instead.")


def _default_context():
    try:
        fragment = _jclass("org.telegram.ui.LaunchActivity").getLastFragment()
        if fragment is not None:
            context = fragment.getContext()
            if context is not None:
                return context
    except Exception:
        pass
    return _jclass("org.telegram.messenger.ApplicationLoader").applicationContext


class AlertDialogBuilder:
    """Fluent wrapper around AlertDialog.Builder (see the plugin docs)."""

    # Mirrors org.telegram.ui.ActionBar.AlertDialog constants.
    ALERT_TYPE_MESSAGE = 0
    ALERT_TYPE_LOADING = 2
    ALERT_TYPE_SPINNER = 3

    # android.content.DialogInterface button ids.
    BUTTON_POSITIVE = -1
    BUTTON_NEGATIVE = -2
    BUTTON_NEUTRAL = -3

    def __init__(self, context=None, alert_type=ALERT_TYPE_MESSAGE,
                 resources_provider=None, *, progress_style=None):
        if progress_style is not None:
            if alert_type != self.ALERT_TYPE_MESSAGE and alert_type != progress_style:
                raise TypeError("Conflicting alert_type and progress_style")
            alert_type = progress_style
        if context is None:
            context = _default_context()
        self._alert_type = alert_type
        self._context = context
        self._builder_ref = None
        self._dialog_ref = None
        self._red_buttons = []
        self._dialog = None
        self._cancelable = None
        self._canceled_on_touch_outside = None
        self._proxies = []  # keep dynamic proxies alive for the dialog lifetime

        Builder = _jclass("org.telegram.ui.ActionBar.AlertDialog$Builder")
        if int(alert_type) == self.ALERT_TYPE_MESSAGE:
            if resources_provider is None:
                self._builder = _run_sync(lambda: Builder(context))
            else:
                self._builder = _run_sync(lambda: Builder(context, resources_provider))
        elif resources_provider is None:
            self._builder = _run_sync(lambda: Builder(context, int(alert_type)))
        else:
            self._builder = _run_sync(
                lambda: Builder(context, int(alert_type), resources_provider))
        if self._builder is not None:
            self._install_pre_dismiss_listener()

    @staticmethod
    def _deref(value):
        return value.get() if isinstance(value, _Weak) else value

    @property
    def _builder(self):
        return self._deref(self._builder_ref)

    @_builder.setter
    def _builder(self, value):
        self._builder_ref = value

    @property
    def _dialog(self):
        return self._deref(self._dialog_ref)

    @_dialog.setter
    def _dialog(self, value):
        self._dialog_ref = value

    @property
    def _java_builder(self):
        return self._builder

    @property
    def _alert_dialog(self):
        return self._dialog

    def _install_pre_dismiss_listener(self):
        try:
            from java import dynamic_proxy
            OnDismissListener = _jclass("android.content.DialogInterface$OnDismissListener")
            builder_self = self

            class _PreDismiss(dynamic_proxy(OnDismissListener)):
                def onDismiss(self, dialog):
                    safe_call(builder_self._release_java_objects)

            proxy = _PreDismiss()
            self._builder.setOnPreDismissListener(proxy)
        except Exception:
            pass

    def _release_java_objects(self):
        """Hold the Java builder/dialog weakly once dismissed, breaking the
        Python <-> Java reference cycle through the listener proxies."""
        for name in ("_builder_ref", "_dialog_ref"):
            value = getattr(self, name)
            if value is not None and not isinstance(value, _Weak):
                try:
                    setattr(self, name, _Weak(value))
                except Exception:
                    pass
        self._proxies = []

    # ---- content ----

    def set_title(self, title=None, *, text=None):
        if title is None:
            title = text
        _post(lambda: self._builder.setTitle(None if title is None else str(title)))
        return self

    def set_message(self, message=None, *, text=None):
        if message is None:
            message = text
        _post(lambda: self._builder.setMessage(None if message is None else str(message)))
        return self

    def set_view(self, view, height=-2):
        if height is None:
            _post(lambda: self._builder.setView(view))
        else:
            _post(lambda: self._builder.setView(view, int(height)))
        return self

    def set_items(self, items, listener=None, icons=None):
        """items: list of strings; listener(builder, which); icons: optional res ids."""
        proxy = None
        if listener is not None:
            from java import dynamic_proxy

            listener = _owned(listener)
            OnClickListener = _jclass("android.content.DialogInterface$OnClickListener")
            builder_self = self

            class _Listener(dynamic_proxy(OnClickListener)):
                def onClick(self, dialog, which):
                    safe_call(listener, builder_self, which)

            proxy = _Listener()
            self._proxies.append(proxy)
        texts = [str(item) for item in items]

        def _apply():
            if icons is not None:
                self._builder.setItems(texts, [int(icon) for icon in icons], proxy)
            else:
                self._builder.setItems(texts, proxy)

        _post(_apply)
        return self

    # ---- buttons ----

    def _set_button(self, method_name, text, listener):
        from java import dynamic_proxy

        listener = _owned(listener)
        OnButtonClickListener = _jclass(
            "org.telegram.ui.ActionBar.AlertDialog$OnButtonClickListener")
        builder_self = self

        class _Listener(dynamic_proxy(OnButtonClickListener)):
            def onClick(self, dialog, which):
                safe_call(listener, builder_self, which)

        proxy = _Listener()
        self._proxies.append(proxy)
        _post(lambda: getattr(self._builder, method_name)(str(text), proxy))
        return self

    def set_positive_button(self, text, listener=None):
        return self._set_button("setPositiveButton", text, listener)

    def set_negative_button(self, text, listener=None):
        return self._set_button("setNegativeButton", text, listener)

    def set_neutral_button(self, text, listener=None):
        return self._set_button("setNeutralButton", text, listener)

    def make_button_red(self, button_type=None, *, which=None):
        """Show a dialog button (BUTTON_*) in red; applied on create()/show()."""
        if button_type is None:
            button_type = which
        if button_type is None:
            raise TypeError("make_button_red() missing required argument: 'button_type'")
        button_type = int(button_type)
        if button_type not in self._red_buttons:
            self._red_buttons.append(button_type)
        if self._dialog is not None:
            _post(self._apply_red_buttons)
        return self

    def _apply_red_buttons(self):
        dialog = self._dialog
        if dialog is None:
            return
        for button_type in self._red_buttons:
            try:
                try:
                    dialog.makeRed(int(button_type))
                    continue
                except AttributeError:
                    pass
                button = dialog.getButton(int(button_type))
                if button is None:
                    continue
                Theme = _jclass("org.telegram.ui.ActionBar.Theme")
                button.setTextColor(Theme.getColor(Theme.key_text_RedBold))
            except Exception as e:
                try:
                    from android_utils import log
                    log(f"make_button_red failed: {e}")
                except Exception:
                    pass

    # ---- behavior / appearance ----

    def set_cancelable(self, cancelable):
        self._cancelable = bool(cancelable)
        if self._dialog is not None:
            _post(lambda: self._dialog.setCancelable(self._cancelable))
        return self

    def set_canceled_on_touch_outside(self, cancel):
        self._canceled_on_touch_outside = bool(cancel)
        if self._dialog is not None:
            _post(lambda: self._dialog.setCanceledOnTouchOutside(self._canceled_on_touch_outside))
        return self

    def set_progress(self, progress):
        """Set progress (0-100) on a shown LOADING/SPINNER dialog."""
        if self._dialog is not None:
            _post(lambda: self._dialog.setProgress(int(progress)))
        return self

    def set_top_animation(self, res_id, size, auto_repeat=True, background_color=0,
                          layer_colors=None):
        """layer_colors: optional {lottie layer name: color} recolor map."""
        def _apply():
            from java import jint
            color = jint(int(background_color), truncate=True)
            if layer_colors:
                self._builder.setTopAnimation(int(res_id), int(size), bool(auto_repeat),
                                              color, _int_map(layer_colors))
            else:
                self._builder.setTopAnimation(int(res_id), int(size), bool(auto_repeat), color)
        _post(_apply)
        return self

    def set_top_animation_is_new(self, is_new):
        _post(lambda: self._builder.setTopAnimationIsNew(bool(is_new)))
        return self

    def set_top_image(self, res_id, background_color):
        def _apply():
            from java import jint
            self._builder.setTopImage(int(res_id), jint(int(background_color), truncate=True))
        _post(_apply)
        return self

    def set_top_drawable(self, drawable, background_color):
        def _apply():
            from java import jint
            self._builder.setTopImage(drawable, jint(int(background_color), truncate=True))
        _post(_apply)
        return self

    def set_dialog_button_color_key(self, theme_key):
        _post(lambda: self._builder.setDialogButtonColorKey(int(theme_key)))
        return self

    def set_message_text_view_clickable(self, clickable):
        _post(lambda: self._builder.setMessageTextViewClickable(bool(clickable)))
        return self

    def set_blurred_background(self, blur, blur_behind_if_possible=True):
        def _apply():
            self._builder.setBlurredBackground(bool(blur))
            dialog = self._dialog
            if dialog is not None and blur:
                dialog.setBlurParams(0.8, bool(blur_behind_if_possible), bool(blur))
        _post(_apply)
        return self

    def get_context(self):
        return self._context

    def set_dim_enabled(self, enabled):
        _post(lambda: self._builder.setDimEnabled(bool(enabled)))
        return self

    def set_on_dismiss_listener(self, listener):
        from java import dynamic_proxy

        listener = _owned(listener)
        OnDismissListener = _jclass("android.content.DialogInterface$OnDismissListener")
        builder_self = self

        class _Listener(dynamic_proxy(OnDismissListener)):
            def onDismiss(self, dialog):
                safe_call(listener, builder_self)

        proxy = _Listener()
        self._proxies.append(proxy)
        _post(lambda: self._builder.setOnDismissListener(proxy))
        return self

    def set_on_cancel_listener(self, listener):
        from java import dynamic_proxy

        listener = _owned(listener)
        OnCancelListener = _jclass("android.content.DialogInterface$OnCancelListener")
        builder_self = self

        class _Listener(dynamic_proxy(OnCancelListener)):
            def onCancel(self, dialog):
                safe_call(listener, builder_self)

        proxy = _Listener()
        self._proxies.append(proxy)
        _post(lambda: self._builder.setOnCancelListener(proxy))
        return self

    def set_on_back_button_listener(self, listener=None):
        """listener(builder, which), or listener(builder) if it takes one argument."""
        if listener is None:
            _post(lambda: self._builder.setOnBackButtonListener(None))
            return self
        from java import dynamic_proxy

        OnButtonClickListener = _jclass(
            "org.telegram.ui.ActionBar.AlertDialog$OnButtonClickListener")
        builder_self = self
        arity = _positional_arity(listener)
        pass_which = arity is None or arity >= 2
        listener = _owned(listener)

        class _Listener(dynamic_proxy(OnButtonClickListener)):
            def onClick(self, dialog, which):
                if pass_which:
                    safe_call(listener, builder_self, which)
                else:
                    safe_call(listener, builder_self)

        proxy = _Listener()
        self._proxies.append(proxy)
        _post(lambda: self._builder.setOnBackButtonListener(proxy))
        return self

    # ---- lifecycle ----

    def create(self):
        """Create the dialog (without showing it); returns self."""
        def _do():
            if self._dialog is None:
                builder = self._builder
                if builder is None:
                    from android_utils import log
                    log(_RELEASED_MESSAGE)
                    return
                self._dialog = builder.create()
                self._apply_cancel_flags()
                self._apply_red_buttons()
        _run_sync(_do)
        return self

    def show(self):
        """Create (if needed) and show the dialog; returns self."""
        def _do():
            dialog = self._dialog
            if dialog is None:
                builder = self._builder
                if builder is None:
                    from android_utils import log
                    log(_RELEASED_MESSAGE)
                    return
                self._dialog = builder.show()
                self._apply_cancel_flags()
                self._apply_red_buttons()
            elif not dialog.isShowing():
                dialog.show()
                self._apply_red_buttons()
        _run_sync(_do)
        return self

    def _apply_cancel_flags(self):
        if self._cancelable is not None:
            self._dialog.setCancelable(self._cancelable)
        if self._canceled_on_touch_outside is not None:
            self._dialog.setCanceledOnTouchOutside(self._canceled_on_touch_outside)

    def dismiss(self):
        dialog = self._dialog
        if dialog is not None:
            _post(dialog.dismiss)
        return self

    def get_dialog(self):
        """The underlying AlertDialog, or None before create()/show()."""
        return self._dialog

    def get_button(self, button_type=None, *, which=None):
        """The dialog's button View for a BUTTON_* id, or None."""
        if button_type is None:
            button_type = which
        dialog = self._dialog
        if dialog is None or button_type is None:
            return None
        try:
            return dialog.getButton(int(button_type))
        except Exception:
            return None
