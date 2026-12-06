package tw.nekomimi.nekogram.filters;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.ManageChatUserCell;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.DialogsActivity;

import java.util.ArrayList;

import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;
import tw.nekomimi.nekogram.ui.cells.HeaderCell;

public class RegexFiltersExclusionsListActivity extends BaseNekoSettingsActivity {

    private static final int TYPE_EMPTY = 100;

    private final ArrayList<Long> dialogIds = new ArrayList<>();

    private int headerRow;
    private int addChatRow;
    private int emptyRow;
    private int chatsStartRow;
    private int chatsEndRow;
    private int infoRow;

    @Override
    public boolean onFragmentCreate() {
        super.onFragmentCreate();
        loadMissingPeers();
        return true;
    }

    @Override
    protected void updateRows() {
        super.updateRows();

        dialogIds.clear();
        dialogIds.addAll(AyuFilter.getExcludedDialogsList());

        headerRow = rowCount++;
        addChatRow = rowCount++;
        if (dialogIds.isEmpty()) {
            emptyRow = rowCount++;
            chatsStartRow = -1;
            chatsEndRow = -1;
        } else {
            emptyRow = -1;
            chatsStartRow = rowCount;
            rowCount += dialogIds.size();
            chatsEndRow = rowCount;
        }
        infoRow = rowCount++;
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshRows();
    }

    @Override
    protected String getActionBarTitle() {
        return getString(R.string.RegexFiltersExclusions);
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new ListAdapter(context);
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (position == addChatRow) {
            presentFragment(createDialogsPicker());
        } else {
            long dialogId = getDialogIdAt(position);
            if (dialogId != 0L) {
                showRemoveDialog(dialogId);
            }
        }
    }

    @Override
    protected boolean onItemLongClick(View view, int position, float x, float y) {
        long dialogId = getDialogIdAt(position);
        if (dialogId != 0L) {
            showRemoveDialog(dialogId);
            return true;
        }
        return super.onItemLongClick(view, position, x, y);
    }

    private long getDialogIdAt(int position) {
        if (position < chatsStartRow || position >= chatsEndRow) {
            return 0L;
        }
        int index = position - chatsStartRow;
        if (index < 0 || index >= dialogIds.size()) {
            return 0L;
        }
        return dialogIds.get(index);
    }

    @NonNull
    private DialogsActivity createDialogsPicker() {
        Bundle args = new Bundle();
        args.putBoolean("onlySelect", true);
        args.putBoolean("allowGlobalSearch", false);
        args.putBoolean("checkCanWrite", false);
        DialogsActivity activity = new DialogsActivity(args);
        activity.setDelegate((fragment, dids, message, param, notify, scheduleDate, scheduleRepeatPeriod, topicsFragment) -> {
            if (dids == null || dids.isEmpty()) {
                return false;
            }
            for (MessagesStorage.TopicKey key : dids) {
                if (key != null && key.dialogId != 0L) {
                    AyuFilter.setDialogExcluded(key.dialogId, true);
                }
            }
            fragment.finishFragment();
            refreshRows();
            loadMissingPeers();
            return true;
        });
        return activity;
    }

    private void showRemoveDialog(long dialogId) {
        if (getParentActivity() == null) {
            return;
        }
        new AlertDialog.Builder(getParentActivity(), getResourceProvider())
            .setTitle(getString(R.string.RegexFiltersExclusionsRemove))
            .setMessage(AndroidUtilities.replaceTags(formatString(R.string.RegexFiltersExclusionsRemoveText, getDialogTitle(dialogId))))
            .setNegativeButton(getString(R.string.Cancel), null)
            .setPositiveButton(getString(R.string.Remove), (d, which) -> {
                AyuFilter.setDialogExcluded(dialogId, false);
                refreshRows();
            })
            .makeRed(AlertDialog.BUTTON_POSITIVE)
            .show();
    }

    @SuppressLint("NotifyDataSetChanged")
    private void refreshRows() {
        updateRows();
        if (listAdapter != null) {
            listAdapter.notifyDataSetChanged();
        }
    }

    private void loadMissingPeers() {
        MessagesController controller = getMessagesController();
        ArrayList<Long> userIds = new ArrayList<>();
        ArrayList<Long> chatIds = new ArrayList<>();
        ArrayList<Integer> encryptedIds = new ArrayList<>();
        for (long dialogId : dialogIds) {
            if (DialogObject.isEncryptedDialog(dialogId)) {
                int encryptedId = DialogObject.getEncryptedChatId(dialogId);
                TLRPC.EncryptedChat encryptedChat = controller.getEncryptedChat(encryptedId);
                if (encryptedChat == null) {
                    encryptedIds.add(encryptedId);
                } else if (controller.getUser(encryptedChat.user_id) == null && !userIds.contains(encryptedChat.user_id)) {
                    userIds.add(encryptedChat.user_id);
                }
            } else if (DialogObject.isUserDialog(dialogId)) {
                if (controller.getUser(dialogId) == null && !userIds.contains(dialogId)) {
                    userIds.add(dialogId);
                }
            } else if (DialogObject.isChatDialog(dialogId)) {
                if (controller.getChat(-dialogId) == null) {
                    chatIds.add(-dialogId);
                }
            }
        }
        if (userIds.isEmpty() && chatIds.isEmpty() && encryptedIds.isEmpty()) {
            return;
        }
        MessagesStorage storage = getMessagesStorage();
        storage.getStorageQueue().postRunnable(() -> {
            ArrayList<TLRPC.EncryptedChat> encryptedChats = new ArrayList<>();
            ArrayList<Long> usersToLoad = new ArrayList<>(userIds);
            for (int encryptedId : encryptedIds) {
                TLRPC.EncryptedChat encryptedChat = storage.getEncryptedChat(encryptedId);
                if (encryptedChat != null) {
                    encryptedChats.add(encryptedChat);
                    if (!usersToLoad.contains(encryptedChat.user_id)) {
                        usersToLoad.add(encryptedChat.user_id);
                    }
                }
            }
            ArrayList<TLRPC.User> users = storage.getUsers(usersToLoad);
            ArrayList<TLRPC.Chat> chats = storage.getChats(chatIds);
            AndroidUtilities.runOnUIThread(() -> {
                controller.putUsers(users, true);
                controller.putChats(chats, true);
                for (TLRPC.EncryptedChat encryptedChat : encryptedChats) {
                    controller.putEncryptedChat(encryptedChat, true);
                }
                refreshRows();
            });
        });
    }

    private TLRPC.User getEncryptedChatUser(long dialogId) {
        TLRPC.EncryptedChat encryptedChat = getMessagesController().getEncryptedChat(DialogObject.getEncryptedChatId(dialogId));
        return encryptedChat != null ? getMessagesController().getUser(encryptedChat.user_id) : null;
    }

    private String getDialogTitle(long dialogId) {
        if (DialogObject.isEncryptedDialog(dialogId)) {
            TLRPC.User user = getEncryptedChatUser(dialogId);
            if (user != null) {
                return UserObject.getUserName(user);
            }
        } else if (DialogObject.isUserDialog(dialogId)) {
            TLRPC.User user = getMessagesController().getUser(dialogId);
            if (user != null) {
                return UserObject.isUserSelf(user) ? getString(R.string.SavedMessages) : UserObject.getUserName(user);
            }
        } else {
            TLRPC.Chat chat = getMessagesController().getChat(-dialogId);
            if (chat != null && !TextUtils.isEmpty(chat.title)) {
                return chat.title;
            }
        }
        return String.valueOf(dialogId);
    }

    private void bindDialog(ManageChatUserCell cell, long dialogId, boolean divider) {
        Object object;
        CharSequence name = null;
        CharSequence status = null;
        if (DialogObject.isEncryptedDialog(dialogId)) {
            TLRPC.User user = getEncryptedChatUser(dialogId);
            status = getString(R.string.RegexFiltersExclusionsSecretChat);
            if (user != null) {
                object = user;
            } else {
                TLRPC.User placeholder = new TLRPC.TL_user();
                placeholder.id = dialogId;
                object = placeholder;
                name = getString(R.string.RegexFiltersExclusionsUnknownChat);
            }
        } else if (DialogObject.isUserDialog(dialogId)) {
            TLRPC.User user = getMessagesController().getUser(dialogId);
            if (user != null) {
                object = user;
                if (UserObject.isUserSelf(user)) {
                    name = getString(R.string.SavedMessages);
                }
            } else {
                TLRPC.User placeholder = new TLRPC.TL_user();
                placeholder.id = dialogId;
                object = placeholder;
                name = String.valueOf(dialogId);
                status = getString(R.string.RegexFiltersExclusionsUnknownChat);
            }
        } else {
            TLRPC.Chat chat = getMessagesController().getChat(-dialogId);
            if (chat != null) {
                object = chat;
            } else {
                TLRPC.Chat placeholder = new TLRPC.TL_chat();
                placeholder.id = -dialogId;
                placeholder.title = String.valueOf(dialogId);
                object = placeholder;
                name = placeholder.title;
                status = getString(R.string.RegexFiltersExclusionsUnknownChat);
            }
        }
        cell.setData(object, name, status, divider);
    }

    private class ListAdapter extends BaseListAdapter {

        public ListAdapter(Context context) {
            super(context);
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            if (viewType == TYPE_ACCOUNT) {
                ManageChatUserCell cell = new ManageChatUserCell(mContext, 7, 6, false, getResourceProvider());
                cell.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite));
                cell.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                return new RecyclerListView.Holder(cell);
            } else if (viewType == TYPE_EMPTY) {
                TextView textView = new TextView(mContext);
                textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
                textView.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText));
                textView.setGravity(Gravity.CENTER);
                textView.setPadding(dp(21), dp(20), dp(21), dp(20));
                textView.setText(getString(R.string.RegexFiltersExclusionsEmpty));
                textView.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite));
                textView.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                return new RecyclerListView.Holder(textView);
            }
            return super.onCreateViewHolder(parent, viewType);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, boolean partial) {
            switch (holder.getItemViewType()) {
                case TYPE_HEADER:
                    ((HeaderCell) holder.itemView).setText(getString(R.string.FilterExclude));
                    break;
                case TYPE_TEXT:
                    TextCell textCell = (TextCell) holder.itemView;
                    textCell.setColors(Theme.key_windowBackgroundWhiteBlueIcon, Theme.key_windowBackgroundWhiteBlueButton);
                    textCell.setTextAndIcon(getString(R.string.RegexFiltersExclusionsAdd), R.drawable.msg_add, true);
                    break;
                case TYPE_ACCOUNT:
                    long dialogId = getDialogIdAt(position);
                    if (dialogId != 0L) {
                        bindDialog((ManageChatUserCell) holder.itemView, dialogId, position + 1 < chatsEndRow);
                    }
                    break;
                case TYPE_INFO_PRIVACY:
                    TextInfoPrivacyCell infoCell = (TextInfoPrivacyCell) holder.itemView;
                    infoCell.setBackground(Theme.getThemedDrawable(mContext, R.drawable.greydivider_bottom, Theme.key_windowBackgroundGrayShadow));
                    infoCell.setText(getString(R.string.RegexFiltersExclusionsInfo));
                    break;
            }
        }

        @Override
        protected boolean isSectionContent(int viewType) {
            return viewType == TYPE_EMPTY || super.isSectionContent(viewType);
        }

        @Override
        public int getItemViewType(int position) {
            if (position == headerRow) {
                return TYPE_HEADER;
            } else if (position == addChatRow) {
                return TYPE_TEXT;
            } else if (position == emptyRow) {
                return TYPE_EMPTY;
            } else if (position == infoRow) {
                return TYPE_INFO_PRIVACY;
            }
            return TYPE_ACCOUNT;
        }
    }
}
