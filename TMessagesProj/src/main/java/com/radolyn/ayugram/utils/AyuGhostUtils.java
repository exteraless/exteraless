package com.radolyn.ayugram.utils;

import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.RequestDelegate;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_account;
import org.telegram.tgnet.tl.TL_stories;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import tw.nekomimi.nekogram.NekoConfig;
import xyz.nextalone.nagram.NaConfig;

public class AyuGhostUtils {

    private static final int OFFLINE_DELAY_MS = 1000;
    public static final int GHOST_SCHEDULE_DELAY = 12;

    public static volatile boolean storyGhostSession;

    private static final Set<TLObject> bypassed = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    public static <T extends TLObject> T bypass(T request) {
        bypassed.add(request);
        return request;
    }

    public static Long getDialogId(TLRPC.InputPeer peer) {
        if (peer == null) {
            return null;
        }
        long dialogId;
        if (peer.chat_id != 0) {
            dialogId = -peer.chat_id;
        } else if (peer.channel_id != 0) {
            dialogId = -peer.channel_id;
        } else {
            dialogId = peer.user_id;
        }

        return dialogId;
    }

    public static Long getDialogId(TLRPC.InputChannel peer) {
        if (peer == null) {
            return null;
        }
        return -peer.channel_id;
    }

    public static Long getDialogId(TLRPC.TL_inputEncryptedChat peer) {
        if (peer == null) {
            return null;
        }
        return DialogObject.makeEncryptedDialogId(peer.chat_id);
    }

    public static ConnectionsManager getConnectionsManager() {
        return ConnectionsManager.getInstance(UserConfig.selectedAccount);
    }

    public static MessagesController getMessagesController() {
        return MessagesController.getInstance(UserConfig.selectedAccount);
    }

    public static MessagesStorage getMessagesStorage() {
        return MessagesStorage.getInstance(UserConfig.selectedAccount);
    }

    public static void markReadOnServer(int messageId, TLRPC.InputPeer peer, boolean internal) {
        markReadOnServer(UserConfig.selectedAccount, messageId, peer, internal);
    }

    public static void markReadOnServer(int currentAccount, int messageId, TLRPC.InputPeer peer, boolean internal) {
        TLObject req;
        if (peer instanceof TLRPC.TL_inputPeerChannel) {
            TLRPC.TL_channels_readHistory request = new TLRPC.TL_channels_readHistory();
            request.channel = MessagesController.getInputChannel(peer);
            request.max_id = messageId;
            req = request;
        } else {
            TLRPC.TL_messages_readHistory request = new TLRPC.TL_messages_readHistory();
            request.peer = peer;
            request.max_id = messageId;
            req = request;
        }

        AyuState.setAllowReadPacket(true, 1);
        ConnectionsManager.getInstance(currentAccount).sendRequest(req, (response, error) -> {
            if (error == null) {
                if (response instanceof TLRPC.TL_messages_affectedMessages res) {
                    MessagesController.getInstance(currentAccount).processNewDifferenceParams(-1, res.pts, -1, res.pts_count);
                }
                if (internal) FileLog.d("GhostMode: Read-after-send request completed.");
                // Go offline after sending
                if (NekoConfig.sendOfflinePacketAfterOnline.Bool() && !internal) {
                    Utilities.globalQueue.postRunnable(() -> performStatusRequest(currentAccount, true), OFFLINE_DELAY_MS);
                }
            }
        });
    }

    public static void markReadOnServer(MessageObject message, boolean internal) {
        int currentAccount = message.currentAccount;
        int messageId = message.getId();
        long dialogId = message.getDialogId();
        MessagesController messagesController = MessagesController.getInstance(currentAccount);
        TLRPC.EncryptedChat encryptedChat = DialogObject.isEncryptedDialog(dialogId) ? messagesController.getEncryptedChat(DialogObject.getEncryptedChatId(dialogId)) : null;
        TLRPC.InputPeer inputPeer = messagesController.getInputPeer(message.messageOwner.peer_id);
        boolean readMessageContents = message.isVoice() || message.isRoundVideo();
        TLObject req;
        if (inputPeer instanceof TLRPC.TL_inputPeerChannel) {
            if (readMessageContents) {
                TLRPC.TL_channels_readMessageContents request = new TLRPC.TL_channels_readMessageContents();
                request.channel = MessagesController.getInputChannel(inputPeer);
                request.id.add(messageId);
                req = request;
            } else {
                TLRPC.TL_channels_readHistory request = new TLRPC.TL_channels_readHistory();
                request.channel = MessagesController.getInputChannel(inputPeer);
                request.max_id = messageId;
                req = request;
            }
        } else if (encryptedChat != null) {
            TLRPC.TL_messages_readEncryptedHistory request = new TLRPC.TL_messages_readEncryptedHistory();
            request.peer = new TLRPC.TL_inputEncryptedChat();
            request.peer.chat_id = encryptedChat.id;
            request.peer.access_hash = encryptedChat.access_hash;
            request.max_date = message.messageOwner.date != 0 ? message.messageOwner.date : ConnectionsManager.getInstance(currentAccount).getCurrentTime();
            req = request;
        } else if (readMessageContents) {
            TLRPC.TL_messages_readMessageContents request = new TLRPC.TL_messages_readMessageContents();
            request.id.add(messageId);
            req = request;
        } else {
            TLRPC.TL_messages_readHistory request = new TLRPC.TL_messages_readHistory();
            request.peer = inputPeer;
            request.max_id = messageId;
            req = request;
        }

        AyuState.setAllowReadPacket(true, 1);
        ConnectionsManager.getInstance(currentAccount).sendRequest(req, (response, error) -> {
            if (error == null) {
                if (response instanceof TLRPC.TL_messages_affectedMessages res) {
                    MessagesController.getInstance(currentAccount).processNewDifferenceParams(-1, res.pts, -1, res.pts_count);
                }
                if (internal) FileLog.d("GhostMode: Read-after-send request completed.");
                // Go offline after sending
                if (NekoConfig.sendOfflinePacketAfterOnline.Bool() && !internal) {
                    Utilities.globalQueue.postRunnable(() -> performStatusRequest(currentAccount, true), OFFLINE_DELAY_MS);
                }
            }
        });
    }

    public static void performStatusRequest(Boolean offline) {
        performStatusRequest(UserConfig.selectedAccount, offline);
    }

    public static void performStatusRequest(int currentAccount, Boolean offline) {
        TL_account.updateStatus offlineRequest = new TL_account.updateStatus();
        offlineRequest.offline = offline;

        ConnectionsManager.getInstance(currentAccount).sendRequest(offlineRequest, (response, error) -> FileLog.d("GhostMode: Status request completed."));
    }

    public static InterceptResult interceptRequest(TLObject object, RequestDelegate onCompleteOrig) {
        return interceptRequest(UserConfig.selectedAccount, object, onCompleteOrig);
    }

    public static InterceptResult interceptRequest(int currentAccount, TLObject object, RequestDelegate onCompleteOrig) {
        if (bypassed.remove(object)) {
            return InterceptResult.Proceed(onCompleteOrig);
        }
        Long dialogId = extractDialogId(object);
        boolean readExcluded = dialogId != null && AyuGhostPreferences.getGhostModeReadExclusion(dialogId);
        boolean typingExcluded = dialogId != null && AyuGhostPreferences.getGhostModeTypingExclusion(dialogId);

        // Block typing if disabled
        if (!NekoConfig.sendUploadProgress.Bool() && (object instanceof TLRPC.TL_messages_setTyping || object instanceof TLRPC.TL_messages_setEncryptedTyping)) {
            if (!typingExcluded) {
                FileLog.d("GhostMode: Blocking typing status request.");
                return InterceptResult.Blocked(onCompleteOrig);
            }
        }

        // Block read receipts if disabled
        if (!NekoConfig.sendReadMessagePackets.Bool() && object instanceof TLRPC.TL_messages_getMessagesViews views && views.increment) {
            if (!AyuState.getAllowReadPacket() && !readExcluded) {
                views.increment = false;
            }
        } else if (!NekoConfig.sendReadMessagePackets.Bool() && (isReadMessageRequest(object))) {
            if (!AyuState.getAllowReadPacket() && !readExcluded) {
                FileLog.d("GhostMode: Blocking read status request and sending fake response.");
                sendFakeReadResponse(onCompleteOrig);
                return InterceptResult.Blocked(onCompleteOrig);
            }
        }
        if ((!NekoConfig.sendReadStoriesPackets.Bool() || storyGhostSession) && isReadStoriesRequest(object)) {
            if (storyGhostSession || !readExcluded) {
                FileLog.d("GhostMode: Blocking story read request.");
                return InterceptResult.Blocked(onCompleteOrig);
            }
        }

        // Force offline if online status sending disabled
        if (!NekoConfig.sendOnlinePackets.Bool() && object instanceof TL_account.updateStatus updateStatus) {
            FileLog.d("GhostMode: Forcing offline status in updateStatus request.");
            updateStatus.offline = true;
        }

        refreshGhostScheduleDate(currentAccount, object);

        // Handle Mark read after sending
        handleReadAfterSend(currentAccount, object);

        // Go offline after sending
        RequestDelegate effectiveOnComplete = handleOfflineAfterSend(currentAccount, object, onCompleteOrig);

        return InterceptResult.Proceed(effectiveOnComplete);
    }

    private static void handleReadAfterSend(int currentAccount, TLObject object) {
        if (NekoConfig.markReadAfterSend.Bool() && !NekoConfig.sendReadMessagePackets.Bool() && isMessageSendRequest(object) && !isGhostScheduledSendRequest(object)) {
            TLRPC.InputPeer peer = extractPeerFromSendObject(object);

            if (peer != null) {
                var dialogId = AyuGhostUtils.getDialogId(peer);
                if (AyuGhostPreferences.getGhostModeReadExclusion(dialogId)) {
                    return;
                }
                MessagesStorage messagesStorage = MessagesStorage.getInstance(currentAccount);
                messagesStorage.getStorageQueue().postRunnable(() ->
                    messagesStorage.getDialogMaxMessageId(dialogId, maxId ->
                        markReadOnServer(currentAccount, maxId, peer, true)
                    )
                );
            }
        }
    }

    private static RequestDelegate handleOfflineAfterSend(int currentAccount, TLObject object, RequestDelegate onCompleteOrig) {
        if (NekoConfig.sendOfflinePacketAfterOnline.Bool() && isOnlineRequest(object)) {
            TLRPC.InputPeer peer = extractPeerFromSendObject(object);
            if (peer != null && AyuGhostPreferences.getGhostModeTypingExclusion(getDialogId(peer))) {
                return onCompleteOrig;
            }
            FileLog.d("GhostMode: Wrapping callback for offline-after-send.");

            return (response, error) -> {
                if (onCompleteOrig != null) {
                    Utilities.stageQueue.postRunnable(() -> onCompleteOrig.run(response, error));
                }

                FileLog.d("GhostMode: Scheduling delayed offline status update.");
                Utilities.globalQueue.postRunnable(() -> performStatusRequest(currentAccount, true), OFFLINE_DELAY_MS);
            };
        }
        return onCompleteOrig;
    }

    private static Long extractDialogId(TLObject object) {
        if (object instanceof TLRPC.TL_messages_setTyping obj) {
            return getDialogId(obj.peer);
        } else if (object instanceof TLRPC.TL_messages_setEncryptedTyping obj) {
            return getDialogId(obj.peer);
        } else if (object instanceof TLRPC.TL_messages_readHistory obj) {
            return getDialogId(obj.peer);
        } else if (object instanceof TLRPC.TL_messages_readEncryptedHistory obj) {
            return getDialogId(obj.peer);
        } else if (object instanceof TLRPC.TL_messages_readDiscussion obj) {
            return getDialogId(obj.peer);
        } else if (object instanceof TLRPC.TL_messages_sendMessage obj) {
            return getDialogId(obj.peer);
        } else if (object instanceof TLRPC.TL_messages_sendMedia obj) {
            return getDialogId(obj.peer);
        } else if (object instanceof TLRPC.TL_messages_sendMultiMedia obj) {
            return getDialogId(obj.peer);
        } else if (object instanceof TL_stories.TL_stories_readStories obj) {
            return getDialogId(obj.peer);
        } else if (object instanceof TL_stories.TL_stories_incrementStoryViews obj) {
            return getDialogId(obj.peer);
        } else if (object instanceof TLRPC.TL_channels_readHistory obj) {
            return getDialogId(obj.channel);
        } else if (object instanceof TLRPC.TL_channels_readMessageContents obj) {
            return getDialogId(obj.channel);
        } else if (object instanceof TLRPC.TL_messages_getMessagesViews obj) {
            return getDialogId(obj.peer);
        }
        return null;
    }

    private static void sendFakeReadResponse(RequestDelegate onCompleteOrig) {
        var fakeRes = new TLRPC.TL_messages_affectedMessages();
        fakeRes.pts = -1;
        fakeRes.pts_count = 0;
        Utilities.stageQueue.postRunnable(() -> {
            try {
                if (onCompleteOrig != null) {
                    onCompleteOrig.run(fakeRes, null);
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        });
    }

    private static TLRPC.InputPeer extractPeerFromSendObject(TLObject object) {
        if (object instanceof TLRPC.TL_messages_sendMessage) {
            return ((TLRPC.TL_messages_sendMessage) object).peer;
        } else if (object instanceof TLRPC.TL_messages_sendMedia) {
            return ((TLRPC.TL_messages_sendMedia) object).peer;
        } else if (object instanceof TLRPC.TL_messages_sendMultiMedia) {
            return ((TLRPC.TL_messages_sendMultiMedia) object).peer;
        } else if (object instanceof TLRPC.TL_messages_forwardMessages) {
            return ((TLRPC.TL_messages_forwardMessages) object).to_peer;
        } else if (object instanceof TLRPC.TL_messages_sendInlineBotResult) {
            return ((TLRPC.TL_messages_sendInlineBotResult) object).peer;
        } else if (object instanceof TLRPC.TL_messages_sendScheduledMessages) {
            return ((TLRPC.TL_messages_sendScheduledMessages) object).peer;
        } else if (object instanceof TLRPC.TL_messages_editMessage) {
            return ((TLRPC.TL_messages_editMessage) object).peer;
        }
        return null;
    }

    private static boolean isReadMessageRequest(TLObject object) {
        return object instanceof TLRPC.TL_messages_readHistory ||
                object instanceof TLRPC.TL_messages_readEncryptedHistory ||
                object instanceof TLRPC.TL_messages_readDiscussion ||
                object instanceof TLRPC.TL_messages_readMessageContents ||
                object instanceof TLRPC.TL_channels_readMessageContents ||
                object instanceof TLRPC.TL_channels_readHistory ||
                object instanceof TLRPC.TL_messages_getMessagesViews obj && obj.increment;
    }

    private static boolean isReadStoriesRequest(TLObject object) {
        return object instanceof TL_stories.TL_stories_readStories ||
                object instanceof TL_stories.TL_stories_incrementStoryViews;
    }

    private static boolean isMessageSendRequest(TLObject object) {
        return object instanceof TLRPC.TL_messages_sendMessage ||
                object instanceof TLRPC.TL_messages_sendMedia ||
                object instanceof TLRPC.TL_messages_sendMultiMedia ||
                object instanceof TLRPC.TL_messages_forwardMessages ||
                object instanceof TLRPC.TL_messages_sendInlineBotResult ||
                object instanceof TLRPC.TL_messages_sendScheduledMessages;
    }

    private static int getScheduleDate(TLObject object) {
        if (object instanceof TLRPC.TL_messages_sendMessage obj) {
            return obj.schedule_date;
        } else if (object instanceof TLRPC.TL_messages_sendMedia obj) {
            return obj.schedule_date;
        } else if (object instanceof TLRPC.TL_messages_sendMultiMedia obj) {
            return obj.schedule_date;
        } else if (object instanceof TLRPC.TL_messages_forwardMessages obj) {
            return obj.schedule_date;
        } else if (object instanceof TLRPC.TL_messages_sendInlineBotResult obj) {
            return obj.schedule_date;
        }
        return 0;
    }

    private static void setScheduleDate(TLObject object, int scheduleDate) {
        if (object instanceof TLRPC.TL_messages_sendMessage obj) {
            obj.schedule_date = scheduleDate;
        } else if (object instanceof TLRPC.TL_messages_sendMedia obj) {
            obj.schedule_date = scheduleDate;
        } else if (object instanceof TLRPC.TL_messages_sendMultiMedia obj) {
            obj.schedule_date = scheduleDate;
        } else if (object instanceof TLRPC.TL_messages_forwardMessages obj) {
            obj.schedule_date = scheduleDate;
        } else if (object instanceof TLRPC.TL_messages_sendInlineBotResult obj) {
            obj.schedule_date = scheduleDate;
        }
    }

    private static boolean isGhostScheduledSendRequest(TLObject object) {
        return NaConfig.INSTANCE.getGhostScheduledSend().Bool() && !NekoConfig.sendOnlinePackets.Bool() && getScheduleDate(object) != 0;
    }

    private static void refreshGhostScheduleDate(int currentAccount, TLObject object) {
        if (!isGhostScheduledSendRequest(object)) {
            return;
        }
        int minDate = ConnectionsManager.getInstance(currentAccount).getCurrentTime() + GHOST_SCHEDULE_DELAY;
        if (getScheduleDate(object) < minDate) {
            FileLog.d("GhostMode: Moving stale schedule date of " + object.getClass().getSimpleName() + " forward.");
            setScheduleDate(object, minDate);
        }
    }

    private static boolean isOnlineRequest(TLObject object) {
        return isMessageSendRequest(object) ||
                object instanceof TLRPC.TL_messages_editMessage ||
                object instanceof TLRPC.TL_messages_sendEncrypted ||
                object instanceof TLRPC.TL_messages_sendEncryptedFile ||
                object instanceof TLRPC.TL_messages_sendEncryptedMultiMedia ||
                object instanceof TLRPC.TL_messages_sendEncryptedService;
    }

    public record InterceptResult(boolean blockRequest, RequestDelegate effectiveOnComplete) {

        public static InterceptResult Blocked(RequestDelegate originalOnComplete) {
                return new InterceptResult(true, originalOnComplete);
            }

            public static InterceptResult Proceed(RequestDelegate effectiveOnComplete) {
                return new InterceptResult(false, effectiveOnComplete);
            }
        }
}
