"""Quick swipe must not jump from regular chats into the archive."""
import shutil
import subprocess
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "TMessagesProj/src/main/java/org/telegram/ui/ChatPullingDownDrawable.java"
HARNESS = ROOT / "tests/chats/QuickSwipeArchiveTest.java"


def test_quick_swipe_skips_archived_chats(tmp_path):
    if not shutil.which("javac"):
        pytest.skip("JDK required")
    source = SOURCE.read_text()
    start = source.index("    private static final int ARCHIVE_FOLDER_ID = 1;")
    end = source.index("    private TLRPC.TL_forumTopic getNextUnreadTopic")
    methods = source[start:end]
    path = tmp_path / "QuickSwipeArchiveTest.java"
    path.write_text(HARNESS.read_text().replace("// QUICK_SWIPE_METHODS", methods))
    subprocess.run(["javac", "-d", str(tmp_path), str(path)], check=True)
    subprocess.run(["java", "-cp", str(tmp_path), "QuickSwipeArchiveTest"], check=True)
