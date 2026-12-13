/*
 * This is the source code of AyuGram for Android.
 *
 * We do not and cannot prevent the use of our code,
 * but be respectful and credit the original author.
 *
 * Copyright @Radolyn, 2023
 */

package com.radolyn.ayugram.messages;

import android.os.Environment;
import android.text.TextUtils;

import com.radolyn.ayugram.AyuConstants;
import com.radolyn.ayugram.AyuUtils;
import com.radolyn.ayugram.database.AyuData;
import com.radolyn.ayugram.database.dao.DeletedMessageDao;
import com.radolyn.ayugram.database.dao.EditedMessageDao;
import com.radolyn.ayugram.database.entities.AyuMessageBase;
import com.radolyn.ayugram.database.entities.DeletedMessage;
import com.radolyn.ayugram.database.entities.DeletedMessageFull;
import com.radolyn.ayugram.database.entities.DeletedMessageReaction;
import com.radolyn.ayugram.database.entities.EditedMessage;
import com.radolyn.ayugram.proprietary.AyuMessageUtils;
import com.radolyn.ayugram.utils.LastSeenHelper;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DispatchQueue;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.NotificationCenter;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;

import tw.nekomimi.nekogram.utils.FileUtil;

public class AyuMessagesController {
    public static final String attachmentsSubfolder = "Saved Attachments";
    public static final File attachmentsPath = new File(new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), AyuConstants.APP_NAME), attachmentsSubfolder);
    public static final DispatchQueue ayuIoQueue = new DispatchQueue("ayuIoQueue");
    private static final int DELETED_BATCH_SIZE = 100;
    private static final int EXISTING_IDS_CHUNK_SIZE = 500;
    private static final int DELETED_ID_CACHE_LIMIT = 4096;
    private static final ConcurrentHashMap<String, Boolean> deletedIdCache = new ConcurrentHashMap<>();
    private static volatile AyuMessagesController instance;
    private volatile EditedMessageDao editedMessageDao;
    private volatile DeletedMessageDao deletedMessageDao;

    private AyuMessagesController() {
        initializeAttachmentsFolder();
        AyuSavePreferences.loadAllExclusions();

        refreshDaos();
    }

    public void refreshDaos() {
        editedMessageDao = AyuData.getEditedMessageDao();
        deletedMessageDao = AyuData.getDeletedMessageDao();
    }

    private <T> T withDaoRetry(String tag, Callable<T> callable) {
        try {
            return callable.call();
        } catch (Exception e) {
            FileLog.e(tag, e);
        }

        try {
            refreshDaos();
            return callable.call();
        } catch (Exception e) {
            FileLog.e(tag, e);
        }

        return null;
    }

    private static void initializeAttachmentsFolder() {
        try {
            File nomediaFile = new File(attachmentsPath, ".nomedia");
            if (attachmentsPath.exists() || attachmentsPath.mkdirs()) {
                AndroidUtilities.createEmptyFile(nomediaFile);
            }
            if (!nomediaFile.exists()) {
                File randomFile = new File(attachmentsPath, AyuUtils.generateRandomString(4));
                AndroidUtilities.createEmptyFile(randomFile);
                if (!randomFile.renameTo(nomediaFile)) {
                    if (!randomFile.delete()) {
                        randomFile.deleteOnExit();
                    }
                    FileLog.e("Failed to rename random .nomedia file to the correct name");
                } else {
                    FileLog.d("Created .nomedia file in attachments folder by renaming a random file");
                }
            } else {
                FileLog.d(".nomedia file already exists in attachments folder");
            }
        } catch (Exception e) {
            FileLog.e("initializeAttachmentsFolder", e);
        }
    }

    public static AyuMessagesController getInstance() {
        AyuMessagesController local = instance;
        if (local == null) {
            synchronized (AyuMessagesController.class) {
                local = instance;
                if (local == null) {
                    instance = local = new AyuMessagesController();
                }
            }
        }
        return local;
    }

    public static DispatchQueue getIoQueue() {
        return ayuIoQueue;
    }

    public static void runOnIoQueueSync(Runnable runnable) {
        if (Thread.currentThread() == ayuIoQueue) {
            runnable.run();
            return;
        }
        CountDownLatch latch = new CountDownLatch(1);
        RuntimeException[] error = new RuntimeException[1];
        ayuIoQueue.postRunnable(() -> {
            try {
                runnable.run();
            } catch (RuntimeException e) {
                error[0] = e;
            } finally {
                latch.countDown();
            }
        });
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (error[0] != null) {
            throw error[0];
        }
    }

    private static String deletedIdKey(long userId, long dialogId, int messageId) {
        return userId + "_" + dialogId + "_" + messageId;
    }

    private static void cacheDeletedId(long userId, long dialogId, int messageId, boolean deleted) {
        if (deletedIdCache.size() >= DELETED_ID_CACHE_LIMIT) {
            deletedIdCache.clear();
        }
        deletedIdCache.put(deletedIdKey(userId, dialogId, messageId), deleted);
    }

    public static void invalidateDeletedIdCache() {
        deletedIdCache.clear();
    }

    public void onMessageEdited(AyuSavePreferences prefs, TLRPC.Message newMessage) {
        ayuIoQueue.postRunnable(() -> {
            try {
                onMessageEditedInner(prefs, newMessage, false);
            } catch (Exception e) {
                FileLog.e("onMessageEdited", e);
            }
        });
    }

    public void onMessageEditedForce(AyuSavePreferences prefs) {
        ayuIoQueue.postRunnable(() -> {
            try {
                onMessageEditedInner(prefs, prefs.getMessage(), true);
            } catch (Exception e) {
                FileLog.e("onMessageEditedForce", e);
            }
        });
    }

    private void onMessageEditedInner(AyuSavePreferences prefs, TLRPC.Message newMessage, boolean force) {
        if (!AyuSavePreferences.saveEditedMessageFor(prefs.getDialogId(), prefs.getFromUserId())) {
            return;
        }
        if (!AyuSavePreferences.saveInDialogFolder(prefs.getAccountId(), prefs.getDialogId())) {
            return;
        }
        var oldMessage = prefs.getMessage();

        boolean sameMedia = isSameMedia(newMessage, force, oldMessage);

        if (sameMedia && TextUtils.equals(oldMessage.message, newMessage.message)) {
            return;
        }

        var revision = new EditedMessage();
        AyuMessageUtils.map(prefs, revision);
        AyuMessageUtils.mapMedia(prefs, revision, !sameMedia);

        if (!sameMedia && !TextUtils.isEmpty(revision.mediaPath)) {
            var lastRevision = withDaoRetry(
                    "onMessageEditedInner#getLastRevision",
                    () -> editedMessageDao.getLastRevision(prefs.getUserId(), prefs.getDialogId(), prefs.getMessageId())
            );

            if (lastRevision != null && !TextUtils.equals(revision.mediaPath, lastRevision.mediaPath) && lastRevision.mediaPath != null && !lastRevision.mediaPath.contains(attachmentsSubfolder)) {
                // update previous revisions to reflect media change
                // like, there's no previous file, so replace it with one we copied before...
                withDaoRetry(
                        "onMessageEditedInner#updateAttachmentForRevisionsBetweenDates",
                        () -> {
                            editedMessageDao.updateAttachmentForRevisionsBetweenDates(prefs.getUserId(), prefs.getDialogId(), prefs.getMessageId(), lastRevision.mediaPath, revision.mediaPath);
                            return null;
                        }
                );
            }
        }

        withDaoRetry(
                "onMessageEditedInner#insert",
                () -> {
                    editedMessageDao.insert(revision);
                    return null;
                }
        );

        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getInstance(prefs.getAccountId()).postNotificationName(AyuConstants.MESSAGE_EDITED_NOTIFICATION, prefs.getDialogId(), prefs.getMessageId()));
    }

    private static boolean isSameMedia(TLRPC.Message newMessage, boolean force, TLRPC.Message oldMessage) {
        boolean sameMedia = oldMessage.media == newMessage.media ||
                (oldMessage.media != null && newMessage.media != null && oldMessage.media.getClass() == newMessage.media.getClass());
        if (oldMessage.media instanceof TLRPC.TL_messageMediaPhoto && newMessage.media instanceof TLRPC.TL_messageMediaPhoto && oldMessage.media.photo != null && newMessage.media.photo != null) {
            sameMedia = oldMessage.media.photo.id == newMessage.media.photo.id;
        } else if (oldMessage.media instanceof TLRPC.TL_messageMediaDocument && newMessage.media instanceof TLRPC.TL_messageMediaDocument && oldMessage.media.document != null && newMessage.media.document != null) {
            sameMedia = oldMessage.media.document.id == newMessage.media.document.id;
        }

        if (force) {
            sameMedia = false;
        }
        return sameMedia;
    }

    public void onMessageDeleted(AyuSavePreferences prefs) {
        onMessageDeleted(prefs, true);
    }

    public void onMessageDeleted(AyuSavePreferences prefs, boolean useQueue) {
        if (prefs.getMessage() == null) {
            return;
        }
        try {
            if (useQueue) {
                ayuIoQueue.postRunnable(() -> onMessageDeletedInner(prefs));
            } else {
                onMessageDeletedInner(prefs);
            }
        } catch (Exception e) {
            FileLog.e("onMessageDeleted", e);
        }
    }

    public void onMessagesDeleted(List<AyuSavePreferences> prefsList) {
        if (prefsList == null || prefsList.isEmpty()) {
            return;
        }
        ArrayList<AyuSavePreferences> list = new ArrayList<>(prefsList.size());
        for (AyuSavePreferences prefs : prefsList) {
            if (prefs != null && prefs.getMessage() != null) {
                list.add(prefs);
            }
        }
        if (list.isEmpty()) {
            return;
        }
        ayuIoQueue.postRunnable(() -> {
            try {
                onMessagesDeletedInner(list);
            } catch (Exception e) {
                FileLog.e("onMessagesDeleted", e);
            }
        });
    }

    private void onMessagesDeletedInner(List<AyuSavePreferences> prefsList) {
        ArrayList<AyuSavePreferences> accepted = new ArrayList<>(prefsList.size());
        HashMap<Long, HashMap<Long, ArrayList<Integer>>> idsByDialog = new HashMap<>();
        for (AyuSavePreferences prefs : prefsList) {
            if (!AyuSavePreferences.saveDeletedMessageFor(prefs.getAccountId(), prefs.getDialogId(), prefs.getFromUserId())) {
                continue;
            }
            accepted.add(prefs);
            idsByDialog.computeIfAbsent(prefs.getUserId(), k -> new HashMap<>())
                    .computeIfAbsent(prefs.getDialogId(), k -> new ArrayList<>())
                    .add(prefs.getMessageId());
        }
        if (accepted.isEmpty()) {
            return;
        }

        HashMap<Long, HashMap<Long, HashSet<Integer>>> possiblyExisting = new HashMap<>();
        for (var userEntry : idsByDialog.entrySet()) {
            long userId = userEntry.getKey();
            for (var dialogEntry : userEntry.getValue().entrySet()) {
                long dialogId = dialogEntry.getKey();
                ArrayList<Integer> ids = dialogEntry.getValue();
                HashSet<Integer> existing = new HashSet<>();
                boolean failed = false;
                for (int start = 0; start < ids.size(); start += EXISTING_IDS_CHUNK_SIZE) {
                    List<Integer> chunk = new ArrayList<>(ids.subList(start, Math.min(ids.size(), start + EXISTING_IDS_CHUNK_SIZE)));
                    List<Integer> found = withDaoRetry(
                            "onMessagesDeletedInner#getExistingMessageIds",
                            () -> deletedMessageDao.getExistingMessageIds(userId, dialogId, chunk)
                    );
                    if (found == null) {
                        failed = true;
                        break;
                    }
                    existing.addAll(found);
                }
                if (failed) {
                    existing = null;
                }
                possiblyExisting.computeIfAbsent(userId, k -> new HashMap<>()).put(dialogId, existing);
            }
        }

        HashSet<String> seenInBatch = new HashSet<>();
        ArrayList<AyuSavePreferences> pending = new ArrayList<>(DELETED_BATCH_SIZE);
        ArrayList<DeletedMessage> pendingMessages = new ArrayList<>(DELETED_BATCH_SIZE);
        for (AyuSavePreferences prefs : accepted) {
            String key = prefs.getUserId() + "_" + prefs.getDialogId() + "_" + prefs.getTopicId() + "_" + prefs.getMessageId();
            if (!seenInBatch.add(key)) {
                continue;
            }
            HashSet<Integer> existing = possiblyExisting.get(prefs.getUserId()).get(prefs.getDialogId());
            if (existing == null || existing.contains(prefs.getMessageId())) {
                Boolean exists = withDaoRetry(
                        "onMessagesDeletedInner#exists",
                        () -> deletedMessageDao.exists(prefs.getUserId(), prefs.getDialogId(), prefs.getTopicId(), prefs.getMessageId())
                );
                if (exists == null || exists) {
                    continue;
                }
            }
            DeletedMessage deletedMessage;
            try {
                deletedMessage = buildDeletedMessage(prefs);
            } catch (Exception e) {
                FileLog.e("onMessagesDeletedInner#build", e);
                continue;
            }
            pending.add(prefs);
            pendingMessages.add(deletedMessage);
            if (pending.size() >= DELETED_BATCH_SIZE) {
                insertDeletedMessages(pending, pendingMessages);
                pending.clear();
                pendingMessages.clear();
            }
        }
        if (!pending.isEmpty()) {
            insertDeletedMessages(pending, pendingMessages);
        }
    }

    private void insertDeletedMessages(List<AyuSavePreferences> prefsList, List<DeletedMessage> messages) {
        Runnable insertAll = () -> {
            for (int i = 0; i < messages.size(); i++) {
                insertDeletedMessage(prefsList.get(i), messages.get(i));
            }
        };
        var database = AyuData.getDatabase();
        if (database == null) {
            insertAll.run();
            return;
        }
        try {
            database.runInTransaction(insertAll);
        } catch (Exception e) {
            FileLog.e("insertDeletedMessages", e);
            insertAll.run();
        }
    }

    private void insertDeletedMessage(AyuSavePreferences prefs, DeletedMessage deletedMessage) {
        Long fakeMsgId = withDaoRetry(
                "onMessageDeletedInner#insert",
                () -> deletedMessageDao.insert(deletedMessage)
        );

        if (fakeMsgId == null) {
            return;
        }

        cacheDeletedId(prefs.getUserId(), prefs.getDialogId(), prefs.getMessageId(), true);

        var msg = prefs.getMessage();
        if (msg != null && msg.reactions != null) {
            processDeletedReactions(fakeMsgId, msg.reactions);
        }
    }

    private DeletedMessage buildDeletedMessage(AyuSavePreferences prefs) {
        var deletedMessage = new DeletedMessage();
        deletedMessage.userId = prefs.getUserId();
        deletedMessage.dialogId = prefs.getDialogId();
        deletedMessage.messageId = prefs.getMessageId();
        deletedMessage.entityCreateDate = prefs.getRequestCatchTime();

        FileLog.d("saving message " + prefs.getMessageId() + " for " + prefs.getDialogId() + " with topic " + prefs.getTopicId());

        AyuMessageUtils.map(prefs, deletedMessage);
        AyuMessageUtils.mapMedia(prefs, deletedMessage, true);
        return deletedMessage;
    }

    private void onMessageDeletedInner(AyuSavePreferences prefs) {
        if (!AyuSavePreferences.saveDeletedMessageFor(prefs.getAccountId(), prefs.getDialogId(), prefs.getFromUserId())) {
            return;
        }

        Boolean exists = withDaoRetry(
                "onMessageDeletedInner#exists",
                () -> deletedMessageDao.exists(prefs.getUserId(), prefs.getDialogId(), prefs.getTopicId(), prefs.getMessageId())
        );

        if (exists == null || exists) {
            return;
        }

        var deletedMessage = new DeletedMessage();
        deletedMessage.userId = prefs.getUserId();
        deletedMessage.dialogId = prefs.getDialogId();
        deletedMessage.messageId = prefs.getMessageId();
        deletedMessage.entityCreateDate = prefs.getRequestCatchTime();

        var msg = prefs.getMessage();

        FileLog.d("saving message " + prefs.getMessageId() + " for " + prefs.getDialogId() + " with topic " + prefs.getTopicId());

        AyuMessageUtils.map(prefs, deletedMessage);
        AyuMessageUtils.mapMedia(prefs, deletedMessage, true);

        Long fakeMsgId = withDaoRetry(
                "onMessageDeletedInner#insert",
                () -> deletedMessageDao.insert(deletedMessage)
        );

        if (fakeMsgId == null) {
            return;
        }

        cacheDeletedId(prefs.getUserId(), prefs.getDialogId(), prefs.getMessageId(), true);

        if (msg != null && msg.reactions != null) {
            processDeletedReactions(fakeMsgId, msg.reactions);
        }
    }

    private void processDeletedReactions(long fakeMessageId, TLRPC.TL_messageReactions reactions) {
        for (var reaction : reactions.results) {
            if (reaction.reaction instanceof TLRPC.TL_reactionEmpty) {
                continue;
            }

            var deletedReaction = new DeletedMessageReaction();
            deletedReaction.deletedMessageId = fakeMessageId;
            deletedReaction.count = reaction.count;
            deletedReaction.selfSelected = reaction.chosen;

            if (reaction.reaction instanceof TLRPC.TL_reactionEmoji) {
                deletedReaction.emoticon = ((TLRPC.TL_reactionEmoji) reaction.reaction).emoticon;
            } else if (reaction.reaction instanceof TLRPC.TL_reactionCustomEmoji) {
                deletedReaction.documentId = ((TLRPC.TL_reactionCustomEmoji) reaction.reaction).document_id;
                deletedReaction.isCustom = true;
            } else {
                continue;
            }

            withDaoRetry(
                    "processDeletedReactions#insertReaction",
                    () -> {
                        deletedMessageDao.insertReaction(deletedReaction);
                        return null;
                    }
            );
        }
    }

    public boolean hasAnyRevisions(long userId, long dialogId, int messageId) {
        return editedMessageDao.hasAnyRevisions(userId, dialogId, messageId);
    }

    public List<EditedMessage> getRevisions(long userId, long dialogId, int messageId) {
        return editedMessageDao.getAllRevisions(userId, dialogId, messageId);
    }

    public DeletedMessageFull getMessage(long userId, long dialogId, int messageId) {
        return deletedMessageDao.getMessage(userId, dialogId, messageId);
    }

    public String getMediaPath(long userId, long dialogId, int messageId) {
        return deletedMessageDao.getMediaPath(userId, dialogId, messageId);
    }

    public List<DeletedMessageFull> getMessages(long userId, long dialogId, long startId, long endId, int limit) {
        return deletedMessageDao.getMessages(userId, dialogId, startId, endId, limit);
    }

    public List<DeletedMessageFull> getTopicMessages(long userId, long dialogId, long topicId, long startId, long endId, int limit) {
        return deletedMessageDao.getTopicMessages(userId, dialogId, topicId, startId, endId, limit);
    }

    public List<DeletedMessageFull> getThreadMessages(long userId, long dialogId, long threadMessageId, long startId, long endId, int limit) {
        return deletedMessageDao.getThreadMessages(userId, dialogId, threadMessageId, startId, endId, limit);
    }

    public List<DeletedMessageFull> getMessagesGroupedIn(long userId, long dialogId, List<Long> groupedIds) {
        if (groupedIds == null || groupedIds.isEmpty()) {
            return new ArrayList<>();
        }
        if (groupedIds.size() <= EXISTING_IDS_CHUNK_SIZE) {
            return deletedMessageDao.getMessagesGroupedIn(userId, dialogId, groupedIds);
        }
        ArrayList<DeletedMessageFull> result = new ArrayList<>();
        for (int start = 0; start < groupedIds.size(); start += EXISTING_IDS_CHUNK_SIZE) {
            List<Long> chunk = new ArrayList<>(groupedIds.subList(start, Math.min(groupedIds.size(), start + EXISTING_IDS_CHUNK_SIZE)));
            result.addAll(deletedMessageDao.getMessagesGroupedIn(userId, dialogId, chunk));
        }
        return result;
    }

    public List<Integer> getExistingMessageIds(long userId, long dialogId, List<Integer> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) {
            return new ArrayList<>();
        }
        if (messageIds.size() <= EXISTING_IDS_CHUNK_SIZE) {
            return deletedMessageDao.getExistingMessageIds(userId, dialogId, messageIds);
        }
        ArrayList<Integer> result = new ArrayList<>();
        for (int start = 0; start < messageIds.size(); start += EXISTING_IDS_CHUNK_SIZE) {
            List<Integer> chunk = new ArrayList<>(messageIds.subList(start, Math.min(messageIds.size(), start + EXISTING_IDS_CHUNK_SIZE)));
            result.addAll(deletedMessageDao.getExistingMessageIds(userId, dialogId, chunk));
        }
        return result;
    }

    public List<DeletedMessageFull> getMessagesByIds(long userId, long dialogId, List<Integer> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) {
            return new ArrayList<>();
        }
        if (messageIds.size() <= EXISTING_IDS_CHUNK_SIZE) {
            return deletedMessageDao.getMessagesByIds(userId, dialogId, messageIds);
        }
        ArrayList<DeletedMessageFull> result = new ArrayList<>();
        for (int start = 0; start < messageIds.size(); start += EXISTING_IDS_CHUNK_SIZE) {
            List<Integer> chunk = new ArrayList<>(messageIds.subList(start, Math.min(messageIds.size(), start + EXISTING_IDS_CHUNK_SIZE)));
            result.addAll(deletedMessageDao.getMessagesByIds(userId, dialogId, chunk));
        }
        return result;
    }

    public void delete(long userId, long dialogId, int messageId) {
        ayuIoQueue.postRunnable(() -> {
            try {
                deleteInner(userId, dialogId, messageId);
            } catch (Exception e) {
                FileLog.e("delete", e);
            }
        });
    }

    private void deleteInner(long userId, long dialogId, int messageId) {
        var msg = getMessage(userId, dialogId, messageId);
        if (msg == null) {
            return;
        }

        ArrayList<Long> fakeIds = new ArrayList<>();
        fakeIds.add(msg.message.fakeId);
        deletedMessageDao.deleteReactions(fakeIds);
        deletedMessageDao.delete(userId, dialogId, messageId);
        deletedIdCache.remove(deletedIdKey(userId, dialogId, messageId));

        LinkedHashSet<String> paths = new LinkedHashSet<>();
        collectPaths(paths, msg.message);
        deleteUnreferencedFiles(paths);
    }

    public void deleteMessages(long userId, long dialogId, List<Integer> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) {
            return;
        }
        ArrayList<Integer> ids = new ArrayList<>(messageIds);
        ayuIoQueue.postRunnable(() -> {
            try {
                deleteMessagesInner(userId, dialogId, ids);
            } catch (Exception e) {
                FileLog.e("deleteMessages", e);
            }
        });
    }

    private void deleteMessagesInner(long userId, long dialogId, List<Integer> messageIds) {
        LinkedHashSet<String> paths = new LinkedHashSet<>();
        for (int start = 0; start < messageIds.size(); start += EXISTING_IDS_CHUNK_SIZE) {
            List<Integer> chunk = new ArrayList<>(messageIds.subList(start, Math.min(messageIds.size(), start + EXISTING_IDS_CHUNK_SIZE)));
            List<DeletedMessageFull> messages = deletedMessageDao.getMessagesByIds(userId, dialogId, chunk);
            for (DeletedMessageFull msg : messages) {
                collectPaths(paths, msg.message);
            }
            List<EditedMessage> revisions = editedMessageDao.getRevisionsByMessageIds(userId, dialogId, chunk);
            for (EditedMessage revision : revisions) {
                collectPaths(paths, revision);
            }

            deletedMessageDao.deleteReactionsByMessageIds(userId, dialogId, chunk);
            deletedMessageDao.deleteMessages(userId, dialogId, chunk);
            editedMessageDao.deleteByDialogIdAndMessageIds(userId, dialogId, chunk);
            for (Integer id : chunk) {
                if (id != null) {
                    deletedIdCache.remove(deletedIdKey(userId, dialogId, id));
                }
            }
        }

        deleteUnreferencedFiles(paths);
    }

    public void deleteRevision(long fakeId) {
        ayuIoQueue.postRunnable(() -> {
            try {
                deleteRevisionInner(fakeId);
            } catch (Exception e) {
                FileLog.e("deleteRevision", e);
            }
        });
    }

    private void deleteRevisionInner(long fakeId) {
        EditedMessage revision = editedMessageDao.getRevisionByFakeId(fakeId);
        int deleted = editedMessageDao.deleteByFakeId(fakeId);
        if (deleted == 0 || revision == null) {
            return;
        }
        LinkedHashSet<String> paths = new LinkedHashSet<>();
        collectPaths(paths, revision);
        deleteUnreferencedFiles(paths);
    }

    public void deleteCurrent(long userId, long dialogId, long mergeDialogId, Runnable callback) {
        ayuIoQueue.postRunnable(() -> {
            try {
                deleteCurrentInner(userId, dialogId, mergeDialogId);
            } catch (Exception e) {
                FileLog.e("deleteCurrent", e);
                return;
            }
            if (callback != null) {
                AndroidUtilities.runOnUIThread(callback);
            }
        });
    }

    private void deleteCurrentInner(long userId, long dialogId, long mergeDialogId) {
        LinkedHashSet<String> paths = new LinkedHashSet<>();
        collectDialogPaths(paths, userId, dialogId);
        if (mergeDialogId != 0) {
            collectDialogPaths(paths, userId, mergeDialogId);
        }

        // Delete messages and their edit history from database
        deleteDialogRows(userId, dialogId);
        if (mergeDialogId != 0) {
            deleteDialogRows(userId, mergeDialogId);
        }

        // Clean up media files
        deleteUnreferencedFiles(paths);
    }

    private void collectDialogPaths(Set<String> paths, long userId, long dialogId) {
        List<DeletedMessageFull> messages = deletedMessageDao.getMessagesByDialog(userId, dialogId);
        for (DeletedMessageFull msg : messages) {
            collectPaths(paths, msg.message);
        }
        List<EditedMessage> revisions = editedMessageDao.getRevisionsByDialog(userId, dialogId);
        for (EditedMessage revision : revisions) {
            collectPaths(paths, revision);
        }
    }

    private void deleteDialogRows(long userId, long dialogId) {
        deletedMessageDao.deleteReactionsByDialog(userId, dialogId);
        deletedMessageDao.delete(userId, dialogId);
        editedMessageDao.delete(userId, dialogId);
        var deletedDialogDao = AyuData.getDeletedDialogDao();
        if (deletedDialogDao != null) {
            try {
                deletedDialogDao.delete(userId, dialogId);
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        invalidateDeletedIdCache();
    }

    private static void collectPaths(Set<String> paths, AyuMessageBase message) {
        if (message == null) {
            return;
        }
        if (!TextUtils.isEmpty(message.mediaPath)) {
            paths.add(message.mediaPath);
        }
        if (!TextUtils.isEmpty(message.hqThumbPath)) {
            paths.add(message.hqThumbPath);
        }
    }

    private void deleteUnreferencedFiles(Set<String> paths) {
        if (paths.isEmpty()) {
            return;
        }
        String root;
        try {
            root = attachmentsPath.getCanonicalPath() + File.separator;
        } catch (Exception e) {
            FileLog.e(e);
            return;
        }
        for (String path : paths) {
            try {
                File file = new File(path);
                if (!file.getCanonicalPath().startsWith(root)) {
                    continue;
                }
                if (deletedMessageDao.countFileReferences(path) > 0 || editedMessageDao.countFileReferences(path) > 0) {
                    continue;
                }
                if (file.exists() && !file.delete()) {
                    file.deleteOnExit();
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
    }

    public boolean isAyuDeletedMessageId(long userId, long dialogId, int messageId) {
        if (userId == 0 || dialogId == 0 || messageId == 0) {
            return false;
        }
        String key = deletedIdKey(userId, dialogId, messageId);
        Boolean cached = deletedIdCache.get(key);
        if (cached != null) {
            return cached;
        }
        ArrayList<Integer> ids = new ArrayList<>(1);
        ids.add(messageId);
        List<Integer> found;
        try {
            found = deletedMessageDao.getExistingMessageIds(userId, dialogId, ids);
        } catch (Exception e) {
            FileLog.e("isAyuDeletedMessageId", e);
            return false;
        }
        boolean deleted = found != null && !found.isEmpty();
        cacheDeletedId(userId, dialogId, messageId, deleted);
        return deleted;
    }

    public int getDeletedCount(long userId, long dialogId) {
        return deletedMessageDao.countByDialog(userId, dialogId);
    }

    public List<DeletedMessageFull> getLatestMessages(long userId, long dialogId, int limit) {
        return deletedMessageDao.getLatestMessages(userId, dialogId, limit);
    }

    public List<DeletedMessageFull> getOlderMessagesBefore(long userId, long dialogId, int before, int limit) {
        return deletedMessageDao.getOlderMessagesBefore(userId, dialogId, before, limit);
    }

    public void updateMediaPath(long userId, long dialogId, int messageId, String newPath) {
        deletedMessageDao.updateMediaPathIfEmpty(userId, dialogId, messageId, newPath);
    }

    public void clean() {
        runOnIoQueueSync(this::cleanInner);
    }

    private void cleanInner() {
        AyuData.clean();
        AyuData.create();

        refreshDaos();
        invalidateDeletedIdCache();
        LastSeenHelper.clear();
        AyuDeletedDialogs.resetRestored();

        cleanAttachmentsFolder();

        // force to recreate a database to avoid crash
        instance = null;
    }

    private void cleanAttachmentsFolder() {
        FileUtil.deleteDirectory(attachmentsPath);
        initializeAttachmentsFolder();
    }
}
