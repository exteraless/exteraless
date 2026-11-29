import abc
import contextlib
import importlib.util
import inspect
import sys
import threading
import types
from dataclasses import fields
from enum import Enum
from pathlib import Path

import pytest

import corpus


def load_module(monkeypatch, name):
    path = Path(corpus.PYTHON_ROOT, *name.split('.'))
    if path.is_dir():
        path = path / '__init__.py'
        search = [str(path.parent)]
    else:
        path = path.with_suffix('.py')
        search = None
    spec = importlib.util.spec_from_file_location(name, path, submodule_search_locations=search)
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
    loader = types.ModuleType('extera_utils.plugin_loader')
    loader.plugin_frame_owner = lambda: 'test_plugin'
    loader.java_runtime_mark = lambda owner: contextlib.nullcontext()
    loader.owner_of_function = lambda fn: None
    loader.caller_plugin_id = lambda: None
    loader.current_plugin_id = lambda: None
    loader.require_permission = lambda *args, **kwargs: None
    loader.plugin_files = lambda plugin_id: []
    loader.engine_java_class = lambda name: None
    loader.plain_java_class = lambda name: None
    monkeypatch.setitem(sys.modules, loader.__name__, loader)
    package.plugin_loader = loader
    for name in ('lifecycle', 'text_formatting', 'classes', 'metadata_parser', 'get_caller'):
        setattr(package, name, load_module(monkeypatch, 'extera_utils.' + name))
    for name in ('ui', 'android_utils', 'client_utils', 'base_plugin', 'ui.settings',
                 'markdown_utils', 'file_utils', 'intents'):
        load_module(monkeypatch, name)
    return types.SimpleNamespace(
        package=package,
        loader=loader,
        lifecycle=package.lifecycle,
        text=package.text_formatting,
        classes=package.classes,
        metadata=package.metadata_parser,
        caller=package.get_caller,
        android=sys.modules['android_utils'],
        client=sys.modules['client_utils'],
        base=sys.modules['base_plugin'],
        settings=sys.modules['ui.settings'],
        markdown=sys.modules['markdown_utils'],
        files=sys.modules['file_utils'],
        intents=sys.modules['intents'],
    )


def test_sdk_version_exports(monkeypatch):
    version = load_module(monkeypatch, '_sdk_version')
    assert version.__version__ == '1.4.6.5'
    assert version.version_str == '1.4.6.5'
    assert version.version == (1, 4, 6, 5)


def test_menu_item_data_on_long_click(env):
    data = env.base.MenuItemData('MAIN_MENU', 'Text', lambda ctx: None)
    assert data.on_long_click is None
    handler = lambda ctx: None
    assert env.base.MenuItemData('MAIN_MENU', 'Text', None, on_long_click=handler).on_long_click is handler


def test_add_menu_item_passes_long_click_only_when_present(env, monkeypatch):
    calls = []

    def add_menu_item(plugin_id, meta_json, on_click, *rest):
        calls.append((plugin_id, on_click, rest))
        return 'item_%d' % len(calls)

    monkeypatch.setattr(env.base, 'PythonBridge', types.SimpleNamespace(addMenuItem=add_menu_item))
    plugin = env.base.BasePlugin()
    plugin._exteraless_attach('menu_plugin')
    click = lambda ctx: None
    long_click = lambda ctx: None
    assert plugin.add_menu_item(env.base.MenuItemData('MAIN_MENU', 'A', click)) == 'item_1'
    assert plugin.add_menu_item(env.base.MenuItemData('MAIN_MENU', 'B', click,
                                                      on_long_click=long_click)) == 'item_2'
    assert calls[0] == ('menu_plugin', click, ())
    assert calls[1] == ('menu_plugin', click, (long_click,))


def test_logger_setter_overrides_default(env):
    plugin = env.base.BasePlugin()
    custom = object()
    plugin.logger = custom
    assert plugin.logger is custom


def test_stop_event_getter_and_setter(env):
    plugin = env.base.BasePlugin()
    event = plugin.stop_event
    assert isinstance(event, threading.Event)
    assert plugin.stop_event is event
    replacement = threading.Event()
    plugin.stop_event = replacement
    assert plugin.stop_event is replacement
    del plugin.stop_event
    assert plugin.stop_event is not replacement


def test_hook_result_error_slot(env):
    assert env.base.HookResult().error is None
    failure = RuntimeError('x')
    assert env.base.HookResult(error=failure).error is failure


def test_xposed_hook_abc_and_enums(env):
    base = env.base
    assert isinstance(base.XposedHook, abc.ABCMeta)
    assert isinstance(base.MethodReplacement(), base.XposedHook)
    assert isinstance(base.MethodHook(), base.XposedHook)
    assert issubclass(base.IntentHookType, Enum)
    assert base.IntentHookType.BEFORE.value == 0 and base.IntentHookType.AFTER.value == 1


def test_plugin_metadata_and_error(env):
    meta = env.base.PluginMetadata(id='x', name='X')
    assert meta.id == 'x' and meta.name == 'X' and meta.requirements == []
    assert env.base.PluginMetadata().requirements is not env.base.PluginMetadata().requirements
    error = env.base.PluginError('boom', 'pid')
    assert isinstance(error, Exception) and str(error) == 'boom' and error.plugin_id == 'pid'
    assert env.base.PluginError().plugin_id is None


def test_partial_chain_wraps_java_chain(env):
    proceeded = []
    java = types.SimpleNamespace(
        getThisObject=lambda: 'this',
        getCaller=lambda: 'caller',
        getArgs=lambda: ('a', 'b'),
        arg=lambda index: ('a', 'b')[index],
        proceed=lambda *args: proceeded.append(args) or 'result',
        throwToCaller=lambda throwable: proceeded.append(('throw', throwable)),
    )
    chain = env.base.PartialChain(java)
    assert chain.this_object == 'this' and chain.caller == 'caller'
    assert chain.args == ['a', 'b'] and chain.arg(1) == 'b'
    assert chain.proceed() == 'result' and chain.proceed(1, 2) == 'result'
    assert proceeded == [(), ([1, 2],)]
    assert chain.threw is False
    chain.throw_to_caller('t')
    assert chain.threw is True


@pytest.mark.parametrize('method', ['hook_call_site', 'hook_field_read', 'hook_field_write',
                                    'hook_string_constant', 'hook_return_value'])
def test_partial_hooks_raise_plugin_error(env, method):
    plugin = env.base.BasePlugin()
    with pytest.raises(env.base.PluginError):
        getattr(plugin, method)()
    assert plugin.unhook_partial(object()) is None


def test_hook_filters_list_form_and_after_routing(env):
    base = env.base
    first = base.HookFilter.ArgumentIsNull(0)
    second = base.HookFilter.ResultNotNull()

    class Handler(base.MethodHook):
        @base.hook_filters([first, second])
        def before_hooked_method(self, param):
            pass

        @base.hook_filters(second)
        def after_hooked_method(self, param):
            pass

    assert Handler.before_hooked_method.__hook_filters__['filters'] == [first, second]
    declared = base._handler_declared_filters(Handler())
    assert declared['before'] == [first, second]
    assert declared['after'] == [second]


def test_hook_filter_data_and_empty_or(env):
    base = env.base
    data = base.HookFilter.ArgumentIsNull(2).filter_data
    assert isinstance(data, base.HookFilterData)
    assert data.filter_data is data
    assert data.arg_index == 2
    assert data.to_dict()['index'] == 2
    assert base.HookFilterData(filter_type='').to_java_filter() is None
    assert base.HookFilter.Or() is None
    assert base.HookFilter.or_() is None
    combined = base.HookFilter.Or(base.HookFilter.ResultIsNull())
    assert combined.to_dict()['type'] == 'or' and len(combined.to_dict()['filters']) == 1


def test_account_scope_is_hook_scope(env):
    client = env.client
    assert client.account_scope is client.hook_scope
    with client.account_scope(4):
        assert client.get_hook_account() == 4


def test_run_on_queue_returns_managed_callback(env, monkeypatch):
    client = env.client
    queued, calls, names = [], [], []
    queue = object()
    monkeypatch.setattr(client, 'get_queue_by_name', lambda name: (names.append(name), queue)[1])
    monkeypatch.setattr(client, '_plugin_services', lambda: types.SimpleNamespace(
        postRunnable=lambda *args: queued.append(args)))
    result = client.run_on_queue(lambda: calls.append(1), queue_name=client.GLOBAL_QUEUE, delay=5)
    assert isinstance(result, env.lifecycle.ManagedCallback)
    assert callable(result.cancel)
    assert names == [client.GLOBAL_QUEUE]
    assert queued[0][0] is queue and queued[0][2] == 5
    queued[0][1]()
    assert calls == [1]


def test_queue_name_constants(env):
    client = env.client
    assert client.STAGE_QUEUE == 'stageQueue'
    assert client.GLOBAL_QUEUE == 'globalQueue'
    assert client.CACHE_CLEAR_QUEUE == 'cacheClearQueue'
    assert client.SEARCH_QUEUE == 'searchQueue'
    assert client.PHONE_BOOK_QUEUE == 'phoneBookQueue'
    assert client.THEME_QUEUE == 'themeQueue'
    assert client.EXTERNAL_NETWORK_QUEUE == 'externalNetworkQueue'
    assert client.PLUGINS_QUEUE == 'pluginsQueue'
    assert inspect.signature(client.get_queue_by_name).parameters['queue_name'].default == 'pluginsQueue'


def test_on_long_click_listener_consumes_when_fn_returns_none(env):
    listener = env.android.OnLongClickListener
    assert listener(lambda view: None).onLongClick(object()) is True
    assert listener(lambda view: False).onLongClick(object()) is False
    assert listener(lambda view: 1).onLongClick(object()) is True


def test_selector_positional_order(env):
    selector = env.settings.Selector('key', 'Text', 1, ['a', 'b'], 'icon_name')
    assert selector.icon == 'icon_name' and selector.subtext is None
    names = [item.name for item in fields(env.settings.Selector)]
    assert names.index('icon') < names.index('subtext')


def test_settings_type_attributes(env):
    s = env.settings
    instances = {
        'header': s.Header('h'),
        'divider': s.Divider(),
        'switch': s.Switch('k', 'Text', False),
        'selector': s.Selector('k', 'Text', 0, ['a']),
        'input': s.Input('k', 'Text'),
        'text': s.Text('Text'),
        'edit_text': s.EditText('k', 'Hint'),
        'custom': s.Custom(),
    }
    for expected, item in instances.items():
        assert item.type == expected


def test_input_and_edit_text_defaults(env):
    assert env.settings.Input('k', 'Text').default == ''
    edit = env.settings.EditText('k', 'Hint')
    assert edit.max_length == 256 and edit.default == ''


def test_simple_setting_factory_release_and_call(env):
    s = env.settings
    sub = lambda: []
    factory = s.SimpleSettingFactory(create_view=lambda ctx: None, bind_view=lambda *a: None,
                                     on_click=lambda *a: None, on_long_click=lambda *a: None)
    custom = factory(1, 2, create_sub_fragment=sub)
    assert isinstance(custom, s.Custom)
    assert custom.factory is factory and custom.factory_args == (1, 2)
    assert custom.create_sub_fragment is sub
    assert factory().factory_args is None
    factory.release()
    assert factory.create_view is None and factory.bind_view is None
    assert factory.on_click is None and factory.on_long_click is None


def test_simple_setting_factory_build_view_uses_args(env):
    s = env.settings
    seen = []
    view = object()
    factory = s.SimpleSettingFactory(create_view=lambda ctx: view,
                                     bind_view=lambda v, item, divider: seen.append((v, item, divider)),
                                     create_item=lambda plugin, setting, args: args)
    assert factory.build_view('ctx', True, args=('x',)) is view
    assert seen == [(view, ('x',), True)]


def test_markdown_utils_parsed_message(env):
    md = env.markdown
    parsed = md.parse_markdown('**bold _it_** \\*x\\*')
    assert isinstance(parsed, md.ParsedMessage)
    assert parsed.text == 'bold it *x*'
    assert [(e.type, e.offset, e.length) for e in parsed.entities] == [
        (env.text.TLEntityType.BOLD, 0, 7), (env.text.TLEntityType.ITALIC, 5, 2)]
    assert all(isinstance(e, env.text.RawEntity) for e in parsed.entities)
    text, entities = parsed
    assert text == parsed.text and entities == parsed.entities
    assert str(parsed) == parsed.text
    assert md.parse_markdown('> quote').text == '> quote'


def test_markdown_utils_links_and_pre(env):
    md = env.markdown
    link = md.parse_markdown('[l](https://x.y)').entities[0]
    assert link.type is env.text.TLEntityType.TEXT_LINK and link.url == 'https://x.y'
    pre = md.parse_markdown('```py\ncode```')
    assert pre.text == 'code' and pre.entities[0].language == 'py'


def test_text_formatting_html_round_trip(env):
    html = env.text.HTML
    parsed = html.parse('<b>a<i>b</i></b> &lt;c&gt;')
    assert parsed['message'] == 'ab <c>'
    assert [(e.type.name, e.offset, e.length) for e in parsed['entities']] == [
        ('BOLD', 0, 2), ('ITALIC', 1, 1)]
    assert html.unparse(parsed['message'], parsed['entities']).startswith('<b>a<i>b</i></b>')


def test_text_formatting_markdown_round_trip(env):
    markdown = env.text.Markdown
    source = '*a* _b_ ~c~ ||d|| `e`'
    parsed = markdown.parse(source)
    assert parsed['message'] == 'a b c d e'
    assert [e.type.name for e in parsed['entities']] == [
        'BOLD', 'ITALIC', 'STRIKETHROUGH', 'SPOILER', 'CODE']
    assert markdown.unparse(parsed['message'], parsed['entities']) == source
    assert markdown.parse('\\*x\\*') == {'message': '*x*', 'entities': []}
    quote = markdown.parse('> q\nx')
    assert quote['message'] == 'q\nx' and quote['entities'][0].type.name == 'BLOCKQUOTE'


@pytest.mark.parametrize('mode', [None, ''])
def test_parse_text_falsy_parse_mode(env, mode):
    assert env.text.parse_text('<b>x</b>', mode) == {'message': '<b>x</b>', 'entities': []}
    assert env.text.parse_text('<b>x</b>', mode, is_caption=True) == {'caption': '<b>x</b>', 'entities': []}
    assert env.text.parse_raw('<b>x</b>', mode) == ('<b>x</b>', [])


def test_tl_entity_type_enum(env):
    assert issubclass(env.text.TLEntityType, Enum)
    assert env.text.TLEntityType.BOLD.value == 'bold'


def test_files_controller_place_enum(env):
    place = env.files.FilesController.Place
    assert issubclass(place, Enum)
    assert place.UNKNOWN.value == 1 and place.ChatActivity.value == 2
    assert place._lookup('ChatActivity') is place.ChatActivity
    assert place._lookup('Place.SharedMediaLayout') is place.SharedMediaLayout
    assert place._lookup(5) is place.SearchDownloadsContainer
    assert place._lookup('nonsense') is place.UNKNOWN
    assert place._lookup(None) is place.UNKNOWN


def test_files_controller_on_click_args_attr_and_dict(env):
    controller = env.files.FilesController
    args = controller.OnClickArgs(place=controller.Place.ChatActivity, file='f', file_name='n',
                                  message='m', activity='a', _extra={'extra': 1})
    assert args.file == 'f' and args['file'] == 'f'
    assert args['file_name'] == 'n' and args.get('parent_fragment') is None
    assert args['extra'] == 1 and args.get('missing', 'd') == 'd'
    assert 'file' in args
    with pytest.raises(KeyError):
        args['missing']


def test_handler_info_positional_order(env):
    info_cls = env.intents.IntentsManager.HandlerInfo
    names = [item.name for item in fields(info_cls)]
    assert names == ['callback', 'scheme', 'host', 'path', 'required_path_args_names', 'priority',
                     'action', 'whitelist_flags', 'blacklist_flags', 'type', 'categories']
    callback = lambda *a: None
    info = info_cls(callback, 'tg', 'resolve', 'p')
    assert info.callback is callback and info.scheme == 'tg' and info.host == 'resolve' and info.path == 'p'
    assert info.priority == 0


def test_intents_manager_parse(env):
    parse = env.intents.IntentsManager.parse
    assert parse('tg://resolve') == {'scheme': 'tg', 'host': 'resolve'}
    assert parse('https://t.me/a/b?x=1') == {'scheme': 'https', 'host': 't.me', 'path': 'a/b?x=1',
                                             'query': 'x=1'}
    with pytest.raises(ValueError):
        parse('no-scheme')


def test_classes_jhelper_aliases(env):
    c = env.classes
    assert c.JHelper.Field is c.jfield
    assert c.JHelper.GetMethod is c.jgetmethod
    assert c.JHelper.SetMethod is c.jsetmethod
    assert c.JHelper.ClassBuilder is c.jclassbuilder
    assert c.JHelper.MVELMethod is c.jMVELmethod
    assert c.JHelper.Override is c.joverride


def test_classes_jfield_camel_case_accessors(env):
    c = env.classes

    class Holder:
        refresh_interval = c.jfield('int', 5, methods=[c.jgetmethod(), c.jsetmethod()])
        enabled = c.jfield('boolean', True, methods=[c.jgetmethod()])

    assert isinstance(Holder.__dict__['refresh_interval'], c.JField)
    spec = Holder.__dict__['refresh_interval'].to_spec()
    assert spec['initial'] == 5
    assert [m['name'] for m in spec['methods']] == ['getRefreshInterval', 'setRefreshInterval']
    assert Holder.__dict__['enabled'].to_spec()['methods'][0]['name'] == 'isEnabled'
    holder = Holder()
    assert holder.refresh_interval == 5
    holder.refresh_interval = 7
    assert holder.refresh_interval == 7


def test_classes_jmvel_method_and_classbuilder(env):
    c = env.classes
    method = c.jMVELmethod(code='return 1;', return_type='int', name='one')
    assert isinstance(method, c.JMvelMethod)
    key, entry = method.to_spec('one')
    assert entry['mvel'] == 'return 1;' and entry['return'] == 'int' and key.startswith('one|')

    def build(builder):
        return builder

    assert c.jclassbuilder(build) is build
    assert build.__extera_java__['kind'] == 'classbuilder'
    assert c.jclassbuilder()(build) is build


def test_classes_peer_helpers(env):
    c = env.classes
    assert c.collect_peers() is None
    assert c.release_plugin('nobody') == 0
    assert c.release_plugin() >= 0


def test_elyxcore_submodules(env):
    import importlib
    assets = importlib.import_module('elyxcore.assets')
    localization = importlib.import_module('elyxcore.localization')
    settings = importlib.import_module('elyxcore.settings')
    utils = importlib.import_module('elyxcore.utils')
    assert hasattr(assets, 'Assets') and hasattr(assets, 'AssetNotFoundException')
    assert hasattr(localization, 'Strings') and hasattr(localization, 'DEFAULT_LOCALE')
    assert hasattr(settings, 'SettingsController')
    assert callable(utils.gen) and callable(utils.safe_func)
    plural = localization.Strings.pluralization_string
    words = ['яблоко', 'яблока', 'яблок']
    assert plural(1, words) == '1 яблоко'
    assert plural(3, words) == '3 яблока'
    assert plural(11, words) == '11 яблок'
    assert plural(22, words) == '22 яблока'
    assert plural(5, 'x') == '5 x'


def test_get_caller_plugin_id(env):
    caller = env.caller
    assert caller._plugin_id_from_location('/data/plugins/my_plugin.py') == 'my_plugin'
    assert caller._plugin_id_from_location('/x/.elyx_extracted/elyx_id/mod.py') == 'elyx_id'
    assert caller._plugin_id_from_location('', 'ElyxPlugins.foo.bar') == 'foo'
    assert caller._plugin_id_from_location('', 'extera_plugin_baz') == 'baz'

    def sample():
        pass

    prefix, plugin_id = caller.get_plugin_id(sample)
    assert plugin_id == 'test_sdk_1465_parity'
    assert prefix.startswith('[test_sdk_1465_parity.py:sample:')


def test_metadata_parser_get_metadata(env, tmp_path):
    source = tmp_path / 'plugin.py'
    source.write_text('__id__ = "demo"\n__name__ = "Demo"\n__min_version__ = "11.12.0"\n'
                      '__requirements__ = ["a", "b"]\nx = 1\n', encoding='utf-8')
    meta = env.metadata.get_metadata(str(source))
    assert meta['id'] == 'demo' and meta['name'] == 'Demo'
    assert meta['app_version'] == '>=11.12.0' and 'min_version' not in meta
    assert meta['requirements'] == 'a,b'


def test_lifecycle_plugin_context(env):
    lifecycle = env.lifecycle
    with lifecycle.plugin_context('unknown_plugin_1465') as scope:
        assert scope is None
    owned = lifecycle.ensure('ctx_plugin_1465')
    try:
        with lifecycle.plugin_context('ctx_plugin_1465') as scope:
            assert scope is owned
            assert lifecycle.get_scope() is owned
        assert lifecycle.get_scope() is not owned
    finally:
        lifecycle.stop('ctx_plugin_1465')


_SCOPE_ID = 'test_sdk_1465_parity'


def test_click_listeners_do_not_pin_closures(env):
    import gc
    import weakref
    lifecycle = env.lifecycle
    scope = lifecycle.begin(_SCOPE_ID)
    try:
        calls = []

        class Payload:
            pass

        payload = Payload()
        ref = weakref.ref(payload)

        def on_click(view, payload=payload):
            calls.append(view)

        click = env.android.OnClickListener(on_click)
        long_click = env.android.OnLongClickListener(lambda view: calls.append(('long', view)))
        assert isinstance(click._exteraless_fn, lifecycle.ManagedCallback)
        assert click._exteraless_fn.scope is scope
        assert scope._callbacks == {}
        click.onClick('v')
        assert long_click.onLongClick('w') is True
        assert calls == ['v', ('long', 'w')]
        del on_click, payload, click
        gc.collect()
        assert ref() is None
        survivor = env.android.OnClickListener(lambda view: calls.append('late'))
        late_long = env.android.OnLongClickListener(lambda view: calls.append('late_long'))
        scope.close()
        survivor.onClick('x')
        late_long.onLongClick('y')
        env.android.OnClickListener(lambda view: calls.append('after')).onClick('z')
        assert calls == ['v', ('long', 'w')]
    finally:
        lifecycle.stop(_SCOPE_ID)


def test_request_callback_does_not_pin_and_suppresses_after_close(env):
    import gc
    import weakref
    lifecycle = env.lifecycle
    scope = lifecycle.begin(_SCOPE_ID)
    try:
        got = []

        class Payload:
            pass

        payload = Payload()
        ref = weakref.ref(payload)
        callback = env.client.RequestCallback(lambda r, e, payload=payload: got.append((r, e)), account=0)
        assert isinstance(callback._fn, lifecycle.ManagedCallback)
        assert scope._callbacks == {}
        del payload, callback
        gc.collect()
        assert ref() is None
        answered = env.client.RequestCallback(lambda r, e: got.append((r, e)), account=0)
        answered.run('resp', None)
        late = env.client.RequestCallback(lambda r, e: got.append(('late', r)), account=0)
        scope.close()
        late.run('resp', None)
        assert got == [('resp', None)]
    finally:
        lifecycle.stop(_SCOPE_ID)


def test_start_observing_is_cleaned_up_on_unload(env, monkeypatch):
    lifecycle = env.lifecycle
    scope = lifecycle.begin(_SCOPE_ID)
    events = []

    class Center:
        def __init__(self, account):
            self.account = account

        def addObserver(self, observer, notification_id):
            events.append(('add', self.account, notification_id))

        def removeObserver(self, observer, notification_id):
            events.append(('remove', self.account, notification_id))

    monkeypatch.setattr(env.client, 'get_notification_center', lambda account=None: Center(account))

    class Delegate(env.client.NotificationCenterDelegate):
        def didReceivedNotification(self, id, account, args):
            pass

    try:
        delegate = Delegate()
        delegate.start_observing(5, account=1)
        delegate.start_observing(6, account=2)
        delegate.start_observing(7, account=1)
        delegate.start_observing(7, account=1)
        delegate.stop_observing(7, account=1)
        assert len(scope._cleanups) == 2
        assert events[-1] == ('remove', 1, 7)
        del events[:]
        lifecycle.stop(_SCOPE_ID)
        assert sorted(events) == [('remove', 1, 5), ('remove', 2, 6)]
        assert delegate.__dict__['_exteraless_observers'] == {}
    finally:
        lifecycle.stop(_SCOPE_ID)
