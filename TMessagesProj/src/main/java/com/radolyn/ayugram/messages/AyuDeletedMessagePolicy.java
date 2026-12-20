/*
 * This is the source code of AyuGram for Android.
 *
 * We do not and cannot prevent the use of our code,
 * but be respectful and credit the original author.
 *
 * Copyright @Radolyn, 2023
 */

package com.radolyn.ayugram.messages;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Snapshots which message deletions were started by the user on this device.
 * <p>
 * Delete permits live in {@code AyuState} and are consumed on the UI thread as soon as the
 * {@code messagesDeleted} notification is dispatched, while saving deleted messages runs later on
 * the storage and Ayu IO queues. Looking a permit up from those workers therefore races with its
 * consumption: a message the user deleted themselves is saved as a "deleted message" and shows up
 * again after the chat is reopened. Callers must take the snapshot synchronously on the deleting
 * thread and pass only that snapshot to asynchronous work.
 */
public final class AyuDeletedMessagePolicy {

    public interface DeletePermitLookup {
        boolean isDeletePermitted(long dialogId, int messageId);
    }

    private AyuDeletedMessagePolicy() {
    }

    public static Set<Integer> snapshotSelfDeleted(List<Integer> messageIds, long dialogId, DeletePermitLookup lookup) {
        final HashSet<Integer> selfDeleted = new HashSet<>();
        if (messageIds == null || lookup == null) {
            return selfDeleted;
        }
        for (Integer messageId : messageIds) {
            if (messageId != null && lookup.isDeletePermitted(dialogId, messageId)) {
                selfDeleted.add(messageId);
            }
        }
        return selfDeleted;
    }

    /**
     * A deleted message is stored locally only when somebody else deleted it. Messages the user
     * deleted themselves are never saved, so they cannot be merged back into the chat later.
     */
    public static boolean shouldSaveDeletedMessage(int messageId, Set<Integer> selfDeleted) {
        return selfDeleted == null || !selfDeleted.contains(messageId);
    }
}
