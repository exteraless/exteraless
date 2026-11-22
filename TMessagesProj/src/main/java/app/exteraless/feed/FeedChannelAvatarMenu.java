package app.exteraless.feed;

import android.view.Gravity;

import org.telegram.messenger.ChatObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Components.ItemOptions;

import java.util.ArrayList;
import java.util.function.Consumer;

/**
 * Меню по тапу на аватар канала в ленте: открыть канал, спрятать его из ленты, выйти.
 * Выход из канала сразу вычищает его посты из ленты — иначе строки остались бы висеть
 * до следующей полной перезагрузки.
 */
public abstract class FeedChannelAvatarMenu {

    public static boolean canLeave(TLRPC.Chat chat) {
        return chat != null && !chat.creator && !ChatObject.isNotInChat(chat);
    }

    private static void deleteFeedRows(BaseFragment fragment, long dialogId, Consumer<ArrayList<Integer>> onRowsDeleted) {
        ArrayList<Integer> deletedIds = FeedController.getInstance(fragment.getCurrentAccount())
                .deleteHistory(dialogId, Integer.MAX_VALUE);
        if (onRowsDeleted != null) {
            onRowsDeleted.accept(deletedIds);
        }
    }

    public static void leaveChannel(final BaseFragment fragment, final TLRPC.Chat chat, final Runnable onLeft, final Consumer<ArrayList<Integer>> onRowsDeleted) {
        if (fragment == null || chat == null || fragment.getParentActivity() == null) {
            return;
        }
        AlertsCreator.createClearOrDeleteDialogAlert(fragment, false, chat, null, false, true, false, false, revoke -> {
            long dialogId = -chat.id;
            if (ChatObject.isNotInChat(chat)) {
                fragment.getMessagesController().deleteDialog(dialogId, 0, revoke);
            } else {
                fragment.getMessagesController().deleteParticipantFromChat(
                        chat.id,
                        fragment.getMessagesController().getUser(fragment.getUserConfig().getClientUserId()),
                        null,
                        revoke,
                        revoke);
            }
            deleteFeedRows(fragment, dialogId, onRowsDeleted);
            if (onLeft != null) {
                onLeft.run();
            }
        });
    }

    private static void leaveChannel(final ChatActivity chatActivity, final TLRPC.Chat chat, final Runnable onLeft, final Consumer<ArrayList<Integer>> onRowsDeleted) {
        leaveChannel((BaseFragment) chatActivity, chat, onLeft, onRowsDeleted);
    }

    public static void show(final ChatActivity chatActivity, ChatMessageCell cell, final TLRPC.Chat chat, Runnable onOpenChat, final Runnable onLeft, final Consumer<ArrayList<Integer>> onRowsDeleted) {
        if (chatActivity == null || cell == null || chat == null) {
            return;
        }
        boolean isChannel = chat.broadcast;
        ItemOptions.makeOptions(chatActivity, cell)
                .add(
                        isChannel ? R.drawable.msg_channel : R.drawable.msg_discussion,
                        LocaleController.getString(isChannel ? R.string.OpenChannel2 : R.string.OpenGroup2),
                        onOpenChat)
                .add(
                        R.drawable.menu_hide_gift,
                        LocaleController.getString(R.string.FeedHideChannel),
                        () -> chatActivity.hideFeedChannelWithUndo(-chat.id, chat.title))
                .addIf(
                        canLeave(chat),
                        R.drawable.msg_leave,
                        LocaleController.getString(isChannel ? R.string.LeaveChannelMenu : R.string.LeaveMegaMenu),
                        true,
                        () -> leaveChannel(chatActivity, chat, onLeft, onRowsDeleted))
                .setDrawScrim(false)
                .setGravity(Gravity.LEFT)
                .forceBottom(true)
                .show();
    }
}
