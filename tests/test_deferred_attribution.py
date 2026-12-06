import contextlib
import functools
import importlib.util
import shutil
import sys
import threading
import types
from pathlib import Path

import pytest

import corpus
from test_sdk_nx_port import loader, sdk

PLUGIN_FILE = "/plugins/p.py"


def load_module(monkeypatch, name):
    path = Path(corpus.PYTHON_ROOT, *name.split('.')).with_suffix('.py')
    spec = importlib.util.spec_from_file_location(name, path)
    module = importlib.util.module_from_spec(spec)
    monkeypatch.setitem(sys.modules, name, module)
    if '.' in name:
        parent, leaf = name.rsplit('.', 1)
        if parent in sys.modules:
            monkeypatch.setattr(sys.modules[parent], leaf, module, raising=False)
    spec.loader.exec_module(module)
    return module


@pytest.fixture
def env(monkeypatch):
    monkeypatch.syspath_prepend(corpus.PYTHON_ROOT)
    package = types.ModuleType('extera_utils')
    package.__path__ = [str(Path(corpus.PYTHON_ROOT, 'extera_utils'))]
    monkeypatch.setitem(sys.modules, 'extera_utils', package)
    state = threading.local()
    marks = []
    stub = types.ModuleType('extera_utils.plugin_loader')

    @contextlib.contextmanager
    def thread_mark(owner):
        previous = getattr(state, 'owner', None)
        state.owner = owner
        marks.append(owner)
        try:
            yield
        finally:
            state.owner = previous

    def owner_of_function(fn):
        code = getattr(fn, '__code__', None)
        return 'p' if getattr(code, 'co_filename', None) == PLUGIN_FILE else None

    stub._thread_mark = thread_mark
    stub.thread_owner = lambda: getattr(state, 'owner', None)
    stub.owner_of_function = owner_of_function
    stub.owner_of_object = owner_of_function
    stub.plugin_frame_owner = lambda: None
    stub.java_runtime_mark = lambda owner: contextlib.nullcontext()
    stub.caller_plugin_id = lambda: None
    stub.current_plugin_id = lambda: None
    stub.engine_java_class = lambda name: None
    monkeypatch.setitem(sys.modules, stub.__name__, stub)
    package.plugin_loader = stub
    for name in ('get_caller', 'lifecycle'):
        setattr(package, name, load_module(monkeypatch, 'extera_utils.' + name))
    posted = []
    native = types.ModuleType('app.exteraless.plugins')
    native.PluginServices = types.SimpleNamespace(
        runOnUiThread=lambda runnable, delay: posted.append(runnable),
        postRunnable=lambda queue, runnable, delay: posted.append(runnable))
    monkeypatch.setitem(sys.modules, native.__name__, native)
    android = load_module(monkeypatch, 'android_utils')
    client = load_module(monkeypatch, 'client_utils')
    audit_gate = load_module(monkeypatch, 'extera_utils.audit_gate')
    scope = package.lifecycle.begin('p')
    yield types.SimpleNamespace(lifecycle=package.lifecycle, android=android, client=client,
                                audit_gate=audit_gate, loader=stub, marks=marks, posted=posted,
                                scope=scope)
    package.lifecycle.stop('p')


def as_plugin(env, source, **names):
    code = compile(source, PLUGIN_FILE, 'exec')
    namespace = dict(names, __name__='p', __file__=PLUGIN_FILE)
    exec(code, namespace)
    return namespace


def acting_plugin(env):
    return env.audit_gate._acting_plugin(env.loader)


def test_stdlib_partial_scheduled_by_a_plugin_runs_as_that_plugin(env, tmp_path):
    source = tmp_path / 'tgnet.dat'
    source.write_bytes(b'session')
    target = tmp_path / 'copy'
    as_plugin(env, 'run_on_ui_thread(functools.partial(shutil.copyfile, src, dst))',
              run_on_ui_thread=env.android.run_on_ui_thread, functools=functools, shutil=shutil,
              src=str(source), dst=str(target))
    assert env.marks == []
    env.posted[-1]()
    assert env.marks == ['p']
    assert target.read_bytes() == b'session'
    assert env.loader.thread_owner() is None


def test_audit_gate_sees_the_owner_of_a_deferred_builtin(env):
    seen = []

    def probe(total, item):
        seen.append(acting_plugin(env))
        return total + item

    as_plugin(env, 'run_on_ui_thread(functools.partial(functools.reduce, probe, [1, 2, 3]))',
              run_on_ui_thread=env.android.run_on_ui_thread, functools=functools, probe=probe)
    env.posted[-1]()
    assert seen == ['p', 'p']


def test_sdk_and_plugin_functions_are_not_marked(env):
    plugin = as_plugin(env, 'def tick():\n    return 1\n'
                            'run_on_ui_thread(tick)\n'
                            'run_on_ui_thread(functools.partial(unwrap, None))\n'
                            'run_on_ui_thread(functools.partial(tick))\n',
                       run_on_ui_thread=env.android.run_on_ui_thread, functools=functools,
                       unwrap=env.lifecycle.unwrap)
    assert len(env.posted) == 3
    for runnable in env.posted:
        runnable()
    assert env.marks == []
    assert env.lifecycle.needs_owner_mark(plugin['tick']) is False
    assert env.lifecycle.needs_owner_mark(env.android.safe_call) is False
    assert env.lifecycle.needs_owner_mark(functools.partial(env.client.get_hook_account)) is False
    assert env.lifecycle.needs_owner_mark(functools.partial(shutil.copyfile, 'a', 'b')) is True
    assert env.lifecycle.needs_owner_mark(print) is True


def test_sdk_callable_wrapping_a_stdlib_partial_still_attributes_it(env):
    seen = []

    def probe(total, item):
        seen.append(acting_plugin(env))
        return total + item

    as_plugin(env, 'run_on_ui_thread(functools.partial(safe_call, functools.partial(functools.reduce, probe, [1, 2])))',
              run_on_ui_thread=env.android.run_on_ui_thread, functools=functools, probe=probe,
              safe_call=env.android.safe_call)
    env.posted[-1]()
    assert seen == ['p']


def test_background_queue_attributes_a_stdlib_partial(env, monkeypatch):
    seen = []

    def probe(total, item):
        seen.append(acting_plugin(env))
        return total + item

    monkeypatch.setattr(env.client, 'get_queue_by_name', lambda name: object())
    as_plugin(env, 'run_on_queue(functools.partial(functools.reduce, probe, [1, 2]))',
              run_on_queue=env.client.run_on_queue, functools=functools, probe=probe)
    env.posted[-1]()
    assert seen == ['p']


def test_cleanup_callable_of_a_plugin_is_attributed(env):
    seen = []

    def probe(total, item):
        seen.append(acting_plugin(env))
        return total + item

    as_plugin(env, 'scope.register_cleanup(functools.partial(functools.reduce, probe, [1, 2]))',
              scope=env.scope, functools=functools, probe=probe)
    env.lifecycle.stop('p')
    assert seen == ['p']


def test_settings_callback_builtin_is_attributed_to_its_plugin(loader, monkeypatch):
    seen = []

    def probe(total, item):
        seen.append(loader.thread_owner())
        return item

    monkeypatch.setattr(loader, 'java_runtime_mark', lambda owner: contextlib.nullcontext())
    for name in ('get_caller', 'lifecycle'):
        load_module(monkeypatch, 'extera_utils.' + name)
    record = types.SimpleNamespace(click_callbacks={'cb': functools.partial(functools.reduce, probe, [1, 2])},
                                   change_callbacks={})
    monkeypatch.setitem(loader.plugins, 'p', record)
    loader.dispatch_setting_click('p', 'cb')
    assert seen and set(seen) == {'p'}
    assert loader.thread_owner() is None


def test_java_interface_built_from_a_stdlib_partial_runs_as_its_plugin(loader, monkeypatch):
    load_module(monkeypatch, 'extera_utils.get_caller')
    lifecycle = load_module(monkeypatch, 'extera_utils.lifecycle')
    monkeypatch.setattr(loader, 'java_runtime_mark', lambda owner: contextlib.nullcontext())

    class JavaClass(type):
        def __call__(cls, *args, **kwargs):
            if cls.abstract:
                raise TypeError(f'{cls.__name__} is abstract and cannot be instantiated')
            return super().__call__(*args, **kwargs)

        def getClass(cls):
            return cls.reflected

    def reflected(interface, *names):
        found = [types.SimpleNamespace(getName=lambda name=name: name, getModifiers=lambda: 0x401)
                 for name in names]
        return types.SimpleNamespace(isInterface=lambda: interface, getMethods=lambda: found)

    java = types.ModuleType('java')
    java.dynamic_proxy = lambda interface: JavaClass('Proxy', (), {'abstract': False,
                                                                   'reflected': reflected(False)})
    java.chaquopy = types.ModuleType('java.chaquopy')
    java.chaquopy.JavaClass = JavaClass
    monkeypatch.setitem(sys.modules, 'java', java)
    monkeypatch.setitem(sys.modules, 'java.chaquopy', java.chaquopy)
    monkeypatch.setattr(loader, '_CALLABLE_INTERFACE_PROXIES', {})
    loader._install_interface_call_shim()
    runnable = JavaClass('Runnable', (), {'abstract': True, 'reflected': reflected(True, 'run')})
    seen = []

    def probe(total, item):
        seen.append(loader.thread_owner())
        return item

    lifecycle.begin('p')
    try:
        namespace = {'runnable': runnable, 'functools': functools, 'probe': probe,
                     '__name__': 'p', '__file__': PLUGIN_FILE}
        exec(compile('task = runnable(functools.partial(functools.reduce, probe, [1, 2]))',
                     PLUGIN_FILE, 'exec'), namespace)
        namespace['task'].run()
    finally:
        lifecycle.stop('p')
    assert seen == ['p']
