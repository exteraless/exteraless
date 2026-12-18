import java.util.ArrayList;
import java.util.HashMap;
import java.util.TreeMap;

class QuickSwipeArchiveTest {

    static class TLRPC {
        static class Dialog {
            final long id;
            final int unread_count;
            final int folder_id;

            Dialog(long id, int unread_count, int folder_id) {
                this.id = id;
                this.unread_count = unread_count;
                this.folder_id = folder_id;
            }
        }

        static class Chat {
            final boolean megagroup;
            final ArrayList<String> restriction_reason = new ArrayList<>();

            Chat(boolean megagroup) {
                this.megagroup = megagroup;
            }
        }
    }

    static class DialogObject {
        static boolean isChannel(TLRPC.Dialog dialog) {
            return dialog.id < 0;
        }
    }

    static class UserConfig {
        static int selectedAccount;
    }

    static class AccountInstance {
        static final AccountInstance INSTANCE = new AccountInstance();

        static AccountInstance getInstance(int account) {
            return INSTANCE;
        }

        MessagesController getMessagesController() {
            return MessagesController.instance;
        }
    }

    static class SparseArray<T> {
        private final TreeMap<Integer, T> map = new TreeMap<>();

        void put(int key, T value) {
            map.put(key, value);
        }

        int size() {
            return map.size();
        }

        int keyAt(int index) {
            return new ArrayList<>(map.keySet()).get(index);
        }

        T valueAt(int index) {
            return new ArrayList<>(map.values()).get(index);
        }

        T get(int key) {
            return map.get(key);
        }
    }

    static class MessagesController {
        static final MessagesController instance = new MessagesController();

        final HashMap<Integer, DialogFilter> dialogFiltersById = new HashMap<>();
        final ArrayList<DialogFilter> dialogFilters = new ArrayList<>();
        final SparseArray<ArrayList<TLRPC.Dialog>> dialogsByFolder = new SparseArray<>();
        final HashMap<Long, TLRPC.Chat> chats = new HashMap<>();

        static class DialogFilter {
            final int id;
            final ArrayList<TLRPC.Dialog> dialogs = new ArrayList<>();

            DialogFilter(int id) {
                this.id = id;
            }
        }

        ArrayList<TLRPC.Dialog> getDialogs(int folderId) {
            ArrayList<TLRPC.Dialog> dialogs = dialogsByFolder.get(folderId);
            return dialogs == null ? new ArrayList<>() : dialogs;
        }

        TLRPC.Chat getChat(long id) {
            return chats.get(id);
        }

        boolean isPromoDialog(long dialogId, boolean value) {
            return false;
        }

        String getRestrictionReason(ArrayList<String> reasons) {
            return null;
        }
    }

    // QUICK_SWIPE_METHODS

    private static void reset() {
        MessagesController controller = MessagesController.instance;
        controller.dialogFiltersById.clear();
        controller.dialogFilters.clear();
        controller.dialogsByFolder.put(0, new ArrayList<>());
        controller.dialogsByFolder.put(1, new ArrayList<>());
        controller.dialogsByFolder.put(2, new ArrayList<>());
        controller.chats.clear();
    }

    private static void addDialog(int folderId, TLRPC.Dialog dialog) {
        MessagesController controller = MessagesController.instance;
        ArrayList<TLRPC.Dialog> dialogs = controller.dialogsByFolder.get(folderId);
        if (dialogs == null) {
            dialogs = new ArrayList<>();
            controller.dialogsByFolder.put(folderId, dialogs);
        }
        dialogs.add(dialog);
        controller.chats.put(-dialog.id, new TLRPC.Chat(false));
    }

    private static void addFilter(int id) {
        MessagesController controller = MessagesController.instance;
        MessagesController.DialogFilter filter = new MessagesController.DialogFilter(id);
        controller.dialogFilters.add(filter);
        controller.dialogFiltersById.put(id, filter);
    }

    private static TLRPC.Dialog find(int folderId, int filterId) {
        return getNextUnreadDialog(0, folderId, filterId, true, new int[3]);
    }

    private static void expect(long expected, TLRPC.Dialog actual, String message) {
        if (actual == null) {
            throw new AssertionError(message + ": no next channel");
        }
        if (actual.id != expected) {
            throw new AssertionError(message + ": expected " + expected + ", got " + actual.id);
        }
    }

    public static void main(String[] args) {
        // Only the archive has an unread channel: swiping from the main list must not offer it.
        reset();
        addDialog(1, new TLRPC.Dialog(-1001, 5, 1));
        if (find(0, 0) != null) {
            throw new AssertionError("archived channel must not be offered from the main list");
        }

        // The archive is skipped while a regular folder still has an unread channel.
        reset();
        addDialog(1, new TLRPC.Dialog(-1001, 5, 1));
        addDialog(2, new TLRPC.Dialog(-1002, 3, 2));
        int[] params = new int[3];
        TLRPC.Dialog next = getNextUnreadDialog(0, 0, 0, true, params);
        expect(-1002, next, "regular folder must win over the archive");
        if (params[0] != 1) {
            throw new AssertionError("cross-folder transition was not reported");
        }

        // A dialog filter can contain archived chats; swipe must skip them there too.
        reset();
        addFilter(10);
        addFilter(11);
        addDialog(1, new TLRPC.Dialog(-1001, 5, 1));
        addDialog(0, new TLRPC.Dialog(-1002, 4, 0));
        MessagesController.instance.dialogFiltersById.get(11).dialogs.add(new TLRPC.Dialog(-1001, 5, 1));
        MessagesController.instance.dialogFiltersById.get(11).dialogs.add(new TLRPC.Dialog(-1002, 4, 0));
        expect(-1002, find(0, 10), "archived channel inside a filter must be skipped");

        // The current folder still wins, and the archive is not consulted before it.
        reset();
        addDialog(0, new TLRPC.Dialog(-1002, 4, 0));
        addDialog(1, new TLRPC.Dialog(-1001, 5, 1));
        expect(-1002, find(0, 0), "unread channel of the current folder must be first");

        // Inside the archive, archived channels remain reachable.
        reset();
        addDialog(1, new TLRPC.Dialog(-1001, 5, 1));
        expect(-1001, getNextUnreadDialog(-1003, 1, 0, true, new int[3]),
                "archived channels must stay reachable inside the archive");

        System.out.println("QuickSwipeArchiveTest: all cases passed");
    }
}
