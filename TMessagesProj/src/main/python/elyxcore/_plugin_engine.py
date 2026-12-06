import sys
from collections.abc import Mapping

__all__ = ("ElyxEngine",)

_MAX_FRAMES = 100


def _stack_owners(loader):
    owner_of_frame = getattr(loader, "_owner_of_frame", None)
    if owner_of_frame is None:
        return []
    barrier = getattr(getattr(loader, "_context_state", None), "import_barrier", None)
    owners = []
    frame = sys._getframe(1)
    depth = 0
    while frame is not None and depth < _MAX_FRAMES:
        if frame is barrier:
            break
        try:
            owner = owner_of_frame(frame)
        except Exception:
            owner = None
        if owner is not None and owner not in owners:
            owners.append(owner)
        frame = frame.f_back
        depth += 1
    return owners


def _granted(loader, plugin_id):
    names = [name for name in loader.__all__ if name.startswith("PERM_") and name != "PERM_UI"]
    return frozenset(perm for perm in (getattr(loader, name) for name in names)
                     if loader.has_permission(perm, plugin_id))


def _visible_instances():
    try:
        loader = sys.modules["extera_utils.plugin_loader"]
        owners = _stack_owners(loader)
        granted = {owner: _granted(loader, owner) for owner in owners}
        instances = {owner: loader.get_plugin_instance(owner) for owner in owners
                     if all(granted[owner] <= granted[other] for other in owners)}
    except Exception:
        return {}
    return {owner: instance for owner, instance in instances.items() if instance is not None}


class _PluginInstances(Mapping):
    __slots__ = ()

    def __getitem__(self, plugin_id):
        return _visible_instances()[plugin_id]

    def __iter__(self):
        return iter(_visible_instances())

    def __len__(self):
        return len(_visible_instances())

    def __repr__(self):
        return repr(_visible_instances())


_PLUGINS_INSTANCES = _PluginInstances()


class ElyxEngine:
    __slots__ = ()

    instance = None

    @property
    def plugins_instances(self):
        return _PLUGINS_INSTANCES


ElyxEngine.instance = ElyxEngine()
