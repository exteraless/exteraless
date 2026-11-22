package tw.nekomimi.nekogram;

import android.content.SharedPreferences;

public class DialogConfig {
    public static final String customForumTabPrefix = "customForumTabs_";
    public static final String forumDisplayModePrefix = "forumDisplayMode_";

    public static final int FORUM_MODE_DEFAULT = 0;
    public static final int FORUM_MODE_TABS = 1;
    public static final int FORUM_MODE_LIST = 2;
    public static final int FORUM_MODE_SIDEBAR = 3;

    public static String getCustomForumTabsKey(long dialogId) {
        return customForumTabPrefix + dialogId;
    }

    public static boolean isCustomForumTabsEnable(long dialogId) {
        return NekoConfig.getPreferences().getBoolean(getCustomForumTabsKey(dialogId), false);
    }

    public static boolean hasCustomForumTabsConfig(long dialogId) {
        return NekoConfig.getPreferences().contains(getCustomForumTabsKey(dialogId));
    }

    public static void setCustomForumTabsEnable(long dialogId, boolean enable) {
        NekoConfig.getPreferences().edit().putBoolean(getCustomForumTabsKey(dialogId), enable).apply();
    }

    public static void removeCustomForumTabsConfig(long dialogId) {
        NekoConfig.getPreferences().edit().remove(getCustomForumTabsKey(dialogId)).apply();
    }

    public static int getForumDisplayMode(long dialogId) {
        SharedPreferences prefs = NekoConfig.getPreferences();
        if (prefs.contains(forumDisplayModePrefix + dialogId)) {
            return prefs.getInt(forumDisplayModePrefix + dialogId, FORUM_MODE_DEFAULT);
        }
        if (hasCustomForumTabsConfig(dialogId)) {
            return isCustomForumTabsEnable(dialogId) ? FORUM_MODE_TABS : FORUM_MODE_LIST;
        }
        return FORUM_MODE_DEFAULT;
    }

    public static void setForumDisplayMode(long dialogId, int mode) {
        SharedPreferences.Editor editor = NekoConfig.getPreferences().edit();
        editor.remove(getCustomForumTabsKey(dialogId));
        if (mode == FORUM_MODE_DEFAULT) {
            editor.remove(forumDisplayModePrefix + dialogId);
        } else {
            editor.putInt(forumDisplayModePrefix + dialogId, mode);
        }
        editor.apply();
    }
}
