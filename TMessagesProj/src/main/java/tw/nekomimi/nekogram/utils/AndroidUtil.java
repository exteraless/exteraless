package tw.nekomimi.nekogram.utils;

import static android.view.Display.DEFAULT_DISPLAY;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.provider.Settings;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.view.Display;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.RequiresApi;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BotWebViewVibrationEffect;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.LaunchActivity;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import tw.nekomimi.nekogram.NekoConfig;
import tw.nekomimi.nekogram.helpers.TranscribeHelper;
import tw.nekomimi.nekogram.helpers.MessageHelper;
import xyz.nextalone.nagram.NaConfig;

public class AndroidUtil {

    public static long getDirectorySize(File file) {
        if (file == null || !file.exists()) {
            return 0;
        }
        long size = 0;
        try {
            if (file.isDirectory()) {
                File[] files = file.listFiles();
                if (files != null) {
                    for (File f : files) {
                        size += getDirectorySize(f);
                    }
                }
            } else {
                size += file.length();
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return size;
    }

    public static int getOnlineColor(TLRPC.User user, Theme.ResourcesProvider resourcesProvider) {
        if (!NaConfig.INSTANCE.getShowOnlineStatus().Bool()) {
            return 0;
        }
        if (user == null || user.status == null || user.bot || user.self) {
            return 0;
        }
        if (user.status.expires <= 0 && MessagesController.getInstance(UserConfig.selectedAccount).onlinePrivacy.containsKey(user.id)) {
            return Theme.getColor(Theme.key_chats_onlineCircle, resourcesProvider);
        }
        final int diff = user.status.expires - ConnectionsManager.getInstance(UserConfig.selectedAccount).getCurrentTime();
        if (diff > 0) {
            return Theme.getColor(Theme.key_chats_onlineCircle, resourcesProvider);
        } else if (diff > -15 * 60) {
            return Color.argb(255, 234, 234, 30);
        } else if (diff > -30 * 60) {
            return Color.argb(255, 234, 132, 30);
        } else if (diff > -60 * 60) {
            return Color.argb(255, 234, 30, 30);
        }
        return 0;
    }

    public static CharSequence sanitizeString(CharSequence input) {
        if (TextUtils.isEmpty(input)) {
            return input;
        }
        final int length = input.length();
        int first = 0;
        while (first < length) {
            int codePoint = Character.codePointAt(input, first);
            if (Character.getType(codePoint) == Character.FORMAT) {
                break;
            }
            first += Character.charCount(codePoint);
        }
        if (first >= length) {
            return input;
        }
        if (input instanceof Spanned) {
            SpannableStringBuilder builder = new SpannableStringBuilder(input);
            int end = builder.length();
            while (end > first) {
                int codePoint = Character.codePointBefore(builder, end);
                int start = end - Character.charCount(codePoint);
                if (Character.getType(codePoint) == Character.FORMAT) {
                    int deleteEnd = end;
                    end = start;
                    while (end > first) {
                        int previous = Character.codePointBefore(builder, end);
                        if (Character.getType(previous) != Character.FORMAT) {
                            break;
                        }
                        end -= Character.charCount(previous);
                    }
                    builder.delete(end, deleteEnd);
                } else {
                    end = start;
                }
            }
            return builder;
        }
        StringBuilder builder = new StringBuilder(length);
        builder.append(input, 0, first);
        int index = first;
        while (index < length) {
            int codePoint = Character.codePointAt(input, index);
            if (Character.getType(codePoint) != Character.FORMAT) {
                builder.appendCodePoint(codePoint);
            }
            index += Character.charCount(codePoint);
        }
        return builder.toString();
    }

    public static void showInputError(View view) {
        AndroidUtilities.shakeViewSpring(view, -6);
        BotWebViewVibrationEffect.APP_ERROR.vibrate();
    }

    public static void setPushService(boolean fcm) {
        if (fcm) {
            NaConfig.INSTANCE.getPushServiceType().setConfigInt(1);
            NaConfig.INSTANCE.getPushServiceTypeInAppDialog().setConfigBool(false);
            clearInAppPush();
        } else {
            SharedPreferences.Editor editor = MessagesController.getGlobalNotificationsSettings().edit();
            editor.putBoolean("pushService", true).apply();
            editor.putBoolean("pushConnection", true).apply();
            NaConfig.INSTANCE.getPushServiceType().setConfigInt(0);
            NaConfig.INSTANCE.getPushServiceTypeInAppDialog().setConfigBool(true);
        }
    }

    public static void clearInAppPush() {
        MessagesController.getGlobalNotificationsSettings().edit().remove("pushService").remove("pushConnection").apply();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated()) {
                ConnectionsManager connectionsManager = ConnectionsManager.getInstance(a);
                connectionsManager.setPushConnectionEnabled(connectionsManager.isPushConnectionEnabled());
            }
        }
        ApplicationLoader.startPushService();
    }

    public static void hapticTap(View view, int feedbackConstant) {
        hapticTap(view, feedbackConstant, 0);
    }

    public static void hapticTap(View view, int feedbackConstant, int flags) {
        if (view == null || NekoConfig.disableVibration.Bool()) {
            return;
        }
        view.performHapticFeedback(feedbackConstant, flags);
    }

    public static void disableHapticFeedback(View view) {
        if (view != null) {
            view.setHapticFeedbackEnabled(false);
            if (view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    disableHapticFeedback(group.getChildAt(i));
                }
            }
        }
    }

    private static final Set<String> WIN32_EXECUTABLE_EXTENSIONS = new HashSet<>(Arrays.asList(
            "cmd", "bat", "com", "exe", "lnk", "msi", "ps1", "reg", "vb", "vbe", "vbs", "vbscript"
    ));
    private static final Set<String> ARCHIVE_EXTENSIONS = new HashSet<>(Arrays.asList(
            "apk", "zip", "7z", "tar", "gz", "zst", "iso", "xz", "lha", "lzh"
    ));

    public static boolean isAutoDownloadDisabledFor(String documentName) {
        if (TextUtils.isEmpty(documentName)) {
            return false;
        }
        int dotIndex = documentName.lastIndexOf('.');
        if (dotIndex < 0) {
            return false;
        }
        String extension = documentName.substring(dotIndex + 1).toLowerCase();

        boolean isExecutable = NekoConfig.disableAutoDownloadingWin32Executable.Bool() &&
                WIN32_EXECUTABLE_EXTENSIONS.contains(extension);

        boolean isArchive = NekoConfig.disableAutoDownloadingArchive.Bool() &&
                ARCHIVE_EXTENSIONS.contains(extension);

        return isExecutable || isArchive;
    }

    public static void showErrorDialog(Exception e) {
        if (e instanceof TranscribeHelper.SetupRequiredException setup) {
            showTranscribeSetupDialog(setup);
            return;
        }
        showErrorDialog(e.getLocalizedMessage());
    }

    private static void showTranscribeSetupDialog(TranscribeHelper.SetupRequiredException e) {
        var fragment = LaunchActivity.getSafeLastFragment();
        if (!BulletinFactory.canShowBulletin(fragment)) {
            return;
        }
        AndroidUtilities.runOnUIThread(() -> BulletinFactory.of(fragment)
                .createSimpleBulletin(R.raw.error, e.getLocalizedMessage(), getString(R.string.TranscribeSetupAction),
                        () -> TranscribeHelper.openSetup(LaunchActivity.getSafeLastFragment()))
                .show());
    }

    public static void showErrorDialog(String message) {
        var fragment = LaunchActivity.getSafeLastFragment();
        if (!BulletinFactory.canShowBulletin(fragment) || message == null) {
            return;
        }
        AndroidUtilities.runOnUIThread(() -> {
            if (message.length() > 45) {
                AlertsCreator.showSimpleAlert(fragment, getString(R.string.ErrorOccurred), message);
            } else {
                BulletinFactory.of(fragment).createSimpleBulletin(R.raw.error, message).show();
            }
        });
    }

    public static void toggleLogs() {
        BuildVars.LOGS_ENABLED = BuildVars.DEBUG_VERSION = !BuildVars.LOGS_ENABLED;
        SharedPreferences sharedPreferences = ApplicationLoader.applicationContext.getSharedPreferences("systemConfig", Context.MODE_PRIVATE);
        sharedPreferences.edit().putBoolean("logsEnabled", BuildVars.LOGS_ENABLED).apply();
    }

    @SuppressWarnings("ConstantValue")
    public static String getVersionText() {
        String versionName = "release".equals(BuildConfig.BUILD_TYPE) && !BuildVars.LOGS_ENABLED ? BuildConfig.VERSION_NAME.split("-")[0] : BuildConfig.VERSION_NAME;
        // Подпись внизу «Настроек»: имя форка, а не апстрима.
        return org.telegram.messenger.LocaleController.getAppName() + " v" + versionName + "(" + BuildConfig.VERSION_CODE + ") " + Build.SUPPORTED_ABIS[0].toLowerCase(Locale.ROOT) + " " + BuildConfig.BUILD_TYPE + (BuildVars.LOGS_ENABLED ? " " + BuildConfig.BUILD_TIMESTAMP : "");
    }

    /*<!-- Controls the navigation bar interaction mode:
         0: 3 button mode (back, home, overview buttons)
         1: 2 button mode (back, home buttons + swipe up for overview)
         2: gestures only for back, home and overview -->
     */
    public static boolean isGestureNavigation(Context context) {
        if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return false;
        }
        try {
            int mode = Settings.Secure.getInt(context.getContentResolver(), "navigation_mode", 0);
            return mode == 2;
        } catch (Throwable ignore) {
            try {
                return isEdgeToEdgeEnabled(context) == 2;
            } catch (Throwable ignored) {
            }
            return false;
        }
    }

    public static int isEdgeToEdgeEnabled(Context context) {
        if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return 0;
        }
        Resources resources = context.getResources();
        int resourceId = resources.getIdentifier("config_navBarInteractionMode", "integer", "android");
        if (resourceId > 0) {
            return resources.getInteger(resourceId);
        }
        return 0;
    }

    public static boolean openForView(MessageObject message, Activity activity, Theme.ResourcesProvider resourcesProvider) {
        File f = null;
        String path = MessageHelper.getPathToMessage(message);
        if (!TextUtils.isEmpty(path)) {
            f = new File(path);
        }
        if (f == null || !f.exists()) {
            return false;
        }
        String mimeType = message.type == MessageObject.TYPE_FILE || message.type == MessageObject.TYPE_TEXT ? message.getMimeType() : null;
        return AndroidUtilities.openForView(f, message.getFileName(), mimeType, activity, resourcesProvider, false);
    }

    public static void performHapticFeedback() {
        if (!NekoConfig.disableVibration.Bool()) {
            try {
                Optional.ofNullable(LaunchActivity.getSafeLastFragment())
                        .ifPresent(fragment ->
                                fragment.getFragmentView()
                                        .performHapticFeedback(HapticFeedbackConstants.LONG_PRESS,
                                                HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING)
                        );
            } catch (Exception ignored) {
            }
        }
    }

    public static boolean isScreenHDR() {
        try {
            DisplayManager displayManager = (DisplayManager) ApplicationLoader.applicationContext.getSystemService(Context.DISPLAY_SERVICE);
            Display display = (displayManager != null) ? displayManager.getDisplay(DEFAULT_DISPLAY) : null;
            if (display == null) {
                return false;
            }
            if (Build.VERSION.SDK_INT >= 34) {
                return display.isHdrSdrRatioAvailable();
            }
            return display.isHdr();
        } catch (Throwable ignore) {
            return false;
        }
    }

    @RequiresApi(34)
    public static boolean hasGainmap(Bitmap bitmap) {
        if (bitmap == null || bitmap.isRecycled()) {
            return false;
        }
        return bitmap.hasGainmap();
    }

    public static boolean hasSameAssetContent(String assetName, File file) {
        if (file == null || !file.isFile()) {
            return false;
        }
        try (InputStream assetStream = ApplicationLoader.applicationContext.getAssets().open(assetName);
             InputStream fileStream = new FileInputStream(file)
        ) {
            return contentEquals(assetStream, fileStream);
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        }
    }

    public static boolean contentEquals(InputStream first, InputStream second) throws IOException {
        InputStream firstBuffered = first instanceof BufferedInputStream ? first : new BufferedInputStream(first);
        InputStream secondBuffered = second instanceof BufferedInputStream ? second : new BufferedInputStream(second);
        int firstByte;
        while ((firstByte = firstBuffered.read()) != -1) {
            if (firstByte != secondBuffered.read()) {
                return false;
            }
        }
        return secondBuffered.read() == -1;
    }

    private static final String[] HOOK_STACK_SIGNATURES = {
            ".xposed",
            ".lsposed",
            "libxposed",
            "xposedhelpers",
            "xposedbridge",
            "edxposedbridge",
            "xc_methodhook",
            "lsphooker_",
            "callbeforehookedmethod",
            "callafterhookedmethod",
            "invokeoriginalmethod",
            "tianci.dev",
            "televip"
    };

    public static boolean shouldReportCrashToCrashlytics(Throwable error) {
        Throwable current = error;
        for (int depth = 0; current != null && depth < 32; depth++) {
            if (current instanceof OutOfMemoryError) {
                return false;
            }
            current = current.getCause();
        }
        return true;
    }

    public static boolean hasHookFrames(Throwable error) {
        Throwable current = error;
        for (int depth = 0; current != null && depth < 32; depth++) {
            if (containsHookSignature(current.getClass().getName())) {
                return true;
            }
            for (StackTraceElement element : current.getStackTrace()) {
                if (containsHookSignature(element.getClassName())
                        || containsHookSignature(element.getMethodName())) {
                    return true;
                }
            }
            current = current.getCause();
        }
        return false;
    }

    private static boolean containsHookSignature(String value) {
        for (String signature : HOOK_STACK_SIGNATURES) {
            int length = signature.length();
            for (int i = 0; i <= value.length() - length; i++) {
                if (value.regionMatches(true, i, signature, 0, length)) {
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean shouldEnableCrashlytics() {
        return !BuildConfig.DEBUG
                && app.exteraless.general.GeneralConfig.crashReports();
    }
}
