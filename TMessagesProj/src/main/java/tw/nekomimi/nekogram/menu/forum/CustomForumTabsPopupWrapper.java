package tw.nekomimi.nekogram.menu.forum;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.os.Bundle;

import org.telegram.messenger.ChatObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.ActionBarPopupWindow;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.Forum.ForumUtilities;
import org.telegram.ui.Components.PopupSwipeBackLayout;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.MainTabsActivity;
import org.telegram.ui.TopicsFragment;

import java.util.List;

import tw.nekomimi.nekogram.DialogConfig;

public class CustomForumTabsPopupWrapper {

    private final BaseFragment fragment;
    private final int currentAccount;
    private final long dialogId;
    private final Runnable dismissAction;
    private final ActionBarMenuSubItem defaultItem;
    private final ActionBarMenuSubItem enableItem;
    private final ActionBarMenuSubItem disableItem;
    private final ActionBarMenuSubItem sidebarItem;
    public ActionBarPopupWindow.ActionBarPopupWindowLayout windowLayout;

    public CustomForumTabsPopupWrapper(BaseFragment fragment, PopupSwipeBackLayout swipeBackLayout, long dialogId, Theme.ResourcesProvider resourcesProvider) {
        this(fragment, swipeBackLayout, dialogId, resourcesProvider, null);
    }

    public CustomForumTabsPopupWrapper(BaseFragment fragment, PopupSwipeBackLayout swipeBackLayout, long dialogId, Theme.ResourcesProvider resourcesProvider, Runnable dismissAction) {
        Context context = fragment.getParentActivity();
        windowLayout = new ActionBarPopupWindow.ActionBarPopupWindowLayout(context, 0, resourcesProvider);
        windowLayout.setFitItems(true);
        this.fragment = fragment;
        this.currentAccount = fragment.getCurrentAccount();
        this.dialogId = dialogId;
        this.dismissAction = dismissAction;

        if (swipeBackLayout != null) {
            var backItem = ActionBarMenuItem.addItem(windowLayout, R.drawable.msg_arrow_back, getString(R.string.Back), false, resourcesProvider);
            backItem.setOnClickListener(view -> swipeBackLayout.closeForeground());
            ActionBarMenuItem.addColoredGap(windowLayout, resourcesProvider);
        }

        defaultItem = ActionBarMenuItem.addItem(windowLayout, 0, getString(R.string.Default), true, resourcesProvider);
        defaultItem.setOnClickListener(view -> applyMode(DialogConfig.FORUM_MODE_DEFAULT));
        defaultItem.setAlpha(1.0f);

        enableItem = ActionBarMenuItem.addItem(windowLayout, 0, getString(R.string.TopicsLayoutTabs), true, resourcesProvider);
        enableItem.setOnClickListener(view -> applyMode(DialogConfig.FORUM_MODE_TABS));
        enableItem.setAlpha(1.0f);

        disableItem = ActionBarMenuItem.addItem(windowLayout, 0, getString(R.string.TopicsLayoutList), true, resourcesProvider);
        disableItem.setOnClickListener(view -> applyMode(DialogConfig.FORUM_MODE_LIST));
        disableItem.setAlpha(1.0f);

        sidebarItem = ActionBarMenuItem.addItem(windowLayout, 0, getString(R.string.TopicsSidebar), true, resourcesProvider);
        sidebarItem.setOnClickListener(view -> applyMode(DialogConfig.FORUM_MODE_SIDEBAR));
        sidebarItem.setAlpha(1.0f);

        updateItems();
    }

    public void updateItems() {
        int mode = DialogConfig.getForumDisplayMode(dialogId);
        defaultItem.setChecked(mode == DialogConfig.FORUM_MODE_DEFAULT);
        enableItem.setChecked(mode == DialogConfig.FORUM_MODE_TABS);
        disableItem.setChecked(mode == DialogConfig.FORUM_MODE_LIST);
        sidebarItem.setChecked(mode == DialogConfig.FORUM_MODE_SIDEBAR);
    }

    private void applyMode(int mode) {
        if (dismissAction != null) {
            dismissAction.run();
        }
        if (DialogConfig.getForumDisplayMode(dialogId) == mode) {
            return;
        }
        DialogConfig.setForumDisplayMode(dialogId, mode);
        updateItems();

        MessagesStorage storage = MessagesStorage.getInstance(currentAccount);
        storage.getStorageQueue().postRunnable(() -> storage.isForumCacheInvalidate(dialogId));

        long chatId = -dialogId;
        TLRPC.Chat chat = MessagesController.getInstance(currentAccount).getChat(chatId);
        if (chat == null) {
            return;
        }
        rebuildStack(chatId, ChatObject.areTabsEnabled(chat));
    }

    private static boolean isChatActivityFor(BaseFragment f, long chatId) {
        return f instanceof ChatActivity && f.getArguments() != null && f.getArguments().getLong("chat_id") == chatId;
    }

    private static boolean isTopicsFragmentFor(BaseFragment f, long chatId) {
        if (!(f instanceof TopicsFragment)) {
            return false;
        }
        TLRPC.Chat chat = ((TopicsFragment) f).getCurrentChat();
        return chat != null && chat.id == chatId;
    }

    private void rebuildStack(long chatId, boolean tabs) {
        INavigationLayout layout = fragment.getParentLayout();
        if (layout == null) {
            return;
        }
        List<BaseFragment> fragments = layout.getFragmentStack();
        boolean hasChatActivity = false;
        for (BaseFragment f : fragments) {
            if (isChatActivityFor(f, chatId)) {
                hasChatActivity = true;
                break;
            }
        }
        int i = 0;
        while (i < fragments.size()) {
            BaseFragment f = fragments.get(i);
            if (isChatActivityFor(f, chatId)) {
                layout.removeFragmentFromStack(f);
                f.clearViews();
                layout.addFragmentToStack(f, i);
                BaseFragment prev = i > 0 && i - 1 < fragments.size() ? fragments.get(i - 1) : null;
                if (!tabs && !isTopicsFragmentFor(prev, chatId)) {
                    Bundle args = new Bundle();
                    args.putLong("chat_id", chatId);
                    layout.addFragmentToStack(new TopicsFragment(args), i);
                    i++;
                }
            } else if (tabs && isTopicsFragmentFor(f, chatId)) {
                layout.removeFragmentFromStack(f);
                if (!hasChatActivity) {
                    Bundle args = new Bundle();
                    args.putLong("chat_id", chatId);
                    ChatActivity chatActivity = new ChatActivity(args);
                    ForumUtilities.applyTopic(chatActivity, MessagesStorage.TopicKey.of(-chatId, MessagesController.getInstance(currentAccount).getForumLastTopicId(chatId)));
                    layout.addFragmentToStack(chatActivity, i);
                } else {
                    i--;
                }
            } else if (tabs) {
                BaseFragment dialogs = f instanceof MainTabsActivity ? ((MainTabsActivity) f).getDialogsActivity() : f;
                if (dialogs instanceof DialogsActivity) {
                    DialogsActivity dialogsActivity = (DialogsActivity) dialogs;
                    if (dialogsActivity.rightSlidingDialogContainer != null && dialogsActivity.rightSlidingDialogContainer.hasFragment()) {
                        dialogsActivity.rightSlidingDialogContainer.finishPreview();
                    }
                }
            }
            i++;
        }
    }
}
