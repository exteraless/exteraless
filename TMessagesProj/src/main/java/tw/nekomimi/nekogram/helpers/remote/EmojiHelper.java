package tw.nekomimi.nekogram.helpers.remote;

import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Build;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.Base64;
import android.util.Pair;

import androidx.annotation.NonNull;

import com.jaredrummler.truetypeparser.TTFFile;

import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.AbstractSerializedData;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.ColoredImageSpan;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import tw.nekomimi.nekogram.NekoConfig;

@SuppressWarnings("ResultOfMethodCallIgnored")
public class EmojiHelper extends BaseRemoteHelper implements NotificationCenter.NotificationCenterDelegate {
    private static final String EMOJI_TAG = "emojiv2";
    private static final String EMOJI_FONT_AOSP = "NotoColorEmoji.ttf";
    private static final String EMOJI_FONT_NAME = "font.ttf";
    private static final int EMOJI_COUNT = 1;
    private static final String EMOJI_PACKS_FILE_DIR;
    private static final Runnable invalidateUiRunnable = () -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.emojiLoaded);
    private static final String[] previewEmojis = {
            "\uD83D\uDE00",
            "\uD83D\uDE09",
            "\uD83D\uDE14",
            "\uD83D\uDE28"
    };

    private static final char APPLE_LOGO_CHAR = '\uF8FF';
    private static final float APPLE_LOGO_SCALE_X = 0.69f;
    private static final float APPLE_LOGO_SCALE_Y = 0.92f;

    private static volatile EmojiHelper Instance;
    private static int currentAccount = UserConfig.selectedAccount;
    private static TextPaint textPaint;

    private final HashMap<String, Typeface> typefaceCache = new HashMap<>();
    private final CopyOnWriteArrayList<EmojiPackBase> emojiPacksInfo = new CopyOnWriteArrayList<>();
    private final SharedPreferences preferences = ApplicationLoader.applicationContext.getSharedPreferences("nekoemojis", Context.MODE_PRIVATE);
    private final HashMap<String, Pair<EmojiPackInfo, Boolean[]>> loadingEmojiPacks = new HashMap<>();
    private final CopyOnWriteArrayList<EmojiPackLoadListener> listeners = new CopyOnWriteArrayList<>();

    private String emojiPack;
    private static Typeface systemEmojiTypeface;
    private Bitmap systemEmojiPreview;
    private static boolean loadSystemEmojiFailed = false;
    private boolean loadingPack = false;
    private volatile String pendingDeleteEmojiPackId;
    private WeakReference<Bulletin> emojiPackBulletin;
    private final ArrayList<Runnable> pendingDeleteCallbacks = new ArrayList<>();
    private final AtomicInteger selectedTypefaceGeneration = new AtomicInteger();
    private final Object selectedTypefaceLock = new Object();
    private int cachedSelectedTypefaceGeneration = -1;
    private Typeface cachedSelectedTypeface;

    static {
        var files = ApplicationLoader.applicationContext.getExternalFilesDir(null);
        if (files != null) {
            EMOJI_PACKS_FILE_DIR = files.getAbsolutePath() + "/emojis/";
        } else {
            EMOJI_PACKS_FILE_DIR = ApplicationLoader.applicationContext.getFilesDir().getAbsolutePath() + "/emojis/";
        }
    }

    private EmojiHelper() {
        checkAccount();
        emojiPack = preferences.getString("emoji_pack", "");
    }

    @Override
    protected long getMetadataChannelId() {
        return app.exteraless.OpenExteraConfig.downloadEmojiPacks() ? NAGRAMX_METADATA_ID : CHANNEL_METADATA_ID;
    }

    @Override
    protected String getMetadataChannelName() {
        return app.exteraless.OpenExteraConfig.downloadEmojiPacks() ? NAGRAMX_METADATA_NAME : CHANNEL_METADATA_NAME;
    }

    public static EmojiHelper getInstance() {
        EmojiHelper localInstance = Instance;
        if (localInstance == null) {
            synchronized (EmojiHelper.class) {
                localInstance = Instance;
                if (localInstance == null) {
                    Instance = localInstance = new EmojiHelper();
                }
                return localInstance;
            }
        }
        return localInstance;
    }

    public static File getSystemEmojiFontPathLegacy() {
        try (var br = new BufferedReader(new FileReader("/system/etc/fonts.xml"))) {
            String line;
            var ignored = false;
            while ((line = br.readLine()) != null) {
                var trimmed = line.trim();
                if (trimmed.startsWith("<family") && trimmed.contains("ignore=\"true\"")) {
                    ignored = true;
                } else if (trimmed.startsWith("</family>")) {
                    ignored = false;
                } else if (trimmed.startsWith("<font") && !ignored) {
                    var start = trimmed.indexOf(">");
                    var end = trimmed.indexOf("<", 1);
                    if (start > 0 && end > 0) {
                        var font = trimmed.substring(start + 1, end);
                        if (font.toLowerCase().contains("emoji")) {
                            File file = new File("/system/fonts/" + font);
                            if (file.exists()) {
                                FileLog.d("emoji font file fonts.xml = " + font);
                                return file;
                            }
                        }
                    }
                }
            }
            br.close();

            var fileAOSP = new File("/system/fonts/" + EMOJI_FONT_AOSP);
            if (fileAOSP.exists()) {
                return fileAOSP;
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return null;
    }

    private static ArrayList<File> getAllEmojis() {
        ArrayList<File> emojis = new ArrayList<>();
        File emojiDir = new File(EMOJI_PACKS_FILE_DIR);
        if (emojiDir.exists()) {
            File[] files = emojiDir.listFiles();
            if (files != null) {
                for (File file : files) {
                    if (file.isDirectory()) {
                        emojis.add(file);
                    }
                }
            }
        }
        return emojis;
    }

    private static long calculateFolderSize(File directory) {
        long length = 0;
        File[] files = directory.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file.isFile()) {
                    length += file.length();
                } else {
                    length += calculateFolderSize(file);
                }
            }
        }
        return length;
    }

    public static boolean isValidCustomPack(File file) {
        String packName = file.getName();
        int lastIndexOf = packName.lastIndexOf("_v");
        if (lastIndexOf == -1) {
            return false;
        }
        packName = packName.substring(0, lastIndexOf);
        return new File(file, packName + ".ttf").exists() && new File(file, "preview.png").exists();
    }

    @SuppressWarnings("ResultOfMethodCallIgnored")
    public static void deleteFolder(File input) {
        File[] files = input.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file.isDirectory()) {
                    deleteFolder(file);
                } else {
                    file.delete();
                }
            }
        }
        input.delete();
    }

    public static File getEmojiDir(String emojiID, int version) {
        return new File(EMOJI_PACKS_FILE_DIR + emojiID + "_v" + version);
    }

    public static void mkDirs() {
        File emojiDir = new File(EMOJI_PACKS_FILE_DIR);
        if (!emojiDir.exists()) {
            emojiDir.mkdirs();
        }
    }

    public static boolean isValidEmojiPack(File path) {
        if (path == null) {
            return false;
        }
        try {
            Typeface typeface;
            typeface = new Typeface.Builder(path).build();
            return typeface != null && !typeface.equals(Typeface.DEFAULT);
        } catch (Exception ignored) {
            return false;
        }
    }

    public static void drawEmojiFont(Canvas canvas, int x, int y, Typeface typeface, String emoji, int emojiSize) {
        int fontSize = (int) (emojiSize * 0.85f);
        if (textPaint == null) {
            textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTextLocale(Locale.forLanguageTag("und-Zsye"));
        }
        textPaint.setTypeface(typeface);
        textPaint.setTextSize(fontSize);
        var fm = textPaint.getFontMetricsInt();
        var textHeight = fm.descent - fm.ascent;
        var baseline = y + (emojiSize - textHeight) / 2f - fm.ascent;
        var centerX = x + emojiSize / 2f;
        canvas.drawText(emoji, centerX, baseline, textPaint);
    }

    public Long getEmojiSize() {
        return getAllEmojis().parallelStream()
                .filter(file -> !(file.getName().startsWith(emojiPack) || file.getName().endsWith(emojiPack)))
                .filter(file -> !isValidCustomPack(file))
                .map(EmojiHelper::calculateFolderSize)
                .reduce(0L, Long::sum);
    }

    public void deleteAll() {
        getAllEmojis().parallelStream()
                .filter(file -> !(file.getName().startsWith(emojiPack) || file.getName().endsWith(emojiPack)))
                .filter(file -> !isValidCustomPack(file))
                .forEach(EmojiHelper::deleteFolder);
    }

    public String getEmojiPack() {
        return emojiPack;
    }

    public void setEmojiPack(String pack) {
        setEmojiPack(pack, true);
    }

    public void setEmojiPack(String pack, boolean manually) {
        emojiPack = pack;
        invalidateSelectedTypeface();
        preferences.edit().putString("emoji_pack", pack).apply();
        if (manually && NekoConfig.useSystemEmoji.Bool()) {
            NekoConfig.useSystemEmoji.setConfigBool(false);
        }
    }

    public void addListener(EmojiPackLoadListener listener) {
        listeners.add(listener);
    }

    public void removeListener(EmojiPackLoadListener listener) {
        listeners.remove(listener);
    }

    public Typeface getCurrentTypeface() {
        if (NekoConfig.useSystemEmoji.Bool()) {
            return getSystemEmojiTypeface();
        } else {
            return getSelectedTypeface();
        }
    }

    public static Typeface getSystemEmojiTypeface() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return null;
        }
        if (!loadSystemEmojiFailed && systemEmojiTypeface == null) {
            var font = getSystemEmojiFontPathLegacy();
            if (font != null) {
                try {
                    systemEmojiTypeface = Typeface.createFromFile(font);
                } catch (Exception e) {
                    FileLog.e("Failed to load system emoji font: " + font.getAbsolutePath(), e);
                }
            }
            if (systemEmojiTypeface == null) {
                loadSystemEmojiFailed = true;
            }
        }
        return systemEmojiTypeface;
    }

    private void invalidateSelectedTypeface() {
        selectedTypefaceGeneration.incrementAndGet();
    }

    private Typeface getSelectedTypeface() {
        int generation = selectedTypefaceGeneration.get();
        synchronized (selectedTypefaceLock) {
            if (cachedSelectedTypefaceGeneration == generation) {
                return cachedSelectedTypeface;
            }
        }
        Typeface typeface = resolveSelectedTypeface();
        synchronized (selectedTypefaceLock) {
            if (selectedTypefaceGeneration.get() == generation) {
                cachedSelectedTypeface = typeface;
                cachedSelectedTypefaceGeneration = generation;
            }
        }
        return typeface;
    }

    private Typeface resolveSelectedTypeface() {
        EmojiPackBase pack = null;
        for (EmojiPackBase emojiPackInfo : getEmojiPacksInfoAll()) {
            if (emojiPackInfo.packId.equals(emojiPack)) {
                pack = emojiPackInfo;
                break;
            }
        }
        if (pack == null) {
            return null;
        }
        Typeface typeface = null;
        if (pack instanceof EmojiPackInfo remotePack) {
            typeface = loadTypeface(new File(getEmojiDir(remotePack.packId, remotePack.packVersion), EMOJI_FONT_NAME));
        }
        if (typeface == null && pack.fileLocation != null) {
            typeface = loadTypeface(new File(pack.fileLocation));
        }
        if (typeface == null && pack instanceof EmojiPackInfo) {
            for (File dir : getAllVersions(pack.packId)) {
                if (dir.getName().startsWith(pack.packId + "_v")) {
                    typeface = loadTypeface(new File(dir, EMOJI_FONT_NAME));
                    if (typeface != null) {
                        break;
                    }
                }
            }
        }
        return typeface;
    }

    private Typeface loadTypeface(File emojiFile) {
        if (!emojiFile.isFile()) {
            return null;
        }
        String key = emojiFile.getAbsolutePath() + ":" + emojiFile.length() + ":" + emojiFile.lastModified();
        if (typefaceCache.containsKey(key)) {
            return typefaceCache.get(key);
        }
        Typeface typeface = null;
        try {
            typeface = Typeface.createFromFile(emojiFile);
        } catch (Exception e) {
            FileLog.e("Failed to load emoji font: " + emojiFile.getAbsolutePath(), e);
        }
        if (Typeface.DEFAULT.equals(typeface)) {
            FileLog.e("Emoji font could not be parsed: " + emojiFile.getAbsolutePath());
            typeface = null;
        }
        typefaceCache.put(key, typeface);
        return typeface;
    }

    public String getSelectedPackName() {
        if (NekoConfig.useSystemEmoji.Bool()) return "System";
        return emojiPacksInfo
                .parallelStream()
                .filter(e -> {
                    if (e instanceof EmojiPackInfo) {
                        return isPackInstalled((EmojiPackInfo) e);
                    }
                    return true;
                })
                .filter(emojiPackInfo -> Objects.equals(emojiPackInfo.packId, emojiPack))
                .findFirst()
                .map(e -> e.packName)
                .orElse("Apple");
    }

    public String getSelectedEmojiPackId() {
        return getAllEmojis()
                .parallelStream()
                .map(File::getName)
                .anyMatch(name -> name.startsWith(emojiPack) || name.endsWith(emojiPack))
                ? emojiPack : "default";
    }

    public void loadEmojisInfo(EmojiPacksLoadedListener listener) {
        if (loadingPack) {
            return;
        }
        loadingPack = true;
        emojiPacksInfo.clear();
        loadCustomEmojiPacks();
        loadEmojiPackInfo();
        invalidateSelectedTypeface();
        getInstance().load((res, error) -> AndroidUtilities.runOnUIThread(() -> {
            loadingPack = false;
            listener.emojiPacksLoaded(error);
        }));
    }

    public void loadEmojiPackInfo() {
        String list = preferences.getString("emoji_packs_v2", "");
        if (!TextUtils.isEmpty(list)) {
            byte[] bytes = Base64.decode(list, Base64.DEFAULT);
            SerializedData data = new SerializedData(bytes);
            int count = data.readInt32(false);
            for (int a = 0; a < count; a++) {
                emojiPacksInfo.add(EmojiPackInfo.deserialize(data));
            }
            data.cleanup();
        }
    }

    public ArrayList<EmojiPackBase> getEmojiPacks() {
        return new ArrayList<>(emojiPacksInfo);
    }

    public ArrayList<EmojiPackInfo> getEmojiPacksInfo() {
        ArrayList<EmojiPackInfo> result = new ArrayList<>();
        for (EmojiPackBase e : emojiPacksInfo) {
            if (e instanceof EmojiPackInfo info && info.getFileDocument() != null && info.getPreviewDocument() != null) {
                result.add(info);
            }
        }
        return result;
    }

    public ArrayList<EmojiPackBase> getEmojiCustomPacksInfo() {
        String pendingId = pendingDeleteEmojiPackId;
        ArrayList<EmojiPackBase> result = new ArrayList<>();
        for (EmojiPackBase e : emojiPacksInfo) {
            if (e != null && !(e instanceof EmojiPackInfo) && !e.getPackId().equals(pendingId)) {
                result.add(e);
            }
        }
        return result;
    }

    public ArrayList<EmojiPackBase> getEmojiPacksInfoAll() {
        ArrayList<EmojiPackInfo> emojiPacksInfo = getEmojiPacksInfo();
        ArrayList<EmojiPackBase> emojiCustomPacksInfo = getEmojiCustomPacksInfo();
        ArrayList<EmojiPackBase> newList = new ArrayList<>();
        newList.addAll(emojiPacksInfo);
        newList.addAll(emojiCustomPacksInfo);
        return newList;
    }

    public boolean isInstalledOldVersion(String emojiID, int version) {
        return !getAllVersions(emojiID, version).isEmpty();
    }

    public boolean isInstalledOffline(String emojiID) {
        return !getAllVersions(emojiID, -1).isEmpty();
    }

    public ArrayList<File> getAllVersions(String emojiID) {
        return getAllVersions(emojiID, -1);
    }

    public File getCurrentEmojiPackOffline() {
        return getAllVersions(emojiPack)
                .parallelStream()
                .findFirst()
                .orElse(null);
    }

    public ArrayList<File> getAllVersions(String emojiID, int version) {
        return getAllEmojis().parallelStream()
                .filter(file -> file.getName().startsWith(emojiID) || file.getName().endsWith(emojiID))
                .filter(file -> version == -1 || !file.getName().endsWith("_v" + version))
                .collect(Collectors.toCollection(ArrayList::new));
    }

    public void deleteOldVersions(EmojiPackInfo pack) {
        for (File oldVersion : getAllVersions(pack.getPackId(), pack.getPackVersion())) {
            deleteFolder(oldVersion);
        }
    }

    public boolean isPackDownloaded(EmojiPackInfo pack) {
        return EmojiHelper.getEmojiDir(pack.getPackId(), pack.getPackVersion()).exists();
    }

    public boolean isPackInstalled(EmojiPackInfo pack) {
        var dir = EmojiHelper.getEmojiDir(pack.getPackId(), pack.getPackVersion());
        if (!dir.exists()) {
            return false;
        }
        var list = dir.list();
        return list != null && list.length >= EMOJI_COUNT;
    }

    public EmojiPackBase getCurrentEmojiPackInfo() {
        var selected = getSelectedEmojiPackId();
        return emojiPacksInfo.parallelStream()
                .filter(emojiPackInfo -> emojiPackInfo != null && emojiPackInfo.packId.equals(selected))
                .findFirst()
                .orElse(null);
    }

    public EmojiPackInfo getEmojiPackInfo(String emojiPackId) {
        return emojiPacksInfo.parallelStream()
                .filter(emojiPackInfo -> emojiPackInfo instanceof EmojiPackInfo)
                .filter(emojiPackInfo -> emojiPackInfo.packId.equals(emojiPackId))
                .map(emojiPackInfo -> (EmojiPackInfo) emojiPackInfo)
                .findFirst()
                .orElse(null);
    }

    public boolean isEmojiPackDownloading(EmojiPackInfo pack) {
        return FileLoader.getInstance(currentAccount).isLoadingFile(FileLoader.getAttachFileName(pack.getFileDocument()));
    }

    public void installDownloadedEmoji(EmojiPackInfo pack, boolean update) {
        var emojiDir = EmojiHelper.getEmojiDir(pack.packId, pack.packVersion);
        emojiDir.mkdir();
        File old = new File(pack.fileLocation);
        File newFile = new File(emojiDir, EMOJI_FONT_NAME);
        if (old.isFile() && old.exists() && old.canRead()) {
            try (FileInputStream inputStream = new FileInputStream(old)) {
                AndroidUtilities.copyFile(inputStream, newFile);
            } catch (IOException e) {
                FileLog.e(e);
            }
            if (newFile.isFile() && newFile.exists() && newFile.canRead()) {
                loadingEmojiPacks.remove(FileLoader.getAttachFileName(pack.getFileDocument()));
                pack.fileLocation = newFile.toString();
                invalidateSelectedTypeface();
            }
            if (isPackInstalled(pack)) {
                if (update) {
                    EmojiHelper.getInstance().deleteOldVersions(pack);
                } else {
                    EmojiHelper.getInstance().setEmojiPack(pack.getPackId());
                }
                reloadEmoji();
            }
        }
        callProgressChanged(pack, true, 100, pack.fileSize);
    }

    public EmojiPackBase installEmoji(File emojiFile) throws Exception {
        return installEmoji(emojiFile, true);
    }

    public EmojiPackBase installEmoji(File emojiFile, boolean checkInstallation) throws IOException, NoSuchAlgorithmException {
        String fontName = emojiFile.getName();
        int dotIndex = fontName.lastIndexOf('.');
        if (dotIndex != -1) {
            fontName = fontName.substring(0, dotIndex);
        }

        MessageDigest md = MessageDigest.getInstance("MD5");
        try (FileInputStream inputStream = new FileInputStream(emojiFile)) {
            byte[] dataBytes = new byte[4 * 1024];
            int nread;
            while ((nread = inputStream.read(dataBytes)) != -1) {
                md.update(dataBytes, 0, nread);
            }
        }
        byte[] mdBytes = md.digest();
        StringBuilder sb = new StringBuilder();
        for (byte mdByte : mdBytes) {
            sb.append(Integer.toString((mdByte & 0xff) + 0x100, 16).substring(1));
        }

        try (InputStream inputStream = new FileInputStream(emojiFile)) {
            String tmpFontName = TTFFile.open(inputStream).getFullName();
            if (tmpFontName != null) {
                fontName = tmpFontName;
            }
        } catch (IOException e) {
            FileLog.e(e);
        }
        File emojiDir = new File(EMOJI_PACKS_FILE_DIR + fontName + "_v" + sb);
        boolean isAlreadyInstalled = getAllEmojis().parallelStream()
                .filter(EmojiHelper::isValidCustomPack)
                .anyMatch(file -> file.getName().endsWith(sb.toString()));
        if (isAlreadyInstalled) {
            if (checkInstallation) {
                return null;
            } else {
                EmojiPackBase emojiPackBase = new EmojiPackBase();
                emojiPackBase.loadFromFile(emojiDir);
                return emojiPackBase;
            }
        }
        emojiDir.mkdirs();
        File emojiFont = new File(emojiDir, fontName + ".ttf");
        try (FileInputStream inputStream = new FileInputStream(emojiFile)) {
            AndroidUtilities.copyFile(inputStream, emojiFont);
        }
        Typeface typeface;
        try {
            typeface = Typeface.createFromFile(emojiFont);
        } catch (RuntimeException e) {
            FileLog.e("Failed to create typeface from emoji font: " + emojiFont.getAbsolutePath(), e);
            throw new IOException("Invalid or corrupted font file", e);
        }
        Bitmap bitmap = drawPreviewBitmap(typeface);
        File emojiPreview = new File(emojiDir, "preview.png");
        try (FileOutputStream outputStream = new FileOutputStream(emojiPreview)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, outputStream);
        } finally {
            bitmap.recycle();
        }
        EmojiPackBase emojiPackBase = new EmojiPackBase();
        emojiPackBase.loadFromFile(emojiDir);
        emojiPacksInfo.add(emojiPackBase);
        invalidateSelectedTypeface();
        return emojiPackBase;
    }

    private Bitmap drawPreviewBitmap(Typeface typeface) {
        int emojiSize = 73;
        Bitmap bitmap = Bitmap.createBitmap(emojiSize * 2, emojiSize * 2, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        for (int x = 0; x < 2; x++) {
            for (int y = 0; y < 2; y++) {
                int xPos = x * emojiSize;
                int yPos = y * emojiSize;
                String emoji = previewEmojis[x + y * 2];
                EmojiHelper.drawEmojiFont(
                        canvas,
                        xPos,
                        yPos,
                        typeface,
                        emoji,
                        emojiSize
                );
            }
        }
        return bitmap;
    }

    public Bitmap getSystemEmojiPreview() {
        if (systemEmojiPreview == null) {
            systemEmojiPreview = drawPreviewBitmap(getSystemEmojiTypeface());
        }
        return systemEmojiPreview;
    }

    private void loadCustomEmojiPacks() {
        ArrayList<EmojiPackBase> customPacks = getAllEmojis().parallelStream()
                .filter(EmojiHelper::isValidCustomPack)
                .sorted(Comparator.comparingLong(File::lastModified))
                .map(file -> {
                    EmojiPackBase emojiPackBase = new EmojiPackBase();
                    emojiPackBase.loadFromFile(file);
                    return emojiPackBase;
                })
                .collect(Collectors.toCollection(ArrayList::new));
        emojiPacksInfo.addAll(customPacks);

        if (emojiPack != null && !emojiPack.isEmpty()) {
            boolean matched = customPacks.stream().anyMatch(p -> Objects.equals(p.getPackId(), emojiPack));
            if (!matched) {
                for (File f : getAllEmojis()) {
                    if (isValidCustomPack(f)) {
                        String name = f.getName();
                        if (name.endsWith(emojiPack) || name.startsWith(emojiPack)) {
                            EmojiPackBase pm = new EmojiPackBase();
                            pm.loadFromFile(f);
                            String newPackId = pm.getPackId();
                            preferences.edit().putString("emoji_pack", newPackId).apply();
                            emojiPack = newPackId;
                            invalidateSelectedTypeface();
                            break;
                        }
                    }
                }
            }
        }
    }

    private void finishPendingDelete() {
        ArrayList<Runnable> callbacks;
        synchronized (pendingDeleteCallbacks) {
            pendingDeleteEmojiPackId = null;
            callbacks = new ArrayList<>(pendingDeleteCallbacks);
            pendingDeleteCallbacks.clear();
        }
        invalidateSelectedTypeface();
        if (!callbacks.isEmpty()) {
            AndroidUtilities.runOnUIThread(() -> {
                for (Runnable callback : callbacks) {
                    callback.run();
                }
            });
        }
    }

    public void cancelableDelete(BaseFragment fragment, EmojiPackBase emojiPackBase, OnBulletinAction onUndoBulletinAction) {
        Bulletin previousBulletin = emojiPackBulletin != null ? emojiPackBulletin.get() : null;
        if (pendingDeleteEmojiPackId != null) {
            AlertDialog progressDialog = new AlertDialog(fragment.getParentActivity(), 3);
            progressDialog.setCanCancel(false);
            progressDialog.showDelayed(150);
            Runnable retry = () -> {
                progressDialog.dismiss();
                cancelableDelete(fragment, emojiPackBase, onUndoBulletinAction);
            };
            boolean waiting;
            synchronized (pendingDeleteCallbacks) {
                waiting = pendingDeleteEmojiPackId != null;
                if (waiting) {
                    pendingDeleteCallbacks.add(retry);
                }
            }
            if (previousBulletin != null) {
                previousBulletin.hide(false, 0);
            }
            if (!waiting) {
                AndroidUtilities.runOnUIThread(retry);
            }
            return;
        }
        pendingDeleteEmojiPackId = emojiPackBase.getPackId();
        invalidateSelectedTypeface();
        onUndoBulletinAction.onPreStart();
        boolean wasSelected = emojiPackBase.getPackId().equals(emojiPack);
        if (wasSelected) {
            EmojiHelper.getInstance().setEmojiPack("default", false);
        }
        EmojiSetBulletinLayout bulletinLayout = new EmojiSetBulletinLayout(
                fragment.getParentActivity(),
                getString(R.string.EmojiSetRemoved),
                LocaleController.formatString(R.string.EmojiSetRemovedInfo, emojiPackBase.getPackName()),
                emojiPackBase,
                null
        );
        Bulletin.UndoButton undoButton = new Bulletin.UndoButton(fragment.getParentActivity(), false).setUndoAction(() -> {
            if (wasSelected) {
                EmojiHelper.getInstance().setEmojiPack(pendingDeleteEmojiPackId, false);
            }
            finishPendingDelete();
            onUndoBulletinAction.onUndo();
        }).setDelayedAction(() -> new Thread(() -> {
            deleteEmojiPack(emojiPackBase);
            reloadEmoji();
            finishPendingDelete();
        }).start());
        bulletinLayout.setButton(undoButton);
        emojiPackBulletin = new WeakReference<>(Bulletin.make(fragment, bulletinLayout, Bulletin.DURATION_LONG).show());
    }

    public void deleteEmojiPack(EmojiPackBase emojiPackBase) {
        File emojiDir = new File(emojiPackBase.getFileLocation()).getParentFile();
        if (emojiDir != null && emojiDir.exists()) {
            File[] files = emojiDir.listFiles();
            if (files != null) {
                for (File file : files) {
                    file.delete();
                }
            }
            emojiDir.delete();
        }
        emojiPacksInfo.remove(emojiPackBase);
        invalidateSelectedTypeface();
        if (emojiPackBase.getPackId().equals(emojiPack)) {
            EmojiHelper.getInstance().setEmojiPack("default", false);
        }
    }

    @Override
    protected void onError(String text, Delegate delegate) {
        delegate.onTLResponse(null, text);
    }

    @Override
    protected String getTag() {
        return EMOJI_TAG;
    }

    private void checkAccount() {
        AndroidUtilities.runOnUIThread(() -> {
            if (currentAccount != UserConfig.selectedAccount) {
                NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.fileLoaded);
                NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.fileLoadProgressChanged);
                NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.fileLoadFailed);
            }
            currentAccount = UserConfig.selectedAccount;
            NotificationCenter.getInstance(currentAccount).addObserver(this, NotificationCenter.fileLoaded);
            NotificationCenter.getInstance(currentAccount).addObserver(this, NotificationCenter.fileLoadProgressChanged);
            NotificationCenter.getInstance(currentAccount).addObserver(this, NotificationCenter.fileLoadFailed);
        });
    }

    private void getNewVersionMessagesCallback(Delegate delegate, ArrayList<EmojiPackInfo> packs, TLObject response) {
        if (response != null) {
            var res = (TLRPC.messages_Messages) response;
            getMessagesController().removeDeletedMessagesFromArray(getMetadataChannelId(), res.messages);
            var documents = new HashMap<Integer, TLRPC.Document>();
            for (var message : res.messages) {
                if (message.media == null || message.media.document == null) {
                    continue;
                }
                documents.put(message.id, message.media.document);
            }

            SerializedData serializedData = new SerializedData();
            serializedData.writeInt32(packs.size());
            for (EmojiPackInfo pack : packs) {
                TLRPC.Document file = documents.get(pack.fileId);
                if (file != null) {
                    pack.flags |= 1;
                    pack.fileDocument = file;
                    pack.fileSize = file.size;
                    pack.fileLocation = getFileLoader().getPathToAttach(file).getAbsolutePath();
                }
                TLRPC.Document preview = documents.get(pack.previewId);
                if (preview != null) {
                    pack.flags |= 2;
                    pack.previewDocument = preview;
                }
                pack.serializeToStream(serializedData);
            }
            preferences.edit().putString("emoji_packs_v2", Base64.encodeToString(serializedData.toByteArray(), Base64.NO_WRAP | Base64.NO_PADDING)).apply();
            serializedData.cleanup();

            AndroidUtilities.runOnUIThread(() -> {
                emojiPacksInfo.removeIf(emojiPackBase -> emojiPackBase instanceof EmojiPackInfo);
                emojiPacksInfo.addAll(packs);
                invalidateSelectedTypeface();
            });
        }
        delegate.onTLResponse(null, null);
    }

    @Override
    protected void onLoadSuccess(ArrayList<JSONObject> responses, Delegate delegate) {
        var json = !responses.isEmpty() ? responses.get(0) : null;
        if (json == null) {
            return;
        }

        try {
            ArrayList<EmojiPackInfo> packs = new ArrayList<>();
            var array = json.getJSONArray("emojis");
            var previews = new HashMap<EmojiPackInfo, Integer>();
            var files = new HashMap<EmojiPackInfo, Integer>();
            for (int i = 0; i < array.length(); i++) {
                var obj = array.getJSONObject(i);
                var pack = new EmojiPackInfo(
                        obj.getString("name"),
                        obj.getInt("file"),
                        obj.getInt("preview"),
                        obj.getString("id"),
                        obj.getInt("version"));
                packs.add(pack);

                previews.put(pack, obj.getInt("preview"));
                files.put(pack, obj.getInt("file"));
            }

            var req = new TLRPC.TL_channels_getMessages();
            req.channel = getMessagesController().getInputChannel(getMetadataChannelId());
            req.id.addAll(previews.values());
            req.id.addAll(files.values());
            getConnectionsManager().sendRequest(req, (response1, error1) -> {
                if (error1 == null) {
                    getNewVersionMessagesCallback(delegate, packs, response1);
                } else {
                    delegate.onTLResponse(null, error1.text);
                }
            });
        } catch (JSONException e) {
            FileLog.e(e);
            delegate.onTLResponse(null, e.getLocalizedMessage());
        }
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.fileLoaded || id == NotificationCenter.fileLoadProgressChanged || id == NotificationCenter.fileLoadFailed) {
            var path = (String) args[0];
            if (loadingEmojiPacks.containsKey(path)) {
                var pair = loadingEmojiPacks.get(path);
                if (pair == null) {
                    return;
                }
                var pack = pair.first;
                var params = pair.second;
                if (id == NotificationCenter.fileLoadProgressChanged) {
                    Long loadedSize = (Long) args[1];
                    Long totalSize = (Long) args[2];
                    float loadProgress = loadedSize / (float) totalSize;
                    callProgressChanged(pack, false, loadProgress, loadedSize);
                } else if (id == NotificationCenter.fileLoadFailed) {
                    if (params[1]) {
                        loadingEmojiPacks.remove(path);
                        return;
                    }
                    int reason = (Integer) args[1];
                    if (reason == 0) {
                        EmojiHelper.getInstance().load((res, error) -> AndroidUtilities.runOnUIThread(() -> {
                            EmojiPackInfo newPack = EmojiHelper.getInstance().getEmojiPackInfo(pack.getPackId());
                            if (newPack == null) {
                                return;
                            }
                            if (newPack.getFileDocument() != null && newPack.getFileDocument().id == pack.getFileDocument().id) {
                                loadingEmojiPacks.remove(path);
                                downloadPack(newPack, params[0], true);
                            }
                        }));
                    }
                } else {
                    installDownloadedEmoji(pack, params[0]);
                }
            }
        }
    }

    private void callProgressChanged(EmojiPackInfo pack, boolean finished, float progress, long loadedBytes) {
        for (var listener : listeners) {
            listener.progressChanged(pack, finished, progress, loadedBytes);
        }
    }

    public void downloadPack(EmojiPackInfo pack, boolean update, boolean tried) {
        EmojiHelper.mkDirs();
        loadingEmojiPacks.put(FileLoader.getAttachFileName(pack.fileDocument), Pair.create(pack, new Boolean[]{update, tried}));
        checkAccount();
        FileLoader.getInstance(currentAccount).loadFile(pack.getFileDocument(), pack, FileLoader.PRIORITY_NORMAL, 0);
    }

    public void checkEmojiPacks() {
        loadEmojisInfo((error) -> {
            if (getSelectedEmojiPackId().equals("default")) return;
            if (emojiPacksInfo.isEmpty()) {
                if (!isInstalledOffline(emojiPack)) {
                    emojiPack = "default";
                    invalidateSelectedTypeface();
                }
                reloadEmoji();
                return;
            }
            for (EmojiPackBase emojiPackBase : emojiPacksInfo) {
                if (emojiPackBase instanceof EmojiPackInfo emojiPackInfo) {
                    boolean update = isInstalledOldVersion(emojiPackInfo.packId, emojiPackInfo.packVersion);
                    if (emojiPack.equals(emojiPackInfo.packId)) {
                        if (!isPackInstalled(emojiPackInfo)) {
                            downloadPack(emojiPackInfo, update, false);
                        } else {
                            reloadEmoji();
                        }
                        break;
                    }
                }
            }
        });
    }

    public static void reloadEmoji() {
        EmojiHelper instance = Instance;
        if (instance != null) {
            instance.invalidateSelectedTypeface();
        }
        Emoji.reloadEmoji();
        AndroidUtilities.cancelRunOnUIThread(invalidateUiRunnable);
        AndroidUtilities.runOnUIThread(invalidateUiRunnable);
    }

    public interface EmojiPackLoadListener {
        void progressChanged(EmojiPackInfo pack, boolean finished, float progress, long bytesLoaded);
    }

    public interface EmojiPacksLoadedListener {
        void emojiPacksLoaded(String error);
    }

    public interface OnBulletinAction {
        void onPreStart();

        void onUndo();
    }

    public static class EmojiPackBase {
        protected String packName;
        protected String packId;
        protected String fileLocation;
        private String preview;
        protected long fileSize;

        public EmojiPackBase() {
            this(null, null, null, null, 0);
        }

        public EmojiPackBase(String packName, String packId, String fileLocation, String preview, long fileSize) {
            this.packName = packName;
            this.packId = packId;
            this.fileLocation = fileLocation;
            this.preview = preview;
            this.fileSize = fileSize;
        }

        public void loadFromFile(File file) {
            String fileName = file.getName();
            int versionSep = fileName.lastIndexOf("_v");
            if (versionSep == -1) {
                packName = fileName;
                packId = fileName;
            } else {
                packName = fileName.substring(0, versionSep);
                packId = packName;
            }
            File fileFont = new File(file, packName + ".ttf");
            fileLocation = fileFont.getAbsolutePath();
            preview = file.getAbsolutePath() + "/preview.png";
            fileSize = fileFont.length();
        }

        public String getPackName() {
            return packName;
        }

        public String getPackId() {
            return packId;
        }

        public String getFileLocation() {
            return fileLocation;
        }

        public String getPreview() {
            return preview;
        }

        public Long getFileSize() {
            return fileSize;
        }
    }

    public static class EmojiPackInfo extends EmojiPackBase {
        private int flags;
        private int previewId;
        private int fileId;
        private int packVersion;

        private TLRPC.Document previewDocument;
        private TLRPC.Document fileDocument;

        public EmojiPackInfo(String packName, int fileId, int previewId, String packId, int packVersion) {
            super(packName, Objects.equals(packId, "apple") ? "default" : packId, null, null, 0);
            this.previewId = previewId;
            this.fileId = fileId;
            this.packVersion = packVersion;
        }

        public EmojiPackInfo() {
        }

        public TLRPC.Document getPreviewDocument() {
            return previewDocument;
        }

        public TLRPC.Document getFileDocument() {
            return fileDocument;
        }

        public int getPackVersion() {
            return packVersion;
        }

        public static EmojiPackInfo deserialize(AbstractSerializedData stream) {
            EmojiPackInfo pack = new EmojiPackInfo();
            pack.flags = stream.readInt32(false);
            pack.packId = stream.readString(false);
            pack.packName = stream.readString(false);

            pack.fileId = stream.readInt32(false);
            pack.previewId = stream.readInt32(false);
            pack.packVersion = stream.readInt32(false);
            if ((pack.flags & 2) != 0) {
                pack.previewDocument = TLRPC.Document.TLdeserialize(stream, stream.readInt32(false), false);
            }
            if ((pack.flags & 1) != 0) {
                pack.fileSize = stream.readInt64(false);
                pack.fileLocation = stream.readString(false);
                pack.fileDocument = TLRPC.Document.TLdeserialize(stream, stream.readInt32(false), false);
            }
            return pack;
        }

        public void serializeToStream(AbstractSerializedData serializedData) {
            serializedData.writeInt32(flags);
            serializedData.writeString(packId);
            serializedData.writeString(packName);

            serializedData.writeInt32(fileId);
            serializedData.writeInt32(previewId);
            serializedData.writeInt32(packVersion);
            if ((flags & 2) != 0) {
                previewDocument.serializeToStream(serializedData);
            }
            if ((flags & 1) != 0) {
                serializedData.writeInt64(fileSize);
                serializedData.writeString(fileLocation);
                fileDocument.serializeToStream(serializedData);
            }
        }
    }

    @SuppressLint("ViewConstructor")
    public static class EmojiSetBulletinLayout extends Bulletin.TwoLineLayout {
        public EmojiSetBulletinLayout(@NonNull Context context, String title, String description, EmojiHelper.EmojiPackBase data, Theme.ResourcesProvider resourcesProvider) {
            super(context, resourcesProvider);
            titleTextView.setText(title);
            subtitleTextView.setText(description);
            imageView.setImage(data.getPreview(), null, null);
        }
    }

    public static boolean containsAppleLogo(CharSequence s) {
        return s != null && TextUtils.indexOf(s, APPLE_LOGO_CHAR) >= 0;
    }

    public static boolean replaceAppleLogo(Spannable s, Paint.FontMetricsInt fontMetrics) {
        if (TextUtils.indexOf(s, APPLE_LOGO_CHAR) < 0) {
            return false;
        }
        boolean replaced = false;
        ColoredImageSpan[] imageSpans = s.getSpans(0, s.length(), ColoredImageSpan.class);
        for (int i = 0, length = s.length(); i < length; i++) {
            if (s.charAt(i) != APPLE_LOGO_CHAR) {
                continue;
            }
            boolean hasImage = false;
            if (imageSpans != null) {
                for (ColoredImageSpan imageSpan : imageSpans) {
                    if (imageSpan != null && s.getSpanStart(imageSpan) == i && s.getSpanEnd(imageSpan) == i + 1) {
                        hasImage = true;
                        break;
                    }
                }
            }
            if (hasImage) {
                continue;
            }
            ColoredImageSpan imageSpan = new ColoredImageSpan(R.drawable.ic_apple_logo);
            imageSpan.setRelativeSize(fontMetrics);
            imageSpan.setScale(APPLE_LOGO_SCALE_X, APPLE_LOGO_SCALE_Y);
            s.setSpan(imageSpan, i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            replaced = true;
        }
        return replaced;
    }

    public static CharSequence removeEmojiSpans(CharSequence title) {
        if (!(title instanceof Spanned)) {
            return title;
        }
        SpannableStringBuilder result = new SpannableStringBuilder(title);
        Emoji.EmojiSpan[] emojiSpans = result.getSpans(0, result.length(), Emoji.EmojiSpan.class);
        for (Emoji.EmojiSpan emojiSpan : emojiSpans) {
            result.removeSpan(emojiSpan);
        }
        return result;
    }
}
