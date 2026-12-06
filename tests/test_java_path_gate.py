import os
import sys
import types

import pytest

from test_sdk_nx_port import load_module, loader, sdk  # noqa: F401


@pytest.fixture
def java_gate(loader, monkeypatch, tmp_path):
    files = tmp_path / "files"
    plugins = files / "plugins"
    for path in (plugins / ".data" / "p", plugins / ".data" / "other", plugins / "__pycache__",
                 plugins / "custom_client", tmp_path / "shared_prefs", tmp_path / "databases",
                 files / "chaquopy" / "lib"):
        path.mkdir(parents=True)

    file_utils = types.ModuleType("file_utils")
    file_utils.get_files_dir = lambda: str(files)

    def is_own_path(plugin_id, path):
        target = os.path.realpath(path)
        own = os.path.realpath(plugins / ".data" / plugin_id)
        return target == os.path.realpath(plugins / (plugin_id + ".py")) \
            or target == own or target.startswith(own + os.sep)

    file_utils._is_own_path = is_own_path
    monkeypatch.setitem(sys.modules, "file_utils", file_utils)
    gate = load_module(monkeypatch, "extera_utils.audit_gate")
    monkeypatch.setattr(gate, "_runtime_prefixes",
                        (os.path.realpath(plugins), os.path.realpath(files / "chaquopy")))

    def permission(path, write=False):
        return loader.java_path_permission("p", str(path), write)

    return types.SimpleNamespace(permission=permission, plugins=plugins, files=files, root=tmp_path)


def test_java_write_to_plugin_code_needs_hooks(java_gate):
    for target in (java_gate.plugins / "other.py", java_gate.plugins / "x.plugin",
                   java_gate.plugins / "p.py", java_gate.plugins / "__pycache__" / "a.pyc"):
        assert java_gate.permission(target, write=True) == "hooks"


def test_java_write_to_foreign_plugin_data_needs_hooks(java_gate):
    assert java_gate.permission(java_gate.plugins / ".data" / "other" / "s.json", write=True) == "hooks"


def test_java_write_into_the_runtime_needs_hooks(java_gate):
    assert java_gate.permission(java_gate.files / "chaquopy" / "lib" / "json.py", write=True) == "hooks"


def test_java_reads_of_runtime_and_own_files_stay_free(java_gate):
    assert java_gate.permission(java_gate.plugins / "other.py") is None
    assert java_gate.permission(java_gate.plugins / "p.py") is None
    assert java_gate.permission(java_gate.files / "chaquopy" / "lib" / "json.py") is None


def test_java_writes_of_plugin_data_stay_free(java_gate):
    assert java_gate.permission(java_gate.plugins / ".data" / "p" / "a.json", write=True) is None
    assert java_gate.permission(java_gate.plugins / "custom_client" / "icon.png", write=True) is None


def test_java_writes_outside_the_plugins_dir_keep_their_permission(java_gate):
    assert java_gate.permission(java_gate.root / "databases" / "own.db", write=True) == "files"
    assert java_gate.permission(java_gate.root / "shared_prefs" / "x.xml", write=True) == "hooks"
    assert java_gate.permission(java_gate.root / "elsewhere.bin", write=True) == "files"
