package app.exteraless.ai;

import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.util.ArrayList;

/**
 * Prepares an Ask AI request for a Telegram album: downloads the album photos that are not cached
 * yet and collects every caption, then reports the prompt and local image paths.
 */
public final class AlbumAiRequest implements NotificationCenter.NotificationCenterDelegate {

    public interface Callback {
        void onReady(String prompt, ArrayList<String> imagePaths);
    }

    private static final long DOWNLOAD_TIMEOUT_MS = 30000;

    private static final class Media {

        final MessageObject message;
        final AlbumAi.Kind kind;
        final String caption;
        final File file;
        final ImageLocation location;
        final String fileName;
        boolean pending;
        boolean failed;

        Media(MessageObject message, AlbumAi.Kind kind, String caption, File file,
              ImageLocation location, String fileName) {
            this.message = message;
            this.kind = kind;
            this.caption = caption;
            this.file = file;
            this.location = location;
            this.fileName = fileName;
        }
    }

    private final int currentAccount;
    private final ArrayList<Media> media = new ArrayList<>();
    private final Callback callback;
    private final Runnable timeout = this::finish;
    private boolean started;
    private boolean finished;
    private boolean cancelled;

    public AlbumAiRequest(int currentAccount, ArrayList<MessageObject> album, Callback callback) {
        this.currentAccount = currentAccount;
        this.callback = callback;
        if (album == null) {
            return;
        }
        final FileLoader loader = FileLoader.getInstance(currentAccount);
        for (MessageObject message : album) {
            if (message == null) {
                continue;
            }
            final AlbumAi.Kind kind = message.isPhoto() ? AlbumAi.Kind.PHOTO
                    : message.isVideo() ? AlbumAi.Kind.VIDEO : AlbumAi.Kind.MEDIA;
            final String caption = captionOf(message);
            File file = null;
            ImageLocation location = null;
            String fileName = null;
            if (kind == AlbumAi.Kind.PHOTO) {
                final TLRPC.PhotoSize size = FileLoader.getClosestPhotoSizeWithSize(
                        message.photoThumbs, AndroidUtilities.getPhotoSize());
                if (size != null && size.location != null) {
                    file = loader.getPathToAttach(size, false);
                    location = ImageLocation.getForObject(size, message.photoThumbsObject);
                    fileName = FileLoader.getAttachFileName(size);
                }
            }
            media.add(new Media(message, kind, caption, file, location, fileName));
        }
    }

    public void start() {
        if (started || finished || cancelled) {
            return;
        }
        started = true;
        for (Media item : media) {
            if (item.kind != AlbumAi.Kind.PHOTO || item.file == null || item.location == null) {
                continue;
            }
            if (item.file.exists() && item.file.length() > 0) {
                continue;
            }
            item.pending = true;
        }
        if (!hasPending()) {
            finish();
            return;
        }
        final NotificationCenter center = NotificationCenter.getInstance(currentAccount);
        center.addObserver(this, NotificationCenter.fileLoaded);
        center.addObserver(this, NotificationCenter.fileLoadFailed);
        final FileLoader loader = FileLoader.getInstance(currentAccount);
        for (Media item : media) {
            if (!item.pending) {
                continue;
            }
            loader.loadFile(item.location, item.message, null, FileLoader.PRIORITY_NORMAL,
                    item.message.shouldEncryptPhotoOrVideo() ? 2 : 0);
        }
        AndroidUtilities.runOnUIThread(timeout, DOWNLOAD_TIMEOUT_MS);
        checkPending();
    }

    public void cancel() {
        if (cancelled || finished) {
            return;
        }
        cancelled = true;
        AndroidUtilities.cancelRunOnUIThread(timeout);
        final NotificationCenter center = NotificationCenter.getInstance(currentAccount);
        center.removeObserver(this, NotificationCenter.fileLoaded);
        center.removeObserver(this, NotificationCenter.fileLoadFailed);
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (finished || cancelled) {
            return;
        }
        if (id == NotificationCenter.fileLoadFailed && args.length > 0 && args[0] instanceof String) {
            final String name = (String) args[0];
            for (Media item : media) {
                if (item.pending && name.equals(item.fileName)) {
                    item.failed = true;
                }
            }
        }
        checkPending();
    }

    private boolean hasPending() {
        for (Media item : media) {
            if (!item.pending || item.failed) {
                continue;
            }
            if (item.file != null && item.file.exists() && item.file.length() > 0) {
                continue;
            }
            return true;
        }
        return false;
    }

    private void checkPending() {
        if (finished || cancelled) {
            return;
        }
        if (!hasPending()) {
            finish();
        }
    }

    private void finish() {
        if (finished || cancelled) {
            return;
        }
        finished = true;
        AndroidUtilities.cancelRunOnUIThread(timeout);
        final NotificationCenter center = NotificationCenter.getInstance(currentAccount);
        center.removeObserver(this, NotificationCenter.fileLoaded);
        center.removeObserver(this, NotificationCenter.fileLoadFailed);
        final ArrayList<AlbumAi.Item> items = new ArrayList<>(media.size());
        final ArrayList<String> imagePaths = new ArrayList<>();
        for (Media item : media) {
            final boolean attached = item.kind == AlbumAi.Kind.PHOTO
                    && item.file != null && item.file.exists() && item.file.length() > 0;
            if (attached) {
                imagePaths.add(item.file.getAbsolutePath());
            }
            items.add(new AlbumAi.Item(item.kind, attached, item.caption));
        }
        if (callback != null) {
            callback.onReady(AlbumAi.buildPrompt(items), imagePaths);
        }
    }

    private static String captionOf(MessageObject message) {
        if (!TextUtils.isEmpty(message.caption)) {
            return message.caption.toString();
        }
        if (!TextUtils.isEmpty(message.messageText)) {
            return message.messageText.toString();
        }
        return null;
    }
}
