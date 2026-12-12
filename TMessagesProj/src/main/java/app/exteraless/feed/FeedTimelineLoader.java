package app.exteraless.feed;

import android.text.TextUtils;

import androidx.collection.LongSparseArray;

import org.telegram.SQLite.SQLiteCursor;
import org.telegram.SQLite.SQLiteException;
import org.telegram.SQLite.SQLitePreparedStatement;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Чтение ленты из локальной базы: перечисление каналов пользователя и выборка их сообщений,
 * слитых в один поток по ключу (date, uid, mid) в порядке убывания.
 * Все методы выполняются на очереди MessagesStorage.
 */
final class FeedTimelineLoader {

    private static final int CHUNK_SIZE = 30;
    private static final int NEWER_PAGE_SIZE = 50;
    private static final int MAX_ROWS_SCANNED_FOR_UNREAD = 200;
    private static final int WINDOW_SIZE = 500;
    private static final int DIALOG_BATCH_SIZE = 64;
    private static final int ALBUM_TAIL_LOOKUP = 9;
    private static final int STREAM_INITIAL_BATCH = 8;
    private static final String MESSAGE_BY_KEY_SQL = "SELECT data, mid, date, uid FROM messages_v2 WHERE mid = ? AND uid = ?";

    private final int currentAccount;

    private volatile ChannelSet channelSetCache;
    private final AtomicInteger channelCacheEpoch = new AtomicInteger();

    private enum Direction {
        OLDER("<"),
        NEWER(">");

        final String operator;

        Direction(String operator) {
            this.operator = operator;
        }
    }

    public static final class ChannelEnumeration {
        boolean hasChannels;
        int configGeneration;
        int cacheEpoch;
        final ArrayList<ChannelSnapshot> included = new ArrayList<>();
        final ArrayList<TLRPC.Chat> channels = new ArrayList<>();
    }

    public static final class ChannelSet {
        final int configGen;
        boolean hasChannels;
        final int sessionGen;
        final ArrayList<long[]> includedRows = new ArrayList<>();
        final ArrayList<TLRPC.Chat> channels = new ArrayList<>();

        public ChannelSet(int sessionGen, int configGen) {
            this.sessionGen = sessionGen;
            this.configGen = configGen;
        }
    }

    public static final class ChannelSnapshot {
        int depthDate;
        int depthMid;
        final long dialogId;
        boolean hasCached;
        boolean hasHole;
        int holeEnd;
        boolean incomplete;
        boolean localStartReached;
        final int readInboxMax;
        final int topMessage;
        final int unreadCount;

        public ChannelSnapshot(long dialogId, int readInboxMax, int unreadCount, int topMessage) {
            this.dialogId = dialogId;
            this.readInboxMax = readInboxMax;
            this.unreadCount = unreadCount;
            this.topMessage = topMessage;
        }
    }

    public static final class Cursor {
        int date;
        int mid;
        long uid;

        public boolean isEmpty() {
            return date == 0;
        }

        public void set(int date, long uid, int mid) {
            this.date = date;
            this.uid = uid;
            this.mid = mid;
        }
    }

    public static final class NewerPage {
        boolean hasMore;
        final ArrayList<TLRPC.Message> messages = new ArrayList<>();
        final ArrayList<TLRPC.User> users = new ArrayList<>();
        final ArrayList<TLRPC.Chat> chats = new ArrayList<>();
        final Cursor first = new Cursor();
    }

    public static final class OlderPage {
        boolean hasIncomplete;
        int lastChunkRowCount;
        final ArrayList<TLRPC.Message> messages = new ArrayList<>();
        final ArrayList<TLRPC.User> users = new ArrayList<>();
        final ArrayList<TLRPC.Chat> chats = new ArrayList<>();
        final ArrayList<long[]> backfillCandidates = new ArrayList<>();
        final Cursor last = new Cursor();
        final Cursor first = new Cursor();
    }

    public static final class WindowPage {
        boolean truncated;
        final ArrayList<TLRPC.Message> messages = new ArrayList<>();
        final ArrayList<TLRPC.User> users = new ArrayList<>();
        final ArrayList<TLRPC.Chat> chats = new ArrayList<>();
    }

    private static final class ChannelStream {
        final long dialogId;
        final String startBound;
        final String endBound;
        long[] keys = new long[STREAM_INITIAL_BATCH];
        int size;
        int position;
        boolean started;
        boolean exhausted;

        ChannelStream(long dialogId, String startBound, String endBound) {
            this.dialogId = dialogId;
            this.startBound = startBound;
            this.endBound = endBound;
        }

        void append(int date, int mid) {
            if (size == keys.length) {
                keys = Arrays.copyOf(keys, keys.length * 2);
            }
            keys[size++] = ((long) date << 32) | (mid & 0xffffffffL);
        }

        void sort(boolean ascending) {
            Arrays.sort(keys, 0, size);
            if (!ascending) {
                for (int i = 0, j = size - 1; i < j; i++, j--) {
                    long key = keys[i];
                    keys[i] = keys[j];
                    keys[j] = key;
                }
            }
        }

        long headKey() {
            return keys[position];
        }
    }

    private static final class TimelineMerger {
        private final MessagesStorage messagesStorage;
        private final boolean ascending;
        private final ArrayList<ChannelStream> streams = new ArrayList<>();
        private final HashSet<Long> dialogIds = new HashSet<>();
        private PriorityQueue<ChannelStream> queue;
        private ChannelStream pendingRefill;
        private int expectedRows;

        TimelineMerger(MessagesStorage messagesStorage, boolean ascending, int expectedRows) {
            this.messagesStorage = messagesStorage;
            this.ascending = ascending;
            this.expectedRows = expectedRows;
        }

        void addChannel(long dialogId, String startBound, String endBound) {
            if (dialogIds.add(dialogId)) {
                streams.add(new ChannelStream(dialogId, startBound, endBound));
            }
        }

        private static int compareHeads(ChannelStream first, ChannelStream second) {
            long firstKey = first.headKey();
            long secondKey = second.headKey();
            int firstDate = (int) (firstKey >> 32);
            int secondDate = (int) (secondKey >> 32);
            if (firstDate != secondDate) {
                return Integer.compare(firstDate, secondDate);
            }
            if (first.dialogId != second.dialogId) {
                return Long.compare(first.dialogId, second.dialogId);
            }
            return Integer.compare((int) firstKey, (int) secondKey);
        }

        private void start() throws SQLiteException {
            Comparator<ChannelStream> comparator = ascending ? TimelineMerger::compareHeads : (first, second) -> compareHeads(second, first);
            queue = new PriorityQueue<>(Math.max(1, streams.size()), comparator);
            int limit = Math.max(1, Math.min(expectedRows, STREAM_INITIAL_BATCH));
            for (int from = 0; from < streams.size(); from += DIALOG_BATCH_SIZE) {
                fill(streams.subList(from, Math.min(from + DIALOG_BATCH_SIZE, streams.size())), limit);
            }
            for (int i = 0; i < streams.size(); i++) {
                ChannelStream stream = streams.get(i);
                if (stream.size > 0) {
                    queue.add(stream);
                }
            }
        }

        private void fill(List<ChannelStream> batch, int limit) throws SQLiteException {
            StringBuilder sql = new StringBuilder();
            LongSparseArray<ChannelStream> byDialogId = new LongSparseArray<>(batch.size());
            for (int i = 0; i < batch.size(); i++) {
                ChannelStream stream = batch.get(i);
                if (sql.length() > 0) {
                    sql.append(" UNION ALL ");
                }
                sql.append("SELECT uid, date, mid FROM (SELECT uid, date, mid FROM messages_v2 WHERE uid = ");
                sql.append(stream.dialogId);
                sql.append(" AND mid > 0");
                if (stream.started) {
                    long lastKey = stream.keys[stream.size - 1];
                    sql.append(ascending ? " AND (date, mid) > (" : " AND (date, mid) < (");
                    sql.append((int) (lastKey >> 32));
                    sql.append(", ");
                    sql.append((int) lastKey);
                    sql.append(')');
                } else if (stream.startBound != null) {
                    sql.append(stream.startBound);
                }
                if (stream.endBound != null) {
                    sql.append(stream.endBound);
                }
                sql.append(ascending ? " ORDER BY date ASC, mid ASC LIMIT " : " ORDER BY date DESC, mid DESC LIMIT ");
                sql.append(limit);
                sql.append(')');
                stream.started = true;
                stream.size = 0;
                stream.position = 0;
                byDialogId.put(stream.dialogId, stream);
            }
            SQLiteCursor sqlCursor = messagesStorage.getDatabase().queryFinalized(sql.toString(), new Object[0]);
            try {
                while (sqlCursor.next()) {
                    ChannelStream stream = byDialogId.get(sqlCursor.longValue(0));
                    if (stream != null) {
                        stream.append(sqlCursor.intValue(1), sqlCursor.intValue(2));
                    }
                }
            } finally {
                sqlCursor.dispose();
            }
            for (int i = 0; i < batch.size(); i++) {
                ChannelStream stream = batch.get(i);
                stream.exhausted = stream.size < limit;
                stream.sort(ascending);
            }
        }

        boolean next(Cursor out) throws SQLiteException {
            if (queue == null) {
                start();
            }
            if (pendingRefill != null) {
                ChannelStream stream = pendingRefill;
                pendingRefill = null;
                fill(Collections.singletonList(stream), Math.max(expectedRows, STREAM_INITIAL_BATCH));
                if (stream.size > 0) {
                    queue.add(stream);
                }
            }
            ChannelStream stream = queue.poll();
            if (stream == null) {
                return false;
            }
            long key = stream.headKey();
            out.set((int) (key >> 32), stream.dialogId, (int) key);
            stream.position++;
            if (expectedRows > 0) {
                expectedRows--;
            }
            if (stream.position < stream.size) {
                queue.add(stream);
            } else if (!stream.exhausted) {
                pendingRefill = stream;
            }
            return true;
        }
    }

    public FeedTimelineLoader(int currentAccount) {
        this.currentAccount = currentAccount;
    }

    private static String channelCursorBound(long dialogId, Cursor cursor, Direction direction, boolean inclusive) {
        StringBuilder sql = new StringBuilder();
        if (dialogId == cursor.uid) {
            sql.append(" AND (date, mid) ");
            sql.append(direction.operator);
            if (inclusive) {
                sql.append('=');
            }
            sql.append(" (");
            sql.append(cursor.date);
            sql.append(", ");
            sql.append(cursor.mid);
            sql.append(')');
        } else {
            boolean sameDateIncluded = direction == Direction.OLDER ? dialogId < cursor.uid : dialogId > cursor.uid;
            sql.append(" AND date ");
            sql.append(direction.operator);
            if (sameDateIncluded) {
                sql.append('=');
            }
            sql.append(' ');
            sql.append(cursor.date);
        }
        return sql.toString();
    }

    private ChannelSet buildChannelSet(FeedConfig feedConfig, int sessionGen, int configGen) {
        ChannelSet channelSet = new ChannelSet(sessionGen, configGen);
        try {
            MessagesStorage messagesStorage = MessagesStorage.getInstance(currentAccount);
            StringBuilder sql = new StringBuilder("SELECT did, inbox_max, unread_count, last_mid FROM dialogs WHERE did < 0");
            if (!feedConfig.getIncludeArchived()) {
                sql.append(" AND folder_id != 1");
            }
            sql.append(" ORDER BY date DESC");

            ArrayList<long[]> rows = new ArrayList<>();
            ArrayList<Long> chatIds = new ArrayList<>();
            SQLiteCursor sqlCursor = messagesStorage.getDatabase().queryFinalized(sql.toString(), new Object[0]);
            try {
                while (sqlCursor.next()) {
                    long dialogId = sqlCursor.longValue(0);
                    rows.add(new long[]{dialogId, sqlCursor.intValue(1), sqlCursor.intValue(2), sqlCursor.intValue(3)});
                    chatIds.add(-dialogId);
                }
            } finally {
                sqlCursor.dispose();
            }
            if (chatIds.isEmpty()) {
                return channelSet;
            }

            ArrayList<TLRPC.Chat> chats = new ArrayList<>();
            messagesStorage.getChatsInternal(TextUtils.join(",", chatIds), chats);
            LongSparseArray<TLRPC.Chat> chatsById = new LongSparseArray<>(chats.size());
            for (int i = 0; i < chats.size(); i++) {
                TLRPC.Chat chat = chats.get(i);
                if (chat != null) {
                    chatsById.put(chat.id, chat);
                }
            }
            for (int i = 0; i < rows.size(); i++) {
                long[] row = rows.get(i);
                TLRPC.Chat chat = chatsById.get(-row[0]);
                if (!FeedController.isEligibleChannel(chat)) {
                    continue;
                }
                channelSet.hasChannels = true;
                channelSet.channels.add(chat);
                if (!feedConfig.isExcluded(row[0])) {
                    channelSet.includedRows.add(row);
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return channelSet;
    }

    private static void clusterGroupedMessages(ArrayList<TLRPC.Message> messages) {
        if (messages.size() < 3) {
            return;
        }
        HashMap<Long, ArrayList<TLRPC.Message>> albums = new HashMap<>();
        boolean hasAlbums = false;
        for (int i = 0; i < messages.size(); i++) {
            long groupedId = messages.get(i).grouped_id;
            if (groupedId != 0) {
                ArrayList<TLRPC.Message> album = albums.get(groupedId);
                if (album == null) {
                    album = new ArrayList<>();
                    albums.put(groupedId, album);
                } else {
                    hasAlbums = true;
                }
                album.add(messages.get(i));
            }
        }
        if (!hasAlbums) {
            return;
        }
        ArrayList<TLRPC.Message> clustered = new ArrayList<>(messages.size());
        HashSet<Long> appended = new HashSet<>();
        for (int i = 0; i < messages.size(); i++) {
            TLRPC.Message message = messages.get(i);
            long groupedId = message.grouped_id;
            if (groupedId == 0) {
                clustered.add(message);
            } else if (appended.add(groupedId)) {
                clustered.addAll(albums.get(groupedId));
            }
        }
        messages.clear();
        messages.addAll(clustered);
    }

    private static int compareDesc(Cursor first, Cursor second) {
        if (first.date != second.date) {
            return first.date > second.date ? -1 : 1;
        }
        if (first.uid != second.uid) {
            return first.uid > second.uid ? -1 : 1;
        }
        return -Integer.compare(first.mid, second.mid);
    }

    private void completeTrailingAlbum(MessagesStorage messagesStorage, OlderPage page, ArrayList<Long> usersToLoad, ArrayList<Long> chatsToLoad) throws SQLiteException {
        if (page.messages.isEmpty()) {
            return;
        }
        TLRPC.Message tail = page.messages.get(page.messages.size() - 1);
        if (tail.grouped_id == 0) {
            return;
        }
        SQLiteCursor sqlCursor = messagesStorage.getDatabase().queryFinalized("SELECT data, mid, date, uid FROM messages_v2 WHERE uid = " + tail.dialog_id + " AND mid > 0 AND mid < " + tail.id + " ORDER BY date DESC, mid DESC LIMIT " + ALBUM_TAIL_LOOKUP, new Object[0]);
        try {
            while (sqlCursor.next()) {
                TLRPC.Message message = readMessage(sqlCursor);
                if (message == null || message.grouped_id != tail.grouped_id) {
                    break;
                }
                page.messages.add(message);
                MessagesStorage.addUsersAndChatsFromMessage(message, usersToLoad, chatsToLoad, null);
            }
        } finally {
            sqlCursor.dispose();
        }
    }

    private Cursor findUnreadBoundary(MessagesStorage messagesStorage, ArrayList<ChannelSnapshot> channels, int minDate) {
        StringBuilder sql = new StringBuilder();
        Cursor boundary = null;
        int batched = 0;
        for (int i = 0; i < channels.size(); i++) {
            ChannelSnapshot channel = channels.get(i);
            if (channel.topMessage > channel.readInboxMax || channel.unreadCount > 0) {
                if (sql.length() > 0) {
                    sql.append(" UNION ALL ");
                }
                sql.append("SELECT date, uid, mid FROM messages_v2 WHERE uid = ");
                sql.append(channel.dialogId);
                sql.append(" AND mid > ");
                sql.append(channel.readInboxMax);
                sql.append(" AND mid > 0");
                if (minDate > 0) {
                    sql.append(" AND +date >= ");
                    sql.append(minDate);
                }
                batched++;
            }
            if (batched > 0 && (batched == DIALOG_BATCH_SIZE || i == channels.size() - 1)) {
                Cursor batchBoundary = queryUnreadBoundary(messagesStorage, sql);
                if (batchBoundary != null && (boundary == null || compareDesc(batchBoundary, boundary) > 0)) {
                    boundary = batchBoundary;
                }
                sql.setLength(0);
                batched = 0;
            }
        }
        return boundary;
    }

    private static void loadChannelDepths(MessagesStorage messagesStorage, ArrayList<ChannelSnapshot> channels) throws SQLiteException {
        LongSparseArray<ChannelSnapshot> byDialogId = new LongSparseArray<>(channels.size());
        for (int i = 0; i < channels.size(); i++) {
            ChannelSnapshot channel = channels.get(i);
            channel.depthMid = 0;
            channel.depthDate = Integer.MAX_VALUE;
            channel.hasCached = false;
            channel.localStartReached = false;
            byDialogId.put(channel.dialogId, channel);
        }
        int from = 0;
        while (from < channels.size()) {
            int to = Math.min(from + DIALOG_BATCH_SIZE, channels.size());
            StringBuilder sql = new StringBuilder();
            for (int i = from; i < to; i++) {
                if (sql.length() > 0) {
                    sql.append(" UNION ALL ");
                }
                ChannelSnapshot channel = channels.get(i);
                sql.append("SELECT uid, mid, date FROM (SELECT uid, mid, date FROM messages_v2 WHERE uid = ");
                sql.append(channel.dialogId);
                sql.append(" AND mid >= ");
                sql.append(Math.max(channel.holeEnd, 1));
                sql.append(" ORDER BY date ASC, mid ASC LIMIT 1)");
            }
            SQLiteCursor sqlCursor = messagesStorage.getDatabase().queryFinalized(sql.toString(), new Object[0]);
            try {
                while (sqlCursor.next()) {
                    ChannelSnapshot channel = byDialogId.get(sqlCursor.longValue(0));
                    if (channel != null) {
                        channel.depthMid = sqlCursor.intValue(1);
                        channel.depthDate = sqlCursor.intValue(2);
                        channel.hasCached = true;
                    }
                }
            } finally {
                sqlCursor.dispose();
            }
            from = to;
        }
        for (int i = 0; i < channels.size(); i++) {
            ChannelSnapshot channel = channels.get(i);
            channel.localStartReached = !channel.hasHole && channel.hasCached;
        }
    }

    private int loadChunk(TimelineMerger merger, SQLitePreparedStatement messageStatement, OlderPage page, ArrayList<Long> usersToLoad, ArrayList<Long> chatsToLoad) throws SQLiteException {
        int rowCount = 0;
        Cursor key = new Cursor();
        while (rowCount < CHUNK_SIZE && merger.next(key)) {
            rowCount++;
            page.last.set(key.date, key.uid, key.mid);
            if (page.first.isEmpty()) {
                page.first.set(page.last.date, page.last.uid, page.last.mid);
            }
            TLRPC.Message message = readMessageByKey(messageStatement, key);
            if (message != null) {
                page.messages.add(message);
                MessagesStorage.addUsersAndChatsFromMessage(message, usersToLoad, chatsToLoad, null);
            }
        }
        return rowCount;
    }

    private Cursor queryUnreadBoundary(MessagesStorage messagesStorage, StringBuilder sql) {
        try {
            SQLiteCursor sqlCursor = messagesStorage.getDatabase().queryFinalized(sql.toString(), new Object[0]);
            try {
                Cursor boundary = null;
                Cursor row = new Cursor();
                while (sqlCursor.next()) {
                    row.set(sqlCursor.intValue(0), sqlCursor.longValue(1), sqlCursor.intValue(2));
                    if (boundary == null) {
                        boundary = new Cursor();
                        boundary.set(row.date, row.uid, row.mid);
                    } else if (compareDesc(row, boundary) > 0) {
                        boundary.set(row.date, row.uid, row.mid);
                    }
                }
                return boundary;
            } finally {
                sqlCursor.dispose();
            }
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    private TLRPC.Message readMessageByKey(SQLitePreparedStatement messageStatement, Cursor key) throws SQLiteException {
        SQLiteCursor sqlCursor = messageStatement.query(new Object[]{key.mid, key.uid});
        if (!sqlCursor.next()) {
            return null;
        }
        return readMessage(sqlCursor);
    }

    private TLRPC.Message readMessage(SQLiteCursor sqlCursor) throws SQLiteException {
        NativeByteBuffer data = sqlCursor.byteBufferValue(0);
        if (data == null) {
            return null;
        }
        TLRPC.Message message;
        try {
            message = TLRPC.Message.TLdeserialize(data, data.readInt32(false), false);
            if (message == null) {
                return null;
            }
            message.readAttachPath(data, UserConfig.getInstance(currentAccount).clientUserId);
        } finally {
            data.reuse();
        }
        if (message instanceof TLRPC.TL_messageEmpty || message.action != null) {
            return null;
        }
        message.id = sqlCursor.intValue(1);
        message.date = sqlCursor.intValue(2);
        message.dialog_id = sqlCursor.longValue(3);
        return message;
    }

    /**
     * Возвращает состав ленты: все подходящие каналы аккаунта и снимки тех из них,
     * что не скрыты пользователем. Результат кэшируется до смены поколения сессии
     * или настроек; forceRefresh пересобирает его принудительно.
     */
    public ChannelEnumeration enumerateChannels(FeedConfig feedConfig, int sessionGen, boolean forceRefresh) {
        final int epoch = channelCacheEpoch.get();
        ChannelSet channelSet = channelSetCache;
        int configGen = feedConfig.getGeneration();
        if (forceRefresh || channelSet == null || channelSet.sessionGen != sessionGen || channelSet.configGen != configGen) {
            channelSet = buildChannelSet(feedConfig, sessionGen, configGen);
            synchronized (this) {
                if (epoch == channelCacheEpoch.get()) {
                    channelSetCache = channelSet;
                }
            }
        }
        ChannelEnumeration enumeration = new ChannelEnumeration();
        enumeration.hasChannels = channelSet.hasChannels;
        enumeration.configGeneration = channelSet.configGen;
        enumeration.cacheEpoch = epoch;
        enumeration.channels.addAll(channelSet.channels);
        for (int i = 0; i < channelSet.includedRows.size(); i++) {
            long[] row = channelSet.includedRows.get(i);
            enumeration.included.add(new ChannelSnapshot(row[0], (int) row[1], (int) row[2], (int) row[3]));
        }
        return enumeration;
    }

    public synchronized void invalidateChannelCache() {
        channelSetCache = null;
        channelCacheEpoch.incrementAndGet();
    }

    public int getChannelCacheEpoch() {
        return channelCacheEpoch.get();
    }

    public boolean isEnumerationCurrent(ChannelEnumeration enumeration) {
        return enumeration != null && enumeration.cacheEpoch == channelCacheEpoch.get();
    }

    /**
     * Перечитывает уже показанный отрезок ленты между двумя курсорами включительно.
     * Если отрезок вырос сверх лимита, страница помечается truncated и вызывающий
     * перестраивает ленту с нуля.
     */
    public WindowPage loadChannelWindow(ArrayList<Long> dialogIds, Cursor newest, Cursor oldest) {
        WindowPage page = new WindowPage();
        if (dialogIds.isEmpty() || newest.isEmpty() || oldest.isEmpty()) {
            return page;
        }
        try {
            MessagesStorage messagesStorage = MessagesStorage.getInstance(currentAccount);
            ArrayList<Long> usersToLoad = new ArrayList<>();
            ArrayList<Long> chatsToLoad = new ArrayList<>();
            TimelineMerger merger = new TimelineMerger(messagesStorage, false, WINDOW_SIZE + 1);
            for (int i = 0; i < dialogIds.size(); i++) {
                long dialogId = dialogIds.get(i);
                merger.addChannel(dialogId, channelCursorBound(dialogId, newest, Direction.OLDER, true), channelCursorBound(dialogId, oldest, Direction.NEWER, true));
            }

            SQLitePreparedStatement messageStatement = messagesStorage.getDatabase().executeFast(MESSAGE_BY_KEY_SQL);
            try {
                int rowCount = 0;
                Cursor key = new Cursor();
                while (merger.next(key)) {
                    rowCount++;
                    if (rowCount > WINDOW_SIZE) {
                        page.truncated = true;
                        break;
                    }
                    TLRPC.Message message = readMessageByKey(messageStatement, key);
                    if (message != null) {
                        page.messages.add(message);
                        MessagesStorage.addUsersAndChatsFromMessage(message, usersToLoad, chatsToLoad, null);
                    }
                }
            } finally {
                messageStatement.dispose();
            }
            if (!usersToLoad.isEmpty()) {
                messagesStorage.getUsersInternal(usersToLoad, page.users);
            }
            if (!chatsToLoad.isEmpty()) {
                messagesStorage.getChatsInternal(TextUtils.join(",", chatsToLoad), page.chats);
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        clusterGroupedMessages(page.messages);
        return page;
    }

    /**
     * Догружает сообщения новее переданного курсора — то, что пришло в каналы,
     * пока лента была открыта. hasMore выставляется, когда страница заполнена целиком.
     */
    public NewerPage loadNewerPage(ArrayList<ChannelSnapshot> channels, Cursor newest) {
        NewerPage page = new NewerPage();
        page.first.set(newest.date, newest.uid, newest.mid);
        try {
            MessagesStorage messagesStorage = MessagesStorage.getInstance(currentAccount);
            TimelineMerger merger = new TimelineMerger(messagesStorage, true, NEWER_PAGE_SIZE);
            for (int i = 0; i < channels.size(); i++) {
                long dialogId = channels.get(i).dialogId;
                merger.addChannel(dialogId, channelCursorBound(dialogId, newest, Direction.NEWER, false), null);
            }
            ArrayList<Long> usersToLoad = new ArrayList<>();
            ArrayList<Long> chatsToLoad = new ArrayList<>();

            int rowCount = 0;
            SQLitePreparedStatement messageStatement = messagesStorage.getDatabase().executeFast(MESSAGE_BY_KEY_SQL);
            try {
                Cursor key = new Cursor();
                while (rowCount < NEWER_PAGE_SIZE && merger.next(key)) {
                    rowCount++;
                    page.first.set(key.date, key.uid, key.mid);
                    TLRPC.Message message = readMessageByKey(messageStatement, key);
                    if (message != null) {
                        page.messages.add(message);
                        MessagesStorage.addUsersAndChatsFromMessage(message, usersToLoad, chatsToLoad, null);
                    }
                }
            } finally {
                messageStatement.dispose();
            }
            page.hasMore = rowCount == NEWER_PAGE_SIZE;
            if (!usersToLoad.isEmpty()) {
                messagesStorage.getUsersInternal(usersToLoad, page.users);
            }
            if (!chatsToLoad.isEmpty()) {
                messagesStorage.getChatsInternal(TextUtils.join(",", chatsToLoad), page.chats);
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        clusterGroupedMessages(page.messages);
        return page;
    }

    /**
     * Основная выборка ленты вниз от курсора. Сначала выясняет, докуда у каждого канала
     * есть локальная история: каналы, чей кэш обрывается выше общей границы, попадают в
     * backfillCandidates, а нижняя граница выборки поднимается до их глубины, чтобы не
     * показать дыру. Если хотя бы одному кандидату нечего показать вовсе, страница
     * возвращается пустой — сначала докачка с сервера.
     */
    public OlderPage loadOlderPage(ArrayList<ChannelSnapshot> channels, Cursor from, HashSet<Long> completeDialogIds) {
        OlderPage page = new OlderPage();
        boolean fromTimelineStart = from.isEmpty();
        page.last.set(from.date, from.uid, from.mid);
        try {
            ArrayList<Long> dialogIds = new ArrayList<>(channels.size());
            for (int i = 0; i < channels.size(); i++) {
                dialogIds.add(channels.get(i).dialogId);
            }
            String dialogIdsSql = TextUtils.join(",", dialogIds);
            MessagesStorage messagesStorage = MessagesStorage.getInstance(currentAccount);

            HashMap<Long, Integer> holeEnds = new HashMap<>();
            SQLiteCursor sqlCursor = messagesStorage.getDatabase().queryFinalized("SELECT uid, max(end) FROM messages_holes WHERE uid IN (" + dialogIdsSql + ") GROUP BY uid", new Object[0]);
            try {
                while (sqlCursor.next()) {
                    holeEnds.put(sqlCursor.longValue(0), sqlCursor.intValue(1));
                }
            } finally {
                sqlCursor.dispose();
            }
            for (int i = 0; i < channels.size(); i++) {
                ChannelSnapshot channel = channels.get(i);
                Integer holeEnd = holeEnds.get(channel.dialogId);
                channel.hasHole = holeEnd != null;
                channel.holeEnd = holeEnd != null ? holeEnd : 0;
            }
            loadChannelDepths(messagesStorage, channels);

            int minDate = 0;
            for (int i = 0; i < channels.size(); i++) {
                ChannelSnapshot channel = channels.get(i);
                channel.incomplete = !channel.localStartReached && !completeDialogIds.contains(channel.dialogId);
                if (!channel.incomplete) {
                    continue;
                }
                page.hasIncomplete = true;
                minDate = Math.max(minDate, channel.depthDate);
                long backfillFromMessageId;
                if (channel.hasCached) {
                    backfillFromMessageId = channel.depthMid;
                } else {
                    int knownTop = Math.max(channel.holeEnd, channel.topMessage);
                    backfillFromMessageId = knownTop > 0 ? knownTop + 1 : 0;
                }
                page.backfillCandidates.add(new long[]{channel.dialogId, backfillFromMessageId, channel.depthDate});
            }
            Collections.sort(page.backfillCandidates, new Comparator<long[]>() {
                @Override
                public int compare(long[] first, long[] second) {
                    return Long.compare(second[2], first[2]);
                }
            });
            if (minDate == Integer.MAX_VALUE) {
                return page;
            }

            Cursor unreadBoundary = fromTimelineStart ? findUnreadBoundary(messagesStorage, channels, minDate) : null;
            ArrayList<Long> usersToLoad = new ArrayList<>();
            ArrayList<Long> chatsToLoad = new ArrayList<>();
            TimelineMerger merger = new TimelineMerger(messagesStorage, false, unreadBoundary == null ? CHUNK_SIZE : MAX_ROWS_SCANNED_FOR_UNREAD + CHUNK_SIZE);
            String endBound = minDate > 0 ? " AND date >= " + minDate : null;
            for (int i = 0; i < dialogIds.size(); i++) {
                long dialogId = dialogIds.get(i);
                merger.addChannel(dialogId, page.last.isEmpty() ? null : channelCursorBound(dialogId, page.last, Direction.OLDER, false), endBound);
            }
            int loadedRows = 0;
            SQLitePreparedStatement messageStatement = messagesStorage.getDatabase().executeFast(MESSAGE_BY_KEY_SQL);
            try {
                do {
                    int chunkRows = loadChunk(merger, messageStatement, page, usersToLoad, chatsToLoad);
                    page.lastChunkRowCount = chunkRows;
                    loadedRows += chunkRows;
                    if (chunkRows < CHUNK_SIZE || unreadBoundary == null || loadedRows >= MAX_ROWS_SCANNED_FOR_UNREAD) {
                        break;
                    }
                } while (compareDesc(page.last, unreadBoundary) < 0);
            } finally {
                messageStatement.dispose();
            }
            completeTrailingAlbum(messagesStorage, page, usersToLoad, chatsToLoad);

            for (int i = 0; i < dialogIds.size(); i++) {
                long chatId = -dialogIds.get(i);
                if (!chatsToLoad.contains(chatId)) {
                    chatsToLoad.add(chatId);
                }
            }
            if (!usersToLoad.isEmpty()) {
                messagesStorage.getUsersInternal(usersToLoad, page.users);
            }
            if (!chatsToLoad.isEmpty()) {
                messagesStorage.getChatsInternal(TextUtils.join(",", chatsToLoad), page.chats);
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        clusterGroupedMessages(page.messages);
        return page;
    }
}
