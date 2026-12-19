"""Exercise the album photo download/caption collector against in-memory Telegram stubs."""
import shutil
import subprocess
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[1]
SOURCES = [
    ROOT / 'TMessagesProj/src/main/java/app/exteraless/ai/AlbumAi.java',
    ROOT / 'TMessagesProj/src/main/java/app/exteraless/ai/AlbumAiRequest.java',
    ROOT / 'tests/album_ai/AlbumAiRequestTest.java',
]

STUBS = {
    'android.text.TextUtils': """
        public static boolean isEmpty(CharSequence str) {
            return str == null || str.length() == 0;
        }
    """,
    'org.telegram.tgnet.TLRPC': """
        public static class TLObject {}
        public static class Message { public java.io.File file; }
        public static class FileLocation {}
        public static class PhotoSize extends TLObject {
            public FileLocation location;
            public String name;
        }
    """,
    'org.telegram.messenger.AndroidUtilities': """
        public static Runnable timeoutRunnable;
        public static long timeoutDelay = -1;
        public static int getPhotoSize() { return 1280; }
        public static int getPhotoSize(boolean highQuality) { return highQuality ? 2560 : 1280; }
        public static void runOnUIThread(Runnable runnable, long delay) {
            timeoutRunnable = runnable;
            timeoutDelay = delay;
        }
        public static void cancelRunOnUIThread(Runnable runnable) {
            if (timeoutRunnable == runnable) {
                timeoutRunnable = null;
                timeoutDelay = -1;
            }
        }
        public static void reset() {
            timeoutRunnable = null;
            timeoutDelay = -1;
        }
    """,
    'org.telegram.messenger.ImageLocation': """
        public final String name;
        public ImageLocation(String name) { this.name = name; }
        public static ImageLocation getForObject(org.telegram.tgnet.TLRPC.PhotoSize size,
                                                 org.telegram.tgnet.TLRPC.TLObject object) {
            return size == null || object == null ? null : new ImageLocation(size.name);
        }
    """,
    'org.telegram.messenger.MessageObject': """
        public org.telegram.tgnet.TLRPC.Message messageOwner = new org.telegram.tgnet.TLRPC.Message();
        public java.util.ArrayList<org.telegram.tgnet.TLRPC.PhotoSize> photoThumbs = new java.util.ArrayList<>();
        public org.telegram.tgnet.TLRPC.TLObject photoThumbsObject = new org.telegram.tgnet.TLRPC.TLObject();
        public CharSequence caption;
        public CharSequence messageText;
        public boolean photo;
        public boolean video;
        public boolean encrypt;
        public boolean isPhoto() { return photo; }
        public boolean isVideo() { return video; }
        public boolean shouldEncryptPhotoOrVideo() { return encrypt; }
    """,
    'org.telegram.messenger.FileLoader': """
        public static final int PRIORITY_NORMAL = 0;
        public static FileLoader instance = new FileLoader();
        public final java.util.ArrayList<String> loaded = new java.util.ArrayList<>();
        public final java.util.ArrayList<MessageObject> loadedMessages = new java.util.ArrayList<>();
        public final java.util.ArrayList<Integer> cacheTypes = new java.util.ArrayList<>();
        public static FileLoader getInstance(int account) { return instance; }
        public static org.telegram.tgnet.TLRPC.PhotoSize getClosestPhotoSizeWithSize(
                java.util.ArrayList<org.telegram.tgnet.TLRPC.PhotoSize> sizes, int side) {
            if (sizes == null || sizes.isEmpty()) return null;
            return sizes.get(sizes.size() - 1);
        }
        public static String getAttachFileName(org.telegram.tgnet.TLRPC.TLObject attach) {
            return attach instanceof org.telegram.tgnet.TLRPC.PhotoSize
                    ? ((org.telegram.tgnet.TLRPC.PhotoSize) attach).name : "";
        }
        public final java.util.HashMap<String, java.io.File> paths = new java.util.HashMap<>();
        public java.io.File getPathToAttach(org.telegram.tgnet.TLRPC.TLObject attach, boolean forceCache) {
            String name = getAttachFileName(attach);
            java.io.File file = paths.get(name);
            return file != null ? file : new java.io.File("");
        }
        public void loadFile(ImageLocation location, Object parentObject, String ext,
                             int priority, int cacheType) {
            loaded.add(location.name);
            loadedMessages.add((MessageObject) parentObject);
            cacheTypes.add(cacheType);
        }
        public void reset() {
            loaded.clear();
            loadedMessages.clear();
            cacheTypes.clear();
            paths.clear();
        }
    """,
    'org.telegram.messenger.NotificationCenter': """
        public static final int fileLoaded = 1;
        public static final int fileLoadFailed = 2;
        public interface NotificationCenterDelegate {
            void didReceivedNotification(int id, int account, Object... args);
        }
        public static NotificationCenter instance = new NotificationCenter();
        private final java.util.HashMap<Integer, java.util.ArrayList<NotificationCenterDelegate>> observers =
                new java.util.HashMap<>();
        public static NotificationCenter getInstance(int account) { return instance; }
        public void addObserver(NotificationCenterDelegate observer, int id) {
            observers.computeIfAbsent(id, k -> new java.util.ArrayList<>()).add(observer);
        }
        public void removeObserver(NotificationCenterDelegate observer, int id) {
            java.util.ArrayList<NotificationCenterDelegate> list = observers.get(id);
            if (list == null) return;
            for (int a = list.size() - 1; a >= 0; a--) {
                if (list.get(a) == observer) list.remove(a);
            }
            if (list.isEmpty()) observers.remove(id);
        }
        public void post(int id, Object... args) {
            java.util.ArrayList<NotificationCenterDelegate> list = observers.get(id);
            if (list == null) return;
            for (NotificationCenterDelegate observer : new java.util.ArrayList<>(list)) {
                observer.didReceivedNotification(id, 0, args);
            }
        }
        public int observerCount() {
            int count = 0;
            for (java.util.ArrayList<NotificationCenterDelegate> list : observers.values()) count += list.size();
            return count;
        }
        public void reset() { observers.clear(); }
    """,
}


@pytest.fixture(scope='module')
def classpath(tmp_path_factory):
    if not shutil.which('javac'):
        pytest.skip('JDK required')
    tmp = tmp_path_factory.mktemp('album_ai_request')
    files = []
    for name, body in STUBS.items():
        package, simple_name = name.rsplit('.', 1)
        path = tmp / f'{simple_name}.java'
        path.write_text(f'package {package}; public class {simple_name} {{ {body} }}')
        files.append(str(path))
    subprocess.run(['javac', '-d', str(tmp), *files, *[str(source) for source in SOURCES]],
                   check=True, capture_output=True, text=True)
    return str(tmp)


@pytest.mark.parametrize('scenario', [
    'cached_album',
    'downloads_missing_photo',
    'public_storage_path_changes',
    'failed_download',
    'unrelated_failure_waits',
    'timeout_finishes',
    'cancel_suppresses',
    'mixed_album',
    'message_text_caption',
])
def test_album_request(classpath, scenario, tmp_path):
    work = tmp_path / scenario
    work.mkdir()
    subprocess.run(['java', '-cp', classpath, 'AlbumAiRequestTest', scenario, str(work)],
                   check=True, capture_output=True, text=True)
