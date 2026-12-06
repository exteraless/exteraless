import os
import re

import pytest

import corpus

GATE = os.path.join(corpus.JAVA_ROOT, "app", "exteraless", "plugins", "PluginSinkGate.java")
STORAGE = os.path.join(corpus.JAVA_ROOT, "org", "telegram", "messenger", "MessagesStorage.java")
CONTROLLER = os.path.join(corpus.JAVA_ROOT, "org", "telegram", "messenger", "MessagesController.java")
DATABASE = os.path.join(corpus.JAVA_ROOT, "org", "telegram", "SQLite", "SQLiteDatabase.java")
STATEMENT = os.path.join(corpus.JAVA_ROOT, "org", "telegram", "SQLite", "SQLitePreparedStatement.java")


def _read(path):
    if not os.path.isfile(path):
        pytest.skip(f"missing {path}")
    with open(path, encoding="utf-8") as handle:
        return handle.read()


def _names(source, array):
    start = source.index(f"String[] {array} = {{")
    end = source.index("};", start)
    return re.findall(r'"([^"]+)"', source[start:end])


def _public_methods(source):
    return set(re.findall(r"^\s*public\s+(?:static\s+)?(?:final\s+)?(?:synchronized\s+)?"
                          r"(?:<[^>]+>\s+)?[\w.<>\[\], ?]+\s+(\w+)\s*\(", source, re.MULTILINE))


@pytest.fixture(scope="module")
def gate():
    return _read(GATE)


@pytest.mark.parametrize("array, path", [
    ("MESSAGE_STORAGE_READS", STORAGE),
    ("MESSAGE_CONTROLLER_READS", CONTROLLER),
    ("SQLITE_DATABASE_ACCESS", DATABASE),
])
def test_gated_methods_still_exist_as_public_methods(gate, array, path):
    names = _names(gate, array)
    assert names
    missing = sorted(set(names) - _public_methods(_read(path)))
    assert missing == []


def test_message_readers_cover_the_sync_and_queued_storage_getters(gate):
    names = set(_names(gate, "MESSAGE_STORAGE_READS"))
    assert {"getMessage", "getMessages", "getMessagesInternal"} <= names
    assert "loadMessages" in _names(gate, "MESSAGE_CONTROLLER_READS")
    assert {"queryFinalized", "executeFast", "executeInt"} <= set(
        _names(gate, "SQLITE_DATABASE_ACCESS"))


def test_statement_constructor_is_public_and_takes_the_database():
    source = _read(STATEMENT)
    assert re.search(r"public\s+SQLitePreparedStatement\s*\(\s*SQLiteDatabase\s+\w+\s*,\s*String\s+\w+\s*\)",
                     source)


def test_message_database_identity_fields_exist():
    source = _read(STORAGE)
    assert re.search(r"private\s+static\s+volatile\s+MessagesStorage\[\]\s+Instance\s*=", source)
    assert re.search(r"private\s+SQLiteDatabase\s+database\s*;", source)
    assert 'getDeclaredField("Instance")' in _read(GATE)
    assert 'getDeclaredField("database")' in _read(GATE)


def test_gate_is_installed_and_refuses_with_sqlite_exceptions(gate):
    install = gate[gate.index("public static synchronized void install()"):]
    install = install[:install.index("FileLog.d(")]
    assert "hookMessageDatabase()" in install
    refuse = gate[gate.index("private static void refuseFileAccess("):]
    refuse = refuse[:refuse.index("\n    }\n")]
    assert 'owner.startsWith("org.telegram.SQLite.")' in refuse
    assert "org.telegram.SQLite.SQLiteException" in refuse


def test_hot_sqlite_hooks_check_thread_marks_before_anything_else(gate):
    body = gate[gate.index("private static XC_MethodHook messageDatabaseHook("):]
    body = body[body.index("beforeHookedMethod"):]
    first = body[body.index("{") + 1:body.index("return;")]
    assert "PluginRuntime.current() == null && !PluginRuntime.isPythonActive()" in first
    assert "getStackTrace" not in first and "enterCheck" not in first
