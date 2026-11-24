"""Java reflection helpers (find_class, private fields) — exteraless plugin SDK.

NOTE: Android's hidden-API restrictions may block setAccessible(True) on
SDK-internal classes on newer Android versions; all helpers fail softly
(return None/False) in that case.
"""

from typing import Any, Optional


_internal_modules = {}


def _internal(name):
    module = _internal_modules.get(name)
    if module is None:
        import importlib
        module = importlib.import_module("extera_utils." + name)
        _internal_modules[name] = module
    return module


_java = None


def _java_module():
    global _java
    if _java is None:
        import java
        _java = java
    return _java


def find_class(class_name: Optional[str] = None, *, name: Optional[str] = None):
    """Java-класс по имени или None, если его нет или он плагину не положен.

    None здесь — штатный ответ, а не поломка: плагины его проверяют (188 мест
    в каталоге). Поэтому отказ в разрешении выглядит для плагина так же, как
    отсутствующий класс, и обрабатывается его же кодом.
    """
    name = class_name if class_name is not None else name
    if not isinstance(name, str):
        return None
    try:
        plain = _internal("plugin_loader").plain_java_class(name)
    except Exception:
        plain = False
    if plain:
        try:
            return _java_module().jclass(name)
        except Exception:
            return None
    requested = name
    try:
        resolve = _internal("class_aliases").resolve
        name = resolve(name)
    except Exception:
        pass
    try:
        guard_java_class = _internal("plugin_loader").guard_java_class
        if not guard_java_class(name):
            return None
    except Exception:
        pass  # сломанная проверка не должна закрывать доступ к Java
    try:
        from java import jclass
        found = jclass(name)
    except Exception:
        return None
    try:
        adapt = _internal("class_aliases").adapt
        return adapt(requested, found)
    except Exception:
        return found


_class_type = None


def _as_class(obj):
    """Normalize obj to a java.lang.Class instance.

    Accepts a live object, a jclass wrapper (find_class result) or an
    already-reflected java.lang.Class.
    """
    global _class_type
    try:
        unwrap = _internal("class_aliases").unwrap
        obj = unwrap(obj)
    except Exception:
        pass
    class_type = _class_type
    if class_type is None:
        from java import jclass
        class_type = _class_type = jclass("java.lang.Class")
    if isinstance(obj, class_type):
        return obj
    # Chaquopy: SomeClass.getClass() on a jclass is equivalent to SomeClass.class.
    return obj.getClass()


def _find_field(class_obj, name: str):
    """Find a declared field walking up the superclass chain."""
    current = class_obj
    while current is not None:
        try:
            fields = current.getDeclaredFields()
            for index in range(len(fields)):
                field = fields[index]
                if str(field.getName()) == name:
                    return field
        except Exception:
            pass
        try:
            current = current.getSuperclass()
        except Exception:
            break
    return None


_field_cache = {}
_NO_FIELD = object()


def _accessible_field(class_obj, name: str):
    try:
        key = (class_obj, name)
        cached = _field_cache.get(key)
    except Exception:
        key = None
        cached = None
    if cached is not None:
        return None if cached is _NO_FIELD else cached
    field = _find_field(class_obj, name)
    if field is not None:
        field.setAccessible(True)
    if key is not None and len(_field_cache) < 2048:
        _field_cache[key] = _NO_FIELD if field is None else field
    return field


_MISSING = object()


def _pick(primary, alias):
    return primary if primary is not None else alias


def _pick_value(primary, alias):
    return primary if primary is not _MISSING else alias


def get_private_field(obj, field_name: Optional[str] = None, *, name: Optional[str] = None) -> Any:
    """Read a (possibly private) instance field; None when not found/inaccessible."""
    field_name = _pick(field_name, name)
    try:
        field = _accessible_field(_as_class(obj), field_name)
        if field is None:
            return None
        return field.get(obj)
    except Exception:
        return None


def set_private_field(obj, field_name: Optional[str] = None, new_value: Any = _MISSING, *,
                      name: Optional[str] = None, value: Any = _MISSING) -> bool:
    """Write a (possibly private) instance field; True on success."""
    field_name = _pick(field_name, name)
    new_value = _pick_value(new_value, value)
    if new_value is _MISSING:
        new_value = None
    try:
        field = _accessible_field(_as_class(obj), field_name)
        if field is None:
            return False
        field.set(obj, new_value)
        return True
    except Exception:
        return False


def get_static_private_field(clazz, field_name: Optional[str] = None, *, name: Optional[str] = None) -> Any:
    """Read a (possibly private) static field of a class; None on failure."""
    field_name = _pick(field_name, name)
    try:
        field = _accessible_field(_as_class(clazz), field_name)
        if field is None:
            return None
        return field.get(None)
    except Exception:
        return None


def set_static_private_field(clazz, field_name: Optional[str] = None, new_value: Any = _MISSING, *,
                             name: Optional[str] = None, value: Any = _MISSING) -> bool:
    """Write a (possibly private) static field of a class; True on success."""
    field_name = _pick(field_name, name)
    new_value = _pick_value(new_value, value)
    if new_value is _MISSING:
        new_value = None
    try:
        field = _accessible_field(_as_class(clazz), field_name)
        if field is None:
            return False
        field.set(None, new_value)
        return True
    except Exception:
        return False


def _log(message: str) -> None:
    try:
        from android_utils import log
        log(message)
    except Exception:
        pass


def _java_object_types():
    try:
        from java import jclass
        java_object = jclass("java.lang.Object")
        if isinstance(java_object, type):
            return java_object, type(java_object)
    except Exception:
        pass

    class JavaObject:
        pass

    class JavaClass(type):
        pass

    return JavaObject, JavaClass


_JAVA_TYPES = _java_object_types()
JavaObject = _JAVA_TYPES[0]
JavaClass = _JAVA_TYPES[1]


_PRIMITIVE_BOXES = {
    "boolean": "java.lang.Boolean", "byte": "java.lang.Byte", "char": "java.lang.Character",
    "short": "java.lang.Short", "int": "java.lang.Integer", "long": "java.lang.Long",
    "float": "java.lang.Float", "double": "java.lang.Double", "void": "java.lang.Void",
}


def _java_lang_class_type():
    global _class_type
    if _class_type is None:
        from java import jclass
        _class_type = jclass("java.lang.Class")
    return _class_type


def _is_class_like(obj) -> bool:
    if isinstance(obj, str):
        return True
    try:
        unwrap = _internal("class_aliases").unwrap
        obj = unwrap(obj)
    except Exception:
        pass
    if isinstance(obj, JavaClass):
        return True
    try:
        return isinstance(obj, _java_lang_class_type())
    except Exception:
        return False


def _class_for_name(name: str):
    base = name.strip()
    dimensions = 0
    while base.endswith("[]"):
        base = base[:-2].rstrip()
        dimensions += 1
    if base in _PRIMITIVE_BOXES:
        from java import jclass
        java_class = jclass(_PRIMITIVE_BOXES[base]).TYPE
    else:
        found = find_class(base)
        if found is None:
            raise LookupError(f"class {base!r} not found")
        java_class = _as_class(found)
    if dimensions:
        from java import jclass
        array = jclass("java.lang.reflect.Array")
        for _ in range(dimensions):
            java_class = array.newInstance(java_class, 0).getClass()
    return java_class


def java_class(clazz: Any) -> Optional[Any]:
    """The java.lang.Class for a class name, a find_class() result or a Class.

    Names may be primitive ("int"), arrays ("boolean[]", "java.lang.String[]")
    or binary names of nested classes ("org.telegram.tgnet.TLRPC$User").
    Returns None if the class cannot be found.
    """
    if clazz is None:
        return None
    if isinstance(clazz, str):
        try:
            return _class_for_name(clazz)
        except Exception as e:
            _log(f"Error finding class '{clazz}': {e}")
            return None
    try:
        return _as_class(clazz)
    except Exception:
        return None


def _parameter_classes(param_types) -> Optional[list]:
    classes = []
    for param_type in param_types:
        resolved = java_class(param_type)
        if resolved is None:
            return None
        classes.append(resolved)
    return classes


def _type_names(params) -> str:
    names = []
    for param in params:
        try:
            names.append(str(param.getName()))
        except Exception:
            names.append(str(param))
    return ", ".join(names)


def get_method(clazz: Any, method_name: str, *param_types: Any) -> Optional[Any]:
    """A method declared in *clazz* or its superclasses, made accessible; None if absent."""
    owner = java_class(clazz)
    params = _parameter_classes(param_types)
    if owner is None or params is None:
        return None
    current = owner
    while current is not None:
        try:
            method = current.getDeclaredMethod(method_name, *params)
        except Exception:
            try:
                current = current.getSuperclass()
            except Exception:
                break
            continue
        try:
            method.setAccessible(True)
        except Exception:
            pass
        return method
    _log(f"Method {method_name}({_type_names(params)}) not found in {owner.getName()}")
    return None


def get_constructor(clazz: Any, *param_types: Any) -> Optional[Any]:
    """A constructor of *clazz*, made accessible; None if absent."""
    owner = java_class(clazz)
    params = _parameter_classes(param_types)
    if owner is None or params is None:
        return None
    try:
        constructor = owner.getDeclaredConstructor(*params)
    except Exception:
        _log(f"Constructor ({_type_names(params)}) not found in {owner.getName()}")
        return None
    try:
        constructor.setAccessible(True)
    except Exception:
        pass
    return constructor


def get_field(clazz_or_obj: Any, field_name: Optional[str] = None, *, name: Optional[str] = None) -> Optional[Any]:
    """For a class (name, find_class() result or Class): its java.lang.reflect.Field.

    For any other object: the value of that (possibly private) field, as
    get_private_field() returns it.
    """
    field_name = _pick(field_name, name)
    if not _is_class_like(clazz_or_obj):
        return get_private_field(clazz_or_obj, field_name)
    owner = java_class(clazz_or_obj)
    if owner is None or not isinstance(field_name, str):
        return None
    try:
        field = _accessible_field(owner, field_name)
    except Exception:
        field = None
    if field is None:
        _log(f"Field '{field_name}' not found in {owner.getName()}")
    return field


set_field = set_private_field
