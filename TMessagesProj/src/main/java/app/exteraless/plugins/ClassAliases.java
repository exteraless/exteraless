package app.exteraless.plugins;

public final class ClassAliases {

    public static final String ROOT = "com.exteragram.messenger";

    public static final String MEDIA_ROOT = "com.google.android.exoplayer2";

    private static final String[] ROOTS = {ROOT, MEDIA_ROOT};

    private static final String[][] EXACT = {
            {"com.exteragram.messenger.utils.chats.ChatUtils", "com.exteragram.messenger.utils.chats.ChatUtils"},
            {"com.exteragram.messenger.utils.ChatUtils", "com.exteragram.messenger.utils.chats.ChatUtils"},
            {"com.exteragram.messenger.utils.text.LocaleUtils", "com.exteragram.messenger.utils.text.LocaleUtils"},
            {"com.exteragram.messenger.utils.LocaleUtils", "com.exteragram.messenger.utils.text.LocaleUtils"},
            {"com.exteragram.messenger.utils.AppUtils", "com.exteragram.messenger.utils.AppUtils"},
            {"com.exteragram.messenger.R", "org.telegram.messenger.R"},
            {"com.exteragram.messenger.utils.system.VibratorUtils", "com.exteragram.messenger.utils.system.VibratorUtils"},
            {"com.exteragram.messenger.ai.AiConfig", "app.exteraless.ai.AiConfig"},
            {"com.exteragram.messenger.ai.AiController", "com.exteragram.messenger.ai.AiController"},
            {"com.exteragram.messenger.ai.ui.ResponseAlert", "com.exteragram.messenger.ai.ui.ResponseAlert"},
            {"com.exteragram.messenger.ai.ui.GenerateFromMessageBottomSheet", "com.exteragram.messenger.ai.ui.GenerateFromMessageBottomSheet"},
            {"com.exteragram.messenger.plugins.ui.components.InstallPluginBottomSheet", "com.exteragram.messenger.plugins.ui.components.InstallPluginBottomSheet"},
            {"com.exteragram.messenger.plugins.utils.ClassProxy", "app.exteraless.plugins.utils.ClassProxyFactory"},
            {"com.exteragram.messenger.utils.system.SystemUtils", "com.exteragram.messenger.utils.system.SystemUtils"},
            {"com.exteragram.messenger.utils.SystemUtils", "com.exteragram.messenger.utils.system.SystemUtils"},
            {"com.exteragram.messenger.preferences.MainPreferencesActivity", "app.exteraless.settings.OpenExteraSettingsActivity"},
            {"com.exteragram.messenger.preferences.GeneralPreferencesActivity", "app.exteraless.settings.OpenExteraGeneralActivity"},
            {"com.exteragram.messenger.preferences.AppearancePreferencesActivity", "app.exteraless.settings.OpenExteraAppearanceActivity"},
            {"com.exteragram.messenger.preferences.ChatsPreferencesActivity", "app.exteraless.settings.OpenExteraChatsActivity"},
            {"com.exteragram.messenger.preferences.OtherPreferencesActivity", "app.exteraless.settings.OpenExteraOtherActivity"},
            {"com.exteragram.messenger.preferences.AppNavigationPreferencesActivity", "app.exteraless.settings.OpenExteraAppNavigationActivity"},
            {"com.exteragram.messenger.preferences.BasePreferencesActivity", "com.exteragram.messenger.preferences.BasePreferencesActivity"},
            {"com.exteragram.messenger.preferences.components.AltSeekbar", "app.exteraless.appearance.AltSeekbar"},
            {"com.exteragram.messenger.utils.chats.MainMenuHelper", "app.exteraless.drawer.MainMenuHelper"},
            {"com.exteragram.messenger.icons.ui.IconPacksActivity", "app.exteraless.icons.IconPacksActivity"},
            {"com.exteragram.messenger.pillstack.ui.pills.crypto.utils.ColoredBackground", "app.exteraless.pillstack.pills.ColoredBackground"},
            {"com.exteragram.messenger.pillstack.ui.pills.weather.WeatherPill", "app.exteraless.pillstack.pills.WeatherPill"},
            {"com.exteragram.messenger.pillstack.ui.PillStackPreferencesActivity", "app.exteraless.pillstack.PillStackSettingsActivity"},
            {"com.exteragram.messenger.pillstack.ui.PillStackLayout", "app.exteraless.pillstack.PillStackView"},
            {"com.exteragram.messenger.pillstack.ui.pills.weather.WeatherPreferencesActivity", "app.exteraless.pillstack.pills.weather.WeatherSettingsActivity"},
            {"com.exteragram.messenger.preferences.appearance.AppearancePreferencesActivity", "app.exteraless.settings.OpenExteraAppearanceActivity"},
            {"com.exteragram.messenger.nowplaying.ui.components.NowPlayingCard", "app.exteraless.components.ProfileMusicCard"},
            {"com.exteragram.messenger.nowplaying.NowPlayingController", "app.exteraless.nowplaying.NowPlayingController"},
            {"com.exteragram.messenger.proxy.ProxyController", "app.exteraless.proxy.ProxyController"},
            {"com.exteragram.messenger.utils.ui.UIUtil", "app.exteraless.utils.UIUtil"},
            {"com.exteragram.messenger.utils.ui.MainTabsUiHelper", "app.exteraless.appearance.MainTabsUiHelper"},
            {"com.google.android.exoplayer2.util.Consumer", "androidx.media3.common.util.Consumer"},
            {"com.google.android.exoplayer2.video.VideoSize", "androidx.media3.common.VideoSize"},
            {"com.google.android.exoplayer2.PlaybackException", "androidx.media3.common.PlaybackException"},
            {"com.google.android.exoplayer2.PlaybackParameters", "androidx.media3.common.PlaybackParameters"},
            {"com.google.android.exoplayer2.C", "androidx.media3.common.C"},
            {"org.telegram.ui.Gifts.ProfileGiftsContainer$SelectGiftsBottomSheet", "org.telegram.ui.Gifts.SelectGiftsBottomSheet"},
            {"org.telegram.ui.Components.InstantCameraView$Delegate", "org.telegram.ui.Components.InstantCameraViewBase$Delegate"},
            {"org.telegram.ui.Components.blur3.source.BlurredBackgroundSourceRenderNode", "org.telegram.utils.glass.source.GlassSourceRenderNode"},
            {"org.telegram.ui.Components.blur3.source.BlurredBackgroundSourceColor", "org.telegram.utils.glass.source.GlassSourceColor"},
            {"org.telegram.ui.Components.blur3.source.BlurredBackgroundSourceWrapped", "org.telegram.utils.glass.source.GlassSourceWrapped"},
            {"org.telegram.ui.Components.blur3.source.BlurredBackgroundSourceBitmap", "org.telegram.utils.glass.source.GlassSourceBitmap"},
            {"org.telegram.ui.Components.blur3.source.BlurredBackgroundSource", "org.telegram.utils.glass.source.GlassSource"},
    };

    private static final String[][] PREFIXES = {
            {"com.exteragram.messenger.ai.data.", "app.exteraless.ai.data."},
            {"com.exteragram.messenger.ai.network.", "app.exteraless.ai.network."},
            {"com.exteragram.messenger.pillstack.core.", "app.exteraless.pillstack."},
            {"com.exteragram.messenger.pillstack.ui.pills.", "app.exteraless.pillstack.pills."},
            {"com.exteragram.messenger.pillstack.ui.", "app.exteraless.pillstack."},
            {"com.exteragram.messenger.preferences.", "app.exteraless.settings."},
            {"com.exteragram.messenger.plugins.", "app.exteraless.plugins."},
            {"com.exteragram.messenger.icons.", "app.exteraless.icons."},
            {"com.exteragram.messenger.camera.", "app.exteraless.camera."},
            {"com.exteragram.messenger.backup.", "app.exteraless.backup."},
            {"com.exteragram.messenger.feed.", "app.exteraless.feed."},
            {"com.exteragram.messenger.drawer.", "app.exteraless.drawer."},
            {"com.exteragram.messenger.components.", "app.exteraless.components."},
            {"com.exteragram.messenger.utils.", "app.exteraless.utils."},
    };

    private ClassAliases() {
    }

    public static String resolve(String name) {
        if (name == null) {
            return null;
        }
        String exact = lookup(name);
        if (exact != null) {
            return exact;
        }
        if (!underRoot(name)) {
            return name;
        }
        int dollar = name.indexOf('$');
        String outer = dollar < 0 ? name : name.substring(0, dollar);
        String nested = dollar < 0 ? "" : name.substring(dollar);
        exact = lookup(outer);
        if (exact != null) {
            return exact + nested;
        }
        for (String[] pair : PREFIXES) {
            if (outer.startsWith(pair[0])) {
                return pair[1] + outer.substring(pair[0].length()) + nested;
            }
        }
        return name;
    }

    private static boolean underRoot(String name) {
        for (String root : ROOTS) {
            if (name.startsWith(root + ".")) {
                return true;
            }
        }
        return false;
    }

    private static final java.util.HashMap<String, String> EXACT_MAP = buildExactMap();

    private static java.util.HashMap<String, String> buildExactMap() {
        java.util.HashMap<String, String> map = new java.util.HashMap<>(EXACT.length * 2);
        for (String[] pair : EXACT) {
            map.putIfAbsent(pair[0], pair[1]);
        }
        return map;
    }

    private static String lookup(String name) {
        return name == null ? null : EXACT_MAP.get(name);
    }
}
