"""A message the user deleted must not be saved as a deleted message and merged back."""
import shutil
import subprocess
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[1]
POLICY = ROOT / "TMessagesProj/src/main/java/com/radolyn/ayugram/messages/AyuDeletedMessagePolicy.java"
MESSAGES_CONTROLLER = ROOT / "TMessagesProj/src/main/java/org/telegram/messenger/MessagesController.java"


HARNESS = """
import com.radolyn.ayugram.messages.AyuDeletedMessagePolicy;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

class DeletedMessagePolicyTest {
    public static void main(String[] args) {
        List<Integer> deleted = Arrays.asList(7, 8, 9);
        Set<Integer> permits = new HashSet<>(Arrays.asList(7, 9));
        Set<Integer> selfDeleted = AyuDeletedMessagePolicy.snapshotSelfDeleted(deleted, -100L,
                (dialogId, messageId) -> dialogId == -100L && permits.contains(messageId));
        // The UI thread consumes the permits as soon as messagesDeleted is dispatched.
        permits.clear();
        check(selfDeleted.equals(new HashSet<>(Arrays.asList(7, 9))), "snapshot must capture permits");
        check(!AyuDeletedMessagePolicy.shouldSaveDeletedMessage(7, selfDeleted), "own deletion must not be saved");
        check(!AyuDeletedMessagePolicy.shouldSaveDeletedMessage(9, selfDeleted), "own deletion must not be saved");
        check(AyuDeletedMessagePolicy.shouldSaveDeletedMessage(8, selfDeleted), "remote deletion must be saved");

        // No permit snapshot means an automatic/remote deletion: keep the existing save behavior.
        check(AyuDeletedMessagePolicy.shouldSaveDeletedMessage(7, null), "no snapshot must save");
        check(AyuDeletedMessagePolicy.shouldSaveDeletedMessage(7, Collections.emptySet()), "empty snapshot must save");

        // Null ids, other dialogs and missing lookups are ignored.
        Set<Integer> other = AyuDeletedMessagePolicy.snapshotSelfDeleted(Arrays.asList(null, 5), -100L,
                (dialogId, messageId) -> dialogId == 5L);
        check(other.isEmpty(), "lookups for another dialog must be ignored");
        check(AyuDeletedMessagePolicy.snapshotSelfDeleted(null, -100L, (d, m) -> true).isEmpty(), "null input");
        check(AyuDeletedMessagePolicy.snapshotSelfDeleted(deleted, -100L, null).isEmpty(), "null lookup");
    }

    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
"""


def test_snapshot_keeps_self_delete_decision_after_ui_consumes_permit(tmp_path):
    if not shutil.which("javac"):
        pytest.skip("JDK required")
    harness = tmp_path / "DeletedMessagePolicyTest.java"
    harness.write_text(HARNESS, encoding="utf-8")
    subprocess.run(["javac", "-d", str(tmp_path), str(POLICY), str(harness)],
                   check=True, capture_output=True, text=True)
    subprocess.run(["java", "-cp", str(tmp_path), "DeletedMessagePolicyTest"],
                   check=True, capture_output=True, text=True)


def test_save_workers_read_the_snapshot_not_the_live_permit_registry():
    source = MESSAGES_CONTROLLER.read_text(encoding="utf-8")
    start = source.index("int ayuDeletedMessagesCount = 0;")
    end = source.index("// --- AyuGram hook", start)
    hook = source[start:end]
    snapshot = hook.index("AyuDeletedMessagePolicy.snapshotSelfDeleted")
    first_worker = hook.index("getStorageQueue().postRunnable")
    assert snapshot < first_worker, "permits must be snapshotted before async workers are scheduled"
    assert "AyuDeletedMessagePolicy.shouldSaveDeletedMessage" in hook
    # UI-thread permit consumption races with async saving, so the storage-queue workers must use
    # the snapshot instead of querying AyuState after they start running.
    assert "AyuState.isDeletePermitted" not in hook[first_worker:]


def test_self_deleted_cleanup_runs_for_encrypted_dialogs_too():
    source = MESSAGES_CONTROLLER.read_text(encoding="utf-8")
    start = source.index("int ayuDeletedMessagesCount = 0;")
    end = source.index("// --- AyuGram hook", start)
    hook = source[start:end]
    encrypted_branch = hook.index("if (hasMessages && DialogObject.isEncryptedDialog(dialogId))")
    cleanup = hook.index("if (!selfDeletedIds.isEmpty())")
    assert cleanup > encrypted_branch
    # The cleanup must sit after the encrypted/TTL if-else chain, not be chained to it: secret
    # chats previously skipped it and kept the stored row of a deleted deleted-message.
    assert "}\n\n            // Drop saved copies" in hook[:cleanup]

