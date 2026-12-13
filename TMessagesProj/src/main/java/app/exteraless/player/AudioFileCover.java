package app.exteraless.player;

import android.graphics.Bitmap;
import android.text.TextUtils;
import android.util.LruCache;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.audioinfo.AudioInfo;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Optional;
import java.util.function.Consumer;

public final class AudioFileCover {

    private static final int MAX_CACHE_BYTES = 8 * 1024 * 1024;

    private static final LruCache<String, Optional<Bitmap>> covers = new LruCache<String, Optional<Bitmap>>(MAX_CACHE_BYTES) {
        @Override
        protected int sizeOf(String key, Optional<Bitmap> value) {
            if (value == null || !value.isPresent()) {
                return 64;
            }
            Bitmap bitmap = value.get();
            return bitmap.isRecycled() ? 64 : Math.max(64, bitmap.getAllocationByteCount());
        }
    };
    private static final HashMap<String, ArrayList<Consumer<Bitmap>>> pending = new HashMap<>();

    private AudioFileCover() {
    }

    public static void clearCache() {
        covers.evictAll();
    }

    public static void loadSmallCover(MessageObject messageObject, Consumer<Bitmap> callback) {
        if (messageObject == null || messageObject.messageOwner == null) {
            return;
        }
        final TLRPC.Document document = messageObject.getDocument();
        if (document == null) {
            return;
        }
        final int account = messageObject.currentAccount;
        final String key = account + "_" + document.id;
        final Optional<Bitmap> cached = covers.get(key);
        if (cached != null) {
            if (cached.isPresent() && !cached.get().isRecycled()) {
                callback.accept(cached.get());
                return;
            }
            if (!cached.isPresent()) {
                return;
            }
            covers.remove(key);
        }
        final ArrayList<Consumer<Bitmap>> waiting = pending.get(key);
        if (waiting != null) {
            waiting.add(callback);
            return;
        }
        final ArrayList<Consumer<Bitmap>> callbacks = new ArrayList<>();
        callbacks.add(callback);
        pending.put(key, callbacks);
        final String attachPath = messageObject.messageOwner.attachPath;
        final File downloaded = FileLoader.getInstance(account).getPathToAttach(document);
        Utilities.globalQueue.postRunnable(() -> {
            File file = null;
            if (!TextUtils.isEmpty(attachPath)) {
                final File attach = new File(attachPath);
                if (attach.exists()) {
                    file = attach;
                }
            }
            if (file == null) {
                file = downloaded;
            }
            if (file == null || file.length() == 0) {
                AndroidUtilities.runOnUIThread(() -> pending.remove(key));
                return;
            }
            final AudioInfo info = AudioInfo.getAudioInfo(file);
            final Bitmap cover = info != null ? info.getSmallCover() : null;
            AndroidUtilities.runOnUIThread(() -> {
                covers.put(key, Optional.ofNullable(cover));
                final ArrayList<Consumer<Bitmap>> done = pending.remove(key);
                if (done == null || cover == null) {
                    return;
                }
                for (Consumer<Bitmap> c : done) {
                    c.accept(cover);
                }
            });
        });
    }
}
