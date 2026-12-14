package org.telegram.messenger;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

public class InternalPathGuardTest {

    private static final String PKG = "com.exteraless.app";

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private String base;
    private String dataData;
    private String dataUser;
    private List<String> roots;

    @Before
    public void setUp() throws IOException {
        base = temp.getRoot().getCanonicalPath();
        File app = new File(base, "data/data/" + PKG);
        for (String dir : new String[]{"cache/photos", "cache/logs", "databases", "shared_prefs", "files/downloader_tmp", "files/account1", "files/plugins/demo", "no_backup"}) {
            assertTrue(new File(app, dir).mkdirs());
        }
        File userDir = new File(base, "data/user");
        assertTrue(userDir.mkdirs());
        Files.createSymbolicLink(new File(userDir, "0").toPath(), new File(base, "data/data").toPath());
        dataData = base + "/data/data/" + PKG;
        dataUser = base + "/data/user/0/" + PKG;
        roots = Arrays.asList(dataData, dataUser, base + "/data/user_de/0/" + PKG);
    }

    private boolean blocked(String path) {
        return InternalPathGuard.isPrivatePath(path, roots);
    }

    @Test
    public void cacheUnderDataDataIsAllowed() {
        assertFalse(blocked(dataData + "/cache/photos/-123_456.jpg"));
        assertFalse(blocked(dataData + "/cache/logs/logs.zip"));
    }

    @Test
    public void cacheUnderDataUserIsAllowed() {
        assertFalse(blocked(dataUser + "/cache/photos/-123_456.jpg"));
    }

    @Test
    public void workFilesOutsideSecretsAreAllowed() {
        assertFalse(blocked(dataData + "/files/downloader_tmp/video.mp4"));
        assertFalse(blocked(dataData + "/files/camera_tmp.mp4"));
        assertFalse(blocked(dataData + "/files/wallpaper/user.jpg"));
        assertFalse(blocked(dataUser + "/files/plugins/.data/demo/out.png"));
        assertFalse(blocked(dataData + "/app_demo/result.gif"));
    }

    @Test
    public void databasesAreBlocked() {
        assertTrue(blocked(dataData + "/databases/cache4.db"));
    }

    @Test
    public void sharedPrefsUnderDataUserAreBlocked() {
        assertTrue(blocked(dataUser + "/shared_prefs/userconfing.xml"));
    }

    @Test
    public void sessionFilesAreBlocked() {
        assertTrue(blocked(dataData + "/files/tgnet.dat"));
        assertTrue(blocked(dataData + "/files/cache4.db"));
        assertTrue(blocked(dataData + "/files/account1/tgnet.dat"));
        assertTrue(blocked(dataData + "/files/cache4.db-wal"));
        assertTrue(blocked(dataData + "/files/news_translations_0.dat"));
        assertTrue(blocked(dataData + "/no_backup/key"));
        assertTrue(blocked(dataUser + "/app_webview/Default/Cookies"));
        assertTrue(blocked(dataData));
    }

    @Test
    public void dotDotOutOfCacheIsBlocked() {
        assertTrue(blocked(dataData + "/cache/../shared_prefs/userconfing.xml"));
        assertTrue(blocked(dataUser + "/cache/photos/../../databases/cache4.db"));
        assertTrue(blocked(dataData + "/files/downloader_tmp/../tgnet.dat"));
    }

    @Test
    public void symlinkFromCacheIntoPrivateDirIsBlocked() throws IOException {
        File secret = new File(dataData + "/shared_prefs/userconfing.xml");
        assertTrue(secret.createNewFile());
        File link = new File(dataData + "/cache/photos/innocent.jpg");
        Files.createSymbolicLink(link.toPath(), secret.toPath());
        assertTrue(blocked(link.getPath()));
        File dirLink = new File(dataData + "/cache/prefs");
        Files.createSymbolicLink(dirLink.toPath(), new File(dataData + "/databases").toPath());
        assertTrue(blocked(dirLink.getPath() + "/cache4.db"));
    }

    @Test
    public void pathsOutsideAppAreAllowed() {
        assertFalse(blocked(base + "/storage/emulated/0/Download/photo.jpg"));
        assertFalse(blocked(base + "/data/data/com.other.app/databases/x.db"));
        assertFalse(blocked(dataData + "x/databases/x.db"));
    }

    @Test
    public void caseDoesNotBypass() {
        assertTrue(blocked(dataData + "/SHARED_PREFS/userconfing.xml"));
    }
}
