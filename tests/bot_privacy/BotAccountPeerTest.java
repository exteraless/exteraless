import java.util.HashSet;

class BotAccountPeerTest {
    static final class DialogObject {
DIALOG_OBJECT_METHODS
    }

    static final HashSet<String> approvedSends = new HashSet<>();
    static boolean enabled() { return true; }
    static String stamp(int account, long peer) { return account + ":" + peer; }

    static boolean routes(int account, long peer) {
GUARD_SEND_CHECK
        return true;
    }

    public static void main(String[] args) {
        long[] ignored = {
                0L,
                -100L,
                -1001234567890L,
                DialogObject.makeEncryptedDialogId(1L),
                DialogObject.makeEncryptedDialogId(123456789L),
                DialogObject.makeEncryptedDialogId(0xffffffffL),
                DialogObject.makeFolderDialogId(0),
                DialogObject.makeFolderDialogId(1),
        };
        for (long peer : ignored) {
            if (routes(0, peer)) throw new AssertionError("Bot routing intercepted a non-user dialog " + peer);
        }
        long[] users = {1L, 777000L, 5000000000L, 0x3fffffffffffffffL & ~0x2000000000000000L};
        for (long peer : users) {
            if (!routes(0, peer)) throw new AssertionError("Bot routing skipped a user dialog " + peer);
        }
        approvedSends.add(stamp(0, 42L));
        if (routes(0, 42L)) throw new AssertionError("Approved bot was checked again");
        if (!routes(1, 42L)) throw new AssertionError("Approval leaked to another account");
        System.out.println("BotAccountPeer: all cases passed");
    }
}
