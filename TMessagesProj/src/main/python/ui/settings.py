"""Settings screen item declarations for plugins — part of the exteraless plugin SDK.

Pure Python dataclasses; serialization into the JSON schema consumed by the
Java renderer lives in extera_utils.plugin_loader.
"""

from typing import Any, Callable, List, Optional

from dataclasses import dataclass, field
import math


@dataclass
class Header:
    text: str
    type: str = field(default="header", init=False)


@dataclass
class Divider:
    text: Optional[str] = None
    type: str = field(default="divider", init=False)


@dataclass
class Switch:
    key: str
    text: str
    default: bool
    subtext: Optional[str] = None
    icon: Optional[str] = None
    on_change: Optional[Callable] = None
    type: str = field(default="switch", init=False)
    on_long_click: Optional[Callable] = None
    link_alias: Optional[str] = None


@dataclass
class Selector:
    key: str
    text: str
    default: int
    items: List[str]
    icon: Optional[str] = None
    on_change: Optional[Callable] = None
    type: str = field(default="selector", init=False)
    on_long_click: Optional[Callable] = None
    link_alias: Optional[str] = None
    subtext: Optional[str] = None


@dataclass
class Input:
    key: str
    text: str
    default: Optional[str] = ""
    subtext: Optional[str] = None
    icon: Optional[str] = None
    on_change: Optional[Callable] = None
    type: str = field(default="input", init=False)
    on_long_click: Optional[Callable] = None
    link_alias: Optional[str] = None


@dataclass
class Text:
    text: str
    subtext: Optional[str] = None
    icon: Optional[str] = None
    accent: bool = False
    red: bool = False
    on_click: Optional[Callable] = None
    on_long_click: Optional[Callable] = None
    create_sub_fragment: Optional[Callable[[], list]] = None
    link_alias: Optional[str] = None
    type: str = field(default="text", init=False)


@dataclass
class EditText:
    key: str
    hint: str
    default: str = ""
    multiline: bool = False
    max_length: Optional[int] = 256
    mask: Optional[str] = None
    on_change: Optional[Callable] = None
    type: str = field(default="edit_text", init=False)


@dataclass
class Custom:
    item: Optional[Any] = None
    view: Optional[Any] = None
    factory: Optional[Any] = None
    factory_args: Optional[tuple] = None
    on_click: Optional[Callable] = None
    on_long_click: Optional[Callable] = None
    create_sub_fragment: Optional[Callable[[], list]] = None
    link_alias: Optional[str] = None
    type: str = field(default="custom", init=False)


class _FactoryPeer:
    __slots__ = ("java",)

    def __init__(self, factory):
        self.java = factory


def _selected_account():
    try:
        from java import jclass
        return int(jclass("org.telegram.messenger.UserConfig").selectedAccount)
    except Exception:
        return 0


class _FactoryItem:
    """UItem stand-in handed to ``bind_view``: ``.object`` carries the
    factory arguments, like ``UItem.object`` on exteraGram."""

    def __init__(self, factory, args):
        self.object = args
        self.factory = factory
        self.viewType = 0
        self.id = 0

    @property
    def on_click(self):
        return self.factory.on_click

    @property
    def on_long_click(self):
        return self.factory.on_long_click

    @property
    def attached_view(self):
        return self.factory.attached_view

    @property
    def equals(self):
        return self.factory.equals

    @property
    def content_equals(self):
        return self.factory.content_equals

    def __repr__(self):
        return f"_FactoryItem(object={self.object!r})"


def _call_with_prefix(fn, args):
    import inspect
    try:
        signature = inspect.signature(fn)
    except (TypeError, ValueError):
        return fn(*args)
    for count in range(len(args), -1, -1):
        try:
            signature.bind(*args[:count])
        except TypeError:
            continue
        return fn(*args[:count])
    return fn(*args)


class SimpleSettingFactory:
    """Declarative factory for Custom settings items.

    ``create_view(context)`` and ``bind_view(view, item, divider)`` are called
    by the settings renderer when the row is drawn. ``java``/``instance`` give
    the shared Java peer (app.exteraless.plugins.models.PluginItemFactory),
    which delegates back to this object instead of generating a subclass.
    """

    def __init__(self, create_view=None, bind_view=None, is_clickable: bool = False,
                 is_shadow: bool = False, create_item=None, on_click=None,
                 on_long_click=None, attached_view=None, equals=None,
                 content_equals=None):
        self.create_view = create_view
        self.bind_view = bind_view
        self.is_clickable = is_clickable
        self.is_shadow = is_shadow
        self.create_item = create_item
        self.on_click = on_click
        self.on_long_click = on_long_click
        self.attached_view = attached_view
        self.equals = equals
        self.content_equals = content_equals

    def make_item(self, plugin=None, setting=None, args=None):
        """The item passed to ``bind_view``: ``create_item(plugin, setting,
        args)`` when given, else a UItem-like wrapper holding *args*."""
        if callable(self.create_item):
            return _call_with_prefix(self.create_item, (plugin, setting, args))
        if args is None:
            return None
        return _FactoryItem(self, args)

    def build_view(self, context, divider=False, *, plugin=None, setting=None,
                   args=None, adapter=None, list_view=None):
        if not callable(self.create_view):
            return None
        if args is None and setting is not None:
            args = getattr(setting, "factory_args", None)
        view = _call_with_prefix(self.create_view,
                                 (context, list_view, _selected_account(), 0, None))
        if view is None:
            return None
        if callable(self.bind_view):
            item = self.make_item(plugin, setting, args)
            _call_with_prefix(self.bind_view, (view, item, divider, adapter, list_view))
        return view

    def release(self):
        """Detach the callbacks; the shared Java peer needs no cleanup."""
        self.create_view = None
        self.bind_view = None
        self.create_item = None
        self.on_click = None
        self.on_long_click = None
        self.attached_view = None
        self.equals = None
        self.content_equals = None

    @classmethod
    def getInstance(cls):
        from java import jclass
        return jclass("app.exteraless.plugins.models.PluginItemFactory").getInstance()

    @property
    def instance(self):
        """The bridged Java peer of this factory."""
        return _FactoryPeer(self)

    @property
    def java(self):
        from java import jclass
        return jclass("app.exteraless.plugins.models.PluginItemFactory").getInstance()

    def to_item(self, *factory_args):
        from java import jclass
        return jclass("app.exteraless.plugins.models.PluginItemFactory").create(
            self, factory_args or None)

    def __call__(self, *args, create_sub_fragment=None,
                 link_alias: Optional[str] = None) -> Custom:
        """Factory(link_alias="x") or Factory(*args) -> Custom(...)."""
        return Custom(factory=self,
                      factory_args=args or None,
                      create_sub_fragment=create_sub_fragment,
                      link_alias=link_alias)


PluginItemFactory = SimpleSettingFactory


@dataclass
class Slider:
    key: str
    text: str
    default: float = 0
    min: float = 0
    max: float = 100
    step: float = 1
    subtext: Optional[str] = None
    icon: Optional[str] = None
    on_change: Optional[Callable] = None
    on_long_click: Optional[Callable] = None
    link_alias: Optional[str] = None
    type: str = field(default="slider", init=False)

    def __post_init__(self):
        if not all(math.isfinite(float(value)) for value in (self.default, self.min, self.max, self.step)):
            raise ValueError("Slider values must be finite")
        if self.max <= self.min or self.step <= 0 or math.ceil((self.max - self.min) / self.step) > 2147483647:
            raise ValueError("Invalid slider range or step")

    def normalize(self, value):
        try:
            value = float(value)
            if not math.isfinite(value):
                value = self.default
        except (TypeError, ValueError):
            value = self.default
        value = min(self.max, max(self.min, value))
        value = min(self.max, self.min + math.floor((value - self.min) / self.step + 0.5) * self.step)
        return int(value) if all(float(v).is_integer() for v in (self.min, self.max, self.step)) else value
