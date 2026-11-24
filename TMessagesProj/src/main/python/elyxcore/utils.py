"""Public ``elyxcore.utils`` module: Elyx helper functions (exteraGram layout)."""

import io
import traceback
from typing import Any, Callable, Dict

from elyx_runtime.facade import gen, gen2, mvel_execute
from elyx_runtime.utils import LazyDict, lazy_wrap

__all__ = (
    "LazyDict",
    "gen",
    "gen2",
    "hash_map",
    "lazy_wrap",
    "mvel_execute",
    "resize_image",
    "safe_func",
    "safe_run_on_queue",
)


def _logcat(message: str) -> None:
    try:
        from android_utils import log
    except Exception:
        print(message)
        return
    try:
        log(message)
    except Exception:
        print(message)


def safe_run_on_queue(fn: Callable[[], Any], *args, **kwargs) -> None:
    """Run *fn* on the plugin background queue, logging instead of raising."""
    def _fn():
        try:
            fn()
        except Exception:
            _logcat("[ERROR] [Elyx:RunOnQueue] " + traceback.format_exc())

    from client_utils import run_on_queue

    run_on_queue(_fn, *args, **kwargs)


def safe_func(fn: Callable) -> Callable:
    """Wrap *fn* so that exceptions are logged and None is returned."""
    def _fn(*args, **kwargs):
        try:
            return fn(*args, **kwargs)
        except Exception:
            _logcat(f"[ERROR] [Elyx:SafeFunc] {getattr(fn, '__name__', fn)}({args=}, {kwargs=}) failed"
                    + traceback.format_exc())
            return None

    try:
        _fn.__name__ = fn.__name__
        _fn.__qualname__ = getattr(fn, "__qualname__", fn.__name__)
        _fn.__doc__ = fn.__doc__
        _fn.__wrapped__ = fn
    except Exception:
        pass
    return _fn


def hash_map(dict_: Dict[Any, Any]):
    """Copy a Python dict into a new java.util.HashMap."""
    from java import jclass

    result = jclass("java.util.HashMap")()
    for key, value in dict_.items():
        result.put(key, value)
    return result


def resize_image(image: bytes, width: int, height: int) -> bytes:
    """Resize encoded image bytes to *width* x *height*; returns PNG bytes."""
    from PIL import Image

    img = Image.open(io.BytesIO(image))
    resampling = getattr(Image, "Resampling", Image)
    resized_image = img.resize((int(width), int(height)), resampling.LANCZOS)

    output = io.BytesIO()
    resized_image.save(output, format="PNG")
    return output.getvalue()
