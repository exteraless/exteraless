import app.exteraless.ai.AlbumAiRequest;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;

public final class AlbumAiRequestTest {

    private static File dir;

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            throw new IllegalArgumentException("expected scenario and directory");
        }
        dir = new File(args[1]);
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IllegalStateException("cannot create " + dir);
        }
        switch (args[0]) {
            case "cached_album":
                cachedAlbum();
                break;
            case "downloads_missing_photo":
                downloadsMissingPhoto();
                break;
            case "public_storage_path_changes":
                publicStoragePathChanges();
                break;
            case "failed_download":
                failedDownload();
                break;
            case "unrelated_failure_waits":
                unrelatedFailureWaits();
                break;
            case "timeout_finishes":
                timeoutFinishes();
                break;
            case "cancel_suppresses":
                cancelSuppresses();
                break;
            case "mixed_album":
                mixedAlbum();
                break;
            case "message_text_caption":
                messageTextCaption();
                break;
            default:
                throw new IllegalArgumentException("unknown scenario: " + args[0]);
        }
        System.out.println("AlbumAiRequest " + args[0] + ": passed");
    }

    private static void cachedAlbum() throws Exception {
        reset();
        MessageObject first = photo("one.jpg", "First caption", true);
        MessageObject second = photo("two.jpg", null, true);
        MessageObject third = photo("three.jpg", "Third caption", true);
        Result result = new Result();
        new AlbumAiRequest(0, album(first, second, third), result).start();

        check(result.calls == 1, "callback");
        check(result.paths.size() == 3, "all cached photos are attached");
        check(result.paths.get(0).equals(first.messageOwner.file.getAbsolutePath()), "first path");
        check(result.paths.get(1).equals(second.messageOwner.file.getAbsolutePath()), "second path");
        check(result.paths.get(2).equals(third.messageOwner.file.getAbsolutePath()), "third path");
        contains(result.prompt, "Telegram album message with 3 photos.");
        contains(result.prompt, "Attached images, in order: Photo 1, Photo 2, Photo 3.");
        contains(result.prompt, "- Photo 1 caption: First caption");
        contains(result.prompt, "- Photo 3 caption: Third caption");
        check(FileLoader.instance.loaded.isEmpty(), "nothing to download");
        check(NotificationCenter.instance.observerCount() == 0, "observer removed");
        check(AndroidUtilities.timeoutRunnable == null, "no timeout");
    }

    private static void downloadsMissingPhoto() throws Exception {
        reset();
        MessageObject first = photo("one.jpg", "First caption", false);
        first.encrypt = true;
        MessageObject second = photo("two.jpg", null, true);
        Result result = new Result();
        AlbumAiRequest request = new AlbumAiRequest(0, album(first, second), result);
        request.start();

        check(result.calls == 0, "waits for the photo");
        check(FileLoader.instance.loaded.size() == 1, "one download");
        check("one.jpg".equals(FileLoader.instance.loaded.get(0)), "download name");
        check(FileLoader.instance.loadedMessages.get(0) == first, "download parent");
        check(FileLoader.instance.cacheTypes.get(0) == 2, "encrypted cache type");
        check(NotificationCenter.instance.observerCount() == 2, "loaded and failed observers");
        check(AndroidUtilities.timeoutDelay == 30000, "download timeout");

        write(first.messageOwner.file);
        NotificationCenter.instance.post(NotificationCenter.fileLoaded, "one.jpg",
                first.messageOwner.file);

        check(result.calls == 1, "callback after download");
        check(result.paths.size() == 2, "both photos attached");
        check(result.paths.get(0).equals(first.messageOwner.file.getAbsolutePath()), "downloaded path");
        contains(result.prompt, "Telegram album message with 2 photos.");
        contains(result.prompt, "Attached images, in order: Photo 1, Photo 2.");
        contains(result.prompt, "- Photo 1 caption: First caption");
        check(NotificationCenter.instance.observerCount() == 0, "observer removed");
        check(AndroidUtilities.timeoutRunnable == null, "timeout cleared");

        NotificationCenter.instance.post(NotificationCenter.fileLoaded, "one.jpg",
                first.messageOwner.file);
        check(result.calls == 1, "no duplicate callback");
    }

    private static void publicStoragePathChanges() throws Exception {
        reset();
        MessageObject first = photo("one.jpg", "Public caption", false);
        Result result = new Result();
        new AlbumAiRequest(0, album(first), result).start();

        check(result.calls == 0, "waits for the photo");
        File publicFile = new File(dir, "public-one.jpg");
        write(publicFile);
        NotificationCenter.instance.post(NotificationCenter.fileLoaded, "one.jpg", publicFile);

        check(result.calls == 1, "callback after download to public storage");
        check(result.paths.size() == 1, "photo attached from its resolved path");
        check(result.paths.get(0).equals(publicFile.getAbsolutePath()), "public storage path");
        contains(result.prompt, "- Photo 1 caption: Public caption");
    }

    private static void failedDownload() throws Exception {        reset();
        MessageObject first = photo("one.jpg", "Only caption", false);
        Result result = new Result();
        new AlbumAiRequest(0, album(first), result).start();

        NotificationCenter.instance.post(NotificationCenter.fileLoadFailed, "one.jpg", 0);

        check(result.calls == 1, "callback after failure");
        check(result.paths.isEmpty(), "failed photo is not attached");
        contains(result.prompt, "The album photos are not attached.");
        contains(result.prompt, "- Photo 1 caption: Only caption");
        check(NotificationCenter.instance.observerCount() == 0, "observer removed");
    }

    private static void unrelatedFailureWaits() throws Exception {
        reset();
        MessageObject first = photo("one.jpg", "First caption", false);
        Result result = new Result();
        new AlbumAiRequest(0, album(first), result).start();

        NotificationCenter.instance.post(NotificationCenter.fileLoadFailed, "other.jpg", 0);
        check(result.calls == 0, "unrelated failure does not finish");
        check(NotificationCenter.instance.observerCount() == 2, "still waiting");

        write(first.messageOwner.file);
        NotificationCenter.instance.post(NotificationCenter.fileLoaded, "one.jpg",
                first.messageOwner.file);
        check(result.calls == 1, "finishes after the real photo arrives");
        check(result.paths.size() == 1, "photo attached");
    }

    private static void timeoutFinishes() throws Exception {
        reset();
        MessageObject first = photo("one.jpg", "First caption", false);
        Result result = new Result();
        new AlbumAiRequest(0, album(first), result).start();

        check(AndroidUtilities.timeoutDelay == 30000, "timeout scheduled");
        Runnable timeout = AndroidUtilities.timeoutRunnable;
        check(timeout != null, "timeout runnable");
        timeout.run();

        check(result.calls == 1, "timeout finishes the request");
        check(result.paths.isEmpty(), "no image without a downloaded file");
        contains(result.prompt, "The album photos are not attached.");
        check(NotificationCenter.instance.observerCount() == 0, "observer removed");
    }

    private static void cancelSuppresses() throws Exception {
        reset();
        MessageObject first = photo("one.jpg", "First caption", false);
        Result result = new Result();
        AlbumAiRequest request = new AlbumAiRequest(0, album(first), result);
        request.start();
        request.cancel();

        check(NotificationCenter.instance.observerCount() == 0, "observer removed on cancel");
        check(AndroidUtilities.timeoutRunnable == null, "timeout cleared on cancel");
        write(first.messageOwner.file);
        NotificationCenter.instance.post(NotificationCenter.fileLoaded, "one.jpg",
                first.messageOwner.file);
        check(result.calls == 0, "cancelled request does not call back");
    }

    private static void mixedAlbum() throws Exception {
        reset();
        MessageObject photo = photo("one.jpg", "cover", true);
        MessageObject video = new MessageObject();
        video.video = true;
        video.caption = "clip";
        Result result = new Result();
        new AlbumAiRequest(0, album(photo, video), result).start();

        check(result.calls == 1, "callback");
        check(result.paths.size() == 1, "only the photo is attached");
        contains(result.prompt, "Telegram album message with 1 photo and 1 video.");
        contains(result.prompt, "- Video 1 caption: clip");
        check(FileLoader.instance.loaded.isEmpty(), "videos are not downloaded");
    }

    private static void messageTextCaption() throws Exception {
        reset();
        MessageObject first = photo("one.jpg", null, true);
        first.messageText = "Text caption";
        Result result = new Result();
        new AlbumAiRequest(0, album(first), result).start();

        check(result.calls == 1, "callback");
        contains(result.prompt, "- Photo 1 caption: Text caption");
    }

    private static void reset() {
        FileLoader.instance.reset();
        NotificationCenter.instance.reset();
        AndroidUtilities.reset();
    }

    private static ArrayList<MessageObject> album(MessageObject... messages) {
        return new ArrayList<>(Arrays.asList(messages));
    }

    private static MessageObject photo(String name, String caption, boolean cached) throws Exception {
        MessageObject message = new MessageObject();
        message.photo = true;
        TLRPC.PhotoSize size = new TLRPC.PhotoSize();
        size.location = new TLRPC.FileLocation();
        size.name = name;
        message.photoThumbs.add(size);
        message.messageOwner.file = new File(dir, name);
        FileLoader.instance.paths.put(name, message.messageOwner.file);
        if (cached) {
            write(message.messageOwner.file);
        }
        message.caption = caption;
        return message;
    }

    private static void write(File file) throws Exception {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write("image".getBytes());
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void contains(String text, String needle) {
        if (!text.contains(needle)) {
            throw new AssertionError("missing: " + needle + "\n" + text);
        }
    }

    private static final class Result implements AlbumAiRequest.Callback {

        int calls;
        String prompt;
        ArrayList<String> paths;

        @Override
        public void onReady(String prompt, ArrayList<String> imagePaths) {
            calls++;
            this.prompt = prompt;
            this.paths = imagePaths;
        }
    }
}
