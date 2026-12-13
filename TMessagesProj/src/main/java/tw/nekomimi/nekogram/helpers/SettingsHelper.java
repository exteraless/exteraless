package tw.nekomimi.nekogram.helpers;

import static org.telegram.messenger.LocaleController.getString;
import static org.telegram.ui.ProfileActivity.sendLogs;

import android.app.Activity;
import android.net.Uri;
import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.LiteModeSettingsActivity;
import org.telegram.ui.PrivacySettingsActivity;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import app.exteraless.ai.ui.AiSettingsActivity;
import app.exteraless.appicons.AppIconsActivity;
import app.exteraless.feed.ui.FeedChannelsActivity;
import app.exteraless.icons.IconPacksActivity;
import app.exteraless.pillstack.pills.weather.WeatherSettingsActivity;
import app.exteraless.settings.InlineResultsActivity;
import app.exteraless.settings.OpenExteraAiHubActivity;
import app.exteraless.settings.OpenExteraCloudActivity;
import app.exteraless.settings.OpenExteraGlyphActivity;
import app.exteraless.pillstack.PillStackSettingsActivity;
import app.exteraless.plugins.ui.PluginsActivity;
import app.exteraless.settings.OpenExteraAppNavigationActivity;
import app.exteraless.settings.OpenExteraAppearanceActivity;
import app.exteraless.settings.OpenExteraAyuMomentsActivity;
import app.exteraless.settings.OpenExteraChatsActivity;
import app.exteraless.settings.OpenExteraGeneralActivity;
import app.exteraless.settings.OpenExteraOtherActivity;
import app.exteraless.settings.OpenExteraSettingsActivity;
import app.exteraless.speech.VoskSettingsActivity;
import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;
import tw.nekomimi.nekogram.settings.BaseNekoXSettingsActivity;
import tw.nekomimi.nekogram.settings.GhostModeActivity;
import tw.nekomimi.nekogram.settings.NekoEmojiSettingsActivity;
import tw.nekomimi.nekogram.settings.NekoPasscodeSettingsActivity;
import tw.nekomimi.nekogram.settings.NekoTranslatorSettingsActivity;

public class SettingsHelper {

    private static final String HOST_NAGRAM = "nasettings";
    private static final String HOST_EXTERALESS = "exteraless";

    private static final Map<String, String> SEARCH_TITLE_ALIASES = new HashMap<>();
    private static final Map<String, String> TRANSLATOR_ROWS = new HashMap<>();
    private static final Map<String, String> NAGRAM_ROWS = new HashMap<>();
    private static final Map<String, String> MOVED_ROWS = new HashMap<>();

    static {
        SEARCH_TITLE_ALIASES.put("OEGeneral:botPrivacyAccount", "OEBotPrivacyAccount");
        SEARCH_TITLE_ALIASES.put("OEAyu:ayuGhost", "GhostMode");
        SEARCH_TITLE_ALIASES.put("OEAyu:ayuDisableAll", "OEGeneralAyuMomentsDisableAll");
        SEARCH_TITLE_ALIASES.put("OEAyu:ayuClearDatabase", "ClearMessageDatabase");
        SEARCH_TITLE_ALIASES.put("OEAppearance:appNavigation", "OEAppearanceNavigation");
        SEARCH_TITLE_ALIASES.put("OEChats:hideStories", "OEAppearanceStories");
        SEARCH_TITLE_ALIASES.put("OEChats:hideActionBarStatus", "OEAppearanceHideActionBarStatus");
        SEARCH_TITLE_ALIASES.put("OEChats:hideFloatingButton", "OEAppearanceHideFloatingButton");
        SEARCH_TITLE_ALIASES.put("OEChats:hideSearchBar", "OEAppearanceHideSearchBar");
        SEARCH_TITLE_ALIASES.put("OEChats:hideAllChats", "HideAllTab");
        SEARCH_TITLE_ALIASES.put("OEChats:hideShareButton", "HideShareButtonInChannel");
        SEARCH_TITLE_ALIASES.put("OEChats:hideAi", "OEAppearanceHideAi");
        SEARCH_TITLE_ALIASES.put("OEChats:hideAiEditor", "OEAppearanceHideAiEditor");
        SEARCH_TITLE_ALIASES.put("OEChats:hideAiSummary", "OEAppearanceHideAiSummary");
        SEARCH_TITLE_ALIASES.put("OEChats:hideAiIv", "OEAppearanceHideAiIv");
        SEARCH_TITLE_ALIASES.put("OEChats:hideSettingsSections", "OEAppearanceHideSettingsSections");
        SEARCH_TITLE_ALIASES.put("OEChats:disableGreeting", "OEChatsDisableGreetingSticker");
        SEARCH_TITLE_ALIASES.put("OEChats:hideKeyboardOnScroll", "HideKeyboardOnChatScroll");
        SEARCH_TITLE_ALIASES.put("OEChats:transcribeProvider", "PremiumPreviewVoiceToText");
        SEARCH_TITLE_ALIASES.put("OEGeneral:translator", "TranslatorSettings");
        SEARCH_TITLE_ALIASES.put("OEGeneral:translateInSheet", "OEChatsTranslateInSheet");
        SEARCH_TITLE_ALIASES.put("OEGeneral:glyph", "OEGlyphTitle");
        SEARCH_TITLE_ALIASES.put("OpenExtera:channel", "ProfileChannel");
        SEARCH_TITLE_ALIASES.put("OEGeneral:downloadSpeed", "OEGeneralSpeedHeader");
        SEARCH_TITLE_ALIASES.put("OEAppearance:md3Styles", "OEAppearanceMaterialDesign3");
        SEARCH_TITLE_ALIASES.put("OEAppearance:md3Loading", "OEAppearanceNewLoadingStyle");
        SEARCH_TITLE_ALIASES.put("OEAppearance:md3Slider", "OEAppearanceSliderStyle");
        SEARCH_TITLE_ALIASES.put("OEAppearance:md3Switch", "OEAppearanceSwitchStyle");
        SEARCH_TITLE_ALIASES.put("OEAppearance:md3NavBar", "OEAppearanceNewNavigationBarStyle");
        SEARCH_TITLE_ALIASES.put("OEAppearance:md3ListItems", "OEAppearanceM3ListItems");
        SEARCH_TITLE_ALIASES.put("OEAppearance:iosStyles", "OEAppearanceIosDesign");
        SEARCH_TITLE_ALIASES.put("OEAppearance:iosNavBar", "OEAppearanceIosNavigationBarStyle");
        SEARCH_TITLE_ALIASES.put("OEChats:doubleTapReaction", "DoubleTapSetting");
        SEARCH_TITLE_ALIASES.put("OEChats:quickTransition", "OEChatsQuickTransitions");
        SEARCH_TITLE_ALIASES.put("OEChats:inlineMathResult", "OEChatsInlineMath");
        SEARCH_TITLE_ALIASES.put("OEChats:searchHashtagChat", "SearchHashtagDefaultPageChat");
        SEARCH_TITLE_ALIASES.put("OEChats:searchHashtagChannel", "SearchHashtagDefaultPageChannel");
        SEARCH_TITLE_ALIASES.put("OEChats:replaceEdited", "OEChatsReplaceEditedWithIcon");
        SEARCH_TITLE_ALIASES.put("OEChats:videoMessagesCamera", "CameraInVideoMessages");
        SEARCH_TITLE_ALIASES.put("OEChats:voskModels", "VoskModelsShort");
        SEARCH_TITLE_ALIASES.put("OEAiHub:aiAssistant", "OEAiTitle");
        SEARCH_TITLE_ALIASES.put("OEAiHub:translator", "TranslatorSettings");
        SEARCH_TITLE_ALIASES.put("OEAiHub:translateInSheet", "OEChatsTranslateInSheet");
        SEARCH_TITLE_ALIASES.put("OEAyu:botPrivacyAccount", "OEBotPrivacyAccount");
        SEARCH_TITLE_ALIASES.put("OEAyu:hidePhone", "OEGeneralHidePhone");
        SEARCH_TITLE_ALIASES.put("OEAyu:sensitiveDisableFiltering", "SensitiveDisableFiltering");
        SEARCH_TITLE_ALIASES.put("OEGeneral:cloud", "OECloudTitle");
        SEARCH_TITLE_ALIASES.put("OEGeneral:feedChannels", "FeedSettings");
        SEARCH_TITLE_ALIASES.put("OpenExtera:privacy", "OpenExteraPrivacy");
        SEARCH_TITLE_ALIASES.put("OpenExtera:ai", "OpenExteraAiAndTranslate");
        SEARCH_TITLE_ALIASES.put("OEGlyph:enable", "OEGlyphEnable");
        SEARCH_TITLE_ALIASES.put("OEGlyph:OEGlyphEnabled", "OEGlyphEnable");
        SEARCH_TITLE_ALIASES.put("OEAppearance:startupFolder", "OEStartupFolder");
        SEARCH_TITLE_ALIASES.put("OEAppearance:playerStyle", "OEPlayerStyleTitle");
        SEARCH_TITLE_ALIASES.put("OEAppearance:md3ChatHeader", "OEAppearanceNewChatHeaderStyle");
        SEARCH_TITLE_ALIASES.put("OEChats:inlineMathSettings", "OEInlineTitle");
        SEARCH_TITLE_ALIASES.put("OEChats:hideAccountsSection", "SettingsAccounts");
        SEARCH_TITLE_ALIASES.put("OEChats:hidePremiumSection", "HidePremiumSection");
        SEARCH_TITLE_ALIASES.put("OEChats:hideHelpSection", "HideHelpSection");
        SEARCH_TITLE_ALIASES.put("OEChats:mediaMenuNoQuoteForward", "NoQuoteForward");
        SEARCH_TITLE_ALIASES.put("OEChats:mediaMenuCopyFrame", "CopyVideoFrame");
        SEARCH_TITLE_ALIASES.put("OEChats:actionBarForward", "Forward");
        SEARCH_TITLE_ALIASES.put("OECloud:cloudUpload", "OECloudUpload");
        SEARCH_TITLE_ALIASES.put("OECloud:cloudRestore", "OECloudRestore");
        SEARCH_TITLE_ALIASES.put("OECloud:cloudClear", "OECloudClear");
        SEARCH_TITLE_ALIASES.put("OECloud:cloudAutoSync", "OECloudAutoSync");
        SEARCH_TITLE_ALIASES.put("OECloud:cloudApiKeys", "CloudConfigIncludeApiKeys");
        SEARCH_TITLE_ALIASES.put("IconPacks:iconPacksEnabled", "IconPackEnable");
        SEARCH_TITLE_ALIASES.put("IconPacks:iconPacksInstall", "IconPackInstall");
        SEARCH_TITLE_ALIASES.put("IconPacks:iconPacksCreate", "IconPackCreate");
        SEARCH_TITLE_ALIASES.put("IconPacks:iconPacksEditing", "IconPackEditIcons");
        SEARCH_TITLE_ALIASES.put("OEPillWeather:weatherCurrentLocation", "PillStackWeatherCurrentLocation");
        SEARCH_TITLE_ALIASES.put("OEPillWeather:weatherCustomLocation", "PillStackWeatherSelectLocation");
        SEARCH_TITLE_ALIASES.put("OEPillWeather:weatherPermission", "PillStackWeatherPermissionGrant");
        SEARCH_TITLE_ALIASES.put("OEPillWeather:weatherLocationServices", "PillStackWeatherServicesEnable");
        SEARCH_TITLE_ALIASES.put("Emoji:useSystemEmoji", "OEAppearanceUseSystemEmoji");
        SEARCH_TITLE_ALIASES.put("Emoji:downloadEmojiPacks", "OEDownloadEmojiPacks");
        SEARCH_TITLE_ALIASES.put("Emoji:customEmojiAdd", "AddEmojiSet");
        MOVED_ROWS.put("general:translator", "ai_hub");
        MOVED_ROWS.put("general:translateInSheet", "ai_hub");
        MOVED_ROWS.put("chats:translateInSheet", "ai_hub");
        MOVED_ROWS.put("general:botPrivacyAccount", "ayumoments");
        MOVED_ROWS.put("general:OEBotPrivacyAccount", "ayumoments");
        MOVED_ROWS.put("general:hidePhone", "ayumoments");
        MOVED_ROWS.put("other:sensitiveDisableFiltering", "ayumoments");
        MOVED_ROWS.put("other:SensitiveDisableFiltering", "ayumoments");
        MOVED_ROWS.put("other:ayuMoments", "ayumoments");
        MOVED_ROWS.put("other:unlimitedPinnedDialogs", "appearance");
        MOVED_ROWS.put("general:archiveOnPull", "appearance");
        MOVED_ROWS.put("general:unlimitedPinnedDialogs", "appearance");
        MOVED_ROWS.put("other:glyph", "general");
        moveRows("chats", "stickers", "stickerSize", "stickerTime", "hideTimeOnStickers", "stickerShape",
                "replies", "repliesGroup", "unlimited", "unlimitedGroup", "unlimitedRecentStickers",
                "lockedEmojiAsSticker", "SendLockedCustomEmojiAsSticker");
        moveRows("chats", "menus", "bottomButton", "adminShortcuts", "chatMenu", "messageMenu",
                "groupedMessageMenu", "textStyle", "TextStyle", "mediaViewerMenu", "actionBarButtons",
                "defaultDeleteMenu", "DefaultDeleteMenu");
        moveRows("chats", "media", "cameraType", "extendedSettings", "videoMessagesCamera",
                "rememberLastUsedCamera", "zoomSlider", "staticZoom", "alwaysSendInHD", "hdrPhotos",
                "disableInstantCamera", "DisableInstantCamera", "doubleTapSeekDuration", "preferOriginalQuality",
                "videoPlayerDecoder", "VideoPlayerDecoder", "swipeToPip", "unmuteWithVolumeButtons", "dontAutoplayWidgets",
                "showSmallGIF", "ShowSmallGIF", "dontAutoPlayNextVoice", "DontAutoPlayNextVoice",
                "disableProximityEvents", "DisableProximityEvents", "pauseOnMinimize", "transcribeProvider",
                "TranscribeProviderShort", "cloudflareCredentials", "CloudflareCredentials", "llmProviderGeminiKey",
                "LlmProviderGeminiKey", "transcribeProviderOpenAI", "TranscribeProviderOpenAI", "voskModels",
                "VoskModelsShort");
        moveRows("chats", "hiding", "disableTrending", "DisableTrending", "hideGroupSticker", "hideReactions",
                "disableGreeting", "hideSendAsPeer", "hideShareButton", "hideGiftButton", "hideSearchButton",
                "hideCameraTile", "premiumElements", "PremiumElements");
        moveRows("other", "media", "noiseSuppressAndVoiceEnhance", "NoiseSuppressAndVoiceEnhance",
                "enhancedVideoBitrate", "EnhancedVideoBitrate");
        moveRows("appearance", "hiding", "hideActionBarStatus", "hideStories", "HideStoriesFromHeader",
                "DisableStories", "hideFloatingButton", "hideSearchBar", "hideAllChats", "hideAi", "hideAiEditor",
                "hideAiSummary", "hideAiIv", "hideSettingsSections", "hidePremiumSection", "HidePremiumSection",
                "hideHelpSection", "HideHelpSection");
        TRANSLATOR_ROWS.put("translateButton", "showTranslate");
        TRANSLATOR_ROWS.put("translateChatButton", "TelegramUIAutoTranslate");
        TRANSLATOR_ROWS.put("translationProvider", "translationProvider");
        TRANSLATOR_ROWS.put("translateToLang", "TranslateTo");
        TRANSLATOR_ROWS.put("doNotTranslate", "DoNotTranslate");
        NAGRAM_ROWS.put("HidePremiumSection", "appearance");
        NAGRAM_ROWS.put("HideHelpSection", "appearance");
        NAGRAM_ROWS.put("HideStoriesFromHeader", "appearance");
        NAGRAM_ROWS.put("DisableStories", "appearance");
        NAGRAM_ROWS.put("MainTabsHideTitles", "navigation");
        NAGRAM_ROWS.put("MainTabsHideContacts", "navigation");
        NAGRAM_ROWS.put("MainTabsHideCallsSettings", "navigation");
        NAGRAM_ROWS.put("MainTabsHideProfile", "navigation");
        NAGRAM_ROWS.put("AlwaysShowDownloadIcon", "navigation");
        NAGRAM_ROWS.put("DisableSystemAccount", "privacy");
        NAGRAM_ROWS.put("PerformanceClass", "powersaving");
        NAGRAM_ROWS.put("VideoPlayerDecoder", "chats");
    }

    private static void moveRows(String from, String to, String... rows) {
        for (String row : rows) {
            MOVED_ROWS.put(from + ":" + row, to);
        }
    }

    private static final Set<String> EXTERALESS_SCREENS = new HashSet<>(Arrays.asList(
            "settings", "general", "appearance", "chats", "stickers", "plugins", "pillstack", "other",
            "ayumoments", "navigation", "menus", "media", "hiding", "ai", "ai_hub", "cloud", "glyph",
            "feed", "iconpacks", "weather", "ghost", "vosk", "inline"));

    private static final Set<String> SKIPPED_SEARCH_KEYS = new HashSet<>(Arrays.asList(
            "about", "preview", "activePills", "hiddenPills",
            "iconPacksBase", "iconPacksList", "weatherLocation",
            "cloudStatus", "cloudActions", "cloudOptions"));

    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile(
            "[\"'«“]?%(?:\\d+\\$)?[sd][\"'»”]?");

    public static boolean isDeepLink(String path) {
        if (path == null) {
            return false;
        }
        if (path.startsWith(HOST_NAGRAM + "/")) {
            return true;
        }
        if (!path.startsWith(HOST_EXTERALESS + "/")) {
            return false;
        }
        return EXTERALESS_SCREENS.contains(path.substring(HOST_EXTERALESS.length() + 1));
    }

    public static String linkPathFor(String key) {
        if (key == null) {
            return null;
        }
        switch (key) {
            case "exteraless":
                return HOST_EXTERALESS + "/settings";
            case "exteraless_general":
                return HOST_EXTERALESS + "/general";
            case "exteraless_appearance":
                return HOST_EXTERALESS + "/appearance";
            case "exteraless_chats":
                return HOST_EXTERALESS + "/chats";
            case "exteraless_stickers":
                return HOST_EXTERALESS + "/stickers";
            case "exteraless_menus":
                return HOST_EXTERALESS + "/menus";
            case "exteraless_media":
                return HOST_EXTERALESS + "/media";
            case "exteraless_hiding":
                return HOST_EXTERALESS + "/hiding";
            case "exteraless_other":
                return HOST_EXTERALESS + "/other";
            case "exteraless_ayumoments":
                return HOST_EXTERALESS + "/ayumoments";
            case "exteraless_ai":
                return HOST_EXTERALESS + "/ai";
            case "exteraless_ai_hub":
                return HOST_EXTERALESS + "/ai_hub";
            case "exteraless_cloud":
                return HOST_EXTERALESS + "/cloud";
            case "exteraless_glyph":
                return HOST_EXTERALESS + "/glyph";
            case "exteraless_feed":
                return HOST_EXTERALESS + "/feed";
            case "iconpacks":
                return HOST_EXTERALESS + "/iconpacks";
            case "pillstack":
                return HOST_EXTERALESS + "/pillstack";
            case "pillstackweather":
                return HOST_EXTERALESS + "/weather";
            case "ghost":
            case "ghost_mode":
            case "exteraless_ghost":
                return HOST_EXTERALESS + "/ghost";
            case "vosk":
            case "exteraless_vosk":
                return HOST_EXTERALESS + "/vosk";
            case "exteraless_inline":
            case "exteraless_inline_results":
                return HOST_EXTERALESS + "/inline";
            case "exteraless_navigation":
                return HOST_EXTERALESS + "/navigation";
            default:
                return HOST_NAGRAM + "/" + key;
        }
    }

    public static void processDeepLink(Activity activity, Uri uri, Callback callback, Runnable unknown) {
        if (uri == null) {
            unknown.run();
            return;
        }
        var segments = uri.getPathSegments();
        if (segments.isEmpty() || segments.size() > 2) {
            unknown.run();
            return;
        }
        final boolean exteraless = HOST_EXTERALESS.equals(segments.get(0));
        if (!exteraless && !HOST_NAGRAM.equals(segments.get(0))) {
            unknown.run();
            return;
        }
        if (exteraless && segments.size() < 2) {
            unknown.run();
            return;
        }
        var row = uri.getQueryParameter("r");
        if (TextUtils.isEmpty(row)) {
            row = uri.getQueryParameter("row");
        }
        BaseFragment fragment;
        BaseNekoSettingsActivity neko_fragment = null;
        BaseNekoXSettingsActivity nekox_fragment = null;
        OpenExteraAppNavigationActivity navigation_fragment = null;
        String screen = exteraless ? segments.get(1) : nagramScreen(segments.size() == 1 ? null : segments.get(1), row);
        if (screen == null && segments.size() == 2 && segments.get(1).startsWith("exteraless_")) {
            String base = segments.get(1).substring("exteraless_".length());
            if (row != null && MOVED_ROWS.containsKey(base + ":" + row)) {
                screen = base;
            }
        }
        if (screen != null && row != null) {
            String moved = MOVED_ROWS.get(screen + ":" + row);
            if (moved != null) {
                screen = moved;
            }
        }
        if (screen != null) {
            switch (screen) {
                case "settings":
                    fragment = neko_fragment = new OpenExteraSettingsActivity();
                    break;
                case "general":
                    if (TRANSLATOR_ROWS.containsKey(row)) {
                        fragment = nekox_fragment = new NekoTranslatorSettingsActivity();
                        row = TRANSLATOR_ROWS.get(row);
                    } else {
                        fragment = neko_fragment = new OpenExteraGeneralActivity();
                    }
                    break;
                case "appearance":
                    fragment = neko_fragment = "useSystemEmoji".equals(row)
                            ? new NekoEmojiSettingsActivity() : new OpenExteraAppearanceActivity();
                    break;
                case "chats":
                    fragment = neko_fragment = new OpenExteraChatsActivity();
                    break;
                case "stickers":
                    fragment = neko_fragment = new OpenExteraChatsActivity(OpenExteraChatsActivity.SCREEN_STICKERS);
                    break;
                case "menus":
                    fragment = neko_fragment = new OpenExteraChatsActivity(OpenExteraChatsActivity.SCREEN_MENUS);
                    break;
                case "media":
                    fragment = neko_fragment = new OpenExteraChatsActivity(OpenExteraChatsActivity.SCREEN_MEDIA);
                    break;
                case "hiding":
                    fragment = neko_fragment = new OpenExteraChatsActivity(OpenExteraChatsActivity.SCREEN_HIDING);
                    break;
                case "other":
                    fragment = neko_fragment = new OpenExteraOtherActivity();
                    break;
                case "ayumoments":
                    fragment = neko_fragment = new OpenExteraAyuMomentsActivity();
                    break;
                case "ai":
                    fragment = neko_fragment = new AiSettingsActivity();
                    break;
                case "ai_hub":
                    fragment = neko_fragment = new OpenExteraAiHubActivity();
                    break;
                case "cloud":
                    fragment = neko_fragment = new OpenExteraCloudActivity();
                    break;
                case "glyph":
                    fragment = neko_fragment = new OpenExteraGlyphActivity();
                    break;
                case "feed":
                    fragment = new FeedChannelsActivity();
                    break;
                case "iconpacks":
                    fragment = neko_fragment = new IconPacksActivity();
                    break;
                case "weather":
                    fragment = neko_fragment = new WeatherSettingsActivity();
                    break;
                case "ghost":
                    fragment = neko_fragment = new GhostModeActivity();
                    break;
                case "vosk":
                    fragment = neko_fragment = new VoskSettingsActivity();
                    break;
                case "inline":
                    fragment = neko_fragment = new InlineResultsActivity();
                    break;
                case "pillstack":
                    fragment = neko_fragment = new PillStackSettingsActivity();
                    break;
                case "plugins":
                    fragment = new PluginsActivity();
                    break;
                case "navigation":
                    fragment = navigation_fragment = new OpenExteraAppNavigationActivity();
                    break;
                case "privacy":
                    fragment = new PrivacySettingsActivity();
                    break;
                case "powersaving":
                    fragment = new LiteModeSettingsActivity();
                    break;
                default:
                    unknown.run();
                    return;
            }
        } else if (PasscodeHelper.getSettingsKey().equals(segments.get(1))) {
            fragment = neko_fragment = new NekoPasscodeSettingsActivity();
        } else {
            switch (segments.get(1)) {
                case "about":
                    fragment = neko_fragment = new OpenExteraSettingsActivity();
                    break;
                case "emoji":
                    fragment = neko_fragment = new NekoEmojiSettingsActivity();
                    break;
                case "translator":
                case "translate":
                case "t":
                    fragment = nekox_fragment = new NekoTranslatorSettingsActivity();
                    break;
                case "exteraless":
                    fragment = neko_fragment = new OpenExteraSettingsActivity();
                    break;
                case "exteraless_general":
                    if (TRANSLATOR_ROWS.containsKey(row)) {
                        fragment = nekox_fragment = new NekoTranslatorSettingsActivity();
                        row = TRANSLATOR_ROWS.get(row);
                    } else {
                        fragment = neko_fragment = new OpenExteraGeneralActivity();
                    }
                    break;
                case "exteraless_appearance":
                    fragment = neko_fragment = "useSystemEmoji".equals(row)
                            ? new NekoEmojiSettingsActivity() : new OpenExteraAppearanceActivity();
                    break;
                case "exteraless_chats":
                    fragment = neko_fragment = new OpenExteraChatsActivity();
                    break;
                case "exteraless_stickers":
                    fragment = neko_fragment = new OpenExteraChatsActivity(OpenExteraChatsActivity.SCREEN_STICKERS);
                    break;
                case "exteraless_other":
                    fragment = neko_fragment = new OpenExteraOtherActivity();
                    break;
                case "exteraless_ayumoments":
                    fragment = neko_fragment = new OpenExteraAyuMomentsActivity();
                    break;
                case "exteraless_ai_hub":
                    fragment = neko_fragment = new OpenExteraAiHubActivity();
                    break;
                case "pillstack":
                    fragment = neko_fragment = new PillStackSettingsActivity();
                    break;
                case "pillstackweather":
                    fragment = neko_fragment = new WeatherSettingsActivity();
                    break;
                case "iconpacks":
                    fragment = neko_fragment = new IconPacksActivity();
                    break;
                case "exteraless_ai":
                    fragment = neko_fragment = new AiSettingsActivity();
                    break;
                case "exteraless_cloud":
                    fragment = neko_fragment = new OpenExteraCloudActivity();
                    break;
                case "exteraless_glyph":
                    fragment = neko_fragment = new OpenExteraGlyphActivity();
                    break;
                case "exteraless_vosk":
                    fragment = neko_fragment = new VoskSettingsActivity();
                    break;
                case "exteraless_inline_results":
                    fragment = neko_fragment = new InlineResultsActivity();
                    break;
                case "ghost_mode":
                    fragment = neko_fragment = new GhostModeActivity();
                    break;
                case "send_logs":
                    sendLogs(activity, false);
                    return;
                default:
                    unknown.run();
                    return;
            }
        }
        callback.presentFragment(fragment);
        var value = uri.getQueryParameter("v");
        if (TextUtils.isEmpty(value)) {
            value = uri.getQueryParameter("value");
        }
        if (!TextUtils.isEmpty(row)) {
            var rowFinal = row;
            if (neko_fragment != null) {
                BaseNekoSettingsActivity finalNeko_fragment = neko_fragment;
                AndroidUtilities.runOnUIThread(() -> finalNeko_fragment.scrollToRow(rowFinal, unknown));
            } else if (navigation_fragment != null) {
                OpenExteraAppNavigationActivity finalNavigation_fragment = navigation_fragment;
                AndroidUtilities.runOnUIThread(() -> finalNavigation_fragment.scrollToRow(rowFinal, unknown));
            } else if (nekox_fragment != null) {
                BaseNekoXSettingsActivity finalNekoX_fragment = nekox_fragment;
                if (!TextUtils.isEmpty(value)) {
                    String finalValue = value;
                    AndroidUtilities.runOnUIThread(() -> finalNekoX_fragment.importToRow(rowFinal, finalValue, unknown));
                } else {
                    AndroidUtilities.runOnUIThread(() -> finalNekoX_fragment.scrollToRow(rowFinal, unknown));
                }
            }
        }
    }

    private static String nagramScreen(String segment, String row) {
        if (segment == null) {
            return "settings";
        }
        String fallback;
        switch (segment) {
            case "general":
            case "g":
                fallback = "general";
                break;
            case "chat":
            case "chats":
            case "c":
                fallback = "chats";
                break;
            case "experimental":
            case "e":
                fallback = "other";
                break;
            default:
                return null;
        }
        String moved = row == null ? null : NAGRAM_ROWS.get(row);
        return moved != null ? moved : fallback;
    }

    private static final class SearchScreen {
        final Supplier<BaseNekoSettingsActivity> factory;
        final int fallbackGuid;
        final int fallbackIcon;
        final String fallbackPrefix;

        SearchScreen(Supplier<BaseNekoSettingsActivity> factory) {
            this(factory, 0, 0, null);
        }

        SearchScreen(Supplier<BaseNekoSettingsActivity> factory, int fallbackGuid, int fallbackIcon, String fallbackPrefix) {
            this.factory = factory;
            this.fallbackGuid = fallbackGuid;
            this.fallbackIcon = fallbackIcon;
            this.fallbackPrefix = fallbackPrefix;
        }
    }

    private static boolean isSkippableSearchKey(String key, int rowIndex) {
        if (key == null || key.isEmpty() || key.equals(String.valueOf(rowIndex))) {
            return true;
        }
        if (SKIPPED_SEARCH_KEYS.contains(key)) {
            return true;
        }
        if (key.endsWith("Header") || key.endsWith("Divider") || key.endsWith("Info")
                || key.endsWith("Shadow") || key.endsWith("Preview")) {
            return true;
        }
        return key.endsWith("Section") && !key.startsWith("hide");
    }

    private static String formattedRowTitle(String prefix, String key) {
        if ("OEChats".equals(prefix)) {
            if ("replaceEdited".equals(key)) {
                return LocaleController.formatString(R.string.OEChatsReplaceEditedWithIcon,
                        getString(R.string.EditedMessage));
            }
            if ("hideMoneyButton".equals(key)) {
                return LocaleController.formatString(R.string.OEChatsHideMoneyButton,
                        getString(R.string.WalletAttachMoney));
            }
            if ("hideShareButton".equals(key)) {
                return LocaleController.formatString(R.string.OEChatsHideShareButton,
                        getString(R.string.ShareFile));
            }
            if ("hideAllChats".equals(key)) {
                return LocaleController.formatString(R.string.OEAppearanceHideAllChats,
                        getString(R.string.FilterAllChats));
            }
        }
        return null;
    }

    private static String sanitizeSearchTitle(String title) {
        if (title == null || title.isEmpty()) {
            return null;
        }
        if (title.indexOf('%') < 0) {
            return title;
        }
        String cleaned = PLACEHOLDER_PATTERN.matcher(title).replaceAll("").replaceAll("\\s{2,}", " ").trim();
        return cleaned.isEmpty() ? null : cleaned;
    }

    private static String rowTitle(String prefix, String key) {
        String formatted = formattedRowTitle(prefix, key);
        if (formatted != null && !formatted.isEmpty()) {
            return sanitizeSearchTitle(formatted);
        }
        String title = getString(key);
        if (title != null && !title.isEmpty() && !title.equals(key)) {
            return sanitizeSearchTitle(title);
        }
        if (key.isEmpty()) {
            return null;
        }
        String capitalized = Character.toUpperCase(key.charAt(0)) + key.substring(1);
        if (prefix != null) {
            String alias = SEARCH_TITLE_ALIASES.get(prefix + ":" + key);
            if (alias != null) {
                title = resolved(alias);
                if (title != null) {
                    return sanitizeSearchTitle(title);
                }
            }
            title = resolved(prefix + capitalized);
            if (title != null) {
                return sanitizeSearchTitle(title);
            }
        }
        return sanitizeSearchTitle(resolved(capitalized));
    }

    private static String resolved(String name) {
        if (LocaleController.getStringResId(name) == 0) {
            return null;
        }
        String value = getString(name);
        return value == null || value.isEmpty() ? null : value;
    }

    private static void addNavSearchItem(ArrayList<SettingsSearchResult> items, Callback callback,
                                         int guid, int titleRes, String path1, String path2, String key) {
        items.add(new SettingsSearchResult(guid, getString(titleRes), path1, path2, R.drawable.msg_list, () -> {
            OpenExteraAppNavigationActivity nav = new OpenExteraAppNavigationActivity();
            callback.presentFragment(nav);
            if (key != null) {
                AndroidUtilities.runOnUIThread(() -> nav.scrollToRow(key, null));
            }
        }));
    }

    public interface Callback {
        void presentFragment(BaseFragment fragment);
    }

    public static ArrayList<SettingsSearchResult> onCreateSearchArray(Callback callback) {
        ArrayList<SettingsSearchResult> items = new ArrayList<>();
        ArrayList<Supplier<BaseNekoXSettingsActivity>> nekoxFactories = new ArrayList<>();
        nekoxFactories.add(NekoTranslatorSettingsActivity::new);

        ArrayList<SearchScreen> exteralessScreens = new ArrayList<>();
        exteralessScreens.add(new SearchScreen(OpenExteraSettingsActivity::new));
        exteralessScreens.add(new SearchScreen(OpenExteraGeneralActivity::new));
        exteralessScreens.add(new SearchScreen(OpenExteraAppearanceActivity::new));
        exteralessScreens.add(new SearchScreen(OpenExteraChatsActivity::new));
        exteralessScreens.add(new SearchScreen(() -> new OpenExteraChatsActivity(OpenExteraChatsActivity.SCREEN_STICKERS)));
        exteralessScreens.add(new SearchScreen(() -> new OpenExteraChatsActivity(OpenExteraChatsActivity.SCREEN_MENUS)));
        exteralessScreens.add(new SearchScreen(() -> new OpenExteraChatsActivity(OpenExteraChatsActivity.SCREEN_MEDIA)));
        exteralessScreens.add(new SearchScreen(() -> new OpenExteraChatsActivity(OpenExteraChatsActivity.SCREEN_HIDING)));
        exteralessScreens.add(new SearchScreen(OpenExteraOtherActivity::new));
        exteralessScreens.add(new SearchScreen(OpenExteraAyuMomentsActivity::new));
        exteralessScreens.add(new SearchScreen(OpenExteraAiHubActivity::new));
        exteralessScreens.add(new SearchScreen(OpenExteraCloudActivity::new));
        exteralessScreens.add(new SearchScreen(OpenExteraGlyphActivity::new));
        exteralessScreens.add(new SearchScreen(PillStackSettingsActivity::new));
        exteralessScreens.add(new SearchScreen(WeatherSettingsActivity::new, 34000, R.drawable.msg_location, "OEPillWeather"));
        exteralessScreens.add(new SearchScreen(AiSettingsActivity::new));
        exteralessScreens.add(new SearchScreen(IconPacksActivity::new, 33000, R.drawable.msg_sticker, "IconPacks"));
        exteralessScreens.add(new SearchScreen(InlineResultsActivity::new, 36000, R.drawable.msg_settings, "OEChats"));
        exteralessScreens.add(new SearchScreen(NekoEmojiSettingsActivity::new, 29000, R.drawable.msg_emoji_smiles, "Emoji"));
        exteralessScreens.add(new SearchScreen(VoskSettingsActivity::new, 37000, R.drawable.msg_voice_unmuted, "Vosk"));
        exteralessScreens.add(new SearchScreen(GhostModeActivity::new, 35000, R.drawable.ayu_ghost, null));

        String e_title = getString(R.string.OpenExtera);
        for (SearchScreen screen : exteralessScreens) {
            BaseNekoSettingsActivity probe;
            try {
                probe = screen.factory.get();
                probe.buildRowsForSearch();
            } catch (Exception e) {
                continue;
            }
            int uid = probe.getSearchGuid();
            if (uid == 0) {
                uid = screen.fallbackGuid;
            }
            int drawable = probe.getSearchIcon();
            if (drawable == 0) {
                drawable = screen.fallbackIcon;
            }
            String prefix = probe.getSearchPrefix();
            if (prefix == null) {
                prefix = screen.fallbackPrefix;
            }
            String f_title = probe.getSearchTitle();
            for (Map.Entry<Integer, String> entry : probe.getSearchRows().entrySet()) {
                String key = entry.getValue();
                if (isSkippableSearchKey(key, entry.getKey())) {
                    continue;
                }
                String title = rowTitle(prefix, key);
                if (title == null || title.isEmpty()) {
                    continue;
                }
                Runnable open = () -> {
                    BaseNekoSettingsActivity target = screen.factory.get();
                    callback.presentFragment(target);
                    AndroidUtilities.runOnUIThread(() -> target.scrollToRow(key, null));
                };
                items.add(new SettingsSearchResult(
                        uid + entry.getKey(), title, e_title, f_title, drawable, open));
            }
        }

        String voskTitle = getString(R.string.VoskTitle);
        items.add(new SettingsSearchResult(37900, voskTitle, e_title, voskTitle,
                R.drawable.msg_voice_unmuted, () -> callback.presentFragment(new VoskSettingsActivity())));

        String navTitle = getString(R.string.OEAppNavigation);
        addNavSearchItem(items, callback, 39000, R.string.OEAppNavigation, e_title, navTitle, null);
        addNavSearchItem(items, callback, 39001, R.string.OETabletMode, e_title, navTitle, "tabletMode");
        addNavSearchItem(items, callback, 39002, R.string.OEBackAnimation, e_title, navTitle, "backAnimation");
        addNavSearchItem(items, callback, 39003, R.string.OEBottomNavigationBarMode, e_title, navTitle, "bottomNavigationBar");
        addNavSearchItem(items, callback, 39004, R.string.MainTabsHideTitles, e_title, navTitle, "MainTabsHideTitles");
        addNavSearchItem(items, callback, 39005, R.string.MainTabsHideContacts, e_title, navTitle, "MainTabsHideContacts");
        addNavSearchItem(items, callback, 39006, R.string.MainTabsHideCallsSettings, e_title, navTitle, "MainTabsHideCallsSettings");
        addNavSearchItem(items, callback, 39007, R.string.MainTabsHideProfile, e_title, navTitle, "MainTabsHideProfile");
        addNavSearchItem(items, callback, 39008, R.string.OENavigationDrawer, e_title, navTitle, "navigationDrawer");
        addNavSearchItem(items, callback, 39009, R.string.OENavigationDrawerImmersive, e_title, navTitle, "immersiveDrawerAnimation");
        addNavSearchItem(items, callback, 39010, R.string.AlwaysShowDownloadIcon, e_title, navTitle, "AlwaysShowDownloadIcon");

        String pluginsTitle = getString(R.string.OpenExteraPlugins);
        items.add(new SettingsSearchResult(39100, pluginsTitle, e_title, pluginsTitle,
                R.drawable.msg_plugins, () -> callback.presentFragment(new PluginsActivity())));

        String feedTitle = getString(R.string.FeedSettings);
        int[] feedStrings = {
                R.string.FeedSettings,
                R.string.FeedBottomTab,
                R.string.FeedUnreadCounter,
                R.string.FeedIncludeArchived,
                R.string.FeedAddNewChannels,
                R.string.FeedCategories
        };
        for (int i = 0; i < feedStrings.length; i++) {
            items.add(new SettingsSearchResult(39200 + i, getString(feedStrings[i]), e_title,
                    feedTitle, R.drawable.msg_channel, () -> callback.presentFragment(new FeedChannelsActivity())));
        }

        items.add(new SettingsSearchResult(39300, getString(R.string.AppIcon), e_title,
                getString(R.string.OpenExteraAppearance), R.drawable.msg_theme,
                () -> callback.presentFragment(new AppIconsActivity())));

        String n_title = getString(R.string.Language);
        for (Supplier<BaseNekoXSettingsActivity> factory : nekoxFactories) {
            BaseNekoXSettingsActivity probe;
            try {
                probe = factory.get();
            } catch (Exception e) {
                continue;
            }
            int uid = probe.getBaseGuid();
            int drawable = probe.getDrawable();
            String f_title = probe.getTitle();
            for (Map.Entry<Integer, String> entry : probe.getRowMapReverse().entrySet()) {
                Integer i = entry.getKey();
                String key = entry.getValue();
                if (isSkippableSearchKey(key, i)) {
                    continue;
                }
                int guid = uid + i;
                String title = sanitizeSearchTitle(getString(key));
                if (title == null || title.isEmpty()) {
                    continue;
                }
                Runnable open = () -> {
                    BaseNekoXSettingsActivity target = factory.get();
                    callback.presentFragment(target);
                    AndroidUtilities.runOnUIThread(() -> target.scrollToRow(key, null));
                };
                SettingsSearchResult result = new SettingsSearchResult(
                        guid, title, n_title, f_title, drawable, open
                );
                items.add(result);
            }
        }
        return items;
    }
}
