/*
 * This is the source code of AyuGram for Android.
 *
 * We do not and cannot prevent the use of our code,
 * but be respectful and credit the original author.
 *
 * Copyright @Radolyn, 2023
 */

package com.radolyn.ayugram.utils;

import android.util.LongSparseArray;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import tw.nekomimi.nekogram.NekoConfig;

public class AyuState {
    private static final AyuStateVariable allowReadPacket = new AyuStateVariable();
    private static final AyuStateVariable hideSelection = new AyuStateVariable();
    private static final int MAX_PERMITTED_DIALOGS = 64;
    private static final int MAX_PERMITTED_MESSAGES = 20000;
    private static final LinkedHashMap<Long, LinkedHashMap<Integer, Integer>> deletePermitted = new LinkedHashMap<>(16, 0.75f, true);
    private static int deletePermittedCount;
    private static final LongSparseArray<ArrayList<Integer>> deleteKept = new LongSparseArray<>();

    public static void setAllowReadPacket(boolean val, int resetAfter) {
        allowReadPacket.val = val;
        allowReadPacket.resetAfter = resetAfter;
    }

    public static boolean getAllowReadPacket() {
        return NekoConfig.sendReadMessagePackets.Bool() || allowReadPacket.process();
    }

    public static void setHideSelection(boolean val, int resetAfter) {
        hideSelection.val = val;
        hideSelection.resetAfter = resetAfter;
    }

    public static boolean getHideSelection() {
        return hideSelection.process();
    }

    public static synchronized void permitDeleteMessage(long dialogId, int messageId) {
        var map = deletePermitted.get(dialogId);
        if (map == null) {
            map = new LinkedHashMap<>();
            deletePermitted.put(dialogId, map);
        }
        Integer count = map.get(messageId);
        if (count == null) {
            map.put(messageId, 1);
            deletePermittedCount++;
        } else {
            map.put(messageId, count + 1);
        }
        trimDeletePermitted(dialogId);
    }

    private static void trimDeletePermitted(long keepDialogId) {
        Iterator<Map.Entry<Long, LinkedHashMap<Integer, Integer>>> it = deletePermitted.entrySet().iterator();
        while ((deletePermitted.size() > MAX_PERMITTED_DIALOGS || deletePermittedCount > MAX_PERMITTED_MESSAGES) && it.hasNext()) {
            Map.Entry<Long, LinkedHashMap<Integer, Integer>> e = it.next();
            if (e.getKey() == keepDialogId) {
                continue;
            }
            deletePermittedCount -= e.getValue().size();
            it.remove();
        }
        if (deletePermittedCount > MAX_PERMITTED_MESSAGES) {
            var map = deletePermitted.get(keepDialogId);
            if (map != null) {
                Iterator<Integer> ids = map.keySet().iterator();
                while (deletePermittedCount > MAX_PERMITTED_MESSAGES && ids.hasNext()) {
                    ids.next();
                    ids.remove();
                    deletePermittedCount--;
                }
            }
        }
    }

    public static synchronized boolean isDeletePermitted(long dialogId, int messageId) {
        var map = deletePermitted.get(dialogId);
        if (map == null) {
            return false;
        }

        return map.containsKey(messageId);
    }

    public static synchronized void keepDeletedMessages(long dialogId, ArrayList<Integer> messageIds) {
        var list = deleteKept.get(dialogId);
        if (list == null) {
            list = new ArrayList<>();
            deleteKept.put(dialogId, list);
        }

        list.addAll(messageIds);
    }

    public static synchronized boolean isDeleteKept(long dialogId, int messageId) {
        var list = deleteKept.get(dialogId);
        if (list == null) {
            return false;
        }

        return list.contains(messageId);
    }

    public static synchronized void releaseKeptMessages(long dialogId) {
        deleteKept.remove(dialogId);
    }

    public static synchronized void messageDeleted(long dialogId, int messageId) {
        var map = deletePermitted.get(dialogId);
        if (map == null) {
            return;
        }

        Integer count = map.get(messageId);
        if (count == null) {
            return;
        }
        if (count > 1) {
            map.put(messageId, count - 1);
            return;
        }
        map.remove(messageId);
        deletePermittedCount--;
        if (map.isEmpty()) {
            deletePermitted.remove(dialogId);
        }
    }
}
