import importlib
import importlib.util
import sys
import types

import pytest

from test_sdk_nx_port import loader, sdk

LIBRARY_HOOKS = (
    "from elyxcore._plugin_engine import ElyxEngine\n"
    "def get_hook_owner(plugin_id):\n"
    "    elyx_engine = ElyxEngine.instance\n"
    "    return elyx_engine.plugins_instances.get(plugin_id) if elyx_engine is not None else None\n"
    "def visible_ids():\n"
    "    return list(ElyxEngine.instance.plugins_instances)\n"
    "def dispatch(fn, *args):\n"
    "    return fn(*args)\n"
)

PLUGIN = (
    "def call(fn, *args):\n"
    "    return fn(*args)\n"
    "def lookup(plugin_id):\n"
    "    from elyxcore._plugin_engine import ElyxEngine\n"
    "    return ElyxEngine.instance.plugins_instances.get(plugin_id)\n"
)

GRANTS = {
    "zwylib": {"hooks", "network", "files"},
    "caller": {"hooks"},
    "victim": {"hooks", "messages.send"},
}


def _load(path, text, name):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8")
    spec = importlib.util.spec_from_file_location(name, path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


@pytest.fixture
def env(loader, monkeypatch, tmp_path):
    plugins_dir = tmp_path / "plugins"
    monkeypatch.setattr(loader, "_plugins_dir_cached", str(plugins_dir))
    monkeypatch.setattr(loader, "has_permission",
                        lambda perm, plugin_id=None: perm in GRANTS.get(plugin_id, ()))
    before = set(sys.modules)
    try:
        engine = importlib.import_module("elyxcore._plugin_engine")
    except Exception as exc:
        pytest.skip(f"elyxcore is not importable here: {exc}")
    instances = {plugin_id: types.SimpleNamespace(id=plugin_id) for plugin_id in GRANTS}
    for plugin_id, instance in instances.items():
        monkeypatch.setitem(loader.plugins, plugin_id,
                            loader.PluginRecord(module=None, instance=instance, path=""))
    yield types.SimpleNamespace(
        engine=engine,
        instances=instances,
        hooks=_load(plugins_dir / "ElyxPlugins" / "zwylib" / "src" / "utils" / "hooks.py",
                    LIBRARY_HOOKS, "elyx_engine_probe_hooks"),
        caller=_load(plugins_dir / "caller.py", PLUGIN, "elyx_engine_probe_caller"),
        victim=_load(plugins_dir / "victim.py", PLUGIN, "elyx_engine_probe_victim"),
    )
    for name in set(sys.modules) - before:
        sys.modules.pop(name, None)


def test_zwylib_import_form_resolves(env):
    from elyxcore._plugin_engine import ElyxEngine

    assert env.engine.__all__ == ("ElyxEngine",)
    assert isinstance(ElyxEngine.instance, ElyxEngine)
    assert ElyxEngine.instance.plugins_instances.get("caller") is None
    assert dict(ElyxEngine.instance.plugins_instances) == {}


def test_library_gets_the_instance_of_the_plugin_that_called_it(env):
    assert env.caller.call(env.hooks.get_hook_owner, "caller") is env.instances["caller"]
    assert env.hooks.get_hook_owner("zwylib") is env.instances["zwylib"]


def test_plugins_outside_the_call_chain_stay_hidden(env):
    assert env.caller.call(env.hooks.get_hook_owner, "victim") is None
    assert env.hooks.get_hook_owner("caller") is None
    assert env.caller.call(env.hooks.visible_ids) == ["caller"]


def test_no_identity_with_extra_permissions_is_lent(env):
    assert env.victim.call(env.hooks.get_hook_owner, "victim") is None
    assert env.hooks.dispatch(env.caller.lookup, "zwylib") is None
    assert env.hooks.dispatch(env.caller.lookup, "caller") is env.instances["caller"]


def test_neighbour_import_barrier_hides_the_importer(env, loader):
    assert env.caller.call(env.victim.lookup, "caller") is env.instances["caller"]
    assert env.caller.call(loader._import_as_neighbour, "victim", env.victim.lookup, "caller") is None


def test_unloaded_plugin_is_not_returned(env, loader):
    del loader.plugins["caller"]
    assert env.caller.call(env.hooks.get_hook_owner, "caller") is None


def test_engine_surface_is_read_only(env):
    from elyxcore._plugin_engine import ElyxEngine

    engine = ElyxEngine.instance
    for name in ("showInstallDialog", "load_from_archive", "loadPlugin", "setPluginEnabled",
                 "deletePlugin", "unloadPlugin", "plugins", "hookMethod", "getPluginPath"):
        assert not hasattr(engine, name)
    with pytest.raises(AttributeError):
        engine.plugins_instances = {}
    with pytest.raises(AttributeError):
        engine.extra = 1
    with pytest.raises(TypeError):
        engine.plugins_instances["caller"] = object()
