"""extera_utils.classes — class-proxy DSL for the exteraless plugin engine.

Generates REAL Java classes at runtime (subclass Java classes, override methods,
implement interfaces, declare fields) via the dexmaker-backed
app.exteraless.plugins.utils.ClassProxyFactory on the Java side.

Instantiation order (docs.PLUGINS-API.md §7):
    jpreconstructor -> Java ctor -> __init__ -> jconstructor -> on_post_init

jpreconstructor runs INSIDE the generated Java constructor (before super.<init>),
so it also fires when Java code instantiates the class directly. It receives the
constructor arguments and may return a replacement tuple/list (or None to keep).
"""

import builtins
import copy
import gc
import inspect
import json
import sys
import threading
import time
import traceback
import weakref


_internal_modules = {}


def _internal(name):
    module = _internal_modules.get(name)
    if module is None:
        import importlib
        module = importlib.import_module("extera_utils." + name)
        _internal_modules[name] = module
    return module


try:
    from app.exteraless.plugins import PluginServices
except Exception:  # host interpreter (no Chaquopy) — generation paths raise
    PluginServices = None

try:
    from java import jclass as _jclass
    JavaClass = type(_jclass("java.lang.Object"))
except Exception:
    _jclass = None

    class JavaClass(type):
        pass

try:
    from java import dynamic_proxy as _dynamic_proxy
    from org.telegram.messenger import Utilities as _Utilities
    _InterceptorBase = _dynamic_proxy(_Utilities.Callback3Return)
except Exception:
    _dynamic_proxy = None
    _InterceptorBase = object

_PEER_FIELD = "__extera_peer__"
_DISPATCH_ATTR = "__extera_dispatch__"
_SUPER_PREFIX = "SUPER_"
_CTOR_KEY_PREFIX = "init|"
_UNSET = object()

_CLASSES = {}
_CLASS_OWNERS = {}
_JAVA_NAMES = {}
_INFOS = []

_MODIFIER_FLAGS = {
    "public": 1, "private": 2, "protected": 4, "static": 8, "final": 16,
    "synchronized": 32, "volatile": 64, "transient": 128, "abstract": 1024,
}
_STATIC = _MODIFIER_FLAGS["static"]

_scan_lock = threading.Lock()
_SCAN_INTERVAL = 1.0
_last_scan = 0.0
_pending_state = threading.local()
_FACTORY = None
_WEAK_REFERENCE = None
_BUILD_HOOK_TYPE = None


def forget_plugin_classes(plugin_id):
    if plugin_id is None:
        return
    try:
        release_plugin(plugin_id)
    except Exception:
        pass
    for key, owner in list(_CLASS_OWNERS.items()):
        if owner == plugin_id:
            _CLASS_OWNERS.pop(key, None)
            cls = _CLASSES.pop(key, None)
            info = getattr(cls, "__extera_proxy_info__", None)
            if info is not None and info in _INFOS:
                _INFOS.remove(info)
    for name, key in list(_JAVA_NAMES.items()):
        if key not in _CLASSES:
            _JAVA_NAMES.pop(name, None)

_PRIMITIVE_DESCRIPTORS = {
    "void": "V", "boolean": "Z", "byte": "B", "char": "C", "short": "S",
    "int": "I", "long": "J", "float": "F", "double": "D",
}

_DESCRIPTOR_NAMES = {value: key for key, value in _PRIMITIVE_DESCRIPTORS.items()}

_OBJECT_ARRAY_FACTORY = None
_dispatch_state = threading.local()


def _java_class_name(obj):
    if isinstance(obj, str):
        return obj
    if isinstance(obj, type) and issubclass(obj, Base):
        info = _info_for(obj)
        key = _ensure_java_class(info)
        return str(PluginServices.getProxyClass(key).getName())
    get_name = getattr(obj, "getName", None)
    if callable(get_name):
        try:
            return str(get_name())
        except Exception:
            pass
    name = getattr(obj, "name", None)
    if isinstance(name, str) and name:
        return name
    text = str(obj)
    if "'" in text:
        candidate = text.split("'")[-2]
        if candidate:
            return candidate
    raise TypeError(f"cannot resolve a Java class name from {obj!r}; pass an fqcn string")


def _java_type_name(token):
    if isinstance(token, str):
        return token
    if token is bool:
        return "boolean"
    if token is int:
        return "int"
    if token is float:
        return "double"
    if token is str:
        return "java.lang.String"
    if token is None or token is type(None):
        return "void"
    return _java_class_name(token)


def _descriptor(type_name):
    if type_name in _PRIMITIVE_DESCRIPTORS:
        return _PRIMITIVE_DESCRIPTORS[type_name]
    if type_name.endswith("[]"):
        return "[" + _descriptor(type_name[:-2])
    if type_name.startswith("["):
        return type_name
    if type_name.startswith("L") and type_name.endswith(";"):
        return type_name
    return "L" + type_name.replace(".", "/") + ";"


def _method_sig(arg_types, return_type="void"):
    return "(" + "".join(_descriptor(t) for t in arg_types) + ")" + _descriptor(return_type)


def _as_list(value):
    if value is None:
        return None
    if isinstance(value, (list, tuple)):
        return list(value)
    return [value]


def _strip_ctor_key(sig):
    if isinstance(sig, str) and sig.startswith(_CTOR_KEY_PREFIX):
        return sig[len(_CTOR_KEY_PREFIX):]
    return sig or None


def _normalize_ctor_sig(sig):
    if sig is None:
        return None
    if isinstance(sig, str):
        sig = _strip_ctor_key(sig)
        if sig is None:
            return None
        if sig.startswith("("):
            return sig if sig.endswith(")V") else (sig + "V" if sig.endswith(")") else sig)
        return _method_sig([sig], "void")
    return _method_sig([_java_type_name(t) for t in _as_list(sig)], "void")


def _raw_name(py_key):
    name, _, desc = (py_key or "").partition("|")
    if not desc.startswith("(") or ")" not in desc:
        return name
    params = desc[1:desc.index(")")]
    out = [name]
    i = 0
    while i < len(params):
        j = i
        while params[j] == "[":
            j += 1
        if params[j] == "L":
            end = params.index(";", j)
            base = params[j + 1:end].replace("/", ".")
            nxt = end + 1
        else:
            base = _DESCRIPTOR_NAMES.get(params[j], params[j])
            nxt = j + 1
        if j > i:
            out.append(params[i:j] + ("L" + base + ";" if params[j] == "L" else params[j]))
        else:
            out.append(base)
        i = nxt
    return ":".join(out)


def _arity(fn, skip_self):
    try:
        params = list(inspect.signature(fn).parameters.values())
    except (TypeError, ValueError):
        return None
    if skip_self and params and params[0].name in ("self", "cls"):
        params = params[1:]
    count = 0
    for p in params:
        if p.kind == p.VAR_POSITIONAL:
            return None
        if p.kind in (p.POSITIONAL_ONLY, p.POSITIONAL_OR_KEYWORD):
            count += 1
    return count


def _infer_arg_types(fn):
    params = list(inspect.signature(fn).parameters.values())
    if params and params[0].name in ("self", "cls"):
        params = params[1:]
    out = []
    for p in params:
        if p.kind in (p.VAR_POSITIONAL, p.VAR_KEYWORD):
            raise TypeError(f"jmethod {fn.__name__}: *args/**kwargs need explicit arg_types")
        if p.annotation is inspect.Parameter.empty:
            raise TypeError(
                f"jmethod {fn.__name__}: parameter {p.name!r} needs a type annotation "
                f"(or pass arg_types explicitly)")
        out.append(_java_type_name(p.annotation))
    return out


def _infer_return_type(fn):
    ann = inspect.signature(fn).return_annotation
    if ann is inspect.Signature.empty:
        return "void"
    return _java_type_name(ann)


def _parse_modifiers(modifiers):
    if modifiers is None:
        return None
    if isinstance(modifiers, bool):
        raise TypeError("modifiers must be a string or an int")
    if isinstance(modifiers, int):
        return modifiers
    result = 0
    for token in str(modifiers).replace("|", " ").replace(",", " ").split():
        flag = _MODIFIER_FLAGS.get(token.lower())
        if flag is None:
            raise ValueError(f"Unknown modifier: {token}")
        result |= flag
    return result or _MODIFIER_FLAGS["public"]


def _copy_default(value):
    if value is _UNSET:
        return _UNSET
    if hasattr(value, "getClass"):
        return value
    if callable(value):
        return value()
    try:
        return copy.deepcopy(value)
    except Exception:
        return value


def _unwrap_callable_attr(attr):
    return attr.__func__ if isinstance(attr, (classmethod, staticmethod)) else attr


def _find_class_attr(cls, name):
    for current in cls.__mro__:
        if name in current.__dict__:
            return current.__dict__[name]
    return None


def _bind_attr(instance, attr):
    if not hasattr(attr, "__get__"):
        return attr
    if isinstance(instance, type):
        if isinstance(attr, classmethod):
            return attr.__get__(None, instance)
        return attr.__get__(instance, instance)
    return attr.__get__(instance, type(instance))


def _call_with_supported_args(fn, *args):
    try:
        signature = inspect.signature(_unwrap_callable_attr(fn))
    except (TypeError, ValueError):
        return fn(*args)
    parameters = list(signature.parameters.values())
    if any(p.kind == p.VAR_POSITIONAL for p in parameters):
        return fn(*args)
    positional = [p for p in parameters if p.kind in (p.POSITIONAL_ONLY, p.POSITIONAL_OR_KEYWORD)]
    return fn(*args[:len(positional)])


def _is_decorated_target(obj):
    return inspect.isfunction(obj) or isinstance(obj, (classmethod, staticmethod))


def _looks_like_type(token):
    if isinstance(token, str):
        text = token.strip()
        return text in _PRIMITIVE_DESCRIPTORS or not text.isidentifier()
    return token is not None and not isinstance(token, (list, tuple))


def _normalize_custom_name(name):
    if name is None:
        return None
    text = str(name).strip()
    if not text:
        return None
    return "".join(ch if ch.isalnum() or ch == "_" else "_" for ch in text)


class _JFieldMethod:

    def __init__(self, name, getter, modifiers=None):
        self.name = name
        self.getter = getter
        self.modifiers = modifiers


def jgetmethod(name=None, *, modifiers="public"):
    return _JFieldMethod(name, True, modifiers)


def jsetmethod(name=None, *, modifiers="public"):
    return _JFieldMethod(name, False, modifiers)


def _field_accessor_title(name):
    return "".join(part[:1].upper() + part[1:] for part in str(name).split("_") if part)


def _default_accessor_name(field_name, getter, type_name):
    title = _field_accessor_title(field_name)
    if getter:
        return ("is" if type_name in ("boolean", "java.lang.Boolean") else "get") + title
    return "set" + title


class JField:

    def __init__(self, field_type, *, default=_UNSET, modifiers=None, methods=None, static=False):
        self.type_name = _java_type_name(field_type)
        self.default = default
        self.modifiers = _parse_modifiers(modifiers)
        self.static = bool(static) or bool(self.modifiers is not None and self.modifiers & _STATIC)
        accessors = _as_list(methods) or []
        for accessor in accessors:
            if not isinstance(accessor, _JFieldMethod):
                raise TypeError("jfield methods must be created with jgetmethod(...) or jsetmethod(...)")
        self.accessors = accessors
        self.name = None

    def __set_name__(self, owner, name):
        if self.name is None:
            self.name = name

    def _storage(self):
        return "__jfield_value_" + str(self.name)

    def _java_class(self, objtype):
        info = getattr(objtype, "__extera_proxy_info__", None)
        if info is None or info.class_key is None or PluginServices is None:
            return None
        return PluginServices.getProxyClass(info.class_key)

    def json_initial(self):
        value = self.default
        if isinstance(value, (bool, int, float, str)):
            return value
        return _UNSET

    def __get__(self, obj, objtype=None):
        if obj is None:
            if not self.static:
                return self
            jclass = self._java_class(objtype)
            if jclass is None:
                value = _copy_default(self.default)
                return None if value is _UNSET else value
            return jclass.getField(self.name).get(None)
        java = _java_of(obj)
        if java is not None:
            try:
                return getattr(java, self.name)
            except AttributeError:
                pass
        storage = self._storage()
        if storage in obj.__dict__:
            return obj.__dict__[storage]
        value = _copy_default(self.default)
        if value is _UNSET:
            return _JAVA_DEFAULTS.get(self.type_name)
        obj.__dict__[storage] = value
        return value

    def __set__(self, obj, value):
        java = _java_of(obj)
        if java is not None:
            try:
                setattr(java, self.name, value)
                obj.__dict__.pop(self._storage(), None)
                return
            except AttributeError:
                pass
        obj.__dict__[self._storage()] = value

    def to_spec(self):
        entry = {"name": self.name, "type": self.type_name, "static": bool(self.static)}
        if self.modifiers is not None:
            entry["modifiers"] = int(self.modifiers)
        initial = self.json_initial()
        if initial is not _UNSET:
            entry["initial"] = initial
        methods = []
        for accessor in self.accessors:
            methods.append({
                "name": accessor.name or _default_accessor_name(self.name, accessor.getter, self.type_name),
                "getter": bool(accessor.getter),
                "modifiers": int(_parse_modifiers(accessor.modifiers) or _MODIFIER_FLAGS["public"]),
            })
        if methods:
            entry["methods"] = methods
        return entry


_JField = JField


def jfield(field_type, default=_UNSET, static=False, methods=None, initial=_UNSET, *, modifiers=None):
    if default is _UNSET and initial is not _UNSET:
        default = initial
    return JField(field_type, default=default, modifiers=modifiers, methods=methods, static=static)


def _mark(fn, **meta):
    _unwrap_callable_attr(fn).__extera_java__ = meta
    return fn


def _fn_name(fn):
    return _unwrap_callable_attr(fn).__name__


def _parse_method_signature(signature, name, return_type, arg_types):
    count = len(signature)
    if count == 1:
        token = signature[0]
        if isinstance(token, (list, tuple)):
            arg_types = token
        elif _looks_like_type(token):
            return_type = token
        else:
            name = token
    elif count == 2:
        first, second = signature
        if isinstance(first, str) and not _looks_like_type(first):
            name = first
            if isinstance(second, (list, tuple)):
                arg_types = second
            else:
                return_type = second
        else:
            return_type, arg_types = first, second
    elif count == 3:
        name, return_type, arg_types = signature
    elif count:
        raise TypeError("jmethod accepts (return_type), (return_type, arg_types) or (name, return_type, arg_types)")
    return name, return_type, arg_types


def joverride(*signature, arg_types=None, modifiers=None, throws=None, name=None):
    fn = None
    if signature and _is_decorated_target(signature[0]):
        fn, signature = signature[0], signature[1:]
    if len(signature) == 1:
        token = signature[0]
        if isinstance(token, (list, tuple)):
            arg_types = token
        elif token is not None:
            name = token
    elif len(signature) == 2:
        first, second = signature
        if first is None and isinstance(second, str):
            name = second
        else:
            name, arg_types = first, second
    elif len(signature) > 2:
        raise TypeError("joverride accepts (), (arg_types), (name) or (name, arg_types)")
    resolved = None if arg_types is None else [_java_type_name(t) for t in _as_list(arg_types)]
    parsed_modifiers = _parse_modifiers(modifiers)

    def decorate(f):
        return _mark(f, kind="override", name=name or _fn_name(f), arg_types=resolved,
                     modifiers=parsed_modifiers, throws=throws)

    return decorate(fn) if fn is not None else decorate


def joverload(name, arg_types, *, modifiers=None, throws=None):
    return joverride(name, list(arg_types), modifiers=modifiers, throws=throws)


def jmethod(*signature, return_type=None, arg_types=None, modifiers=None, throws=None, name=None):
    fn = None
    if signature and _is_decorated_target(signature[0]):
        fn, signature = signature[0], signature[1:]
    name, return_type, arg_types = _parse_method_signature(signature, name, return_type, arg_types)
    parsed_modifiers = _parse_modifiers(modifiers)

    def decorate(f):
        return _mark(f, kind="method", name=name or _fn_name(f), return_type=return_type,
                     arg_types=arg_types, modifiers=parsed_modifiers, throws=throws)

    return decorate(fn) if fn is not None else decorate


def _parse_argument_specs(arguments=None, *, arg_types=None, allow_none=False):
    if arguments is not None and arg_types is not None:
        raise ValueError("Use either arguments or arg_types, not both")
    if arguments is None:
        if arg_types is None:
            return None, None if allow_none else []
        return None, [_java_type_name(t) for t in _as_list(arg_types)]
    names = []
    types = []
    for index, argument in enumerate(_as_list(arguments)):
        if isinstance(argument, (list, tuple)):
            if len(argument) != 2:
                raise ValueError("Argument tuples must be in the form (name, type)")
            argument_name, argument_type = argument
        else:
            argument_name, argument_type = None, argument
        names.append(f"arg{index}" if argument_name is None else str(argument_name))
        types.append(_java_type_name(argument_type))
    return names, types


class JMvelMethod:

    def __init__(self, *, kind, name, code, return_type, arg_types, arg_names, modifiers, throws=None):
        self.kind = kind
        self.name = name
        self.code = code
        self.return_type = return_type
        self.arg_types = arg_types
        self.arg_names = arg_names
        self.modifiers = modifiers
        self.throws = throws
        self.python_name = None

    def __set_name__(self, owner, name):
        self.python_name = name

    @property
    def java_name(self):
        return self.name or self.python_name

    def __get__(self, obj, objtype=None):
        if obj is None:
            return self
        java = _java_of(obj)
        if java is None:
            raise RuntimeError("Java instance is not attached yet")
        return getattr(java, self.java_name)

    def to_spec(self, python_name):
        java_name = self.name or python_name
        entry = {"name": java_name, "mvel": self.code, "super": self.kind == "override"}
        if self.arg_names:
            entry["arg_names"] = list(self.arg_names)
        if self.modifiers is not None:
            entry["modifiers"] = int(self.modifiers)
        if self.kind == "override":
            if self.arg_types is None:
                key = f"{java_name}|*"
            else:
                sig = _method_sig(self.arg_types, "void")
                entry["sig"] = sig
                key = f"{java_name}|{sig}"
        else:
            return_type = _java_type_name(self.return_type if self.return_type is not None else "void")
            sig = _method_sig(self.arg_types or [], return_type)
            entry["sig"] = sig
            entry["return"] = return_type
            key = f"{java_name}|{sig}"
        entry["key"] = key
        return key, entry


def jMVELmethod(*signature, code=None, return_type=None, arguments=None, arg_types=None,
                modifiers=None, throws=None, name=None, override=False):
    if code is None:
        if override:
            return joverride(*signature, arg_types=arg_types, modifiers=modifiers, throws=throws, name=name)
        return jmethod(*signature, return_type=return_type, arg_types=arg_types,
                       modifiers=modifiers, throws=throws, name=name)
    if signature:
        name, return_type, arg_types = _parse_method_signature(signature, name, return_type, arg_types)
    arg_names, types = _parse_argument_specs(arguments, arg_types=arg_types, allow_none=override)
    if not override and types is None:
        types = []
    return JMvelMethod(
        kind="override" if override else "method",
        name=name,
        code=code,
        return_type=None if override else (return_type if return_type is not None else "void"),
        arg_types=types,
        arg_names=arg_names,
        modifiers=_parse_modifiers(modifiers),
        throws=throws,
    )


def jMVELoverride(*signature, code=None, arguments=None, arg_types=None, modifiers=None,
                  throws=None, name=None):
    if code is None:
        return joverride(*signature, arg_types=arg_types, modifiers=modifiers, throws=throws, name=name)
    if len(signature) == 1:
        if isinstance(signature[0], (list, tuple)):
            arg_types = signature[0]
        else:
            name = signature[0]
    elif len(signature) == 2:
        name, arg_types = signature
    elif signature:
        raise TypeError("jMVELoverride accepts (), (arg_types), (name) or (name, arg_types)")
    if arguments is not None and arg_types is not None:
        raise ValueError("Use either arguments or arg_types for MVEL overrides, not both")
    return jMVELmethod(code=code, arguments=arguments if arguments is not None else arg_types,
                       modifiers=modifiers, throws=throws, name=name, override=True)


jmvelmethod = jMVELmethod
jmveloverride = jMVELoverride


def _ctor_decorator(kind, signature, arg_types, sig):
    fn = None
    if signature and _is_decorated_target(signature[0]):
        fn, signature = signature[0], signature[1:]
    if len(signature) > 1:
        raise TypeError("constructor decorators accept () or (arg_types)")
    if signature:
        sig = signature[0]
    if arg_types is not None:
        sig = arg_types
    normalized = _normalize_ctor_sig(sig)

    def decorate(f):
        return _mark(f, kind=kind, sig=normalized)

    return decorate(fn) if fn is not None else decorate


def jconstructor(*signature, arg_types=None, sig=None):
    return _ctor_decorator("constructor", signature, arg_types, sig)


def jpreconstructor(*signature, arg_types=None, sig=None):
    return _ctor_decorator("preconstructor", signature, arg_types, sig)


def jclassbuilder(*args, **kwargs):
    if len(args) == 1 and not kwargs and _is_decorated_target(args[0]):
        return _mark(args[0], kind="classbuilder")

    def decorate(f):
        return _mark(f, kind="classbuilder")

    return decorate


class _SuperCaller:

    __slots__ = ("_info", "_proxy", "_py_key", "_fn_name")

    def __init__(self, info, proxy, py_key, fn_name):
        object.__setattr__(self, "_info", info)
        object.__setattr__(self, "_proxy", proxy)
        object.__setattr__(self, "_py_key", py_key)
        object.__setattr__(self, "_fn_name", fn_name)

    def __getattr__(self, attr):
        info = object.__getattribute__(self, "_info")
        fn_name = object.__getattribute__(self, "_fn_name")
        if attr == fn_name:
            key = object.__getattribute__(self, "_py_key")
        else:
            key = info.key_by_fn_name.get(attr)
        if key is None:
            raise AttributeError(
                f"no Java override bound to Python method {attr!r} on {info.cls.__name__}")
        proxy = object.__getattribute__(self, "_proxy")

        def call_super(*args):
            return _invoke_super(info, proxy, key, args)

        return call_super


def _frame_super(frame):
    code = frame.f_code
    if not code.co_argcount and not code.co_posonlyargcount:
        return None
    try:
        local_vars = frame.f_locals
    except Exception:
        return None
    cls = local_vars.get("__class__")
    if not isinstance(cls, type) or not code.co_varnames:
        return None
    first = local_vars.get(code.co_varnames[0], _UNSET)
    if first is _UNSET:
        return None
    return builtins.super(cls, first)


def super(*args):
    if args:
        return builtins.super(*args)
    caller = sys._getframe(1)
    ctx = getattr(_dispatch_state, "ctx", None)
    resolved = _frame_super(caller)
    if resolved is not None:
        return resolved
    if ctx is None:
        raise RuntimeError(
            "extera_utils.classes.super() is only valid inside a proxy method dispatch")
    info, proxy, py_key, fn_name, _ = ctx
    return _SuperCaller(info, proxy, py_key, fn_name)


def _super_key(info, proxy):
    return _class_key_of(proxy) or info.class_key


def _invoke_super(info, proxy, py_key, args):
    if PluginServices is None:
        raise RuntimeError("class proxy requires the exteraless Android runtime")
    return PluginServices.invokeSuper(_super_key(info, proxy), proxy, py_key, _object_array(args))


def _object_array(values):
    global _OBJECT_ARRAY_FACTORY
    if _OBJECT_ARRAY_FACTORY is None:
        from java import jarray, jclass
        _OBJECT_ARRAY_FACTORY = jarray(jclass("java.lang.Object"))
    return _OBJECT_ARRAY_FACTORY(list(values))


def _proxy_factory():
    global _FACTORY
    if _FACTORY is None:
        if _jclass is None:
            raise RuntimeError("class proxy requires the exteraless Android runtime (Chaquopy)")
        _FACTORY = _jclass("app.exteraless.plugins.utils.ClassProxyFactory")
    return _FACTORY


def _to_java_list(items):
    if not items:
        return None
    from java.util import ArrayList
    out = ArrayList()
    for item in items:
        out.add(item)
    return out


def _class_key_of(proxy):
    if proxy is None or not _JAVA_NAMES:
        return None
    try:
        return _JAVA_NAMES.get(str(proxy.getClass().getName()))
    except Exception:
        return None


def _pre_style(attr):
    if isinstance(attr, classmethod):
        return "classmethod"
    if isinstance(attr, staticmethod):
        return "static"
    try:
        params = list(inspect.signature(attr).parameters.values())
    except (TypeError, ValueError):
        return "plain"
    if params and params[0].name == "cls":
        return "cls"
    return "plain"


def _call_pre_hook(cls, attr, args):
    style = _pre_style(attr)
    if style == "classmethod":
        return attr.__get__(None, cls)(*args)
    if style == "static":
        return attr.__func__(*args)
    if style == "cls":
        return attr(cls, *args)
    return attr(*args)


def _replacement_args(result):
    if result is None:
        return None
    if isinstance(result, (list, tuple)):
        return _object_array(list(result))
    return _object_array([result])


class _ProxyInfo:

    def __init__(self, cls, superclass, interfaces, custom_name, methods=None, constructors=None):
        self.cls = cls
        self.superclass = superclass
        self.interfaces = list(interfaces)
        self.custom_name = custom_name
        self.legacy_methods = list(methods or ())
        self.legacy_constructors = list(constructors or ())
        self.class_key = None
        self.owner = None
        self.lock = threading.Lock()
        self.fields = {}
        self.specs = {}
        self.constructor_specs = []
        self.dispatch = {}
        self.key_by_fn_name = {}
        self.java_methods = {}
        self.legacy_names = {}
        self.statics = set()
        self.overrides = {}
        self.ctor_hooks = []
        self.pre_hooks = []
        self.builders = []
        self.instances = weakref.WeakValueDictionary()
        self._collect()

    @property
    def method_specs(self):
        return list(self.specs.values())

    def _collect(self):
        for klass in reversed(self.cls.__mro__):
            if klass in (object, Base) or klass.__dict__.get("__extera_super_bridge__"):
                continue
            for attr_name, value in vars(klass).items():
                if isinstance(value, JField):
                    if value.name is None:
                        value.name = attr_name
                    self.fields[attr_name] = value
                    continue
                if isinstance(value, JMvelMethod):
                    key, entry = value.to_spec(attr_name)
                    self.specs[key] = entry
                    continue
                target = _unwrap_callable_attr(value)
                meta = getattr(target, "__extera_java__", None) if callable(target) else None
                if isinstance(meta, dict):
                    self._register(attr_name, target, meta)
        for method in self.legacy_methods:
            name = str(method.getName())
            params = [str(param.getName()) for param in method.getParameterTypes()]
            sig = _method_sig(params, "void")
            key = f"{name}|{sig}"
            if key not in self.specs:
                self.specs[key] = {"key": key, "name": name, "sig": sig, "super": True}
            self.legacy_names[key] = name
        for ctor in self.legacy_constructors:
            params = [str(param.getName()) for param in ctor.getParameterTypes()]
            self.constructor_specs.append({"sig": _method_sig(params, "void")})

    def _register(self, attr_name, fn, meta):
        kind = meta.get("kind")
        modifiers = meta.get("modifiers")
        if kind == "override":
            java_name = meta["name"]
            arg_types = meta.get("arg_types")
            if arg_types is not None:
                sig = _method_sig(arg_types, "void")
                key = f"{java_name}|{sig}"
                entry = {"key": key, "name": java_name, "sig": sig, "super": True}
            else:
                key = f"{java_name}|*"
                entry = {"key": key, "name": java_name, "super": True}
            if modifiers is not None:
                entry["modifiers"] = int(modifiers)
            self.specs[key] = entry
            self.dispatch[key] = attr_name
            self.key_by_fn_name[attr_name] = key
            self.overrides[attr_name] = java_name
        elif kind == "method":
            java_name = meta["name"]
            arg_types = meta.get("arg_types")
            if arg_types is None:
                arg_types = _infer_arg_types(fn)
            else:
                arg_types = [_java_type_name(t) for t in _as_list(arg_types)]
            return_type = meta.get("return_type")
            return_type = _java_type_name(return_type) if return_type is not None \
                else _infer_return_type(fn)
            sig = _method_sig(arg_types, return_type)
            key = f"{java_name}|{sig}"
            entry = {"key": key, "name": java_name, "sig": sig, "return": return_type, "super": False}
            if modifiers is not None:
                entry["modifiers"] = int(modifiers)
                if modifiers & _STATIC:
                    self.statics.add(key)
            self.specs[key] = entry
            self.dispatch[key] = attr_name
            self.key_by_fn_name[attr_name] = key
            names = self.java_methods.setdefault(java_name, [])
            if attr_name not in names:
                names.append(attr_name)
        elif kind == "constructor":
            self.ctor_hooks.append((meta.get("sig"), _arity(fn, skip_self=True), attr_name))
        elif kind == "preconstructor":
            raw = self.cls.__dict__.get(attr_name, fn)
            style = _pre_style(raw)
            arity = _arity(fn, skip_self=style in ("classmethod", "cls"))
            self.pre_hooks.append((meta.get("sig"), arity, attr_name))
        elif kind == "classbuilder":
            if attr_name not in self.builders:
                self.builders.append(attr_name)

    def build_spec(self):
        spec = {
            "name": _normalize_custom_name(self.custom_name) or self.cls.__name__,
            "superclass": _java_class_name(self.superclass),
            "interfaces": [_java_class_name(i) for i in self.interfaces],
            "fields": [f.to_spec() for f in self.fields.values()],
            "methods": self.method_specs,
        }
        if self.constructor_specs:
            spec["constructors"] = list(self.constructor_specs)
        if self.builders:
            spec["class_builders"] = list(self.builders)
        return spec


def _call_post_init(fn, peer, args):
    try:
        params = list(inspect.signature(fn).parameters.values())[1:]
    except (TypeError, ValueError):
        return fn(peer)
    if any(p.kind == p.VAR_POSITIONAL for p in params):
        return fn(peer, *args)
    positional = [p for p in params if p.kind in (p.POSITIONAL_ONLY, p.POSITIONAL_OR_KEYWORD)]
    return fn(peer, *args[:len(positional)])


def _info_for(cls):
    info = getattr(cls, "__extera_proxy_info__", None)
    if info is None:
        raise TypeError(f"{cls!r} is not a @java_subclass class")
    return info


def _owner_plugin_id():
    try:
        caller_plugin_id = _internal("plugin_loader").caller_plugin_id
        return caller_plugin_id()
    except Exception:
        return None


def _class_build_hook(cls):
    global _BUILD_HOOK_TYPE
    if _BUILD_HOOK_TYPE is None:
        if _dynamic_proxy is None:
            raise RuntimeError("jclassbuilder requires the exteraless Android runtime (Chaquopy)")
        base = _dynamic_proxy(_proxy_factory().DexMakerHook)

        class _ClassBuildHook(base):

            def __init__(self, pyclass):
                base.__init__(self)
                self.pyclass = pyclass

            def apply(self, dex_maker, proxy_type, super_type, interfaces):
                try:
                    info = _info_for(self.pyclass)
                    for name in info.builders:
                        attr = _find_class_attr(self.pyclass, name)
                        if attr is None:
                            continue
                        _call_with_supported_args(_bind_attr(self.pyclass, attr),
                                                  dex_maker, proxy_type, super_type, interfaces)
                except Exception:
                    _log(f"class builder of {self.pyclass.__name__} failed:\n" + traceback.format_exc())
                    raise

        _BUILD_HOOK_TYPE = _ClassBuildHook
    return _BUILD_HOOK_TYPE(cls)


def _ensure_java_class(info):
    if info.class_key is not None:
        return info.class_key
    if PluginServices is None:
        raise RuntimeError("class proxy requires the exteraless Android runtime (Chaquopy)")
    with info.lock:
        if info.class_key is not None:
            return info.class_key
        spec_json = json.dumps(info.build_spec())
        owner = _owner_plugin_id()
        if info.builders:
            factory = _proxy_factory()
            key = factory.generateProxyClass(owner, spec_json, _to_java_list([_class_build_hook(info.cls)]))
            error_source = factory.getLastError
        else:
            key = PluginServices.generateProxyClass(owner, spec_json)
            error_source = PluginServices.getProxyError
        if key is None:
            try:
                reason = error_source()
            except Exception:
                reason = None
            raise RuntimeError(
                f"generateProxyClass failed for {info.cls.__name__}: "
                f"{reason or 'no permission or generator error, see logcat'}")
        info.class_key = key
        info.owner = owner
        _CLASSES[key] = info.cls
        if owner is not None:
            _CLASS_OWNERS[key] = owner
        try:
            _JAVA_NAMES[str(PluginServices.getProxyClass(key).getName())] = key
        except Exception:
            pass
        if info not in _INFOS:
            _INFOS.append(info)
        _apply_static_defaults(info)
        return info.class_key


def _apply_static_defaults(info):
    jclass = None
    for name, field in info.fields.items():
        if not field.static or field.json_initial() is not _UNSET:
            continue
        value = _copy_default(field.default)
        if value is _UNSET or value is None:
            continue
        try:
            if jclass is None:
                jclass = PluginServices.getProxyClass(info.class_key)
            jclass.getField(field.name).set(None, value)
        except Exception:
            _log(f"{info.cls.__name__}.{name}: static default not applied:\n" + traceback.format_exc())


def _weak_reference(java):
    global _WEAK_REFERENCE
    try:
        if _WEAK_REFERENCE is None:
            from java.lang.ref import WeakReference
            _WEAK_REFERENCE = WeakReference
        return _WEAK_REFERENCE(java)
    except Exception:
        return None


def _java_of(peer):
    d = peer.__dict__
    java = d.get("_jthis")
    if java is None:
        weak = d.get("_jweak")
        if weak is not None:
            java = weak.get()
            if java is not None:
                d["_jthis"] = java
    return java


def _bind_java(peer, java):
    d = peer.__dict__
    d["_jthis"] = java
    if java is not None and d.get("_jweak") is None:
        weak = _weak_reference(java)
        if weak is not None:
            d["_jweak"] = weak


def _new_peer(cls, info):
    peer = cls.__new__(cls)
    d = peer.__dict__
    d["_jinitialized"] = False
    d["_jowner"] = info.owner
    return peer


def _read_peer(java):
    try:
        return getattr(java, _PEER_FIELD)
    except Exception:
        return None


class _Pending:

    __slots__ = ("class_key", "peer", "init_args", "attached", "error")

    def __init__(self, class_key, peer, init_args):
        self.class_key = class_key
        self.peer = peer
        self.init_args = init_args
        self.attached = False
        self.error = None


def _pending_stack():
    stack = getattr(_pending_state, "stack", None)
    if stack is None:
        stack = []
        _pending_state.stack = stack
    return stack


def _pending_for(peer):
    for entry in reversed(_pending_stack()):
        if entry.peer is peer:
            return entry
    return None


def _initialize_peer(peer, ctor_sig, args, init_args=_UNSET):
    cls = type(peer)
    info = _info_for(cls)
    peer.__dict__["_jinitialized"] = True
    for name, field in info.fields.items():
        if field.static or field.json_initial() is not _UNSET:
            continue
        value = _copy_default(field.default)
        if value is not _UNSET and value is not None:
            try:
                setattr(peer, name, value)
            except Exception:
                peer.__dict__[field._storage()] = value
    init = _find_class_attr(cls, "__init__")
    if init is not None and init is not Base.__dict__["__init__"] and init is not object.__init__:
        if init_args is _UNSET:
            _call_with_supported_args(_bind_attr(peer, init), *args)
        else:
            init(peer, *init_args)
    sig = _strip_ctor_key(ctor_sig)
    for sig_hint, arity, name in info.ctor_hooks:
        if sig_hint is not None and sig is not None and sig_hint != sig:
            continue
        if arity is not None and arity != len(args):
            continue
        attr = _find_class_attr(cls, name)
        if attr is not None:
            _bind_attr(peer, attr)(*args)
    post = _find_class_attr(cls, "on_post_init")
    if post is not None and post is not Base.__dict__["on_post_init"]:
        _call_post_init(_unwrap_callable_attr(post), peer, args)


def __extera_java_preconstruct__(class_key, ctor_sig, *args):
    cls = _CLASSES.get(class_key)
    if cls is None:
        return None
    info = cls.__extera_proxy_info__
    sig = _strip_ctor_key(ctor_sig)
    for sig_hint, arity, name in info.pre_hooks:
        if sig_hint is not None and sig_hint != sig:
            continue
        if arity is not None and arity != len(args):
            continue
        attr = _find_class_attr(cls, name)
        if attr is None:
            continue
        return _replacement_args(_call_pre_hook(cls, attr, args))
    attr = _find_class_attr(cls, "on_pre_init")
    if attr is not None and attr is not Base.__dict__["on_pre_init"]:
        return _replacement_args(_bind_attr(cls, attr)(*args))
    return None


def __extera_java_peer__(class_key, proxy):
    key = _class_key_of(proxy) or class_key
    cls = _CLASSES.get(key)
    if cls is None:
        return None
    info = cls.__extera_proxy_info__
    peer = None
    for entry in reversed(_pending_stack()):
        if entry.class_key == key and not entry.attached:
            entry.attached = True
            peer = entry.peer
            break
    if peer is None:
        peer = _new_peer(cls, info)
    _bind_java(peer, proxy)
    info.instances[id(peer)] = peer
    return peer


def __extera_java_postconstruct__(class_key, ctor_sig, peer, proxy, *args):
    if not isinstance(peer, Base) or peer.__dict__.get("_jinitialized"):
        return None
    _bind_java(peer, proxy)
    entry = _pending_for(peer)
    init_args = _UNSET if entry is None or entry.init_args is None else list(entry.init_args)
    try:
        _initialize_peer(peer, ctor_sig, list(args), init_args=init_args)
    except Exception as exc:
        if entry is not None:
            entry.error = exc
        else:
            _log(f"{type(peer).__name__} initialization failed:\n" + traceback.format_exc())
    return None


def __extera_java_static__(class_key, py_key, *args):
    cls = _CLASSES.get(class_key)
    if cls is None:
        return None
    info = cls.__extera_proxy_info__
    name = info.dispatch.get(py_key)
    attr = _find_class_attr(cls, name) if name is not None else None
    if attr is None:
        return None
    try:
        return _bind_attr(cls, attr)(*args)
    except Exception:
        return _dispatch_failed(info, py_key, name)


def _count_base_refs():
    holder = [object()]
    obj = holder[0]
    return sys.getrefcount(obj)


_BASE_REFS = _count_base_refs()


def _scan_peers(force=False):
    global _last_scan
    now = time.monotonic()
    if not force and now - _last_scan < _SCAN_INTERVAL:
        return
    if not _scan_lock.acquire(False):
        return
    try:
        _last_scan = now
        for info in tuple(_INFOS):
            for ref in info.instances.valuerefs():
                peer = ref()
                if peer is not None:
                    d = peer.__dict__
                    if (d.get("_jthis") is not None and d.get("_jweak") is not None
                            and sys.getrefcount(peer) <= _BASE_REFS):
                        del d["_jthis"]
                peer = None
    finally:
        _scan_lock.release()


def _on_gc(phase, info):
    if phase == "stop" and _INFOS:
        _scan_peers(force=info.get("generation") == 2)


if not any(getattr(callback, "__name__", None) == "_on_gc"
           and getattr(callback, "__module__", None) == __name__ for callback in gc.callbacks):
    gc.callbacks.append(_on_gc)


def collect_peers():
    _scan_peers(force=True)


def release_plugin(plugin_id=None):
    count = 0
    for info in tuple(_INFOS):
        for ref in info.instances.valuerefs():
            peer = ref()
            if peer is not None:
                owner = peer.__dict__.get("_jowner")
                if owner is not None and (plugin_id is None or owner == plugin_id):
                    if peer.jrelease():
                        count += 1
            peer = None
    return count


def _make_super_bridge(java_name):
    def bridge(self, *args):
        java = _java_of(self)
        if java is None:
            raise RuntimeError("Java instance is not attached yet")
        return getattr(java, _SUPER_PREFIX + java_name)(*args)

    bridge.__name__ = java_name
    return bridge


def _install_super_bridge(cls, info):
    previous = cls.__dict__.get("__extera_super_bridge_base__")
    bases = [Base if base is previous else base for base in cls.__bases__]
    bridge = None
    try:
        if info.overrides:
            attrs = {"__extera_super_bridge__": True, "__module__": cls.__module__}
            for python_name, java_name in info.overrides.items():
                attrs[python_name] = _make_super_bridge(java_name)
            bridge = type(cls.__name__ + "JavaSuper", (Base,), attrs)
            if Base in bases:
                bases[bases.index(Base)] = bridge
            else:
                bases.append(bridge)
        elif Base in bases and any(b is not Base and issubclass(b, Base) for b in bases):
            bases.remove(Base)
        if tuple(bases) != cls.__bases__:
            cls.__bases__ = tuple(bases)
        cls.__extera_super_bridge_base__ = bridge
    except TypeError:
        _log(f"{cls.__name__}: super() bridge not installed:\n" + traceback.format_exc())


class Base:

    def __init__(self, *args, **kwargs):
        pass

    @classmethod
    def on_pre_init(cls, *args):
        return None

    def on_post_init(self, *args):
        pass

    def on_release(self):
        pass

    def jintercept(self, raw_name, *args):
        return None

    @property
    def java(self):
        return _java_of(self)

    @java.setter
    def java(self, value):
        if value is None:
            self.__dict__.pop("_jthis", None)
            self.__dict__.pop("_jweak", None)
        else:
            _bind_java(self, value)

    this = java

    def __getattr__(self, name):
        if name.startswith("__") or name.startswith("_chaquopy"):
            raise AttributeError(name)
        if name == "_jthis":
            return _java_of(self)
        if name in ("_jweak", "_jinitialized", "_jowner"):
            raise AttributeError(name)
        managed = self._managed_method(name)
        if managed is not None:
            return managed
        java = _java_of(self)
        if java is None:
            raise AttributeError(name)
        return getattr(java, name)

    def _managed_method(self, name):
        info = getattr(type(self), "__extera_proxy_info__", None)
        if info is None:
            return None
        candidates = [n for n in info.java_methods.get(name, ()) if n != name]
        if not candidates:
            return None
        cls = type(self)
        if len(candidates) == 1:
            attr = _find_class_attr(cls, candidates[0])
            return _bind_attr(self, attr) if attr is not None else None

        def dispatcher(*args):
            for candidate in candidates:
                attr = _find_class_attr(cls, candidate)
                if attr is None:
                    continue
                arity = _arity(_unwrap_callable_attr(attr), skip_self=True)
                if arity is None or arity == len(args):
                    return _bind_attr(self, attr)(*args)
            java = _java_of(self)
            if java is None:
                raise AttributeError(name)
            return getattr(java, name)(*args)

        return dispatcher

    @classmethod
    def new_instance(cls, *java_ctor_args, init_args=None, ctor_sig=None):
        info = _info_for(cls)
        class_key = _ensure_java_class(info)
        peer = _new_peer(cls, info)
        entry = _Pending(class_key, peer, None if init_args is None else list(init_args))
        stack = _pending_stack()
        stack.append(entry)
        try:
            proxy = PluginServices.newProxyInstance(
                _owner_plugin_id(), class_key, ctor_sig or "",
                _object_array(java_ctor_args), peer)
        finally:
            try:
                stack.remove(entry)
            except ValueError:
                pass
        if proxy is None:
            raise RuntimeError(f"newProxyInstance failed for {cls.__name__}; see logcat")
        if entry.error is not None:
            raise entry.error
        _bind_java(peer, proxy)
        info.instances[id(peer)] = peer
        if not peer.__dict__.get("_jinitialized"):
            _initialize_peer(peer, ctor_sig, list(java_ctor_args),
                             init_args=_UNSET if init_args is None else list(init_args))
        return peer

    @classmethod
    def new_java_instance(cls, *java_ctor_args, **kwargs):
        return cls.new_instance(*java_ctor_args, **kwargs).java

    @classmethod
    def from_java(cls, instance=None, *, init_args=None, raw=None):
        if instance is None:
            instance = raw
        if instance is None:
            return None
        init = _UNSET if init_args is None else list(init_args)
        peer = _read_peer(instance)
        if isinstance(peer, Base):
            if peer.__dict__.get("_jthis") is None:
                _bind_java(peer, instance)
            if not peer.__dict__.get("_jinitialized", True):
                _initialize_peer(peer, None, [], init_args=init)
            return peer
        if peer is not None:
            return None
        target = _CLASSES.get(_class_key_of(instance)) or cls
        info = _info_for(target)
        peer = _new_peer(target, info)
        _bind_java(peer, instance)
        if PluginServices is not None:
            try:
                if not _proxy_factory().attachPeer(instance, peer):
                    existing = _read_peer(instance)
                    if isinstance(existing, Base):
                        return existing
            except Exception:
                pass
        else:
            try:
                setattr(instance, _PEER_FIELD, peer)
            except Exception:
                pass
        info.instances[id(peer)] = peer
        _initialize_peer(peer, None, [], init_args=init)
        return peer

    @classmethod
    def java_class(cls):
        info = _info_for(cls)
        key = _ensure_java_class(info)
        return PluginServices.getProxyClass(key)

    @classmethod
    def extends(cls, java_class, *interfaces, methods=None, constructors=None, custom_name=None):
        def decorate(pyclass):
            if not isinstance(pyclass, type) or not issubclass(pyclass, Base):
                raise TypeError("@java_subclass classes must extend extera_utils.classes.Base")
            info = _ProxyInfo(pyclass, java_class, interfaces, custom_name, methods, constructors)
            pyclass.__extera_proxy_info__ = info
            _install_super_bridge(pyclass, info)
            return pyclass

        return decorate

    @classmethod
    def bind(cls, java_class=None, *interfaces, methods=None, constructors=None, custom_name=None,
             java_superclass=None):
        if java_class is None:
            java_class = java_superclass
        if java_class is None:
            raise TypeError("bind() needs the Java class to extend")
        return cls.extends(java_class, *interfaces, methods=methods, constructors=constructors,
                           custom_name=custom_name)(cls)

    def jrelease(self):
        d = self.__dict__
        if d.get("_jthis") is None and d.get("_jweak") is None:
            return False
        try:
            self.on_release()
        except Exception:
            _log(f"{type(self).__name__}.on_release failed:\n" + traceback.format_exc())
        java = _java_of(self)
        if java is not None:
            try:
                if _read_peer(java) is self:
                    _proxy_factory().releaseProxyInstance(java)
            except Exception:
                pass
        d.pop("_jthis", None)
        d.pop("_jweak", None)
        info = getattr(type(self), "__extera_proxy_info__", None)
        if info is not None:
            info.instances.pop(id(self), None)
        return True

    def release(self):
        self.jrelease()

    def __extera_dispatch__(self, py_key, proxy, *args):
        cls = type(self)
        info = cls.__extera_proxy_info__
        if proxy is not None and self.__dict__.get("_jthis") is None:
            _bind_java(self, proxy)
        name = info.dispatch.get(py_key)
        if name is None:
            legacy = info.legacy_names.get(py_key)
            if legacy is not None and callable(_find_class_attr(cls, legacy)):
                name = legacy
        if name is None:
            intercept = _find_class_attr(cls, "jintercept")
            if intercept is not None and intercept is not Base.__dict__["jintercept"]:
                try:
                    return _bind_attr(self, intercept)(_raw_name(py_key), *args)
                except Exception:
                    return _dispatch_failed(info, py_key, "jintercept")
            return _invoke_super(info, proxy, py_key, args)
        attr = _find_class_attr(cls, name)
        fn = _bind_attr(self, attr)
        code = getattr(_unwrap_callable_attr(attr), "__code__", None)
        prev = getattr(_dispatch_state, "ctx", None)
        _dispatch_state.ctx = (info, proxy, py_key, name, code)
        try:
            return fn(*args)
        except Exception:
            return _dispatch_failed(info, py_key, name)
        finally:
            _dispatch_state.ctx = prev


_JAVA_DEFAULTS = {
    "void": None,
    "boolean": False,
    "byte": 0,
    "short": 0,
    "int": 0,
    "long": 0,
    "float": 0.0,
    "double": 0.0,
    "char": "\0",
}


def _log(message):
    try:
        from android_utils import log
        log(message)
        return
    except Exception:
        pass
    print(f"[exteraless:classes] {message}", file=sys.stderr)


def _return_defaults(info):
    cached = getattr(info, "return_defaults", None)
    if cached is not None:
        return cached
    defaults = {}
    by_name = {}
    sources = [info.superclass]
    sources.extend(info.interfaces)
    for source in sources:
        if source is None:
            continue
        try:
            methods = source.getClass().getMethods()
        except Exception:
            continue
        for index in range(len(methods)):
            try:
                method = methods[index]
                name = str(method.getName())
                if name in by_name:
                    continue
                by_name[name] = _JAVA_DEFAULTS.get(str(method.getReturnType().getName()))
            except Exception:
                continue
    for spec in info.method_specs:
        declared = spec.get("return")
        if declared is not None:
            defaults[spec["key"]] = _JAVA_DEFAULTS.get(declared)
        else:
            defaults[spec["key"]] = by_name.get(spec["name"])
    info.return_defaults = defaults
    return defaults


def _dispatch_failed(info, py_key, fn_name):
    try:
        _log(f"{info.cls.__name__}.{fn_name} raised into Java:\n"
             + traceback.format_exc())
    except Exception:
        pass
    try:
        return _return_defaults(info).get(py_key)
    except Exception:
        return None


def java_subclass(superclass, *extra_interfaces, custom_name=None, interfaces=None,
                  methods=None, constructors=None):
    ifaces = list(extra_interfaces)
    if interfaces:
        ifaces.extend(interfaces)
    return Base.extends(superclass, *ifaces, methods=methods, constructors=constructors,
                        custom_name=custom_name)


class ClassInterceptor(_InterceptorBase):

    def __init__(self, fn=None, pyclass=None, **kwargs):
        if fn is None and pyclass is None:
            raise ValueError("fn or pyclass must be provided")
        _InterceptorBase.__init__(self)
        self.fn = fn
        self.pyclass = pyclass
        self.kwargs = kwargs

    def _label(self):
        target = self.pyclass if self.pyclass is not None else self.fn
        return getattr(target, "__name__", type(target).__name__)

    def equals(self, other):
        if other is self:
            return True
        if type(other) is not type(self) or other.pyclass is not self.pyclass:
            return False
        try:
            if self.fn is not other.fn and not bool(self.fn == other.fn):
                return False
        except Exception:
            return False
        if self.kwargs.keys() != other.kwargs.keys():
            return False
        return all(value is other.kwargs[key] for key, value in self.kwargs.items())

    def hashCode(self):
        try:
            target = hash(self.fn) if self.fn is not None else id(self.pyclass)
        except Exception:
            target = id(self.fn)
        return int(target & 0x7FFFFFFF)

    def run(self, instance, method_name, args):
        try:
            raw_name = method_name or ""
            simple_name = raw_name.split(":", 1)[0]
            arguments = tuple(args or ())
            if simple_name == "<constructor>":
                if instance is None:
                    name = "<on-pre-init>" if self.fn else "on_pre_init"
                else:
                    name = "<on-post-init>" if self.fn else "on_post_init"
            else:
                name = simple_name
            try:
                if self.fn:
                    return self.fn(instance, raw_name, *arguments, **self.kwargs)
                method = getattr(self.pyclass, raw_name, None)
                if method:
                    return method(instance, *arguments, **self.kwargs)
                method = getattr(self.pyclass, name, None)
                if method:
                    return method(instance, *arguments, **self.kwargs)
                method = getattr(self.pyclass, "jintercept", None)
                if method:
                    return method(instance, raw_name, *arguments, **self.kwargs)
            except Exception:
                _log(f"Error in {self._label()} ({raw_name or name}):\n" + traceback.format_exc())
            if simple_name != "<constructor>" and instance is not None:
                return getattr(instance, _SUPER_PREFIX + name)(*arguments)
            return None
        except Exception:
            _log(f"Error in {self._label()} ({method_name}):\n" + traceback.format_exc())
            return None


def class_proxy(clazz, fn=None, interceptor=None, methods=None, constructors=None, custom_name=None,
                **kwargs):
    if fn is None and interceptor is None:
        raise ValueError("fn or interceptor must be provided")
    if isinstance(interceptor, type) and issubclass(interceptor, Base):
        return interceptor.bind(clazz, methods=methods, constructors=constructors,
                                custom_name=custom_name).java_class()
    if isinstance(interceptor, Base):
        raise ValueError("Managed proxy classes should be passed as a class, not an instance")
    if isinstance(clazz, str):
        if _jclass is None:
            raise RuntimeError("class_proxy requires the exteraless Android runtime (Chaquopy)")
        clazz = _jclass(clazz)
    return _proxy_factory().createProxyClass(
        clazz,
        ClassInterceptor(fn, interceptor, **kwargs),
        _to_java_list(methods),
        _to_java_list(constructors),
        _normalize_custom_name(custom_name),
    )


class JHelper:
    Override = staticmethod(joverride)
    Overload = staticmethod(joverload)
    Method = staticmethod(jmethod)
    MVELMethod = staticmethod(jMVELmethod)
    MVELOverride = staticmethod(jMVELoverride)
    Constructor = staticmethod(jconstructor)
    PreConstructor = staticmethod(jpreconstructor)
    Field = staticmethod(jfield)
    GetMethod = staticmethod(jgetmethod)
    SetMethod = staticmethod(jsetmethod)
    ClassBuilder = staticmethod(jclassbuilder)


@java_subclass("java.lang.Object")
class PyObj(Base):
    obj = jfield("com.chaquo.python.PyObject")

    @classmethod
    def create(cls, obj):
        if PluginServices is None:
            return obj
        try:
            instance = cls.new_java_instance()
        except Exception:
            _log("PyObj.create: proxy unavailable, passing the object through:\n" + traceback.format_exc())
            return obj
        instance.obj = obj
        return instance


class JavaHelper:
    """Reflection wrapper over a Java object.

    Attribute read: direct member (method/field via Chaquopy), then
    getXxx()/isXxx() getter unless JNotUseGetterAndSetter was chained.
    Attribute write: setXxx(value), then direct field assignment.
    Overloads are not disambiguated — use plain Chaquopy reflection for that.

    Chaining flags (each returns self): JAccessAll (also consult private
    fields up the class hierarchy), JNotUseGetterAndSetter, JIgnoreResult.
    """

    def __init__(self, obj):
        object.__setattr__(self, "_j_obj", obj)
        object.__setattr__(self, "_j_access_all", False)
        object.__setattr__(self, "_j_no_accessors", False)
        object.__setattr__(self, "_j_ignore_result", False)

    # -- chaining flags --

    @property
    def JAccessAll(self):
        object.__setattr__(self, "_j_access_all", True)
        return self

    @property
    def JNotUseGetterAndSetter(self):
        object.__setattr__(self, "_j_no_accessors", True)
        return self

    @property
    def JIgnoreResult(self):
        object.__setattr__(self, "_j_ignore_result", True)
        return self

    # -- attribute access --

    def __getattr__(self, name):
        if name.startswith("_j_"):
            raise AttributeError(name)
        obj = object.__getattribute__(self, "_j_obj")
        access_all = object.__getattribute__(self, "_j_access_all")
        no_accessors = object.__getattribute__(self, "_j_no_accessors")

        try:
            return getattr(obj, name)
        except AttributeError:
            pass

        if not no_accessors:
            capitalized = name[:1].upper() + name[1:]
            for prefix in ("get", "is"):
                getter = getattr(obj, prefix + capitalized, None)
                if callable(getter):
                    return getter()

        if access_all:
            import hook_utils
            value = hook_utils.get_private_field(obj, name)
            if value is not None:
                return value

        raise AttributeError(
            f"{obj!r} has no accessible member {name!r}"
        )

    def __setattr__(self, name, value):
        if name.startswith("_j_"):
            object.__setattr__(self, name, value)
            return
        obj = object.__getattribute__(self, "_j_obj")
        no_accessors = object.__getattribute__(self, "_j_no_accessors")

        if not no_accessors:
            setter = getattr(obj, "set" + name[:1].upper() + name[1:], None)
            if callable(setter):
                setter(value)
                return
        try:
            setattr(obj, name, value)
            return
        except AttributeError:
            pass
        if object.__getattribute__(self, "_j_access_all"):
            import hook_utils
            if hook_utils.set_private_field(obj, name, value):
                return
        raise AttributeError(
            f"{obj!r} has no writable member {name!r}"
        )


# Documented aliases: J(obj) = JavaHelper = ClassHelper.
J = JavaHelper
ClassHelper = JavaHelper
