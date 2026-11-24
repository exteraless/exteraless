import inspect
import os

ELYX_PLUGIN_NAMESPACE = "ElyxPlugins"
PLUGIN_MODULE_PREFIXES = ("extera_plugin_",)
_ELYX_DIR_MARKERS = (ELYX_PLUGIN_NAMESPACE, ".elyx_extracted", "elyx_local_libs")


def _get_callable_location(fn):
    target = fn
    seen = set()

    for _ in range(5):
        if target is None or id(target) in seen:
            break
        seen.add(id(target))

        code = getattr(target, "__code__", None)
        if code is not None:
            return (
                code.co_filename,
                code.co_name,
                code.co_firstlineno,
                getattr(target, "__module__", "") or "",
            )

        next_target = getattr(target, "__wrapped__", None)
        if next_target is None:
            next_target = getattr(target, "__func__", None)
        if next_target is None:
            next_target = getattr(target, "func", None)
        if next_target is None:
            next_target = getattr(target, "fn", None)
        if next_target is None:
            next_target = getattr(type(target), "__call__", None)
        target = next_target

    return None


def _strip_module_prefix(module_root):
    for prefix in PLUGIN_MODULE_PREFIXES:
        if module_root.startswith(prefix) and len(module_root) > len(prefix):
            return module_root[len(prefix):]
    return module_root


def _plugin_id_from_location(filename, module_name=""):
    module_parts = str(module_name or "").split(".")
    if len(module_parts) > 1 and module_parts[0] == ELYX_PLUGIN_NAMESPACE:
        return module_parts[1]

    path_parts = str(filename or "").replace("\\", "/").split("/")
    for marker in _ELYX_DIR_MARKERS:
        try:
            marker_index = path_parts.index(marker)
        except ValueError:
            continue
        if marker_index + 1 < len(path_parts) and path_parts[marker_index + 1]:
            return path_parts[marker_index + 1]

    if filename:
        return os.path.splitext(os.path.basename(str(filename)))[0]
    return _strip_module_prefix(module_parts[0])


def _format_location(filename, function, lineno, module_name=""):
    plugin_id = _plugin_id_from_location(filename, module_name)
    return f"[{os.path.basename(str(filename))}:{function}:{lineno}] ", plugin_id


def get_plugin_id(fn=None):
    try:
        location = _get_callable_location(fn)
    except Exception:
        location = None
    if location is not None:
        return _format_location(*location)

    frame = None
    caller_frame = None

    try:
        frame = inspect.currentframe()
        if frame and frame.f_back:
            caller_frame = frame.f_back.f_back

        if caller_frame:
            code = caller_frame.f_code
            spec = caller_frame.f_globals.get("__spec__")
            return _format_location(
                code.co_filename,
                code.co_name,
                caller_frame.f_lineno,
                getattr(spec, "name", None) or caller_frame.f_globals.get("__name__", ""),
            )
    except Exception:
        pass
    finally:
        del frame
        del caller_frame

    return "", ""
