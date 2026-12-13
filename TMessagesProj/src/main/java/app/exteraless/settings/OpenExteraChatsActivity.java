package app.exteraless.settings;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.LinearLayout;
import android.util.TypedValue;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.CheckBoxCell;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextCheckCell2;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.SeekBarView;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.Stories.recorder.DualCameraView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import app.exteraless.OpenExteraConfig;
import app.exteraless.appearance.AppearanceConfig;
import app.exteraless.chats.ChatsConfig;
import app.exteraless.chats.DoubleTapCell;
import app.exteraless.chats.StickerShapeCell;
import app.exteraless.chats.TextStyleDialog;
import app.exteraless.chats.WideChannelPostsPreviewCell;
import app.exteraless.links.LinkCleaner;
import kotlin.Unit;
import tw.nekomimi.nekogram.NekoConfig;
import tw.nekomimi.nekogram.config.ConfigItem;
import tw.nekomimi.nekogram.helpers.AppRestartHelper;
import tw.nekomimi.nekogram.helpers.PopupHelper;
import tw.nekomimi.nekogram.helpers.TranscribeHelper;
import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;
import tw.nekomimi.nekogram.ui.PopupBuilder;
import tw.nekomimi.nekogram.ui.cells.HeaderCell;
import tw.nekomimi.nekogram.ui.cells.StickerSizePreviewMessagesCell;
import xyz.nextalone.nagram.NaConfig;
import xyz.nextalone.nagram.helper.DoubleTap;

/**
 * Экран «Chats» раздела openExtera — визуальный порт экрана exteraGram
 * (com.exteragram.messenger.preferences.ChatsPreferencesActivity, читаемый исходник 10.10.1).
 *
 * Настройки, которые уже есть в NagramX, переиспользуются из {@link NekoConfig} / {@link NaConfig};
 * то, чего нет — новые ConfigItem в {@link ChatsConfig} (помечены «только UI»).
 * Группы-мультивыбор (Replies, Hide Reactions, Quick Swipe Transition, Message Menu,
 * Extended Settings, Auto-Pause) сделаны разворачивающимися: строка «x/y» + чекбоксы.
 */
public class OpenExteraChatsActivity extends BaseNekoSettingsActivity {

    public static final int SCREEN_CHATS = 0;
    public static final int SCREEN_MENUS = 1;
    public static final int SCREEN_MEDIA = 2;
    public static final int SCREEN_HIDING = 3;
    public static final int SCREEN_STICKERS = 4;

    private final int screen;

    private static final int TYPE_STICKER_SIZE = 100;
    private static final int TYPE_STICKER_SHAPE = 101;
    private static final int TYPE_DOUBLE_TAP = 102;
    private static final int TYPE_SET_REACTION = 103;
    /** Сворачиваемая группа со счётчиком и шевроном. */
    private static final int TYPE_EXPANDABLE_SWITCH = 104;
    /** Круглая галочка внутри группы. */
    private static final int TYPE_ROUND_CHECK = 105;
    private static final int TYPE_WIDE_CHANNEL_PREVIEW = 106;

    /** Размер стикеров по умолчанию: к нему возвращает кнопка сброса в шапке. */
    private static final float STICKER_SIZE_DEFAULT = 14.0f;

    private StickerSizeCell stickerSizeCell;
    private StickerShapeCell stickerShapeCell;
    private DoubleTapCell doubleTapCell;
    private WideChannelPostsPreviewCell wideChannelPostsPreviewCell;
    private ActionBarMenuItem resetItem;

    private boolean repliesExpanded;
    private boolean hideReactionsExpanded;
    private boolean unlimitedExpanded;
    private boolean quickTransitionExpanded;
    private boolean chatMenuExpanded;
    private boolean messageMenuExpanded;
    private boolean mediaViewerMenuExpanded;
    private boolean actionBarButtonsExpanded;
    private boolean extendedSettingsExpanded;
    private boolean pauseExpanded;
    private boolean premiumElementsExpanded;
    private boolean deleteMenuExpanded;
    private boolean askWhenExpanded;
    private boolean stripTrackingExpanded;
    private boolean hideAiExpanded;
    private boolean hideSettingsExpanded;

    // Sticker Size
    private int stickerSizeRow = -1;
    private int stickerTimeRow = -1;
    private int repliesGroupRow = -1;
    private int replyColorsRow = -1;
    private int replyEmojiRow = -1;
    private int replyBackgroundRow = -1;
    private int stickerSizeDividerRow = -1;

    // Sticker Shape
    private int stickerShapeHeaderRow = -1;
    private int stickerShapeRow = -1;
    private int stickerShapeDividerRow = -1;

    // Links
    private int linksHeaderRow = -1;
    private int stickersSectionRow = -1;
    private int menusRow = -1;
    private int mediaRow = -1;
    private int hidingRow = -1;
    private int linksDividerRow = -1;

    // Stickers and Emoji
    private int stickersHeaderRow = -1;
    private int disableTrendingRow = -1;
    private int hideGroupStickerRow = -1;
    private int lockedEmojiAsStickerRow = -1;
    private int unlimitedGroupRow = -1;
    private int unlimitedStickersRow = -1;
    private int unlimitedGifsRow = -1;
    private int hideReactionsGroupRow = -1;
    private int hideReactionsChannelsRow = -1;
    private int hideReactionsGroupsRow = -1;
    private int hideReactionsPrivateRow = -1;
    private int stickersDividerRow = -1;

    // Double Tap
    private int doubleTapHeaderRow = -1;
    private int doubleTapRow = -1;
    private int doubleTapIncomingRow = -1;
    private int doubleTapOutgoingRow = -1;
    private int doubleTapReactionRow = -1;
    private int doubleTapDividerRow = -1;

    // Chats
    private int chatsHeaderRow = -1;
    private int bottomButtonRow = -1;
    private int quickTransitionGroupRow = -1;
    private int quickTransitionChannelsRow = -1;
    private int quickTransitionTopicsRow = -1;
    private int disableGreetingRow = -1;
    private int deleteChatForBothSidesRow = -1;
    private int hideKeyboardOnScrollRow = -1;
    private int disableGlobalSearchRow = -1;
    private int searchHashtagChatRow = -1;
    private int searchHashtagChannelRow = -1;
    private int addCommaRow = -1;
    private int inlineMathSettingsRow = -1;
    private int hideSendAsPeerRow = -1;
    private int tapToSwitchRecordRow = -1;
    private int keepAttachButtonRow = -1;
    private int chatsDividerRow = -1;

    private int inputHeaderRow = -1;
    private int inputDividerRow = -1;
    private int searchHeaderRow = -1;
    private int searchDividerRow = -1;

    // Messages
    private int messagesHeaderRow = -1;
    private int removeMessageTailRow = -1;
    private int unreadCapsuleRow = -1;
    private int replaceEditedRow = -1;
    private int showOnlineStatusRow = -1;
    private int hideShareButtonRow = -1;
    private int hideGiftButtonRow = -1;
    private int hideSearchButtonRow = -1;
    private int hideCallButtonRow = -1;
    private int hideMoneyButtonRow = -1;
    private int showResultsBeforeVotingRow = -1;
    private int dateOfForwardedMsgRow = -1;
    private int showTimeHintRow = -1;
    private int rememberAllRepliesRow = -1;
    private int dontScrollOnSendRow = -1;
    private int chatMenuGroupRow = -1;
    private int chatMenuAdminsRow = -1;
    private int chatMenuRecentActionsRow = -1;
    private int chatMenuStatisticsRow = -1;
    private int chatMenuPermissionsRow = -1;
    private int chatMenuMembersRow = -1;
    private int chatMenuBoostRow = -1;
    private int chatMenuLinkedChatRow = -1;
    private int chatMenuToBeginningRow = -1;
    private int chatMenuGoToMessageRow = -1;
    private int chatMenuHideTitleRow = -1;
    private int chatMenuViewDeletedRow = -1;
    private int chatMenuClearDeletedRow = -1;
    private int chatMenuDeleteOwnRow = -1;
    private int messageMenuGroupRow = -1;
    private int menuCopyPhotoRow = -1;
    private int menuSaveRow = -1;
    private int menuRepeatRow = -1;
    private int menuClearRow = -1;
    private int menuHistoryRow = -1;
    private int menuReportRow = -1;
    private int menuDetailsRow = -1;
    private int menuReactionsRow = -1;
    private int menuReplyInPrivateRow = -1;
    private int menuCopyLinkRow = -1;
    private int menuCopyFrameRow = -1;
    private int menuCopyAsStickerRow = -1;
    private int menuAddToStickersRow = -1;
    private int menuAddToFavoritesRow = -1;
    private int menuNoQuoteForwardRow = -1;
    private int menuSetReminderRow = -1;
    private int menuBookmarkRow = -1;
    private int menuRepeatAsCopyRow = -1;
    private int menuEditAndForwardRow = -1;
    private int menuTranslateRow = -1;
    private int menuTranslateLlmRow = -1;
    private int menuShareRow = -1;
    private int menuHideRow = -1;
    private int menuAdminActionsRow = -1;
    private int menuPermissionsRow = -1;
    private int mediaViewerMenuGroupRow = -1;
    private int mediaMenuForwardRow = -1;
    private int mediaMenuNoQuoteForwardRow = -1;
    private int mediaMenuCopyFrameRow = -1;
    private int mediaMenuCopyPhotoRow = -1;
    private int mediaMenuProfilePhotoRow = -1;
    private int mediaMenuQrRow = -1;
    private int actionBarButtonsGroupRow = -1;
    private int actionBarReplyRow = -1;
    private int actionBarEditRow = -1;
    private int actionBarSelectBetweenRow = -1;
    private int actionBarCopyRow = -1;
    private int actionBarForwardRow = -1;
    private int premiumElementsGroupRow = -1;
    private int premiumEmojiStatusRow = -1;
    private int premiumVideoAvatarsRow = -1;
    private int premiumStarReactionsRow = -1;
    private int premiumStickerEffectsRow = -1;
    private int premiumBoostsRow = -1;
    private int deleteMenuGroupRow = -1;
    private int deleteMenuBanUsersRow = -1;
    private int deleteMenuReportSpamRow = -1;
    private int deleteMenuDeleteAllRow = -1;
    private int deleteMenuCommonGroupsRow = -1;
    private int groupedMessageMenuRow = -1;
    private int textStyleRow = -1;
    private int messagesDividerRow = -1;

    private int buttonsHeaderRow = -1;
    private int buttonsDividerRow = -1;
    private int menusHeaderRow = -1;
    private int menusDividerRow = -1;

    private int linkConfirmationsHeaderRow = -1;
    private int fixLinkPreviewRow = -1;
    private int disableLinkPreviewRow = -1;
    private int openLinkConfirmationRow = -1;
    private int askWhenGroupRow = -1;
    private int confirmAVMessageRow = -1;
    private int askBeforeCallRow = -1;
    private int repeatConfirmRow = -1;
    private int disableClickCommandToSendRow = -1;
    private int stripTrackingGroupRow = -1;
    private int stripTrackingOpenRow = -1;
    private int stripTrackingPasteRow = -1;
    private int trackingFilterRow = -1;
    private int linkConfirmationsDividerRow = -1;

    private int channelPostsHeaderRow = -1;
    private int wideChannelPostsPreviewRow = -1;
    private int wideChannelPostsRow = -1;
    private int wideFeedPostsRow = -1;
    private int channelPostsDividerRow = -1;

    // Camera
    private int cameraHeaderRow = -1;
    private int cameraTypeRow = -1;
    private int extendedSettingsGroupRow = -1;
    private int seamlessSwitchingRow = -1;
    private int extendedFpsRow = -1;
    private int cameraStabilizationRow = -1;
    private int cameraMirrorModeRow = -1;
    private int startWithWideAngleRow = -1;
    private int videoMessagesCameraRow = -1;
    private int rememberLastUsedCameraRow = -1;
    private int zoomSliderRow = -1;
    private int staticZoomRow = -1;
    private int cameraDividerRow = -1;

    // Photos
    private int photoHeaderRow = -1;
    private int alwaysSendHdRow = -1;
    private int hdrPhotosRow = -1;
    private int disableInstantCameraRow = -1;
    private int saveCameraToGalleryRow = -1;
    private int hideCameraTileRow = -1;
    private int photoDividerRow = -1;

    // Videos
    private int videosHeaderRow = -1;
    private int doubleTapSeekDurationRow = -1;
    private int preferOriginalQualityRow = -1;
    private int enhancedVideoBitrateRow = -1;
    private int videoPlayerDecoderRow = -1;
    private int swipeToPipRow = -1;
    private int unmuteWithVolumeButtonsRow = -1;
    private int dontAutoplayWidgetsRow = -1;
    private int showSmallGifRow = -1;
    private int dontAutoPlayNextVoiceRow = -1;
    private int disableProximityEventsRow = -1;
    private int pauseGroupRow = -1;
    private int pauseVideoRow = -1;
    private int pauseVoiceRow = -1;
    private int pauseRoundRow = -1;
    private int videosDividerRow = -1;
    private int playbackHeaderRow = -1;
    private int playbackDividerRow = -1;
    private int voiceHeaderRow = -1;
    private int voiceEnhancementsRow = -1;
    private int voiceDividerRow = -1;

    private int transcribeHeaderRow = -1;
    private int transcribeProviderRow = -1;
    private int cloudflareCredentialsRow = -1;
    private int geminiApiKeyRow = -1;
    private int openAiCredentialsRow = -1;
    private int voskModelsRow = -1;
    private int systemSttServiceRow = -1;
    private List<ResolveInfo> cachedSttServices;
    private int transcribeDividerRow = -1;

    private int hidingChatListHeaderRow = -1;
    private int hideActionBarStatusRow = -1;
    private int hideStoriesRow = -1;
    private int hideFloatingButtonRow = -1;
    private int hideSearchBarRow = -1;
    private int hideAllChatsRow = -1;
    private int hidingChatListDividerRow = -1;
    private int hidingChatsHeaderRow = -1;
    private int hidingChatsDividerRow = -1;
    private int hidingStickersHeaderRow = -1;
    private int hidingStickersDividerRow = -1;
    private int hidingAiHeaderRow = -1;
    private int hideAiGroupRow = -1;
    private int hideAiEditorRow = -1;
    private int hideAiSummaryRow = -1;
    private int hideAiIvRow = -1;
    private int hidingAiDividerRow = -1;
    private int hidingSettingsHeaderRow = -1;
    private int hideSettingsGroupRow = -1;
    private int hideAccountsSectionRow = -1;
    private int hidePremiumSectionRow = -1;
    private int hideHelpSectionRow = -1;
    private int hidingSettingsDividerRow = -1;

    public OpenExteraChatsActivity() {
        this(SCREEN_CHATS);
    }

    public OpenExteraChatsActivity(int screen) {
        super();
        this.screen = screen;
        ChatsConfig.ensureLoaded();
        if (screen == SCREEN_HIDING) {
            AppearanceConfig.ensureLoaded();
        }
    }

    @Override
    public void onFragmentDestroy() {
        DoubleTapCell.SetReactionCell.dismissPopup();
        super.onFragmentDestroy();
    }

    @Override
    protected List<CollapsibleGroup> collapsibleGroups() {
        switch (screen) {
            case SCREEN_STICKERS:
                return Arrays.asList(
                        new CollapsibleGroup(() -> repliesExpanded, expanded -> repliesExpanded = expanded),
                        new CollapsibleGroup(() -> unlimitedExpanded, expanded -> unlimitedExpanded = expanded));
            case SCREEN_MENUS:
                return Arrays.asList(
                        new CollapsibleGroup(() -> chatMenuExpanded, expanded -> chatMenuExpanded = expanded),
                        new CollapsibleGroup(() -> messageMenuExpanded, expanded -> messageMenuExpanded = expanded),
                        new CollapsibleGroup(() -> mediaViewerMenuExpanded, expanded -> mediaViewerMenuExpanded = expanded),
                        new CollapsibleGroup(() -> actionBarButtonsExpanded, expanded -> actionBarButtonsExpanded = expanded),
                        new CollapsibleGroup(() -> deleteMenuExpanded, expanded -> deleteMenuExpanded = expanded));
            case SCREEN_MEDIA:
                return Arrays.asList(
                        new CollapsibleGroup(() -> extendedSettingsExpanded, expanded -> extendedSettingsExpanded = expanded),
                        new CollapsibleGroup(() -> pauseExpanded, expanded -> pauseExpanded = expanded));
            case SCREEN_HIDING:
                return Arrays.asList(
                        new CollapsibleGroup(() -> hideReactionsExpanded, expanded -> hideReactionsExpanded = expanded),
                        new CollapsibleGroup(() -> hideAiExpanded, expanded -> hideAiExpanded = expanded),
                        new CollapsibleGroup(() -> premiumElementsExpanded, expanded -> premiumElementsExpanded = expanded),
                        new CollapsibleGroup(() -> hideSettingsExpanded, expanded -> hideSettingsExpanded = expanded));
            default:
                return Arrays.asList(
                        new CollapsibleGroup(() -> quickTransitionExpanded, expanded -> quickTransitionExpanded = expanded),
                        new CollapsibleGroup(() -> askWhenExpanded, expanded -> askWhenExpanded = expanded),
                        new CollapsibleGroup(() -> stripTrackingExpanded, expanded -> stripTrackingExpanded = expanded));
        }
    }

    @Override
    protected void updateRows() {
        super.updateRows();
        switch (screen) {
            case SCREEN_MENUS:
                updateMenuRows();
                break;
            case SCREEN_MEDIA:
                updateMediaRows();
                break;
            case SCREEN_HIDING:
                updateHidingRows();
                break;
            case SCREEN_STICKERS:
                updateStickerRows();
                break;
            default:
                updateChatRows();
                break;
        }
    }

    private void updateStickerRows() {
        stickerSizeRow = addRow("stickerSize");
        stickerTimeRow = addRow("stickerTime", "hideTimeOnStickers");
        repliesGroupRow = addRow("replies");
        if (repliesExpanded) {
            replyColorsRow = addRow("replyColors");
            replyEmojiRow = addRow("replyEmoji");
            replyBackgroundRow = addRow("replyBackground");
        } else {
            replyColorsRow = replyEmojiRow = replyBackgroundRow = -1;
        }
        stickerSizeDividerRow = addRow();

        stickerShapeHeaderRow = addRow("stickerShapeHeader");
        stickerShapeRow = addRow("stickerShape");
        stickerShapeDividerRow = addRow();

        stickersHeaderRow = addRow("stickersHeader");
        lockedEmojiAsStickerRow = addRow(NaConfig.INSTANCE.getSendLockedCustomEmojiAsSticker().getKey());
        unlimitedGroupRow = addRow("unlimited", "unlimitedRecentStickers");
        if (unlimitedExpanded) {
            unlimitedStickersRow = addRow("unlimitedStickers");
            unlimitedGifsRow = addRow("unlimitedGifs");
        } else {
            unlimitedStickersRow = unlimitedGifsRow = -1;
        }
        stickersDividerRow = addRow();
    }

    private void updateChatRows() {
        linksHeaderRow = addRow("linksHeader");
        stickersSectionRow = addRow("stickersAndEmoji");
        menusRow = addRow("menus");
        mediaRow = addRow("media");
        hidingRow = addRow("OEAppearanceHiding", "hiding");
        linksDividerRow = addRow();

        doubleTapHeaderRow = addRow("doubleTapHeader");
        doubleTapRow = addRow("doubleTapPreview");
        doubleTapIncomingRow = addRow("doubleTapIncoming");
        doubleTapOutgoingRow = addRow("doubleTapOutgoing");
        if (NaConfig.INSTANCE.getDoubleTapAction().Int() == DoubleTap.DOUBLE_TAP_ACTION_SEND_REACTIONS
                || NaConfig.INSTANCE.getDoubleTapActionOut().Int() == DoubleTap.DOUBLE_TAP_ACTION_SEND_REACTIONS) {
            doubleTapReactionRow = addRow("doubleTapReaction");
        } else {
            doubleTapReactionRow = -1;
        }
        doubleTapDividerRow = addRow();

        chatsHeaderRow = addRow("chatsHeader");
        quickTransitionGroupRow = addRow("quickTransition");
        if (quickTransitionExpanded) {
            quickTransitionChannelsRow = addRow("quickTransitionChannels");
            quickTransitionTopicsRow = addRow("quickTransitionTopics");
        } else {
            quickTransitionChannelsRow = quickTransitionTopicsRow = -1;
        }
        deleteChatForBothSidesRow = addRow("deleteChatForBothSides", "DeleteChatForBothSides");
        hideKeyboardOnScrollRow = addRow("hideKeyboardOnScroll");
        chatsDividerRow = addRow();

        inputHeaderRow = addRow("inputHeader");
        addCommaRow = addRow("addCommaAfterMention");
        inlineMathSettingsRow = addRow("OEInlineTitle", "inlineMathResult", "inlineMathSettings");
        tapToSwitchRecordRow = addRow("tapToSwitchRecord", "UseChatAttachEnterMenu");
        keepAttachButtonRow = addRow("keepAttachButton");
        inputDividerRow = addRow();

        searchHeaderRow = addRow("searchHeader");
        disableGlobalSearchRow = addRow("disableGlobalSearch");
        searchHashtagChatRow = addRow("searchHashtagChat", "SearchHashtagDefaultPageChat");
        searchHashtagChannelRow = addRow("searchHashtagChannel", "SearchHashtagDefaultPageChannel");
        searchDividerRow = addRow();

        messagesHeaderRow = addRow("messagesHeader");
        removeMessageTailRow = addRow("removeMessageTail");
        unreadCapsuleRow = addRow("unreadCapsule");
        replaceEditedRow = addRow("replaceEdited");
        showOnlineStatusRow = addRow("showOnlineStatus");
        showResultsBeforeVotingRow = addRow("showResultsBeforeVoting");
        dateOfForwardedMsgRow = addRow("dateOfForwardedMsg", "DateOfForwardedMsg");
        showTimeHintRow = addRow("showTimeHint", "ShowTimeHint");
        rememberAllRepliesRow = addRow("rememberAllBackMessages", "rememberAllBackMessages");
        dontScrollOnSendRow = addRow("dontScrollOnSend", "DontScrollOnSend");
        messagesDividerRow = addRow();

        linkConfirmationsHeaderRow = addRow("linkConfirmationsHeader");
        fixLinkPreviewRow = addRow("fixLinkPreview", "FixLinkPreview");
        disableLinkPreviewRow = addRow("disableLinkPreviewByDefault", "DisableLinkPreviewByDefault");
        openLinkConfirmationRow = addRow("openLinkConfirmation", "SkipOpenLinkConfirm", "ConfirmAllLinks");
        askWhenGroupRow = addRow("askWhen");
        if (askWhenExpanded) {
            confirmAVMessageRow = NekoConfig.useChatAttachMediaMenu.Bool()
                    ? -1 : addRow("askWhenVoiceVideo", "confirmAVMessage", "ConfirmAVMessage");
            askBeforeCallRow = addRow("askWhenCalling", "askBeforeCalling", "AskBeforeCalling");
            repeatConfirmRow = addRow("askWhenRepeating", "repeatConfirm");
            disableClickCommandToSendRow = addRow("askWhenBotCommands", "DisableClickCommandToSend");
        } else {
            confirmAVMessageRow = askBeforeCallRow = repeatConfirmRow = disableClickCommandToSendRow = -1;
        }
        stripTrackingGroupRow = addRow("stripTracking");
        if (stripTrackingExpanded) {
            stripTrackingOpenRow = addRow("stripTrackingOnOpen");
            stripTrackingPasteRow = addRow("stripTrackingOnPaste");
        } else {
            stripTrackingOpenRow = stripTrackingPasteRow = -1;
        }
        trackingFilterRow = addRow("trackingFilter");
        linkConfirmationsDividerRow = addRow();

        channelPostsHeaderRow = addRow("channelPostsHeader");
        wideChannelPostsPreviewRow = addRow("wideChannelPostsPreview");
        wideChannelPostsRow = addRow("wideChannelPosts");
        wideFeedPostsRow = addRow("wideFeedPosts");
        channelPostsDividerRow = addRow();
    }

    private void updateMenuRows() {
        buttonsHeaderRow = addRow("buttonsHeader");
        bottomButtonRow = addRow("bottomButton");
        buttonsDividerRow = addRow();

        menusHeaderRow = addRow("menusHeader");
        chatMenuGroupRow = addRow("chatMenu");
        if (chatMenuExpanded) {
            chatMenuAdminsRow = addRow("ChannelAdministrators", "chatMenuAdmins");
            chatMenuRecentActionsRow = addRow("EventLog", "chatMenuRecentActions");
            chatMenuStatisticsRow = addRow("Statistics", "chatMenuStatistics");
            chatMenuPermissionsRow = addRow("ChannelPermissions", "chatMenuPermissions");
            chatMenuMembersRow = addRow("GroupMembers", "chatMenuMembers");
            chatMenuBoostRow = addRow("BoostingBoostGroupMenu", "chatMenuBoost");
            chatMenuLinkedChatRow = addRow("LinkedGroupChat", "chatMenuLinkedChat");
            chatMenuToBeginningRow = addRow("ToTheBeginning", "chatMenuToBeginning");
            chatMenuGoToMessageRow = addRow("ToTheMessage", "chatMenuGoToMessage");
            chatMenuHideTitleRow = addRow("HideTitle", "chatMenuHideTitle");
            chatMenuViewDeletedRow = addRow("ViewDeleted", "chatMenuViewDeleted");
            chatMenuClearDeletedRow = addRow("ClearDeleted", "chatMenuClearDeleted");
            chatMenuDeleteOwnRow = addRow("DeleteAllFromSelf", "chatMenuDeleteOwn");
        } else {
            chatMenuAdminsRow = chatMenuRecentActionsRow = chatMenuStatisticsRow = -1;
            chatMenuPermissionsRow = chatMenuMembersRow = chatMenuBoostRow = -1;
            chatMenuLinkedChatRow = chatMenuToBeginningRow = chatMenuGoToMessageRow = -1;
            chatMenuHideTitleRow = chatMenuViewDeletedRow = chatMenuClearDeletedRow = -1;
            chatMenuDeleteOwnRow = -1;
        }
        groupedMessageMenuRow = addRow("groupedMessageMenu");
        messageMenuGroupRow = addRow("messageMenu");
        if (messageMenuExpanded) {
            menuReactionsRow = addRow("Reactions", "menuReactions");
            menuReplyInPrivateRow = addRow("ReplyInPrivate", "menuReplyInPrivate");
            menuCopyLinkRow = addRow("CopyLink", "menuCopyLink");
            menuCopyFrameRow = addRow("CopyVideoFrame", "menuCopyFrame");
            menuCopyPhotoRow = addRow("menuCopyPhoto");
            menuCopyAsStickerRow = addRow("CopyPhotoAsSticker", "menuCopyAsSticker");
            menuAddToStickersRow = addRow("AddToStickers", "menuAddToStickers");
            menuAddToFavoritesRow = addRow("AddToFavorites", "menuAddToFavorites");
            menuNoQuoteForwardRow = addRow("NoQuoteForward", "menuNoQuoteForward");
            menuEditAndForwardRow = addRow("EditAndForward", "menuEditAndForward");
            menuSetReminderRow = addRow("SetReminder", "menuSetReminder");
            menuSaveRow = addRow("menuSave");
            menuBookmarkRow = addRow("AddBookmark", "menuBookmark");
            menuRepeatRow = addRow("menuRepeat");
            menuRepeatAsCopyRow = addRow("RepeatAsCopy", "menuRepeatAsCopy");
            menuClearRow = addRow("menuClear");
            menuHistoryRow = addRow("menuHistory");
            menuTranslateRow = addRow("Translate", "menuTranslate");
            menuTranslateLlmRow = addRow("TranslateMessageLLM", "menuTranslateLlm");
            menuShareRow = addRow("ShareMessages", "menuShare");
            menuHideRow = addRow("Hide", "menuHide");
            menuReportRow = addRow("menuReport");
            menuAdminActionsRow = addRow("EditAdminRights", "menuAdminActions");
            menuPermissionsRow = addRow("ChangePermissions", "menuPermissions");
            menuDetailsRow = addRow("menuDetails");
        } else {
            menuReactionsRow = menuReplyInPrivateRow = menuCopyLinkRow = menuCopyFrameRow = -1;
            menuCopyPhotoRow = menuCopyAsStickerRow = menuAddToStickersRow = menuAddToFavoritesRow = -1;
            menuNoQuoteForwardRow = menuSetReminderRow = menuSaveRow = menuBookmarkRow = -1;
            menuEditAndForwardRow = -1;
            menuRepeatRow = menuRepeatAsCopyRow = menuClearRow = menuHistoryRow = -1;
            menuTranslateRow = menuTranslateLlmRow = menuShareRow = menuHideRow = -1;
            menuReportRow = menuAdminActionsRow = menuPermissionsRow = menuDetailsRow = -1;
        }
        textStyleRow = addRow("textStyle", "TextStyle");
        mediaViewerMenuGroupRow = addRow("mediaViewerMenu");
        if (mediaViewerMenuExpanded) {
            mediaMenuForwardRow = addRow("Forward", "mediaMenuForward");
            mediaMenuNoQuoteForwardRow = addRow("mediaMenuNoQuoteForward");
            mediaMenuCopyFrameRow = addRow("mediaMenuCopyFrame");
            mediaMenuCopyPhotoRow = addRow("CopyPhoto", "mediaMenuCopyPhoto");
            mediaMenuProfilePhotoRow = addRow("SetProfilePhoto", "mediaMenuProfilePhoto");
            mediaMenuQrRow = addRow("ScanQRCode", "mediaMenuQr");
        } else {
            mediaMenuForwardRow = mediaMenuNoQuoteForwardRow = mediaMenuCopyFrameRow = -1;
            mediaMenuCopyPhotoRow = mediaMenuProfilePhotoRow = mediaMenuQrRow = -1;
        }
        actionBarButtonsGroupRow = addRow("actionBarButtons");
        if (actionBarButtonsExpanded) {
            actionBarReplyRow = addRow("Reply", "actionBarReply");
            actionBarEditRow = addRow("Edit", "actionBarEdit");
            actionBarSelectBetweenRow = addRow("SelectBetween", "actionBarSelectBetween");
            actionBarCopyRow = addRow("Copy", "actionBarCopy");
            actionBarForwardRow = addRow("actionBarForward");
        } else {
            actionBarReplyRow = actionBarEditRow = actionBarSelectBetweenRow = -1;
            actionBarCopyRow = actionBarForwardRow = -1;
        }
        deleteMenuGroupRow = addRow("defaultDeleteMenu", "DefaultDeleteMenu");
        if (deleteMenuExpanded) {
            deleteMenuBanUsersRow = addRow("DeleteBanUsers", "deleteMenuBanUsers");
            deleteMenuReportSpamRow = addRow("DeleteReportSpam", "deleteMenuReportSpam");
            deleteMenuDeleteAllRow = addRow("DeleteAll", "deleteMenuDeleteAll");
            deleteMenuCommonGroupsRow = addRow("DoActionsInCommonGroups", "deleteMenuCommonGroups");
        } else {
            deleteMenuBanUsersRow = deleteMenuReportSpamRow = deleteMenuDeleteAllRow = deleteMenuCommonGroupsRow = -1;
        }
        menusDividerRow = addRow();
    }

    private void updateMediaRows() {
        cameraHeaderRow = addRow("cameraHeader");
        cameraTypeRow = addRow("cameraType");
        seamlessSwitchingRow = extendedFpsRow = cameraStabilizationRow = -1;
        cameraMirrorModeRow = startWithWideAngleRow = -1;
        // При системной камере вся группа скрыта: расширенные настройки
        // относятся только к Camera2 и CameraX.
        if (cameraTypeIndex() != CAMERA_TYPE_SYSTEM) {
            extendedSettingsGroupRow = addRow("extendedSettings");
            if (extendedSettingsExpanded) {
                // Бесшовное переключение есть не на всяком железе.
                if (cameraTypeIndex() != CAMERA_TYPE_TELEGRAM && isSeamlessSwitchingAvailable()) {
                    seamlessSwitchingRow = addRow("seamlessSwitching");
                }
                extendedFpsRow = addRow("extendedFps");
                cameraStabilizationRow = addRow("cameraStabilization");
                // Зеркало и широкий угол умеет только CameraX.
                if (cameraTypeIndex() == CAMERA_TYPE_CAMERA_X) {
                    cameraMirrorModeRow = addRow("cameraMirrorMode");
                    startWithWideAngleRow = addRow("startWithWideAngle");
                }
            }
            if (!isSeamlessSwitchingAvailable() && isSeamlessSwitchingEnabled()) {
                // На устройстве без второй камеры флаг гасится принудительно.
                setSeamlessSwitching(false);
            }
        } else {
            extendedSettingsGroupRow = -1;
        }
        videoMessagesCameraRow = addRow("videoMessagesCamera");
        // Запоминать нечего, пока камера спрашивается каждый раз.
        if (NaConfig.INSTANCE.getCameraInVideoMessages().Int() != VIDEO_CAMERA_ASK) {
            rememberLastUsedCameraRow = addRow("rememberLastUsedCamera");
        } else {
            rememberLastUsedCameraRow = -1;
        }
        zoomSliderRow = addRow("zoomSlider");
        staticZoomRow = addRow("staticZoom");
        cameraDividerRow = addRow();

        photoHeaderRow = addRow("photoHeader");
        alwaysSendHdRow = addRow("alwaysSendInHD");
        hdrPhotosRow = addRow("hdrPhotos");
        disableInstantCameraRow = addRow("disableInstantCamera", "DisableInstantCamera");
        saveCameraToGalleryRow = addRow("saveCameraToGallery", "SaveCameraToGallery");
        photoDividerRow = addRow();

        videosHeaderRow = addRow("videosHeader");
        preferOriginalQualityRow = addRow("preferOriginalQuality");
        enhancedVideoBitrateRow = addRow("enhancedVideoBitrate", "EnhancedVideoBitrate");
        videoPlayerDecoderRow = addRow("videoPlayerDecoder", "VideoPlayerDecoder");
        showSmallGifRow = addRow("showSmallGIF", "ShowSmallGIF");
        videosDividerRow = addRow();

        playbackHeaderRow = addRow("playbackHeader");
        doubleTapSeekDurationRow = addRow("doubleTapSeekDuration");
        swipeToPipRow = addRow("swipeToPip");
        unmuteWithVolumeButtonsRow = addRow("unmuteWithVolumeButtons");
        dontAutoplayWidgetsRow = addRow("dontAutoplayWidgets");
        pauseGroupRow = addRow("pauseOnMinimize");
        if (pauseExpanded) {
            pauseVideoRow = addRow("pauseVideo");
            pauseVoiceRow = addRow("pauseVoice");
            pauseRoundRow = addRow("pauseRound");
        } else {
            pauseVideoRow = pauseVoiceRow = pauseRoundRow = -1;
        }
        playbackDividerRow = addRow();

        voiceHeaderRow = addRow("voiceHeader");
        voiceEnhancementsRow = addRow("noiseSuppressAndVoiceEnhance", "NoiseSuppressAndVoiceEnhance");
        dontAutoPlayNextVoiceRow = addRow("dontAutoPlayNextVoice", "DontAutoPlayNextVoice");
        disableProximityEventsRow = addRow("disableProximityEvents", "DisableProximityEvents");
        voiceDividerRow = addRow();

        transcribeHeaderRow = addRow("transcribeHeader");
        transcribeProviderRow = addRow("transcribeProvider", "TranscribeProviderShort");
        int transcribeProvider = NaConfig.INSTANCE.getTranscribeProvider().Int();
        cloudflareCredentialsRow = transcribeProvider == TranscribeHelper.TRANSCRIBE_WORKERSAI
                ? addRow("cloudflareCredentials", "CloudflareCredentials") : -1;
        geminiApiKeyRow = transcribeProvider == TranscribeHelper.TRANSCRIBE_GEMINI
                ? addRow("llmProviderGeminiKey", "LlmProviderGeminiKey") : -1;
        openAiCredentialsRow = transcribeProvider == TranscribeHelper.TRANSCRIBE_OPENAI
                ? addRow("transcribeProviderOpenAI", "TranscribeProviderOpenAI") : -1;
        voskModelsRow = transcribeProvider == TranscribeHelper.TRANSCRIBE_VOSK
                ? addRow("voskModels", "VoskModelsShort") : -1;
        systemSttServiceRow = transcribeProvider == TranscribeHelper.TRANSCRIBE_SYSTEM
                ? addRow("systemSttService", "SystemSttService") : -1;
        transcribeDividerRow = addRow();
    }

    private void updateHidingRows() {
        hidingChatListHeaderRow = addRow("hidingChatListHeader");
        hideActionBarStatusRow = getUserConfig().isPremium() ? addRow("hideActionBarStatus") : -1;
        hideStoriesRow = addRow("hideStories", "HideStoriesFromHeader", "DisableStories");
        hideFloatingButtonRow = addRow("hideFloatingButton");
        hideSearchBarRow = addRow("hideSearchBar");
        hideAllChatsRow = addRow("hideAllChats");
        hidingChatListDividerRow = addRow();

        hidingChatsHeaderRow = addRow("hidingChatsHeader");
        hideSendAsPeerRow = addRow("hideSendAsPeer");
        hideShareButtonRow = addRow("hideShareButton");
        hideGiftButtonRow = addRow("hideGiftButton");
        hideSearchButtonRow = addRow("hideSearchButton");
        hideCallButtonRow = addRow("hideCallButton");
        hideMoneyButtonRow = addRow("hideMoneyButton");
        hideReactionsGroupRow = addRow("hideReactions");
        if (hideReactionsExpanded) {
            hideReactionsChannelsRow = addRow("hideReactionsChannels");
            hideReactionsGroupsRow = addRow("hideReactionsGroups");
            hideReactionsPrivateRow = addRow("hideReactionsPrivate");
        } else {
            hideReactionsChannelsRow = hideReactionsGroupsRow = hideReactionsPrivateRow = -1;
        }
        hideCameraTileRow = addRow("hideCameraTile");
        hidingChatsDividerRow = addRow();

        hidingStickersHeaderRow = addRow("hidingStickersHeader");
        disableTrendingRow = addRow("disableTrending", "DisableTrending");
        hideGroupStickerRow = addRow("hideGroupSticker");
        disableGreetingRow = addRow("disableGreeting");
        hidingStickersDividerRow = addRow();

        hidingAiHeaderRow = addRow("hidingAiHeader");
        hideAiGroupRow = addRow("hideAi");
        if (hideAiExpanded) {
            hideAiEditorRow = addRow("hideAiEditor");
            hideAiSummaryRow = addRow("hideAiSummary");
            hideAiIvRow = addRow("hideAiIv");
        } else {
            hideAiEditorRow = hideAiSummaryRow = hideAiIvRow = -1;
        }
        premiumElementsGroupRow = addRow("premiumElements", "PremiumElements");
        if (premiumElementsExpanded) {
            premiumEmojiStatusRow = addRow("PremiumItemEmojiStatus", "premiumEmojiStatus");
            premiumVideoAvatarsRow = addRow("PremiumItemVideoAvatar", "premiumVideoAvatars");
            premiumStarReactionsRow = addRow("PremiumItemStarInReactions", "premiumStarReactions");
            premiumStickerEffectsRow = addRow("PremiumItemStickerEffects", "premiumStickerEffects");
            premiumBoostsRow = addRow("PremiumItemBoosts", "premiumBoosts");
        } else {
            premiumEmojiStatusRow = premiumVideoAvatarsRow = premiumStarReactionsRow = premiumStickerEffectsRow = premiumBoostsRow = -1;
        }
        hidingAiDividerRow = addRow();

        hidingSettingsHeaderRow = addRow("hidingSettingsHeader");
        hideSettingsGroupRow = addRow("hideSettingsSections");
        if (hideSettingsExpanded) {
            hideAccountsSectionRow = addRow("SettingsAccounts", "hideAccountsSection", "HideAccountsSection");
            hidePremiumSectionRow = addRow("HidePremiumSection", "hidePremiumSection");
            hideHelpSectionRow = addRow("HideHelpSection", "hideHelpSection");
        } else {
            hideAccountsSectionRow = hidePremiumSectionRow = hideHelpSectionRow = -1;
        }
        hidingSettingsDividerRow = addRow();
    }

    @Override
    protected String getActionBarTitle() {
        switch (screen) {
            case SCREEN_MENUS:
                return getString(R.string.OEChatsMenus);
            case SCREEN_MEDIA:
                return getString(R.string.OEChatsMedia);
            case SCREEN_HIDING:
                return getString(R.string.OEAppearanceHiding);
            case SCREEN_STICKERS:
                return getString(R.string.OEChatsStickersAndEmoji);
            default:
                return getString(R.string.OpenExteraChats);
        }
    }

    @Override
    public int getSearchGuid() {
        switch (screen) {
            case SCREEN_MENUS:
                return 29100;
            case SCREEN_MEDIA:
                return 29200;
            case SCREEN_HIDING:
                return 29300;
            case SCREEN_STICKERS:
                return 29400;
            default:
                return 22000;
        }
    }

    @Override
    public int getSearchIcon() {
        switch (screen) {
            case SCREEN_MENUS:
                return R.drawable.msg_list;
            case SCREEN_MEDIA:
                return R.drawable.msg_photos;
            case SCREEN_HIDING:
                return R.drawable.msg_archive_hide;
            case SCREEN_STICKERS:
                return R.drawable.msg_sticker;
            default:
                return R.drawable.msg_discussion;
        }
    }

    @Override
    public String getSearchPrefix() {
        return "OEChats";
    }

    @Override
    protected String getKey() {
        switch (screen) {
            case SCREEN_MENUS:
                return "exteraless_menus";
            case SCREEN_MEDIA:
                return "exteraless_media";
            case SCREEN_HIDING:
                return "exteraless_hiding";
            case SCREEN_STICKERS:
                return "exteraless_stickers";
            default:
                return "exteraless_chats";
        }
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new ListAdapter(context);
    }

    private void reloadList() {
        updateRows();
        if (listAdapter != null) {
            listAdapter.notifyDataSetChanged();
        }
    }

    /** Пересобрать открытые чаты: часть настроек видна прямо в них. */
    private void rebuildChats() {
        if (parentLayout != null) {
            parentLayout.rebuildFragments(0);
        }
    }

    @Override
    public View createView(Context context) {
        View view = super.createView(context);
        // Кнопка сброса размера стикеров в шапке: появляется, как только
        // размер отличается от стандартного.
        if (actionBar != null && screen == SCREEN_STICKERS) {
            resetItem = actionBar.createMenu().addItem(0, R.drawable.msg_reset);
            resetItem.setContentDescription(getString(R.string.Reset));
            // Только через updateViewVisibilityAnimated: она проставляет и видимость,
            // и тег. Прямой setVisibility оставлял тег от addItem (id = 0, то есть
            // не null), а показ в updateViewVisibilityAnimated идёт по ветке
            // tag == null — кнопка навсегда оставалась скрытой.
            AndroidUtilities.updateViewVisibilityAnimated(resetItem,
                    NekoConfig.stickerSize.Float() != STICKER_SIZE_DEFAULT, 0.5f, false);
            resetItem.setOnClickListener(v -> resetStickerSize());
        }
        return view;
    }

    /** Плавный возврат слайдера к стандартному размеру за 200 мс. */
    private void resetStickerSize() {
        if (resetItem != null) {
            AndroidUtilities.updateViewVisibilityAnimated(resetItem, false, 0.5f, true);
        }
        ValueAnimator animator = ValueAnimator.ofFloat(NekoConfig.stickerSize.Float(), STICKER_SIZE_DEFAULT);
        animator.setDuration(200);
        animator.addUpdateListener(animation -> {
            float value = (float) animation.getAnimatedValue();
            NekoConfig.stickerSize.setConfigFloat(value);
            if (stickerSizeCell != null) {
                stickerSizeCell.setStickerSize(value);
            }
        });
        animator.start();
    }

    /** Кнопка возвращается при первом же движении слайдера. */
    private void showResetItem() {
        if (resetItem != null && resetItem.getVisibility() != View.VISIBLE) {
            AndroidUtilities.updateViewVisibilityAnimated(resetItem, true, 0.5f, true);
        }
    }

    // ---- Сворачиваемые группы: счётчики и мастер-переключатели ----

    private static final int REPLIES_TOTAL = 3;
    private static final int HIDE_REACTIONS_TOTAL = 3;
    private static final int UNLIMITED_TOTAL = 2;
    private static final int QUICK_TRANSITIONS_TOTAL = 2;
    private static final int CHAT_MENU_TOTAL = 13;
    private static final int MESSAGE_MENU_TOTAL = 25;
    private static final int MEDIA_VIEWER_MENU_TOTAL = 6;
    private static final int ACTION_BAR_BUTTONS_TOTAL = 5;
    private static final int PAUSE_TOTAL = 3;

    private static int repliesSelectedCount() {
        return count(ChatsConfig.replyColors.Bool(), ChatsConfig.replyEmoji.Bool(), ChatsConfig.replyBackground.Bool());
    }

    private static int hideReactionsSelectedCount() {
        return count(ChatsConfig.hideReactionsInChannels.Bool(), ChatsConfig.hideReactionsInGroups.Bool(),
                ChatsConfig.hideReactionsInPrivate.Bool());
    }

    private static int unlimitedSelectedCount() {
        return count(isUnlimitedRecentStickers(), NaConfig.INSTANCE.getUnlimitedSavedGifs().Bool());
    }

    private static int quickTransitionsSelectedCount() {
        return count(quickTransitionForChannels(), quickTransitionForTopics());
    }

    private static int chatMenuSelectedCount() {
        return count(NaConfig.INSTANCE.getShortcutsAdministrators().Bool(),
                NaConfig.INSTANCE.getShortcutsRecentActions().Bool(),
                NaConfig.INSTANCE.getShortcutsStatistics().Bool(),
                NaConfig.INSTANCE.getShortcutsPermissions().Bool(),
                NaConfig.INSTANCE.getShortcutsMembers().Bool(),
                NaConfig.INSTANCE.getChatMenuItemBoostGroup().Bool(),
                NaConfig.INSTANCE.getChatMenuItemLinkedChat().Bool(),
                NaConfig.INSTANCE.getChatMenuItemToBeginning().Bool(),
                NaConfig.INSTANCE.getChatMenuItemGoToMessage().Bool(),
                NaConfig.INSTANCE.getChatMenuItemHideTitle().Bool(),
                NaConfig.INSTANCE.getChatMenuItemViewDeleted().Bool(),
                NaConfig.INSTANCE.getChatMenuItemClearDeleted().Bool(),
                NaConfig.INSTANCE.getChatMenuItemDeleteOwnMessages().Bool());
    }

    private static int messageMenuSelectedCount() {
        return count(NaConfig.INSTANCE.getShowReactions().Bool(), NaConfig.INSTANCE.getShowReplyInPrivate().Bool(),
                NaConfig.INSTANCE.getShowCopyLink().Bool(), NaConfig.INSTANCE.getShowCopyFrame().Bool(),
                NaConfig.INSTANCE.getShowCopyPhoto().Bool(), NaConfig.INSTANCE.getShowCopyAsSticker().Bool(),
                NaConfig.INSTANCE.getShowAddToStickers().Bool(), NaConfig.INSTANCE.getShowAddToFavorites().Bool(),
                NaConfig.INSTANCE.getShowNoQuoteForward().Bool(), NaConfig.INSTANCE.getShowEditAndForward().Bool(),
                NaConfig.INSTANCE.getShowSetReminder().Bool(),
                NekoConfig.showAddToSavedMessages.Bool(), NaConfig.INSTANCE.getShowAddToBookmark().Bool(),
                NekoConfig.showRepeat.Bool(), NaConfig.INSTANCE.getShowRepeatAsCopy().Bool(),
                NekoConfig.showDeleteDownloadedFile.Bool(), NekoConfig.showViewHistory.Bool(),
                NekoConfig.showTranslate.Bool(), NaConfig.INSTANCE.getShowTranslateMessageLLM().Bool(),
                NekoConfig.showShareMessages.Bool(), NekoConfig.showMessageHide.Bool(),
                NekoConfig.showReport.Bool(), NekoConfig.showAdminActions.Bool(),
                NekoConfig.showChangePermissions.Bool(), NekoConfig.showMessageDetails.Bool());
    }

    private static int mediaViewerMenuSelectedCount() {
        return count(NaConfig.INSTANCE.getMediaViewerMenuItemForward().Bool(),
                NaConfig.INSTANCE.getMediaViewerMenuItemNoQuoteForward().Bool(),
                NaConfig.INSTANCE.getMediaViewerMenuItemCopyFrame().Bool(),
                NaConfig.INSTANCE.getMediaViewerMenuItemCopyPhoto().Bool(),
                NaConfig.INSTANCE.getMediaViewerMenuItemSetProfilePhoto().Bool(),
                NaConfig.INSTANCE.getMediaViewerMenuItemScanQRCode().Bool());
    }

    private static int actionBarButtonsSelectedCount() {
        return count(NaConfig.INSTANCE.getActionBarButtonReply().Bool(),
                NaConfig.INSTANCE.getActionBarButtonEdit().Bool(),
                NaConfig.INSTANCE.getActionBarButtonSelectBetween().Bool(),
                NaConfig.INSTANCE.getActionBarButtonCopy().Bool(),
                NaConfig.INSTANCE.getActionBarButtonForward().Bool());
    }

    private static int pauseSelectedCount() {
        return count(NekoConfig.autoPauseVideo.Bool(), ChatsConfig.pauseOnMinimizeVoice.Bool(),
                ChatsConfig.pauseOnMinimizeRound.Bool());
    }

    /**
     * Знаменатель «N/M» считается по реально показанным строкам. Зеркалирование и
     * широкоугольная камера считаются только при CameraX: обе настройки применяет
     * CameraXSession, другим движкам их передать некуда.
     */
    private static int cameraSettingsTotal() {
        if (ChatsConfig.cameraType() == CAMERA_TYPE_TELEGRAM) {
            return 2;
        }
        int total = isSeamlessSwitchingAvailable() ? 3 : 2;
        if (ChatsConfig.cameraType() == CAMERA_TYPE_CAMERA_X) {
            total += 2;  // зеркало и широкий угол
        }
        return total;
    }

    private static int cameraSettingsSelected() {
        int selected = count(ChatsConfig.extendedFramesPerSecond.Bool(), ChatsConfig.cameraStabilization.Bool());
        if (ChatsConfig.cameraType() == CAMERA_TYPE_TELEGRAM) {
            return selected;
        }
        if (isSeamlessSwitchingAvailable() && isSeamlessSwitchingEnabled()) {
            selected++;
        }
        if (ChatsConfig.cameraType() == CAMERA_TYPE_CAMERA_X) {
            selected += count(ChatsConfig.cameraMirrorMode.Bool(), ChatsConfig.startWithWideAngleCamera.Bool());
        }
        return selected;
    }

    private void toggleAllReplies() {
        boolean enable = repliesSelectedCount() == 0;
        ChatsConfig.replyColors.setConfigBool(enable);
        ChatsConfig.replyEmoji.setConfigBool(enable);
        ChatsConfig.replyBackground.setConfigBool(enable);
        if (stickerSizeCell != null) {
            stickerSizeCell.invalidate();
        }
        rebuildChats();
        reloadList();
    }

    private void toggleAllHideReactions() {
        boolean enable = hideReactionsSelectedCount() == 0;
        ChatsConfig.hideReactionsInChannels.setConfigBool(enable);
        ChatsConfig.hideReactionsInGroups.setConfigBool(enable);
        ChatsConfig.hideReactionsInPrivate.setConfigBool(enable);
        rebuildChats();
        reloadList();
    }

    private void toggleAllUnlimited() {
        boolean enable = unlimitedSelectedCount() == 0;
        setUnlimitedRecentStickers(enable);
        NaConfig.INSTANCE.getUnlimitedSavedGifs().setConfigBool(enable);
        reloadList();
    }

    private void toggleAllQuickTransitions() {
        boolean enable = quickTransitionsSelectedCount() == 0;
        NekoConfig.disableSwipeToNext.setConfigBool(!enable);
        NekoConfig.disableSwipeToNextTopic.setConfigBool(!enable);
        reloadList();
    }

    private void toggleAllChatMenu() {
        boolean enable = chatMenuSelectedCount() == 0;
        NaConfig.INSTANCE.getShortcutsAdministrators().setConfigBool(enable);
        NaConfig.INSTANCE.getShortcutsRecentActions().setConfigBool(enable);
        NaConfig.INSTANCE.getShortcutsStatistics().setConfigBool(enable);
        NaConfig.INSTANCE.getShortcutsPermissions().setConfigBool(enable);
        NaConfig.INSTANCE.getShortcutsMembers().setConfigBool(enable);
        NaConfig.INSTANCE.getChatMenuItemBoostGroup().setConfigBool(enable);
        NaConfig.INSTANCE.getChatMenuItemLinkedChat().setConfigBool(enable);
        NaConfig.INSTANCE.getChatMenuItemToBeginning().setConfigBool(enable);
        NaConfig.INSTANCE.getChatMenuItemGoToMessage().setConfigBool(enable);
        NaConfig.INSTANCE.getChatMenuItemHideTitle().setConfigBool(enable);
        NaConfig.INSTANCE.getChatMenuItemViewDeleted().setConfigBool(enable);
        NaConfig.INSTANCE.getChatMenuItemClearDeleted().setConfigBool(enable);
        NaConfig.INSTANCE.getChatMenuItemDeleteOwnMessages().setConfigBool(enable);
        rebuildChats();
        reloadList();
    }

    private void toggleAllMessageMenu() {
        boolean enable = messageMenuSelectedCount() == 0;
        NaConfig.INSTANCE.getShowReactions().setConfigBool(enable);
        NaConfig.INSTANCE.getShowReplyInPrivate().setConfigBool(enable);
        NaConfig.INSTANCE.getShowCopyLink().setConfigBool(enable);
        NaConfig.INSTANCE.getShowCopyFrame().setConfigBool(enable);
        NaConfig.INSTANCE.getShowCopyPhoto().setConfigBool(enable);
        NaConfig.INSTANCE.getShowCopyAsSticker().setConfigBool(enable);
        NaConfig.INSTANCE.getShowAddToStickers().setConfigBool(enable);
        NaConfig.INSTANCE.getShowAddToFavorites().setConfigBool(enable);
        NaConfig.INSTANCE.getShowNoQuoteForward().setConfigBool(enable);
        NaConfig.INSTANCE.getShowEditAndForward().setConfigBool(enable);
        NaConfig.INSTANCE.getShowSetReminder().setConfigBool(enable);
        NekoConfig.showAddToSavedMessages.setConfigBool(enable);
        NaConfig.INSTANCE.getShowAddToBookmark().setConfigBool(enable);
        NekoConfig.showRepeat.setConfigBool(enable);
        NaConfig.INSTANCE.getShowRepeatAsCopy().setConfigBool(enable);
        NekoConfig.showDeleteDownloadedFile.setConfigBool(enable);
        NekoConfig.showViewHistory.setConfigBool(enable);
        NekoConfig.showTranslate.setConfigBool(enable);
        NaConfig.INSTANCE.getShowTranslateMessageLLM().setConfigBool(enable);
        NekoConfig.showShareMessages.setConfigBool(enable);
        NekoConfig.showMessageHide.setConfigBool(enable);
        NekoConfig.showReport.setConfigBool(enable);
        NekoConfig.showAdminActions.setConfigBool(enable);
        NekoConfig.showChangePermissions.setConfigBool(enable);
        NekoConfig.showMessageDetails.setConfigBool(enable);
        rebuildChats();
        reloadList();
    }

    private void toggleAllMediaViewerMenu() {
        boolean enable = mediaViewerMenuSelectedCount() == 0;
        NaConfig.INSTANCE.getMediaViewerMenuItemForward().setConfigBool(enable);
        NaConfig.INSTANCE.getMediaViewerMenuItemNoQuoteForward().setConfigBool(enable);
        NaConfig.INSTANCE.getMediaViewerMenuItemCopyFrame().setConfigBool(enable);
        NaConfig.INSTANCE.getMediaViewerMenuItemCopyPhoto().setConfigBool(enable);
        NaConfig.INSTANCE.getMediaViewerMenuItemSetProfilePhoto().setConfigBool(enable);
        NaConfig.INSTANCE.getMediaViewerMenuItemScanQRCode().setConfigBool(enable);
        reloadList();
    }

    private void toggleAllActionBarButtons() {
        boolean enable = actionBarButtonsSelectedCount() == 0;
        NaConfig.INSTANCE.getActionBarButtonReply().setConfigBool(enable);
        NaConfig.INSTANCE.getActionBarButtonEdit().setConfigBool(enable);
        NaConfig.INSTANCE.getActionBarButtonSelectBetween().setConfigBool(enable);
        NaConfig.INSTANCE.getActionBarButtonCopy().setConfigBool(enable);
        NaConfig.INSTANCE.getActionBarButtonForward().setConfigBool(enable);
        rebuildChats();
        reloadList();
    }

    private void toggleAllCameraSettings() {
        boolean enable = cameraSettingsSelected() == 0;
        if (ChatsConfig.cameraType() != CAMERA_TYPE_TELEGRAM) {
            // При недоступном железе флаг всегда гасится.
            setSeamlessSwitching(enable && isSeamlessSwitchingAvailable());
        }
        ChatsConfig.extendedFramesPerSecond.setConfigBool(enable);
        ChatsConfig.cameraStabilization.setConfigBool(enable);
        if (ChatsConfig.cameraType() == CAMERA_TYPE_CAMERA_X) {
            ChatsConfig.cameraMirrorMode.setConfigBool(enable);
            ChatsConfig.startWithWideAngleCamera.setConfigBool(enable);
        }
        reloadList();
    }

    private void toggleAllPause() {
        boolean enable = pauseSelectedCount() == 0;
        NekoConfig.autoPauseVideo.setConfigBool(enable);
        ChatsConfig.pauseOnMinimizeVoice.setConfigBool(enable);
        ChatsConfig.pauseOnMinimizeRound.setConfigBool(enable);
        reloadList();
    }

    private static ConfigItem[] premiumElementItems() {
        return new ConfigItem[]{
                NaConfig.INSTANCE.getPremiumItemEmojiStatus(),
                NaConfig.INSTANCE.getPremiumItemVideoAvatar(),
                NaConfig.INSTANCE.getPremiumItemStarInReactions(),
                NaConfig.INSTANCE.getPremiumItemStickerEffects(),
                NaConfig.INSTANCE.getPremiumItemBoosts()
        };
    }

    private static ConfigItem[] deleteMenuItems() {
        return new ConfigItem[]{
                NaConfig.INSTANCE.getDefaultDeleteMenuBanUsers(),
                NaConfig.INSTANCE.getDefaultDeleteMenReportSpam(),
                NaConfig.INSTANCE.getDefaultDeleteMenuDeleteAll(),
                NaConfig.INSTANCE.getDefaultDeleteMenuDoActionsInCommonGroups()
        };
    }

    private static int selectedCount(ConfigItem[] items) {
        int selected = 0;
        for (ConfigItem item : items) {
            if (item.Bool()) {
                selected++;
            }
        }
        return selected;
    }

    private static void setAll(ConfigItem[] items, boolean value) {
        for (ConfigItem item : items) {
            item.setConfigBool(value);
        }
    }

    private void toggleAllPremiumElements() {
        ConfigItem[] items = premiumElementItems();
        setAll(items, selectedCount(items) == 0);
        if (stickerSizeCell != null) {
            stickerSizeCell.invalidate();
        }
        rebuildChats();
        reloadList();
    }

    private void toggleAllDeleteMenu() {
        ConfigItem[] items = deleteMenuItems();
        setAll(items, selectedCount(items) == 0);
        reloadList();
    }

    private static ConfigItem[] askWhenItems() {
        if (NekoConfig.useChatAttachMediaMenu.Bool()) {
            return new ConfigItem[]{
                    NekoConfig.askBeforeCall,
                    NekoConfig.repeatConfirm,
                    NaConfig.INSTANCE.getDisableClickCommandToSend()
            };
        }
        return new ConfigItem[]{
                NekoConfig.confirmAVMessage,
                NekoConfig.askBeforeCall,
                NekoConfig.repeatConfirm,
                NaConfig.INSTANCE.getDisableClickCommandToSend()
        };
    }

    private void toggleAllAskWhen() {
        ConfigItem[] items = askWhenItems();
        setAll(items, selectedCount(items) == 0);
        reloadList();
    }

    private static ConfigItem[] stripTrackingItems() {
        return new ConfigItem[]{ChatsConfig.stripTrackingOnOpen, ChatsConfig.stripTrackingOnPaste};
    }

    private void toggleAllStripTracking() {
        ConfigItem[] items = stripTrackingItems();
        setAll(items, selectedCount(items) == 0);
        reloadList();
        LinkCleaner.preloadIfEnabled();
    }

    private static ConfigItem[] hideAiItems() {
        return new ConfigItem[]{AppearanceConfig.hideAiEditor, AppearanceConfig.hideMessageSummary,
                AppearanceConfig.hideIvSummary};
    }

    private void toggleAllHideAi() {
        ConfigItem[] items = hideAiItems();
        setAll(items, selectedCount(items) == 0);
        rebuildChats();
        reloadList();
    }

    private static ConfigItem[] hideSettingsItems() {
        return new ConfigItem[]{NaConfig.INSTANCE.getHideAccountsSection(), NaConfig.INSTANCE.getHidePremiumSection(), NaConfig.INSTANCE.getHideHelpSection()};
    }

    private void toggleAllHideSettings() {
        ConfigItem[] items = hideSettingsItems();
        setAll(items, selectedCount(items) == 0);
        rebuildChats();
        reloadList();
        showRestartHint();
    }

    private void showRestartHint() {
        if (getParentActivity() == null) {
            return;
        }
        BulletinFactory.of(this)
                .createSimpleBulletin(R.raw.info, getString(R.string.OEAppearanceNeedRestart),
                        getString(R.string.OEAppearanceRestartNow),
                        () -> {
                            Activity activity = getParentActivity();
                            if (activity != null) {
                                AppRestartHelper.triggerRebirth(activity, new Intent(activity, LaunchActivity.class));
                            }
                        })
                .show();
    }

    private CharSequence[] storiesOptions() {
        return new CharSequence[]{
                getString(R.string.OEAppearanceStoriesShow),
                getString(R.string.OEAppearanceStoriesHideHeader),
                getString(R.string.OEAppearanceStoriesDisable)
        };
    }

    private static int storiesIndex() {
        if (NaConfig.INSTANCE.getDisableStories().Bool()) {
            return 2;
        }
        return NaConfig.INSTANCE.getHideStoriesFromHeader().Bool() ? 1 : 0;
    }

    private void showStoriesOptions(View view, int position) {
        showOptions(view, storiesOptions(), index -> {
            boolean wasDisabled = NaConfig.INSTANCE.getDisableStories().Bool();
            NaConfig.INSTANCE.getHideStoriesFromHeader().setConfigBool(index != 0);
            NaConfig.INSTANCE.getDisableStories().setConfigBool(index == 2);
            listAdapter.notifyItemChanged(position);
            rebuildChats();
            if (wasDisabled != (index == 2)) {
                showRestartHint();
            }
        });
    }

    private void showTrackingFilterOptions(View view) {
        boolean override = LinkCleaner.isUsingOverride();
        CharSequence[] options = override
                ? new CharSequence[]{getString(R.string.OEChatsTrackingFilterUpdate), getString(R.string.OEChatsTrackingFilterRevert)}
                : new CharSequence[]{getString(R.string.OEChatsTrackingFilterUpdate)};
        showOptions(view, options, index -> {
            if (index == 0) {
                updateTrackingFilter();
            } else {
                Utilities.globalQueue.postRunnable(() -> {
                    LinkCleaner.resetToBundled();
                    AndroidUtilities.runOnUIThread(this::onTrackingFilterChanged);
                });
            }
        });
    }

    private void updateTrackingFilter() {
        Utilities.globalQueue.postRunnable(() -> {
            int result;
            try {
                result = LinkCleaner.fetchLatest() ? R.string.OEChatsTrackingFilterUpdated : R.string.OEChatsTrackingFilterLatest;
            } catch (Exception e) {
                FileLog.e(e);
                result = R.string.OEChatsTrackingFilterFailed;
            }
            final int text = result;
            AndroidUtilities.runOnUIThread(() -> {
                onTrackingFilterChanged();
                BulletinFactory.of(this).createSimpleBulletin(text == R.string.OEChatsTrackingFilterFailed ? R.raw.error : R.raw.done, getString(text)).show();
            });
        });
    }

    private void onTrackingFilterChanged() {
        if (listAdapter != null && trackingFilterRow >= 0) {
            listAdapter.notifyItemChanged(trackingFilterRow);
        }
    }

    // ---- Настройки, которые лежат не в ConfigItem ----

    /** «Быстрый свайп-переход» — это ключи NekoConfig.disableSwipeToNext*, только наоборот. */
    private static boolean quickTransitionForChannels() {
        return !NekoConfig.disableSwipeToNext.Bool();
    }

    private static boolean quickTransitionForTopics() {
        return !NekoConfig.disableSwipeToNextTopic.Bool();
    }

    /** Вторая камера для «бесшовного переключения» есть не на всех устройствах. */
    private static boolean isSeamlessSwitchingAvailable() {
        Context context = ApplicationLoader.applicationContext;
        return context != null && app.exteraless.camera.CameraXSession.isSeamlessSwitchingAvailable(context);
    }

    private static boolean isSeamlessSwitchingEnabled() {
        Context context = ApplicationLoader.applicationContext;
        return context != null && DualCameraView.roundDualAvailableStatic(context);
    }

    /**
     * Настройка живёт в глобальных префах, а не в ChatsConfig: этот же ключ
     * читает InstantCameraView.
     */
    private static void setSeamlessSwitching(boolean value) {
        MessagesController.getGlobalMainSettings().edit().putBoolean("rounddual_available", value).apply();
    }

    private static final int CAMERA_TYPE_SYSTEM = 0;
    private static final int CAMERA_TYPE_CAMERA2 = 1;
    private static final int CAMERA_TYPE_CAMERA_X = 2;
    private static final int CAMERA_TYPE_TELEGRAM = 3;
    /** Индекс варианта «спрашивать каждый раз» в NaConfig.cameraInVideoMessages. */
    private static final int VIDEO_CAMERA_ASK = 2;

    /**
     * Тип камеры для кружков. Системный вариант оставлен за SharedConfig — там же, где
     * его переключает отладочное меню Telegram; два других выбираются явно и живут в
     * своём ключе, потому что булевым флагом три состояния не выразить.
     */
    private int cameraTypeIndex() {
        return ChatsConfig.cameraType();
    }

    private void setCameraTypeIndex(int index) {
        if (cameraTypeIndex() != index) {
            ChatsConfig.cameraType.setConfigInt(index);
        }
    }

    // ---- Значения для строк с выбором ----

    private void setBottomButton(int index) {
        ChatsConfig.bottomButton.setConfigInt(index);
        NaConfig.INSTANCE.getDisableChannelMuteButton()
                .setConfigBool(index == ChatsConfig.BOTTOM_BUTTON_HIDE);
    }

    private CharSequence[] stickerTimeOptions() {
        return new CharSequence[]{
                getString(R.string.Default),
                getString(R.string.OEChatsStickerTimeSide),
                getString(R.string.OEChatsStickerTimeHidden)
        };
    }

    private CharSequence[] bottomButtonOptions() {
        return new CharSequence[]{
                getString(R.string.Hide),
                getString(R.string.ChannelMuteNoCaps),
                getString(R.string.OEChatsBottomButtonDiscuss)
        };
    }

    private static final int OPEN_LINK_CONFIRM_HIDDEN = 0;
    private static final int OPEN_LINK_CONFIRM_ALL = 1;
    private static final int OPEN_LINK_CONFIRM_NEVER = 2;

    private static int openLinkConfirmation() {
        if (NaConfig.INSTANCE.getConfirmAllLinks().Bool()) {
            return OPEN_LINK_CONFIRM_ALL;
        }
        return NekoConfig.skipOpenLinkConfirm.Bool() ? OPEN_LINK_CONFIRM_NEVER : OPEN_LINK_CONFIRM_HIDDEN;
    }

    private static void setOpenLinkConfirmation(int index) {
        NaConfig.INSTANCE.getConfirmAllLinks().setConfigBool(index == OPEN_LINK_CONFIRM_ALL);
        NekoConfig.skipOpenLinkConfirm.setConfigBool(index == OPEN_LINK_CONFIRM_NEVER);
    }

    private CharSequence[] openLinkConfirmationOptions() {
        return new CharSequence[]{
                getString(R.string.OEChatsOpenLinkConfirmationHidden),
                getString(R.string.OEChatsOpenLinkConfirmationAll),
                getString(R.string.OEChatsOpenLinkConfirmationNever)
        };
    }

    private CharSequence[] transcribeProviderOptions() {
        return new CharSequence[]{
                getString(R.string.TranscribeProviderAuto),
                getString(R.string.TelegramPremium),
                getString(R.string.TranscribeProviderWorkersAI),
                getString(R.string.TranscribeProviderGemini),
                getString(R.string.TranscribeProviderOpenAI),
                getString(R.string.TranscribeProviderVosk),
                getString(R.string.TranscribeProviderSystem)
        };
    }

    private List<ResolveInfo> getInstalledSttServices(Context context) {
        if (cachedSttServices == null) {
            cachedSttServices = app.exteraless.speech.SystemSttTranscriber.getInstalledServices(context);
        }
        return cachedSttServices;
    }

    private void showSystemSttServiceDialog() {
        Context context = getParentActivity();
        if (context == null) return;
        PackageManager pm = context.getPackageManager();
        cachedSttServices = null;
        List<ResolveInfo> services = getInstalledSttServices(context);
        ArrayList<CharSequence> names = new ArrayList<>();
        List<String> values = new ArrayList<>();

        names.add(getString(R.string.SystemSttServiceDefault));
        values.add("");

        String currentService = NaConfig.INSTANCE.getTranscribeProviderSystemService().String();
        int selectedIndex = 0;

        for (int i = 0; i < services.size(); i++) {
            ResolveInfo info = services.get(i);
            String label = info.loadLabel(pm).toString();
            String comp = new ComponentName(info.serviceInfo.packageName, info.serviceInfo.name).flattenToString();
            names.add(label);
            values.add(comp);
            if (comp.equals(currentService)) {
                selectedIndex = i + 1;
            }
        }

        PopupHelper.show(names, getString(R.string.SystemSttService), selectedIndex, context, which -> {
            NaConfig.INSTANCE.getTranscribeProviderSystemService().setConfigString(values.get(which));
            reloadList();
        }, getResourceProvider());
    }

    private String getSystemSttServiceLabel() {
        String current = NaConfig.INSTANCE.getTranscribeProviderSystemService().String();
        if (TextUtils.isEmpty(current)) {
            return getString(R.string.SystemSttServiceDefault);
        }
        Context context = getParentActivity();
        if (context != null) {
            PackageManager pm = context.getPackageManager();
            List<ResolveInfo> services = getInstalledSttServices(context);
            for (ResolveInfo info : services) {
                String comp = new ComponentName(info.serviceInfo.packageName, info.serviceInfo.name).flattenToString();
                if (comp.equals(current)) {
                    return info.loadLabel(pm).toString();
                }
            }
        }
        return current;
    }

    private CharSequence[] cameraTypeOptions() {
        return new CharSequence[]{
                getString(R.string.Default),
                getString(R.string.OEChatsCameraTypeCamera2),
                getString(R.string.OEChatsCameraTypeCameraX),
                getString(R.string.OEChatsCameraTypeTelegram)
        };
    }

    private CharSequence[] videoMessagesCameraOptions() {
        return new CharSequence[]{
                getString(R.string.CameraInVideoMessagesFront),
                getString(R.string.CameraInVideoMessagesRear),
                getString(R.string.CameraInVideoMessagesAsk)
        };
    }

    private CharSequence[] seekDurationOptions() {
        int[] durations = ChatsConfig.SEEK_DURATIONS;
        CharSequence[] result = new CharSequence[durations.length];
        for (int a = 0; a < durations.length; a++) {
            result[a] = LocaleController.formatPluralString("Seconds", durations[a]);
        }
        return result;
    }

    private static int clampIndex(int value, int size) {
        return value >= 0 && value < size ? value : 0;
    }

    private static int count(boolean... values) {
        int c = 0;
        for (boolean v : values) {
            if (v) c++;
        }
        return c;
    }

    private static String ratio(int selected, int total) {
        return String.format(Locale.getDefault(), "%d/%d", selected, total);
    }

    private void showOptions(View view, int position, CharSequence[] options, ConfigItem item) {
        showOptions(view, options, index -> {
            item.setConfigInt(index);
            listAdapter.notifyItemChanged(position);
        });
    }

    private CharSequence[] searchHashtagPageOptions() {
        return new CharSequence[]{
                getString(R.string.SearchThisChat),
                getString(R.string.SearchMyMessages),
                getString(R.string.SearchPublicPosts),
        };
    }

    private CharSequence[] videoPlayerDecoderOptions() {
        return new CharSequence[]{
                getString(R.string.VideoPlayerDecoderHardware),
                getString(R.string.VideoPlayerDecoderPreferHW),
                getString(R.string.VideoPlayerDecoderPreferSW),
        };
    }

    private interface OnIndexSelected {
        void run(int index);
    }

    private void showOptions(View view, CharSequence[] options, OnIndexSelected onSelected) {
        PopupBuilder builder = new PopupBuilder(view);
        builder.setItems(new ArrayList<CharSequence>(Arrays.asList(options)), (index, text) -> {
            onSelected.run(index);
            return Unit.INSTANCE;
        });
        builder.show();
    }

    /**
     * Иконки действий двойного тапа по индексам {@link DoubleTap} (0..10).
     * Такая же таблица есть в DoubleTapCell, но она приватная — при случае стоит открыть её там
     * и удалить этот дубль.
     */
    private static final int[] DOUBLE_TAP_ICONS = new int[]{
            R.drawable.msg_block,
            R.drawable.msg_reactions,
            R.drawable.msg_reactions2,
            R.drawable.msg_translate,
            R.drawable.msg_reply_small,
            R.drawable.msg_saved,
            R.drawable.msg_repeat,
            R.drawable.msg_copy,
            R.drawable.msg_edit,
            R.drawable.msg_translate,
            R.drawable.msg_delete,
            R.drawable.msg_forward,
            R.drawable.msg_download
    };

    /**
     * Список с заголовком и иконками действий, а не голый попап. Набор действий
     * наш, из NagramX: TRANSLATE_LLM и REPEAT_AS_COPY.
     */
    private void showDoubleTapOptions(int position, boolean outgoing) {
        if (getParentActivity() == null) {
            return;
        }
        List<Integer> types = new ArrayList<>();
        types.add(DoubleTap.DOUBLE_TAP_ACTION_NONE);
        types.add(DoubleTap.DOUBLE_TAP_ACTION_SEND_REACTIONS);
        types.add(DoubleTap.DOUBLE_TAP_ACTION_SHOW_REACTIONS);
        types.add(DoubleTap.DOUBLE_TAP_ACTION_TRANSLATE);
        types.add(DoubleTap.DOUBLE_TAP_ACTION_TRANSLATE_LLM);
        types.add(DoubleTap.DOUBLE_TAP_ACTION_REPLY);
        types.add(DoubleTap.DOUBLE_TAP_ACTION_FORWARD);
        types.add(DoubleTap.DOUBLE_TAP_ACTION_SAVE);
        types.add(DoubleTap.DOUBLE_TAP_ACTION_DOWNLOAD);
        types.add(DoubleTap.DOUBLE_TAP_ACTION_REPEAT);
        types.add(DoubleTap.DOUBLE_TAP_ACTION_REPEAT_AS_COPY);
        if (outgoing) {
            types.add(DoubleTap.DOUBLE_TAP_ACTION_EDIT);
        }
        types.add(DoubleTap.DOUBLE_TAP_ACTION_DELETE);

        CharSequence[] titles = new CharSequence[types.size()];
        int[] icons = new int[types.size()];
        for (int a = 0; a < types.size(); a++) {
            int action = types.get(a);
            titles[a] = DoubleTap.doubleTapActionMap.get(action);
            icons[a] = action >= 0 && action < DOUBLE_TAP_ICONS.length
                    ? DOUBLE_TAP_ICONS[action] : DOUBLE_TAP_ICONS[0];
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle(getString(outgoing ? R.string.DoubleTapOutgoing : R.string.DoubleTapIncoming));
        builder.setItems(titles, icons, (dialog, which) -> {
            boolean hadReaction = doubleTapReactionRow != -1;
            int action = types.get(which);
            if (outgoing) {
                NaConfig.INSTANCE.getDoubleTapActionOut().setConfigInt(action);
            } else {
                NaConfig.INSTANCE.getDoubleTapAction().setConfigInt(action);
            }
            if (doubleTapCell != null) {
                // 1 — обновить только входящее сообщение, 2 — только исходящее.
                doubleTapCell.updateIcons(outgoing ? 2 : 1, true);
                doubleTapCell.invalidate();
            }
            boolean hasReaction = NaConfig.INSTANCE.getDoubleTapAction().Int() == DoubleTap.DOUBLE_TAP_ACTION_SEND_REACTIONS
                    || NaConfig.INSTANCE.getDoubleTapActionOut().Int() == DoubleTap.DOUBLE_TAP_ACTION_SEND_REACTIONS;
            if (hadReaction != hasReaction) {
                reloadList();
            } else {
                listAdapter.notifyItemChanged(position);
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    /**
     * «Безлимит недавних стикеров» из exteraGram — один тумблер поверх двух рабочих ключей
     * NagramX: лимита недавних ({@link NekoConfig#maxRecentStickerCount}, шкала 20…200) и
     * безлимитных избранных ({@link NekoConfig#unlimitedFavedStickers}).
     */
    private static final int RECENT_STICKERS_DEFAULT = 20;
    private static final int RECENT_STICKERS_MAX = 200;

    private static boolean isUnlimitedRecentStickers() {
        return NekoConfig.maxRecentStickerCount.Int() > RECENT_STICKERS_DEFAULT
                || NekoConfig.unlimitedFavedStickers.Bool();
    }

    private static void setUnlimitedRecentStickers(boolean value) {
        NekoConfig.maxRecentStickerCount.setConfigInt(value ? RECENT_STICKERS_MAX : RECENT_STICKERS_DEFAULT);
        NekoConfig.unlimitedFavedStickers.setConfigBool(value);
    }

    private void toggleHighQualityPhoto(View view) {
        boolean value = !ChatsConfig.alwaysSendInHD.Bool();
        ChatsConfig.alwaysSendInHD.setConfigBool(value);
        if (view instanceof TextCheckCell) {
            ((TextCheckCell) view).setChecked(value);
        }
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        // Клик по телу строки-группы только сворачивает её; мастер-переключатель живёт
        // в правой зоне TextCheckCell2 за разделителем.
        if (position == repliesGroupRow) {
            repliesExpanded = !repliesExpanded;
            reloadList();
            return;
        } else if (position == hideReactionsGroupRow) {
            hideReactionsExpanded = !hideReactionsExpanded;
            reloadList();
            return;
        } else if (position == unlimitedGroupRow) {
            unlimitedExpanded = !unlimitedExpanded;
            reloadList();
            return;
        } else if (position == quickTransitionGroupRow) {
            quickTransitionExpanded = !quickTransitionExpanded;
            reloadList();
            return;
        } else if (position == chatMenuGroupRow) {
            chatMenuExpanded = !chatMenuExpanded;
            reloadList();
            return;
        } else if (position == messageMenuGroupRow) {
            messageMenuExpanded = !messageMenuExpanded;
            reloadList();
            return;
        } else if (position == mediaViewerMenuGroupRow) {
            mediaViewerMenuExpanded = !mediaViewerMenuExpanded;
            reloadList();
            return;
        } else if (position == actionBarButtonsGroupRow) {
            actionBarButtonsExpanded = !actionBarButtonsExpanded;
            reloadList();
            return;
        } else if (position == extendedSettingsGroupRow) {
            extendedSettingsExpanded = !extendedSettingsExpanded;
            reloadList();
            return;
        } else if (position == pauseGroupRow) {
            pauseExpanded = !pauseExpanded;
            reloadList();
            return;
        } else if (position == premiumElementsGroupRow) {
            premiumElementsExpanded = !premiumElementsExpanded;
            reloadList();
            return;
        } else if (position == deleteMenuGroupRow) {
            deleteMenuExpanded = !deleteMenuExpanded;
            reloadList();
            return;
        } else if (position == askWhenGroupRow) {
            askWhenExpanded = !askWhenExpanded;
            reloadList();
            return;
        } else if (position == stripTrackingGroupRow) {
            stripTrackingExpanded = !stripTrackingExpanded;
            reloadList();
            return;
        } else if (position == hideAiGroupRow) {
            hideAiExpanded = !hideAiExpanded;
            reloadList();
            return;
        } else if (position == hideSettingsGroupRow) {
            hideSettingsExpanded = !hideSettingsExpanded;
            reloadList();
            return;
        } else if (position == trackingFilterRow) {
            showTrackingFilterOptions(view);
            return;
        }

        if (groupHeaderFor(position) != -1) {
            onGroupItemClick(view, position);
            return;
        }

        // Строки с выбором из списка
        if (position == doubleTapIncomingRow) {
            showDoubleTapOptions(position, false);
            return;
        } else if (position == doubleTapOutgoingRow) {
            showDoubleTapOptions(position, true);
            return;
        } else if (position == doubleTapReactionRow) {
            DoubleTapCell.SetReactionCell.showSelectStatusDialog((DoubleTapCell.SetReactionCell) view, this);
            return;
        } else if (position == stickerTimeRow) {
            showOptions(view, stickerTimeOptions(), index -> {
                ChatsConfig.setStickerTimeMode(index);
                listAdapter.notifyItemChanged(position);
                if (stickerSizeCell != null) {
                    stickerSizeCell.invalidate();
                }
            });
            return;
        } else if (position == bottomButtonRow) {
            showOptions(view, bottomButtonOptions(), index -> {
                setBottomButton(index);
                listAdapter.notifyItemChanged(position);
                rebuildChats();
            });
            return;
        } else if (position == cameraTypeRow) {
            showOptions(view, cameraTypeOptions(), index -> {
                setCameraTypeIndex(index);
                // от типа камеры зависит, показывать ли группу расширенных настроек
                reloadList();
            });
            return;
        } else if (position == videoMessagesCameraRow) {
            showOptions(view, videoMessagesCameraOptions(), index -> {
                NaConfig.INSTANCE.getCameraInVideoMessages().setConfigInt(index);
                // от варианта зависит, показывать ли «запоминать последнюю камеру»
                reloadList();
            });
            return;
        } else if (position == doubleTapSeekDurationRow) {
            showOptions(view, position, seekDurationOptions(), ChatsConfig.doubleTapSeekDuration);
            return;
        } else if (position == videoPlayerDecoderRow) {
            showOptions(view, position, videoPlayerDecoderOptions(), NaConfig.INSTANCE.getPlayerDecoder());
            return;
        } else if (position == searchHashtagChatRow) {
            showOptions(view, position, searchHashtagPageOptions(), NaConfig.INSTANCE.getSearchHashtagDefaultPageChat());
            return;
        } else if (position == searchHashtagChannelRow) {
            showOptions(view, position, searchHashtagPageOptions(), NaConfig.INSTANCE.getSearchHashtagDefaultPageChannel());
            return;
        } else if (position == alwaysSendHdRow) {
            toggleHighQualityPhoto(view);
            return;
        } else if (position == inlineMathSettingsRow) {
            presentFragment(new InlineResultsActivity());
            return;
        } else if (position == stickersSectionRow) {
            presentFragment(new OpenExteraChatsActivity(SCREEN_STICKERS));
            return;
        } else if (position == menusRow) {
            presentFragment(new OpenExteraChatsActivity(SCREEN_MENUS));
            return;
        } else if (position == mediaRow) {
            presentFragment(new OpenExteraChatsActivity(SCREEN_MEDIA));
            return;
        } else if (position == hidingRow) {
            presentFragment(new OpenExteraChatsActivity(SCREEN_HIDING));
            return;
        } else if (position == hideStoriesRow) {
            showStoriesOptions(view, position);
            return;
        } else if (position == textStyleRow) {
            showDialog(TextStyleDialog.create(getParentActivity()));
            return;
        } else if (position == openLinkConfirmationRow) {
            showOptions(view, openLinkConfirmationOptions(), index -> {
                setOpenLinkConfirmation(index);
                listAdapter.notifyItemChanged(position);
            });
            return;
        } else if (position == transcribeProviderRow) {
            showOptions(view, transcribeProviderOptions(), index -> {
                NaConfig.INSTANCE.getTranscribeProvider().setConfigInt(index);
                reloadList();
            });
            return;
        } else if (position == cloudflareCredentialsRow) {
            TranscribeHelper.showCfCredentialsDialog(this);
            return;
        } else if (position == geminiApiKeyRow) {
            TranscribeHelper.showGeminiApiKeyDialog(this);
            return;
        } else if (position == openAiCredentialsRow) {
            TranscribeHelper.showOpenAiCredentialsDialog(this);
            return;
        } else if (position == voskModelsRow) {
            presentFragment(new app.exteraless.speech.VoskSettingsActivity());
            return;
        } else if (position == systemSttServiceRow) {
            showSystemSttServiceDialog();
            return;
        }

        if (position == tapToSwitchRecordRow) {
            boolean tapToSwitch = NekoConfig.useChatAttachMediaMenu.Bool();
            NekoConfig.useChatAttachMediaMenu.setConfigBool(!tapToSwitch);
            if (view instanceof TextCheckCell) {
                ((TextCheckCell) view).setChecked(tapToSwitch);
            }
            int wasConfirmAVMessageRow = confirmAVMessageRow;
            updateRows();
            if (listAdapter != null) {
                if (wasConfirmAVMessageRow != -1 && confirmAVMessageRow == -1) {
                    listAdapter.notifyItemRemoved(wasConfirmAVMessageRow);
                } else if (wasConfirmAVMessageRow == -1 && confirmAVMessageRow != -1) {
                    listAdapter.notifyItemInserted(confirmAVMessageRow);
                }
                listAdapter.notifyItemChanged(askWhenGroupRow);
            }
            return;
        }

        ConfigItem item = configForRow(position);
        if (item == null) {
            return;
        }
        boolean value = item.toggleConfigBool();
        if (view instanceof TextCheckCell) {
            ((TextCheckCell) view).setChecked(value);
        }
        if (position == removeMessageTailRow) {
            // Пузырь рисуется закешированным drawable — без сброса эффекта не видно.
            // Обнуление и пересоздание — строго вместе: Theme.createChatResources
            // восстанавливает весь блок именно по условию chat_msgInDrawable == null.
            // Обнулить без активити означало бы оставить статик null и уронить
            // отрисовку первого же пузыря.
            Activity activity = getParentActivity();
            if (activity != null) {
                Theme.chat_msgInDrawable = null;
                Theme.createChatResources(activity, false);
            }
            rebuildChats();
        } else if (position == showResultsBeforeVotingRow) {
            rebuildChats();
        } else if (position == dontAutoplayWidgetsRow) {
            if (value) {
                org.telegram.utils.twidget.WidgetMedia.onAutoplayDisabled();
            }
            rebuildChats();
        } else if (position == wideChannelPostsRow) {
            if (wideChannelPostsPreviewCell != null) {
                wideChannelPostsPreviewCell.setWide(value, true);
            }
            rebuildChats();
        } else if (position == wideFeedPostsRow) {
            rebuildChats();
        } else if (position == showSmallGifRow || position == dateOfForwardedMsgRow) {
            rebuildChats();
        } else if (position == disableProximityEventsRow) {
            MediaController.getInstance().recreateProximityWakeLock();
        } else if (position == hideActionBarStatusRow || position == hideFloatingButtonRow
                || position == hideSearchBarRow) {
            rebuildChats();
        } else if (position == hideAllChatsRow) {
            getNotificationCenter().postNotificationName(NotificationCenter.dialogFiltersUpdated);
            getNotificationCenter().postNotificationName(NotificationCenter.mainUserInfoChanged);
            rebuildChats();
        }
    }

    /** Клик по вложенному пункту группы: переключить, обновить счётчик заголовка, применить. */
    private void onGroupItemClick(View view, int position) {
        boolean value = !isRowChecked(position);
        setRowChecked(position, value);
        if (view instanceof CheckBoxCell) {
            ((CheckBoxCell) view).setChecked(value, true);
        }
        int header = groupHeaderFor(position);
        if (header != -1 && listAdapter != null) {
            listAdapter.notifyItemChanged(header);
        }
        if (header == repliesGroupRow || header == hideReactionsGroupRow) {
            if (stickerSizeCell != null) {
                stickerSizeCell.invalidate();
            }
            rebuildChats();
        } else if (header == chatMenuGroupRow || header == messageMenuGroupRow || header == actionBarButtonsGroupRow) {
            // Меню сообщения собирается при создании фрагмента чата.
            rebuildChats();
        } else if (header == premiumElementsGroupRow) {
            if (stickerSizeCell != null) {
                stickerSizeCell.invalidate();
            }
            rebuildChats();
        } else if (header == stripTrackingGroupRow) {
            LinkCleaner.preloadIfEnabled();
        } else if (header == hideAiGroupRow) {
            rebuildChats();
        } else if (header == hideSettingsGroupRow) {
            rebuildChats();
            showRestartHint();
        }
    }

    /** Заголовок группы, которой принадлежит строка, либо -1 для одиночных строк. */
    private int groupHeaderFor(int position) {
        if (position < 0) {
            return -1;
        }
        if (position == replyColorsRow || position == replyEmojiRow || position == replyBackgroundRow) {
            return repliesGroupRow;
        } else if (position == hideReactionsChannelsRow || position == hideReactionsGroupsRow
                || position == hideReactionsPrivateRow) {
            return hideReactionsGroupRow;
        } else if (position == unlimitedStickersRow || position == unlimitedGifsRow) {
            return unlimitedGroupRow;
        } else if (position == quickTransitionChannelsRow || position == quickTransitionTopicsRow) {
            return quickTransitionGroupRow;
        } else if (position == menuCopyPhotoRow || position == menuSaveRow || position == menuRepeatRow
                || position == menuClearRow || position == menuHistoryRow || position == menuReportRow
                || position == menuDetailsRow || position == menuReactionsRow
                || position == menuReplyInPrivateRow || position == menuCopyLinkRow
                || position == menuCopyFrameRow || position == menuCopyAsStickerRow
                || position == menuAddToStickersRow || position == menuAddToFavoritesRow
                || position == menuNoQuoteForwardRow || position == menuSetReminderRow
                || position == menuEditAndForwardRow
                || position == menuBookmarkRow || position == menuRepeatAsCopyRow
                || position == menuTranslateRow || position == menuTranslateLlmRow
                || position == menuShareRow || position == menuHideRow
                || position == menuAdminActionsRow || position == menuPermissionsRow) {
            return messageMenuGroupRow;
        } else if (position == chatMenuAdminsRow || position == chatMenuRecentActionsRow
                || position == chatMenuStatisticsRow || position == chatMenuPermissionsRow
                || position == chatMenuMembersRow || position == chatMenuBoostRow
                || position == chatMenuLinkedChatRow || position == chatMenuToBeginningRow
                || position == chatMenuGoToMessageRow || position == chatMenuHideTitleRow
                || position == chatMenuViewDeletedRow || position == chatMenuClearDeletedRow
                || position == chatMenuDeleteOwnRow) {
            return chatMenuGroupRow;
        } else if (position == mediaMenuForwardRow || position == mediaMenuNoQuoteForwardRow
                || position == mediaMenuCopyFrameRow || position == mediaMenuCopyPhotoRow
                || position == mediaMenuProfilePhotoRow || position == mediaMenuQrRow) {
            return mediaViewerMenuGroupRow;
        } else if (position == actionBarReplyRow || position == actionBarEditRow
                || position == actionBarSelectBetweenRow || position == actionBarCopyRow
                || position == actionBarForwardRow) {
            return actionBarButtonsGroupRow;
        } else if (position == seamlessSwitchingRow || position == extendedFpsRow
                || position == cameraStabilizationRow || position == cameraMirrorModeRow
                || position == startWithWideAngleRow) {
            return extendedSettingsGroupRow;
        } else if (position == pauseVideoRow || position == pauseVoiceRow || position == pauseRoundRow) {
            return pauseGroupRow;
        } else if (position == premiumEmojiStatusRow
                || position == premiumVideoAvatarsRow || position == premiumStarReactionsRow
                || position == premiumStickerEffectsRow || position == premiumBoostsRow) {
            return premiumElementsGroupRow;
        } else if (position == deleteMenuBanUsersRow || position == deleteMenuReportSpamRow
                || position == deleteMenuDeleteAllRow || position == deleteMenuCommonGroupsRow) {
            return deleteMenuGroupRow;
        } else if (position == confirmAVMessageRow || position == askBeforeCallRow
                || position == repeatConfirmRow || position == disableClickCommandToSendRow) {
            return askWhenGroupRow;
        } else if (position == stripTrackingOpenRow || position == stripTrackingPasteRow) {
            return stripTrackingGroupRow;
        } else if (position == hideAiEditorRow || position == hideAiSummaryRow || position == hideAiIvRow) {
            return hideAiGroupRow;
        } else if (position == hideAccountsSectionRow || position == hidePremiumSectionRow || position == hideHelpSectionRow) {
            return hideSettingsGroupRow;
        }
        return -1;
    }

    private boolean isRowChecked(int position) {
        if (position == unlimitedStickersRow) return isUnlimitedRecentStickers();
        if (position == quickTransitionChannelsRow) return quickTransitionForChannels();
        if (position == quickTransitionTopicsRow) return quickTransitionForTopics();
        if (position == seamlessSwitchingRow) return isSeamlessSwitchingEnabled();
        ConfigItem item = configForRow(position);
        return item != null && item.Bool();
    }

    private void setRowChecked(int position, boolean value) {
        if (position == unlimitedStickersRow) {
            setUnlimitedRecentStickers(value);
            return;
        }
        if (position == quickTransitionChannelsRow) {
            NekoConfig.disableSwipeToNext.setConfigBool(!value);
            return;
        }
        if (position == quickTransitionTopicsRow) {
            NekoConfig.disableSwipeToNextTopic.setConfigBool(!value);
            return;
        }
        if (position == seamlessSwitchingRow) {
            setSeamlessSwitching(value);
            return;
        }
        ConfigItem item = configForRow(position);
        if (item != null) {
            item.setConfigBool(value);
        }
    }

    private ConfigItem configForRow(int position) {
        if (position == replyColorsRow) return ChatsConfig.replyColors;
        if (position == replyEmojiRow) return ChatsConfig.replyEmoji;
        if (position == replyBackgroundRow) return ChatsConfig.replyBackground;
        if (position == hideReactionsChannelsRow) return ChatsConfig.hideReactionsInChannels;
        if (position == hideReactionsGroupsRow) return ChatsConfig.hideReactionsInGroups;
        if (position == hideReactionsPrivateRow) return ChatsConfig.hideReactionsInPrivate;
        if (position == unlimitedGifsRow) return NaConfig.INSTANCE.getUnlimitedSavedGifs();
        if (position == disableGreetingRow) return NekoConfig.dontSendGreetingSticker;
        if (position == hideKeyboardOnScrollRow) return NekoConfig.hideKeyboardOnChatScroll;
        if (position == disableGlobalSearchRow) return NaConfig.INSTANCE.getDisableGlobalSearch();
        if (position == addCommaRow) return OpenExteraConfig.addCommaAfterMention;
        if (position == hideSendAsPeerRow) return NekoConfig.hideSendAsChannel;
        if (position == keepAttachButtonRow) return ChatsConfig.keepAttachButton;
        if (position == removeMessageTailRow) return ChatsConfig.removeMessageTail;
        if (position == unreadCapsuleRow) return ChatsConfig.unreadCapsule;
        if (position == replaceEditedRow) return NaConfig.INSTANCE.getUseEditedIcon();
        if (position == showOnlineStatusRow) return NaConfig.INSTANCE.getShowOnlineStatus();
        if (position == hideShareButtonRow) return NaConfig.INSTANCE.getHideShareButtonInChannel();
        if (position == hideGiftButtonRow) return NaConfig.INSTANCE.getHideGiftButtonInChannel();
        if (position == hideSearchButtonRow) return ChatsConfig.hideChannelSearchButton;
        if (position == hideCallButtonRow) return ChatsConfig.hideCallButton;
        if (position == hideMoneyButtonRow) return ChatsConfig.hideMoneyButton;
        if (position == showResultsBeforeVotingRow) return ChatsConfig.showResultsBeforeVoting;
        if (position == menuCopyPhotoRow) return NaConfig.INSTANCE.getShowCopyPhoto();
        if (position == menuSaveRow) return NekoConfig.showAddToSavedMessages;
        if (position == menuRepeatRow) return NekoConfig.showRepeat;
        if (position == menuClearRow) return NekoConfig.showDeleteDownloadedFile;
        if (position == menuHistoryRow) return NekoConfig.showViewHistory;
        if (position == menuReportRow) return NekoConfig.showReport;
        if (position == menuDetailsRow) return NekoConfig.showMessageDetails;
        if (position == chatMenuAdminsRow) return NaConfig.INSTANCE.getShortcutsAdministrators();
        if (position == chatMenuRecentActionsRow) return NaConfig.INSTANCE.getShortcutsRecentActions();
        if (position == chatMenuStatisticsRow) return NaConfig.INSTANCE.getShortcutsStatistics();
        if (position == chatMenuPermissionsRow) return NaConfig.INSTANCE.getShortcutsPermissions();
        if (position == chatMenuMembersRow) return NaConfig.INSTANCE.getShortcutsMembers();
        if (position == chatMenuBoostRow) return NaConfig.INSTANCE.getChatMenuItemBoostGroup();
        if (position == chatMenuLinkedChatRow) return NaConfig.INSTANCE.getChatMenuItemLinkedChat();
        if (position == chatMenuToBeginningRow) return NaConfig.INSTANCE.getChatMenuItemToBeginning();
        if (position == chatMenuGoToMessageRow) return NaConfig.INSTANCE.getChatMenuItemGoToMessage();
        if (position == chatMenuHideTitleRow) return NaConfig.INSTANCE.getChatMenuItemHideTitle();
        if (position == chatMenuViewDeletedRow) return NaConfig.INSTANCE.getChatMenuItemViewDeleted();
        if (position == chatMenuClearDeletedRow) return NaConfig.INSTANCE.getChatMenuItemClearDeleted();
        if (position == chatMenuDeleteOwnRow) return NaConfig.INSTANCE.getChatMenuItemDeleteOwnMessages();
        if (position == menuReactionsRow) return NaConfig.INSTANCE.getShowReactions();
        if (position == menuReplyInPrivateRow) return NaConfig.INSTANCE.getShowReplyInPrivate();
        if (position == menuCopyLinkRow) return NaConfig.INSTANCE.getShowCopyLink();
        if (position == menuCopyFrameRow) return NaConfig.INSTANCE.getShowCopyFrame();
        if (position == menuCopyAsStickerRow) return NaConfig.INSTANCE.getShowCopyAsSticker();
        if (position == menuAddToStickersRow) return NaConfig.INSTANCE.getShowAddToStickers();
        if (position == menuAddToFavoritesRow) return NaConfig.INSTANCE.getShowAddToFavorites();
        if (position == menuNoQuoteForwardRow) return NaConfig.INSTANCE.getShowNoQuoteForward();
        if (position == menuEditAndForwardRow) return NaConfig.INSTANCE.getShowEditAndForward();
        if (position == menuSetReminderRow) return NaConfig.INSTANCE.getShowSetReminder();
        if (position == menuBookmarkRow) return NaConfig.INSTANCE.getShowAddToBookmark();
        if (position == menuRepeatAsCopyRow) return NaConfig.INSTANCE.getShowRepeatAsCopy();
        if (position == menuTranslateRow) return NekoConfig.showTranslate;
        if (position == menuTranslateLlmRow) return NaConfig.INSTANCE.getShowTranslateMessageLLM();
        if (position == menuShareRow) return NekoConfig.showShareMessages;
        if (position == menuHideRow) return NekoConfig.showMessageHide;
        if (position == menuAdminActionsRow) return NekoConfig.showAdminActions;
        if (position == menuPermissionsRow) return NekoConfig.showChangePermissions;
        if (position == mediaMenuForwardRow) return NaConfig.INSTANCE.getMediaViewerMenuItemForward();
        if (position == mediaMenuNoQuoteForwardRow) return NaConfig.INSTANCE.getMediaViewerMenuItemNoQuoteForward();
        if (position == mediaMenuCopyFrameRow) return NaConfig.INSTANCE.getMediaViewerMenuItemCopyFrame();
        if (position == mediaMenuCopyPhotoRow) return NaConfig.INSTANCE.getMediaViewerMenuItemCopyPhoto();
        if (position == mediaMenuProfilePhotoRow) return NaConfig.INSTANCE.getMediaViewerMenuItemSetProfilePhoto();
        if (position == mediaMenuQrRow) return NaConfig.INSTANCE.getMediaViewerMenuItemScanQRCode();
        if (position == actionBarReplyRow) return NaConfig.INSTANCE.getActionBarButtonReply();
        if (position == actionBarEditRow) return NaConfig.INSTANCE.getActionBarButtonEdit();
        if (position == actionBarSelectBetweenRow) return NaConfig.INSTANCE.getActionBarButtonSelectBetween();
        if (position == actionBarCopyRow) return NaConfig.INSTANCE.getActionBarButtonCopy();
        if (position == actionBarForwardRow) return NaConfig.INSTANCE.getActionBarButtonForward();
        if (position == groupedMessageMenuRow) return NaConfig.INSTANCE.getGroupedMessageMenu();
        if (position == wideChannelPostsRow) return ChatsConfig.wideChannelPosts;
        if (position == wideFeedPostsRow) return ChatsConfig.wideFeedPosts;
        if (position == extendedFpsRow) return ChatsConfig.extendedFramesPerSecond;
        if (position == cameraStabilizationRow) return ChatsConfig.cameraStabilization;
        if (position == cameraMirrorModeRow) return ChatsConfig.cameraMirrorMode;
        if (position == startWithWideAngleRow) return ChatsConfig.startWithWideAngleCamera;
        if (position == rememberLastUsedCameraRow) return ChatsConfig.rememberLastUsedCamera;
        if (position == zoomSliderRow) return ChatsConfig.zoomSlider;
        if (position == staticZoomRow) return ChatsConfig.staticZoom;
        if (position == hideCameraTileRow) return ChatsConfig.hideCameraTile;
        if (position == hdrPhotosRow) return ChatsConfig.hdrPhotos;
        if (position == preferOriginalQualityRow) return ChatsConfig.preferOriginalQuality;
        if (position == swipeToPipRow) return ChatsConfig.swipeToPip;
        if (position == unmuteWithVolumeButtonsRow) return ChatsConfig.unmuteWithVolumeButtons;
        if (position == dontAutoplayWidgetsRow) return ChatsConfig.dontAutoplayWidgets;
        if (position == pauseVideoRow) return NekoConfig.autoPauseVideo;
        if (position == pauseVoiceRow) return ChatsConfig.pauseOnMinimizeVoice;
        if (position == pauseRoundRow) return ChatsConfig.pauseOnMinimizeRound;
        if (position == disableTrendingRow) return NekoConfig.disableTrending;
        if (position == hideGroupStickerRow) return NekoConfig.hideGroupSticker;
        if (position == lockedEmojiAsStickerRow) return NaConfig.INSTANCE.getSendLockedCustomEmojiAsSticker();
        if (position == deleteChatForBothSidesRow) return NaConfig.INSTANCE.getDeleteChatForBothSides();
        if (position == dateOfForwardedMsgRow) return NaConfig.INSTANCE.getDateOfForwardedMsg();
        if (position == showTimeHintRow) return NaConfig.INSTANCE.getShowTimeHint();
        if (position == rememberAllRepliesRow) return NekoConfig.rememberAllBackMessages;
        if (position == dontScrollOnSendRow) return NekoConfig.dontScrollOnSend;
        if (position == premiumEmojiStatusRow) return NaConfig.INSTANCE.getPremiumItemEmojiStatus();
        if (position == premiumVideoAvatarsRow) return NaConfig.INSTANCE.getPremiumItemVideoAvatar();
        if (position == premiumStarReactionsRow) return NaConfig.INSTANCE.getPremiumItemStarInReactions();
        if (position == premiumStickerEffectsRow) return NaConfig.INSTANCE.getPremiumItemStickerEffects();
        if (position == premiumBoostsRow) return NaConfig.INSTANCE.getPremiumItemBoosts();
        if (position == deleteMenuBanUsersRow) return NaConfig.INSTANCE.getDefaultDeleteMenuBanUsers();
        if (position == deleteMenuReportSpamRow) return NaConfig.INSTANCE.getDefaultDeleteMenReportSpam();
        if (position == deleteMenuDeleteAllRow) return NaConfig.INSTANCE.getDefaultDeleteMenuDeleteAll();
        if (position == deleteMenuCommonGroupsRow) return NaConfig.INSTANCE.getDefaultDeleteMenuDoActionsInCommonGroups();
        if (position == fixLinkPreviewRow) return NaConfig.INSTANCE.getFixLinkPreview();
        if (position == disableLinkPreviewRow) return NekoConfig.disableLinkPreviewByDefault;
        if (position == confirmAVMessageRow) return NekoConfig.confirmAVMessage;
        if (position == stripTrackingOpenRow) return ChatsConfig.stripTrackingOnOpen;
        if (position == stripTrackingPasteRow) return ChatsConfig.stripTrackingOnPaste;
        if (position == askBeforeCallRow) return NekoConfig.askBeforeCall;
        if (position == repeatConfirmRow) return NekoConfig.repeatConfirm;
        if (position == disableClickCommandToSendRow) return NaConfig.INSTANCE.getDisableClickCommandToSend();
        if (position == disableInstantCameraRow) return NekoConfig.disableInstantCamera;
        if (position == saveCameraToGalleryRow) return NekoConfig.saveCameraToGallery;
        if (position == showSmallGifRow) return NaConfig.INSTANCE.getShowSmallGIF();
        if (position == dontAutoPlayNextVoiceRow) return NaConfig.INSTANCE.getDontAutoPlayNextVoice();
        if (position == disableProximityEventsRow) return NekoConfig.disableProximityEvents;
        if (position == enhancedVideoBitrateRow) return NaConfig.INSTANCE.getEnhancedVideoBitrate();
        if (position == voiceEnhancementsRow) return NaConfig.INSTANCE.getNoiseSuppressAndVoiceEnhance();
        if (position == hideActionBarStatusRow) return AppearanceConfig.hideActionBarStatus;
        if (position == hideFloatingButtonRow) return NaConfig.INSTANCE.getDisableDialogsFloatingButton();
        if (position == hideSearchBarRow) return NaConfig.INSTANCE.getHideDialogsSearchField();
        if (position == hideAllChatsRow) return NekoConfig.hideAllTab;
        if (position == hideAiEditorRow) return AppearanceConfig.hideAiEditor;
        if (position == hideAiSummaryRow) return AppearanceConfig.hideMessageSummary;
        if (position == hideAiIvRow) return AppearanceConfig.hideIvSummary;
        if (position == hideAccountsSectionRow) return NaConfig.INSTANCE.getHideAccountsSection();
        if (position == hidePremiumSectionRow) return NaConfig.INSTANCE.getHidePremiumSection();
        if (position == hideHelpSectionRow) return NaConfig.INSTANCE.getHideHelpSection();
        return null;
    }

    /** Слайдер размера стикеров с живым превью переписки. */
    /**
     * Слайдер размера стикеров. Оформление перенесено из exteraGram 12.9.0
     * (AltSeekbar): синий жирный заголовок 15sp, рядом плашка со значением
     * (12sp bold, фон — тот же цвет с alpha 0.15, скругление 4dp), под слайдером
     * серые подписи краёв 13sp. Диапазон 4..20.
     */
    private class StickerSizeCell extends FrameLayout {

        private final StickerSizePreviewMessagesCell messagesCell;
        private final SeekBarView sizeBar;
        private final TextView headerValue;
        private final int startStickerSize = 4;
        private final int endStickerSize = 20;

        public StickerSizeCell(Context context) {
            super(context);
            setWillNotDraw(false);

            LinearLayout header = new LinearLayout(context);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);

            TextView title = new TextView(context);
            title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            title.setTypeface(org.telegram.messenger.AndroidUtilities.bold());
            title.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlueHeader));
            title.setText(getString(R.string.StickerSize));
            header.addView(title, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT,
                    LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL));

            headerValue = new TextView(context);
            headerValue.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            headerValue.setTypeface(org.telegram.messenger.AndroidUtilities.bold());
            headerValue.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlueHeader));
            headerValue.setPadding(dp(5.33f), dp(2), dp(5.33f), dp(2));
            headerValue.setBackground(Theme.createRoundRectDrawable(dp(4),
                    Theme.multAlpha(getThemedColor(Theme.key_windowBackgroundWhiteBlueHeader), 0.15f)));
            header.addView(headerValue, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT,
                    LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL, 6, 1, 0, 0));

            addView(header, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT,
                    LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.TOP, 21, 17, 21, 0));

            FrameLayout edges = new FrameLayout(context);
            TextView left = new TextView(context);
            left.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            left.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText));
            left.setText(getString(R.string.OEStickerSizeSmall));
            edges.addView(left, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT,
                    LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.CENTER_VERTICAL));
            TextView right = new TextView(context);
            right.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            right.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText));
            right.setText(getString(R.string.OEStickerSizeLarge));
            edges.addView(right, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT,
                    LayoutHelper.WRAP_CONTENT, Gravity.RIGHT | Gravity.CENTER_VERTICAL));
            addView(edges, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT,
                    LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.TOP, 21, 52, 21, 0));

            sizeBar = new SeekBarView(context);
            sizeBar.setReportChanges(true);
            sizeBar.setSeparatorsCount(endStickerSize - startStickerSize + 1);
            sizeBar.setDelegate((stop, progress) -> {
                NekoConfig.stickerSize.setConfigFloat(startStickerSize
                        + (endStickerSize - startStickerSize) * progress);
                updateValueText();
                StickerSizeCell.this.invalidate();
                showResetItem();
            });
            addView(sizeBar, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 38,
                    Gravity.LEFT | Gravity.TOP, 9, 78, 9, 0));

            messagesCell = new StickerSizePreviewMessagesCell(context, OpenExteraChatsActivity.this);
            addView(messagesCell, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT,
                    LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.TOP, 0, 126, 0, 0));

            updateValueText();
        }

        private void updateValueText() {
            headerValue.setText(String.valueOf(Math.round(NekoConfig.stickerSize.Float())));
        }

        /** Программная установка размера — ею пользуется кнопка сброса в шапке. */
        void setStickerSize(float size) {
            NekoConfig.stickerSize.setConfigFloat(size);
            sizeBar.setProgress((size - startStickerSize) / (float) (endStickerSize - startStickerSize));
            invalidate();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            sizeBar.setProgress((NekoConfig.stickerSize.Float() - startStickerSize)
                    / (float) (endStickerSize - startStickerSize));
        }

        @Override
        public void invalidate() {
            super.invalidate();
            if (messagesCell != null) messagesCell.invalidate();
            if (sizeBar != null) sizeBar.invalidate();
            updateValueText();
        }
    }

    private class ListAdapter extends BaseListAdapter {

        public ListAdapter(Context context) {
            super(context);
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view;
            switch (viewType) {
                case TYPE_STICKER_SIZE:
                    stickerSizeCell = new StickerSizeCell(mContext);
                    stickerSizeCell.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite));
                    view = stickerSizeCell;
                    break;
                case TYPE_STICKER_SHAPE:
                    stickerShapeCell = new StickerShapeCell(mContext) {
                        @Override
                        protected void updateStickerPreview() {
                            if (stickerSizeCell != null) {
                                stickerSizeCell.invalidate();
                            }
                        }
                    };
                    view = stickerShapeCell;
                    break;
                case TYPE_DOUBLE_TAP:
                    doubleTapCell = new DoubleTapCell(mContext);
                    view = doubleTapCell;
                    break;
                case TYPE_WIDE_CHANNEL_PREVIEW:
                    wideChannelPostsPreviewCell = new WideChannelPostsPreviewCell(mContext,
                            OpenExteraChatsActivity.this);
                    wideChannelPostsPreviewCell.setOnResized(() -> {
                        if (listView != null && !listView.getSelectorRect().isEmpty()) {
                            listView.updateSelector();
                        }
                    });
                    view = wideChannelPostsPreviewCell;
                    break;
                case TYPE_SET_REACTION:
                    view = new DoubleTapCell.SetReactionCell(mContext);
                    break;
                case TYPE_EXPANDABLE_SWITCH:
                    view = new TextCheckCell2(mContext);
                    view.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite));
                    break;
                case TYPE_ROUND_CHECK: {
                    // Тип 4 — круглая галочка с отступом под вложенный пункт.
                    CheckBoxCell checkBoxCell = new CheckBoxCell(mContext, 4, 21, resourcesProvider);
                    checkBoxCell.getCheckBoxRound().setColor(Theme.key_switch2TrackChecked,
                            Theme.key_radioBackground, Theme.key_checkboxCheck);
                    checkBoxCell.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite));
                    view = checkBoxCell;
                    break;
                }
                default:
                    return super.onCreateViewHolder(parent, viewType);
            }
            view.setLayoutParams(new RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT));
            return new RecyclerListView.Holder(view);
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            int type = holder.getItemViewType();
            if (type == TYPE_STICKER_SIZE || type == TYPE_STICKER_SHAPE || type == TYPE_DOUBLE_TAP
                    || type == TYPE_WIDE_CHANNEL_PREVIEW) {
                return false;
            }
            if (type == TYPE_SET_REACTION || type == TYPE_EXPANDABLE_SWITCH || type == TYPE_ROUND_CHECK) {
                return true;
            }
            return super.isEnabled(holder);
        }

        /**
         * Без этого карточка-секция обрывается на каждой строке-группе: базовый класс
         * знает только про свои типы, а 104/105 — обычные строки той же секции.
         */
        @Override
        protected boolean isSectionContent(int viewType) {
            if (viewType == TYPE_EXPANDABLE_SWITCH || viewType == TYPE_ROUND_CHECK
                    || viewType == TYPE_WIDE_CHANNEL_PREVIEW) {
                return true;
            }
            return super.isSectionContent(viewType);
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position, boolean partial) {
            switch (holder.getItemViewType()) {
                case TYPE_SET_REACTION:
                    ((DoubleTapCell.SetReactionCell) holder.itemView).update(false);
                    break;
                case TYPE_WIDE_CHANNEL_PREVIEW:
                    ((WideChannelPostsPreviewCell) holder.itemView)
                            .setWide(ChatsConfig.wideChannelPosts.Bool(), false);
                    break;
                case TYPE_HEADER:
                    bindHeader((HeaderCell) holder.itemView, position);
                    break;
                case TYPE_CHECK:
                    bindCheck((TextCheckCell) holder.itemView, position);
                    break;
                case TYPE_EXPANDABLE_SWITCH:
                    bindGroupHeader((TextCheckCell2) holder.itemView, position);
                    break;
                case TYPE_ROUND_CHECK:
                    bindRoundCheck((CheckBoxCell) holder.itemView, position);
                    break;
                case TYPE_TEXT:
                    bindText((TextCell) holder.itemView, position);
                    break;
                case TYPE_SETTINGS:
                    bindSettings((TextSettingsCell) holder.itemView, position);
                    break;
                case TYPE_INFO_PRIVACY:
                    bindInfo((TextInfoPrivacyCell) holder.itemView, position);
                    break;
                case TYPE_SHADOW:
                    holder.itemView.setBackground(Theme.getThemedDrawable(mContext,
                            position == rowCount - 1 ? R.drawable.greydivider_bottom : R.drawable.greydivider,
                            Theme.key_windowBackgroundGrayShadow));
                    break;
            }
        }

        private void bindHeader(HeaderCell cell, int position) {
            if (position == stickerShapeHeaderRow) {
                cell.setText(getString(R.string.OEChatsStickerShape));
            } else if (position == linksHeaderRow) {
                cell.setText(getString(R.string.OEChatsSections));
            } else if (position == stickersHeaderRow) {
                cell.setText(getString(R.string.OEChatsStickersAndEmoji));
            } else if (position == doubleTapHeaderRow) {
                cell.setText(getString(R.string.OEChatsDoubleTap));
            } else if (position == chatsHeaderRow) {
                cell.setText(getString(R.string.OpenExteraChats));
            } else if (position == messagesHeaderRow) {
                cell.setText(getString(R.string.OEChatsMessages));
            } else if (position == channelPostsHeaderRow) {
                cell.setText(getString(R.string.OEChatsChannelPosts));
            } else if (position == cameraHeaderRow) {
                cell.setText(getString(R.string.VoipCamera));
            } else if (position == photoHeaderRow) {
                cell.setText(getString(R.string.OEChatsPhoto));
            } else if (position == videosHeaderRow) {
                cell.setText(getString(R.string.OEChatsVideos));
            } else if (position == linkConfirmationsHeaderRow) {
                cell.setText(getString(R.string.OEChatsLinksAndConfirmations));
            } else if (position == transcribeHeaderRow) {
                cell.setText(getString(R.string.PremiumPreviewVoiceToText));
            } else if (position == inputHeaderRow) {
                cell.setText(getString(R.string.OEChatsInputHeader));
            } else if (position == searchHeaderRow) {
                cell.setText(getString(R.string.Search));
            } else if (position == buttonsHeaderRow) {
                cell.setText(getString(R.string.OEChatsButtonsHeader));
            } else if (position == menusHeaderRow) {
                cell.setText(getString(R.string.OEChatsMenusHeader));
            } else if (position == playbackHeaderRow) {
                cell.setText(getString(R.string.OEChatsPlaybackHeader));
            } else if (position == voiceHeaderRow) {
                cell.setText(getString(R.string.OEChatsVoiceHeader));
            } else if (position == hidingChatListHeaderRow) {
                cell.setText(getString(R.string.OEAppearanceChatList));
            } else if (position == hidingChatsHeaderRow) {
                cell.setText(getString(R.string.OEAppearanceHidingInChats));
            } else if (position == hidingStickersHeaderRow) {
                cell.setText(getString(R.string.StickersName));
            } else if (position == hidingAiHeaderRow) {
                cell.setText(getString(R.string.OEAppearanceHidingAiPremium));
            } else if (position == hidingSettingsHeaderRow) {
                cell.setText(getString(R.string.Settings));
            }
        }

        /**
         * Заголовок сворачиваемой группы: мастер-переключатель слева от шеврона,
         * счётчик «N/M» рядом с ним.
         */
        private void bindGroupHeader(TextCheckCell2 cell, int position) {
            // Иначе заголовок группы красный, пока в ней ничего не выбрано:
            // Switch по умолчанию идёт в «разрешительных» цветах экрана прав.
            cell.useStandardSwitchColors();
            // Третий аргумент setTextAndCheck — разделитель. У свёрнутой группы
            // заголовок оказывается последней строкой карточки, и линия под ним
            // висела бы в воздухе; поэтому разделитель = «группа раскрыта».
            if (position == repliesGroupRow) {
                int selected = repliesSelectedCount();
                cell.setTextAndCheck(getString(R.string.OEChatsReplies), selected > 0, repliesExpanded);
                cell.setCollapseArrow(ratio(selected, REPLIES_TOTAL), !repliesExpanded, sameGroup(cell, R.string.OEChatsReplies),
                        OpenExteraChatsActivity.this::toggleAllReplies);
            } else if (position == hideReactionsGroupRow) {
                int selected = hideReactionsSelectedCount();
                cell.setTextAndCheck(getString(R.string.OEChatsHideReactions), selected > 0, true);
                cell.setCollapseArrow(ratio(selected, HIDE_REACTIONS_TOTAL), !hideReactionsExpanded, sameGroup(cell, R.string.OEChatsHideReactions),
                        OpenExteraChatsActivity.this::toggleAllHideReactions);
            } else if (position == unlimitedGroupRow) {
                int selected = unlimitedSelectedCount();
                cell.setTextAndCheck(getString(R.string.OEChatsUnlimited), selected > 0, unlimitedExpanded);
                cell.setCollapseArrow(ratio(selected, UNLIMITED_TOTAL), !unlimitedExpanded, sameGroup(cell, R.string.OEChatsUnlimited),
                        OpenExteraChatsActivity.this::toggleAllUnlimited);
            } else if (position == quickTransitionGroupRow) {
                int selected = quickTransitionsSelectedCount();
                cell.setTextAndCheck(getString(R.string.OEChatsQuickTransitions), selected > 0, true);
                cell.setCollapseArrow(ratio(selected, QUICK_TRANSITIONS_TOTAL), !quickTransitionExpanded, sameGroup(cell, R.string.OEChatsQuickTransitions),
                        OpenExteraChatsActivity.this::toggleAllQuickTransitions);
            } else if (position == chatMenuGroupRow) {
                int selected = chatMenuSelectedCount();
                cell.setTextAndCheck(getString(R.string.ChatMenu), selected > 0, true);
                cell.setCollapseArrow(ratio(selected, CHAT_MENU_TOTAL), !chatMenuExpanded, sameGroup(cell, R.string.ChatMenu),
                        OpenExteraChatsActivity.this::toggleAllChatMenu);
            } else if (position == messageMenuGroupRow) {
                int selected = messageMenuSelectedCount();
                cell.setTextAndCheck(getString(R.string.MessageMenu), selected > 0, true);
                cell.setCollapseArrow(ratio(selected, MESSAGE_MENU_TOTAL), !messageMenuExpanded, sameGroup(cell, R.string.MessageMenu),
                        OpenExteraChatsActivity.this::toggleAllMessageMenu);
            } else if (position == mediaViewerMenuGroupRow) {
                int selected = mediaViewerMenuSelectedCount();
                cell.setTextAndCheck(getString(R.string.MediaViewerMenu), selected > 0, true);
                cell.setCollapseArrow(ratio(selected, MEDIA_VIEWER_MENU_TOTAL), !mediaViewerMenuExpanded, sameGroup(cell, R.string.MediaViewerMenu),
                        OpenExteraChatsActivity.this::toggleAllMediaViewerMenu);
            } else if (position == actionBarButtonsGroupRow) {
                int selected = actionBarButtonsSelectedCount();
                cell.setTextAndCheck(getString(R.string.ActionBarButtons), selected > 0, true);
                cell.setCollapseArrow(ratio(selected, ACTION_BAR_BUTTONS_TOTAL), !actionBarButtonsExpanded, sameGroup(cell, R.string.ActionBarButtons),
                        OpenExteraChatsActivity.this::toggleAllActionBarButtons);
            } else if (position == extendedSettingsGroupRow) {
                int selected = cameraSettingsSelected();
                cell.setTextAndCheck(getString(R.string.OEChatsExtendedSettings), selected > 0, true);
                cell.setCollapseArrow(ratio(selected, cameraSettingsTotal()), !extendedSettingsExpanded, sameGroup(cell, R.string.OEChatsExtendedSettings),
                        OpenExteraChatsActivity.this::toggleAllCameraSettings);
            } else if (position == pauseGroupRow) {
                int selected = pauseSelectedCount();
                cell.setTextAndCheck(getString(R.string.OEChatsPauseOnMinimize), selected > 0, pauseExpanded);
                cell.setCollapseArrow(ratio(selected, PAUSE_TOTAL), !pauseExpanded, sameGroup(cell, R.string.OEChatsPauseOnMinimize),
                        OpenExteraChatsActivity.this::toggleAllPause);
            } else if (position == premiumElementsGroupRow) {
                ConfigItem[] items = premiumElementItems();
                int selected = selectedCount(items);
                cell.setTextAndCheck(getString(R.string.PremiumElements), selected > 0, premiumElementsExpanded);
                cell.setCollapseArrow(ratio(selected, items.length), !premiumElementsExpanded, sameGroup(cell, R.string.PremiumElements),
                        OpenExteraChatsActivity.this::toggleAllPremiumElements);
            } else if (position == deleteMenuGroupRow) {
                ConfigItem[] items = deleteMenuItems();
                int selected = selectedCount(items);
                cell.setTextAndCheck(getString(R.string.DefaultDeleteMenu), selected > 0, deleteMenuExpanded);
                cell.setCollapseArrow(ratio(selected, items.length), !deleteMenuExpanded, sameGroup(cell, R.string.DefaultDeleteMenu),
                        OpenExteraChatsActivity.this::toggleAllDeleteMenu);
            } else if (position == askWhenGroupRow) {
                ConfigItem[] items = askWhenItems();
                int selected = selectedCount(items);
                cell.setTextAndCheck(getString(R.string.OEChatsAskWhen), selected > 0, true);
                cell.setCollapseArrow(ratio(selected, items.length), !askWhenExpanded, sameGroup(cell, R.string.OEChatsAskWhen),
                        OpenExteraChatsActivity.this::toggleAllAskWhen);
            } else if (position == stripTrackingGroupRow) {
                ConfigItem[] items = stripTrackingItems();
                int selected = selectedCount(items);
                cell.setTextAndCheck(getString(R.string.OEChatsStripTracking), selected > 0, true);
                cell.setCollapseArrow(ratio(selected, items.length), !stripTrackingExpanded, sameGroup(cell, R.string.OEChatsStripTracking),
                        OpenExteraChatsActivity.this::toggleAllStripTracking);
            } else if (position == hideAiGroupRow) {
                ConfigItem[] items = hideAiItems();
                int selected = selectedCount(items);
                cell.setTextAndCheck(getString(R.string.OEAppearanceHideAi), selected > 0, true);
                cell.setCollapseArrow(ratio(selected, items.length), !hideAiExpanded, sameGroup(cell, R.string.OEAppearanceHideAi),
                        OpenExteraChatsActivity.this::toggleAllHideAi);
            } else if (position == hideSettingsGroupRow) {
                ConfigItem[] items = hideSettingsItems();
                int selected = selectedCount(items);
                cell.setTextAndCheck(getString(R.string.OEAppearanceHideSettingsSections), selected > 0, hideSettingsExpanded);
                cell.setCollapseArrow(ratio(selected, items.length), !hideSettingsExpanded, sameGroup(cell, R.string.OEAppearanceHideSettingsSections),
                        OpenExteraChatsActivity.this::toggleAllHideSettings);
            }
        }

        private boolean sameGroup(TextCheckCell2 cell, int titleRes) {
            final boolean same = Integer.valueOf(titleRes).equals(cell.getTag());
            cell.setTag(titleRes);
            return same;
        }

        private void bindRoundCheck(CheckBoxCell cell, int position) {
            if (position == replyColorsRow) {
                cell.setText(getString(R.string.OEChatsReplyColors), "", ChatsConfig.replyColors.Bool(), true, true);
            } else if (position == replyEmojiRow) {
                cell.setText(getString(R.string.OEChatsReplyEmoji), "", ChatsConfig.replyEmoji.Bool(), true, true);
            } else if (position == replyBackgroundRow) {
                cell.setText(getString(R.string.OEChatsReplyBackground), "", ChatsConfig.replyBackground.Bool(), false, true);
            } else if (position == hideReactionsChannelsRow) {
                cell.setText(getString(R.string.OEChatsHideReactionsChannels), "", ChatsConfig.hideReactionsInChannels.Bool(), true, true);
            } else if (position == hideReactionsGroupsRow) {
                cell.setText(getString(R.string.OEChatsHideReactionsGroups), "", ChatsConfig.hideReactionsInGroups.Bool(), true, true);
            } else if (position == hideReactionsPrivateRow) {
                cell.setText(getString(R.string.OEChatsHideReactionsPrivate), "", ChatsConfig.hideReactionsInPrivate.Bool(), true, true);
            } else if (position == unlimitedStickersRow) {
                cell.setText(getString(R.string.OEChatsUnlimitedStickers), "", isUnlimitedRecentStickers(), true, true);
            } else if (position == unlimitedGifsRow) {
                cell.setText(getString(R.string.OEChatsUnlimitedGifs), "", NaConfig.INSTANCE.getUnlimitedSavedGifs().Bool(), false, true);
            } else if (position == quickTransitionChannelsRow) {
                cell.setText(getString(R.string.OEChatsQuickTransitionChannels), "", quickTransitionForChannels(), true, true);
            } else if (position == quickTransitionTopicsRow) {
                cell.setText(getString(R.string.OEChatsQuickTransitionTopics), "", quickTransitionForTopics(), true, true);
            } else if (position == menuCopyPhotoRow) {
                cell.setText(getString(R.string.OEChatsMenuCopyPhoto), "", NaConfig.INSTANCE.getShowCopyPhoto().Bool(), true, true);
            } else if (position == menuSaveRow) {
                cell.setText(getString(R.string.OEChatsMenuSave), "", NekoConfig.showAddToSavedMessages.Bool(), true, true);
            } else if (position == menuRepeatRow) {
                cell.setText(getString(R.string.OEChatsMenuRepeat), "", NekoConfig.showRepeat.Bool(), true, true);
            } else if (position == menuClearRow) {
                cell.setText(getString(R.string.OEChatsMenuClear), "", NekoConfig.showDeleteDownloadedFile.Bool(), true, true);
            } else if (position == menuHistoryRow) {
                cell.setText(getString(R.string.OEChatsMenuHistory), "", NekoConfig.showViewHistory.Bool(), true, true);
            } else if (position == menuReportRow) {
                cell.setText(getString(R.string.OEChatsMenuReport), "", NekoConfig.showReport.Bool(), true, true);
            } else if (position == menuDetailsRow) {
                cell.setText(getString(R.string.OEChatsMenuDetails), "", NekoConfig.showMessageDetails.Bool(), true, true);
            } else if (position == chatMenuAdminsRow) {
                cell.setText(getString(R.string.ChannelAdministrators), "", NaConfig.INSTANCE.getShortcutsAdministrators().Bool(), true, true);
            } else if (position == chatMenuRecentActionsRow) {
                cell.setText(getString(R.string.EventLog), "", NaConfig.INSTANCE.getShortcutsRecentActions().Bool(), true, true);
            } else if (position == chatMenuStatisticsRow) {
                cell.setText(getString(R.string.Statistics), "", NaConfig.INSTANCE.getShortcutsStatistics().Bool(), true, true);
            } else if (position == chatMenuPermissionsRow) {
                cell.setText(getString(R.string.ChannelPermissions), "", NaConfig.INSTANCE.getShortcutsPermissions().Bool(), true, true);
            } else if (position == chatMenuMembersRow) {
                cell.setText(getString(R.string.GroupMembers), "", NaConfig.INSTANCE.getShortcutsMembers().Bool(), true, true);
            } else if (position == chatMenuBoostRow) {
                cell.setText(getString(R.string.BoostingBoostGroupMenu), "", NaConfig.INSTANCE.getChatMenuItemBoostGroup().Bool(), true, true);
            } else if (position == chatMenuLinkedChatRow) {
                cell.setText(getString(R.string.LinkedGroupChat), "", NaConfig.INSTANCE.getChatMenuItemLinkedChat().Bool(), true, true);
            } else if (position == chatMenuToBeginningRow) {
                cell.setText(getString(R.string.ToTheBeginning), "", NaConfig.INSTANCE.getChatMenuItemToBeginning().Bool(), true, true);
            } else if (position == chatMenuGoToMessageRow) {
                cell.setText(getString(R.string.ToTheMessage), "", NaConfig.INSTANCE.getChatMenuItemGoToMessage().Bool(), true, true);
            } else if (position == chatMenuHideTitleRow) {
                cell.setText(getString(R.string.HideTitle), "", NaConfig.INSTANCE.getChatMenuItemHideTitle().Bool(), true, true);
            } else if (position == chatMenuViewDeletedRow) {
                cell.setText(getString(R.string.ViewDeleted), "", NaConfig.INSTANCE.getChatMenuItemViewDeleted().Bool(), true, true);
            } else if (position == chatMenuClearDeletedRow) {
                cell.setText(getString(R.string.ClearDeleted), "", NaConfig.INSTANCE.getChatMenuItemClearDeleted().Bool(), true, true);
            } else if (position == chatMenuDeleteOwnRow) {
                cell.setText(getString(R.string.DeleteAllFromSelf), "", NaConfig.INSTANCE.getChatMenuItemDeleteOwnMessages().Bool(), true, true);
            } else if (position == menuReactionsRow) {
                cell.setText(getString(R.string.Reactions), "", NaConfig.INSTANCE.getShowReactions().Bool(), true, true);
            } else if (position == menuReplyInPrivateRow) {
                cell.setText(getString(R.string.ReplyInPrivate), "", NaConfig.INSTANCE.getShowReplyInPrivate().Bool(), true, true);
            } else if (position == menuCopyLinkRow) {
                cell.setText(getString(R.string.CopyLink), "", NaConfig.INSTANCE.getShowCopyLink().Bool(), true, true);
            } else if (position == menuCopyFrameRow) {
                cell.setText(getString(R.string.CopyVideoFrame), "", NaConfig.INSTANCE.getShowCopyFrame().Bool(), true, true);
            } else if (position == menuCopyAsStickerRow) {
                cell.setText(getString(R.string.CopyPhotoAsSticker), "", NaConfig.INSTANCE.getShowCopyAsSticker().Bool(), true, true);
            } else if (position == menuAddToStickersRow) {
                cell.setText(getString(R.string.AddToStickers), "", NaConfig.INSTANCE.getShowAddToStickers().Bool(), true, true);
            } else if (position == menuAddToFavoritesRow) {
                cell.setText(getString(R.string.AddToFavorites), "", NaConfig.INSTANCE.getShowAddToFavorites().Bool(), true, true);
            } else if (position == menuNoQuoteForwardRow) {
                cell.setText(getString(R.string.NoQuoteForward), "", NaConfig.INSTANCE.getShowNoQuoteForward().Bool(), true, true);
            } else if (position == menuEditAndForwardRow) {
                cell.setText(getString(R.string.EditAndForward), "", NaConfig.INSTANCE.getShowEditAndForward().Bool(), true, true);
            } else if (position == menuSetReminderRow) {
                cell.setText(getString(R.string.SetReminder), "", NaConfig.INSTANCE.getShowSetReminder().Bool(), true, true);
            } else if (position == menuBookmarkRow) {
                cell.setText(getString(R.string.AddBookmark), "", NaConfig.INSTANCE.getShowAddToBookmark().Bool(), true, true);
            } else if (position == menuRepeatAsCopyRow) {
                cell.setText(getString(R.string.RepeatAsCopy), "", NaConfig.INSTANCE.getShowRepeatAsCopy().Bool(), true, true);
            } else if (position == menuTranslateRow) {
                cell.setText(getString(R.string.Translate), "", NekoConfig.showTranslate.Bool(), true, true);
            } else if (position == menuTranslateLlmRow) {
                cell.setText(getString(R.string.TranslateMessageLLM), "", NaConfig.INSTANCE.getShowTranslateMessageLLM().Bool(), true, true);
            } else if (position == menuShareRow) {
                cell.setText(getString(R.string.ShareMessages), "", NekoConfig.showShareMessages.Bool(), true, true);
            } else if (position == menuHideRow) {
                cell.setText(getString(R.string.Hide), "", NekoConfig.showMessageHide.Bool(), true, true);
            } else if (position == menuAdminActionsRow) {
                cell.setText(getString(R.string.EditAdminRights), "", NekoConfig.showAdminActions.Bool(), true, true);
            } else if (position == menuPermissionsRow) {
                cell.setText(getString(R.string.ChangePermissions), "", NekoConfig.showChangePermissions.Bool(), true, true);
            } else if (position == mediaMenuForwardRow) {
                cell.setText(getString(R.string.Forward), "", NaConfig.INSTANCE.getMediaViewerMenuItemForward().Bool(), true, true);
            } else if (position == mediaMenuNoQuoteForwardRow) {
                cell.setText(getString(R.string.NoQuoteForward), "", NaConfig.INSTANCE.getMediaViewerMenuItemNoQuoteForward().Bool(), true, true);
            } else if (position == mediaMenuCopyFrameRow) {
                cell.setText(getString(R.string.CopyVideoFrame), "", NaConfig.INSTANCE.getMediaViewerMenuItemCopyFrame().Bool(), true, true);
            } else if (position == mediaMenuCopyPhotoRow) {
                cell.setText(getString(R.string.CopyPhoto), "", NaConfig.INSTANCE.getMediaViewerMenuItemCopyPhoto().Bool(), true, true);
            } else if (position == mediaMenuProfilePhotoRow) {
                cell.setText(getString(R.string.SetProfilePhoto), "", NaConfig.INSTANCE.getMediaViewerMenuItemSetProfilePhoto().Bool(), true, true);
            } else if (position == mediaMenuQrRow) {
                cell.setText(getString(R.string.ScanQRCode), "", NaConfig.INSTANCE.getMediaViewerMenuItemScanQRCode().Bool(), true, true);
            } else if (position == actionBarReplyRow) {
                cell.setText(getString(R.string.Reply), "", NaConfig.INSTANCE.getActionBarButtonReply().Bool(), true, true);
            } else if (position == actionBarEditRow) {
                cell.setText(getString(R.string.Edit), "", NaConfig.INSTANCE.getActionBarButtonEdit().Bool(), true, true);
            } else if (position == actionBarSelectBetweenRow) {
                cell.setText(getString(R.string.SelectBetween), "", NaConfig.INSTANCE.getActionBarButtonSelectBetween().Bool(), true, true);
            } else if (position == actionBarCopyRow) {
                cell.setText(getString(R.string.Copy), "", NaConfig.INSTANCE.getActionBarButtonCopy().Bool(), true, true);
            } else if (position == actionBarForwardRow) {
                cell.setText(getString(R.string.Forward), "", NaConfig.INSTANCE.getActionBarButtonForward().Bool(), true, true);
            } else if (position == seamlessSwitchingRow) {
                cell.setText(getString(R.string.OEChatsSeamlessSwitching), "", isSeamlessSwitchingEnabled(), true, true);
            } else if (position == extendedFpsRow) {
                cell.setText(getString(R.string.OEChatsExtendedFps), "", ChatsConfig.extendedFramesPerSecond.Bool(), true, true);
            } else if (position == cameraStabilizationRow) {
                cell.setText(getString(R.string.OEChatsCameraStabilization), "", ChatsConfig.cameraStabilization.Bool(), true, true);
            } else if (position == cameraMirrorModeRow) {
                cell.setText(getString(R.string.OEChatsCameraMirrorMode), "", ChatsConfig.cameraMirrorMode.Bool(), true, true);
            } else if (position == startWithWideAngleRow) {
                cell.setText(getString(R.string.OEChatsStartWithWideAngle), "", ChatsConfig.startWithWideAngleCamera.Bool(), true, true);
            } else if (position == pauseVideoRow) {
                cell.setText(getString(R.string.OEChatsPauseVideo), "", NekoConfig.autoPauseVideo.Bool(), true, true);
            } else if (position == pauseVoiceRow) {
                cell.setText(getString(R.string.OEChatsPauseVoice), "", ChatsConfig.pauseOnMinimizeVoice.Bool(), true, true);
            } else if (position == pauseRoundRow) {
                cell.setText(getString(R.string.OEChatsPauseRound), "", ChatsConfig.pauseOnMinimizeRound.Bool(), false, true);
            } else if (position == premiumEmojiStatusRow) {
                cell.setText(getString(R.string.PremiumItemEmojiStatus), "", NaConfig.INSTANCE.getPremiumItemEmojiStatus().Bool(), true, true);
            } else if (position == premiumVideoAvatarsRow) {
                cell.setText(getString(R.string.PremiumItemVideoAvatar), "", NaConfig.INSTANCE.getPremiumItemVideoAvatar().Bool(), true, true);
            } else if (position == premiumStarReactionsRow) {
                cell.setText(getString(R.string.PremiumItemStarInReactions), "", NaConfig.INSTANCE.getPremiumItemStarInReactions().Bool(), true, true);
            } else if (position == premiumStickerEffectsRow) {
                cell.setText(getString(R.string.PremiumItemStickerEffects), "", NaConfig.INSTANCE.getPremiumItemStickerEffects().Bool(), true, true);
            } else if (position == premiumBoostsRow) {
                cell.setText(getString(R.string.PremiumItemBoosts), "", NaConfig.INSTANCE.getPremiumItemBoosts().Bool(), false, true);
            } else if (position == deleteMenuBanUsersRow) {
                cell.setText(getString(R.string.DeleteBanUsers), "", NaConfig.INSTANCE.getDefaultDeleteMenuBanUsers().Bool(), true, true);
            } else if (position == deleteMenuReportSpamRow) {
                cell.setText(getString(R.string.DeleteReportSpam), "", NaConfig.INSTANCE.getDefaultDeleteMenReportSpam().Bool(), true, true);
            } else if (position == deleteMenuDeleteAllRow) {
                cell.setText(getString(R.string.DeleteAll), "", NaConfig.INSTANCE.getDefaultDeleteMenuDeleteAll().Bool(), true, true);
            } else if (position == deleteMenuCommonGroupsRow) {
                cell.setText(getString(R.string.DoActionsInCommonGroups), "", NaConfig.INSTANCE.getDefaultDeleteMenuDoActionsInCommonGroups().Bool(), false, true);
            } else if (position == confirmAVMessageRow) {
                cell.setText(getString(R.string.OEChatsAskWhenVoiceVideo), "", NekoConfig.confirmAVMessage.Bool(), true, true);
            } else if (position == askBeforeCallRow) {
                cell.setText(getString(R.string.OEChatsAskWhenCalling), "", NekoConfig.askBeforeCall.Bool(), true, true);
            } else if (position == repeatConfirmRow) {
                cell.setText(getString(R.string.OEChatsAskWhenRepeating), "", NekoConfig.repeatConfirm.Bool(), true, true);
            } else if (position == disableClickCommandToSendRow) {
                cell.setText(getString(R.string.OEChatsAskWhenBotCommands), "", NaConfig.INSTANCE.getDisableClickCommandToSend().Bool(), true, true);
            } else if (position == stripTrackingOpenRow) {
                cell.setText(getString(R.string.OEChatsStripTrackingOnOpen), "", ChatsConfig.stripTrackingOnOpen.Bool(), true, true);
            } else if (position == stripTrackingPasteRow) {
                cell.setText(getString(R.string.OEChatsStripTrackingOnPaste), "", ChatsConfig.stripTrackingOnPaste.Bool(), true, true);
            } else if (position == hideAiEditorRow) {
                cell.setText(getString(R.string.OEAppearanceHideAiEditor), "", AppearanceConfig.hideAiEditor.Bool(), true, true);
            } else if (position == hideAiSummaryRow) {
                cell.setText(getString(R.string.OEAppearanceHideAiSummary), "", AppearanceConfig.hideMessageSummary.Bool(), true, true);
            } else if (position == hideAiIvRow) {
                cell.setText(getString(R.string.OEAppearanceHideAiIv), "", AppearanceConfig.hideIvSummary.Bool(), true, true);
            } else if (position == hideAccountsSectionRow) {
                cell.setText(getString(R.string.SettingsAccounts), "", NaConfig.INSTANCE.getHideAccountsSection().Bool(), true, true);
            } else if (position == hidePremiumSectionRow) {
                cell.setText(getString(R.string.TelegramPremium), "", NaConfig.INSTANCE.getHidePremiumSection().Bool(), true, true);
            } else if (position == hideHelpSectionRow) {
                cell.setText(getString(R.string.SettingsHelp), "", NaConfig.INSTANCE.getHideHelpSection().Bool(), false, true);
            }
            cell.setPad(1);
            // По умолчанию ячейка этого типа красит текст серым; вложенные пункты
            // должны быть того же цвета, что и обычные строки.
            cell.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
        }

        private void bindCheck(TextCheckCell cell, int position) {
            if (position == disableGreetingRow) {
                cell.setTextAndCheck(getString(R.string.OEChatsDisableGreetingSticker), NekoConfig.dontSendGreetingSticker.Bool(), false);
            } else if (position == hideKeyboardOnScrollRow) {
                cell.setTextAndCheck(getString(R.string.HideKeyboardOnChatScroll), NekoConfig.hideKeyboardOnChatScroll.Bool(), false);
            } else if (position == disableGlobalSearchRow) {
                cell.setTextAndCheck(getString(R.string.OEChatsDisableGlobalSearch), NaConfig.INSTANCE.getDisableGlobalSearch().Bool(), true);
            } else if (position == addCommaRow) {
                cell.setTextAndCheck(getString(R.string.AddCommaAfterMention), OpenExteraConfig.addCommaAfterMention.Bool(), true);
            } else if (position == hideSendAsPeerRow) {
                cell.setTextAndValueAndCheck(getString(R.string.OEChatsHideSendAsPeer),
                        getString(R.string.OEChatsHideSendAsPeerInfo),
                        NekoConfig.hideSendAsChannel.Bool(), true, true);
            } else if (position == tapToSwitchRecordRow) {
                cell.setTextAndCheck(getString(R.string.OEChatsTapToSwitchRecord), !NekoConfig.useChatAttachMediaMenu.Bool(), true);
            } else if (position == keepAttachButtonRow) {
                cell.setTextAndCheck(getString(R.string.OEChatsKeepAttachButton), ChatsConfig.keepAttachButton.Bool(), false);
            } else if (position == removeMessageTailRow) {
                cell.setTextAndCheck(getString(R.string.OEChatsRemoveMessageTail), ChatsConfig.removeMessageTail.Bool(), true);
            } else if (position == unreadCapsuleRow) {
                cell.setTextAndCheck(getString(R.string.OEChatsUnreadCapsule), ChatsConfig.unreadCapsule.Bool(), true);
            } else if (position == replaceEditedRow) {
                // В подпись подставляется локализованное «edited».
                cell.setTextAndCheck(LocaleController.formatString(R.string.OEChatsReplaceEditedWithIcon,
                        getString(R.string.EditedMessage)), NaConfig.INSTANCE.getUseEditedIcon().Bool(), true);
            } else if (position == showOnlineStatusRow) {
                cell.setTextAndCheck(getString(R.string.OEChatsShowOnlineStatus), NaConfig.INSTANCE.getShowOnlineStatus().Bool(), true);
            } else if (position == hideShareButtonRow) {
                // В подпись подставляется название кнопки «Share».
                cell.setTextAndCheck(LocaleController.formatString(R.string.OEChatsHideShareButton,
                        getString(R.string.ShareFile)), NaConfig.INSTANCE.getHideShareButtonInChannel().Bool(), true);
            } else if (position == hideGiftButtonRow) {
                cell.setTextAndCheck(getString(R.string.OEChatsHideGiftButton),
                        NaConfig.INSTANCE.getHideGiftButtonInChannel().Bool(), true);
            } else if (position == hideSearchButtonRow) {
                cell.setTextAndCheck(getString(R.string.OEChatsHideSearchButton),
                        ChatsConfig.hideChannelSearchButton.Bool(), true);
            } else if (position == hideCallButtonRow) {
                cell.setTextAndCheck(getString(R.string.OEChatsHideCallButton),
                        ChatsConfig.hideCallButton.Bool(), true);
            } else if (position == hideMoneyButtonRow) {
                cell.setTextAndCheck(LocaleController.formatString(R.string.OEChatsHideMoneyButton,
                        getString(R.string.WalletAttachMoney)), ChatsConfig.hideMoneyButton.Bool(), true);
            } else if (position == showResultsBeforeVotingRow) {
                cell.setTextAndValueAndCheck(getString(R.string.OEChatsShowResultsBeforeVoting),
                        getString(R.string.OEChatsShowResultsBeforeVotingInfo),
                        ChatsConfig.showResultsBeforeVoting.Bool(), true, true);
            } else if (position == wideChannelPostsRow) {
                cell.setTextAndCheck(getString(R.string.OEChatsWideChannelPosts),
                        ChatsConfig.wideChannelPosts.Bool(), true, true);
            } else if (position == wideFeedPostsRow) {
                cell.setTextAndCheck(getString(R.string.OEChatsWideFeedPosts),
                        ChatsConfig.wideFeedPosts.Bool(), false, true);
            } else if (position == groupedMessageMenuRow) {
                cell.setTextAndValueAndCheck(getString(R.string.GroupedMessageMenu),
                        getString(R.string.OEChatsGlassMessageMenuInfo),
                        NaConfig.INSTANCE.getGroupedMessageMenu().Bool(), true, true);
            } else if (position == rememberLastUsedCameraRow) {
                cell.setTextAndCheck(getString(R.string.OEChatsRememberLastUsedCamera),
                        ChatsConfig.rememberLastUsedCamera.Bool(), true);
            } else if (position == zoomSliderRow) {
                cell.setTextAndCheck(getString(R.string.OEChatsZoomSlider),
                        ChatsConfig.zoomSlider.Bool(), true);
            } else if (position == staticZoomRow) {
                cell.setTextAndCheck(getString(R.string.OEChatsStaticZoom), ChatsConfig.staticZoom.Bool(), false);
            } else if (position == alwaysSendHdRow) {
                cell.setTextAndCheck(getString(R.string.OEChatsAlwaysSendInHD), ChatsConfig.alwaysSendInHD.Bool(), true);
            } else if (position == hdrPhotosRow) {
                cell.setTextAndValueAndCheck(getString(R.string.OEChatsHdrPhotos),
                        getString(R.string.OEChatsHdrPhotosInfo),
                        ChatsConfig.hdrPhotos.Bool(), true, true);
            } else if (position == hideCameraTileRow) {
                cell.setTextAndCheck(getString(R.string.OEChatsHideCameraTile), ChatsConfig.hideCameraTile.Bool(), false);
            } else if (position == preferOriginalQualityRow) {
                cell.setTextAndCheck(getString(R.string.OEChatsPreferOriginalQuality), ChatsConfig.preferOriginalQuality.Bool(), true);
            } else if (position == swipeToPipRow) {
                cell.setTextAndCheck(getString(R.string.OEChatsSwipeToPip), ChatsConfig.swipeToPip.Bool(), true);
            } else if (position == unmuteWithVolumeButtonsRow) {
                cell.setTextAndCheck(getString(R.string.OEChatsUnmuteWithVolumeButtons),
                        ChatsConfig.unmuteWithVolumeButtons.Bool(), true);
            } else if (position == dontAutoplayWidgetsRow) {
                cell.setTextAndCheck(getString(R.string.OEChatsDontAutoplayWidgets),
                        ChatsConfig.dontAutoplayWidgets.Bool(), true);
            } else if (position == disableTrendingRow) {
                cell.setTextAndCheck(getString(R.string.DisableTrending), NekoConfig.disableTrending.Bool(), true);
            } else if (position == hideGroupStickerRow) {
                cell.setTextAndCheck(getString(R.string.hideGroupSticker), NekoConfig.hideGroupSticker.Bool(), true);
            } else if (position == lockedEmojiAsStickerRow) {
                cell.setTextAndValueAndCheck(getString(R.string.SendLockedCustomEmojiAsSticker),
                        getString(R.string.SendLockedCustomEmojiAsStickerInfo),
                        NaConfig.INSTANCE.getSendLockedCustomEmojiAsSticker().Bool(), true, true);
            } else if (position == deleteChatForBothSidesRow) {
                cell.setTextAndCheck(getString(R.string.DeleteChatForBothSides), NaConfig.INSTANCE.getDeleteChatForBothSides().Bool(), true);
            } else if (position == dateOfForwardedMsgRow) {
                cell.setTextAndCheck(getString(R.string.DateOfForwardedMsg), NaConfig.INSTANCE.getDateOfForwardedMsg().Bool(), true);
            } else if (position == showTimeHintRow) {
                cell.setTextAndCheck(getString(R.string.ShowTimeHint), NaConfig.INSTANCE.getShowTimeHint().Bool(), true);
            } else if (position == rememberAllRepliesRow) {
                cell.setTextAndCheck(getString(R.string.rememberAllBackMessages), NekoConfig.rememberAllBackMessages.Bool(), true);
            } else if (position == dontScrollOnSendRow) {
                cell.setTextAndCheck(getString(R.string.DontScrollOnSend), NekoConfig.dontScrollOnSend.Bool(), false);
            } else if (position == fixLinkPreviewRow) {
                cell.setTextAndValueAndCheck(getString(R.string.FixLinkPreview), "x.com → fixupx.com",
                        NaConfig.INSTANCE.getFixLinkPreview().Bool(), false, true);
            } else if (position == disableLinkPreviewRow) {
                cell.setTextAndCheck(getString(R.string.DisableLinkPreviewByDefault), NekoConfig.disableLinkPreviewByDefault.Bool(), true);
            } else if (position == disableInstantCameraRow) {
                cell.setTextAndCheck(getString(R.string.DisableInstantCamera), NekoConfig.disableInstantCamera.Bool(), true);
            } else if (position == saveCameraToGalleryRow) {
                cell.setTextAndCheck(getString(R.string.SaveCameraToGallery), NekoConfig.saveCameraToGallery.Bool(), false);
            } else if (position == showSmallGifRow) {
                cell.setTextAndCheck(getString(R.string.ShowSmallGIF), NaConfig.INSTANCE.getShowSmallGIF().Bool(), false);
            } else if (position == dontAutoPlayNextVoiceRow) {
                cell.setTextAndCheck(getString(R.string.DontAutoPlayNextVoice), NaConfig.INSTANCE.getDontAutoPlayNextVoice().Bool(), true);
            } else if (position == disableProximityEventsRow) {
                cell.setTextAndCheck(getString(R.string.DisableProximityEvents), NekoConfig.disableProximityEvents.Bool(), false);
            } else if (position == enhancedVideoBitrateRow) {
                cell.setTextAndCheck(getString(R.string.EnhancedVideoBitrate), NaConfig.INSTANCE.getEnhancedVideoBitrate().Bool(), true);
            } else if (position == voiceEnhancementsRow) {
                cell.setTextAndCheck(getString(R.string.NoiseSuppressAndVoiceEnhance),
                        NaConfig.INSTANCE.getNoiseSuppressAndVoiceEnhance().Bool(), true);
            } else if (position == hideActionBarStatusRow) {
                cell.setTextAndCheck(getString(R.string.OEAppearanceHideActionBarStatus), AppearanceConfig.hideActionBarStatus.Bool(), true);
            } else if (position == hideFloatingButtonRow) {
                cell.setTextAndCheck(getString(R.string.OEAppearanceHideFloatingButton),
                        NaConfig.INSTANCE.getDisableDialogsFloatingButton().Bool(), true);
            } else if (position == hideSearchBarRow) {
                cell.setTextAndCheck(getString(R.string.OEAppearanceHideSearchBar), NaConfig.INSTANCE.getHideDialogsSearchField().Bool(), true);
            } else if (position == hideAllChatsRow) {
                cell.setTextAndCheck(LocaleController.formatString(R.string.OEAppearanceHideAllChats,
                        getString(R.string.FilterAllChats)), NekoConfig.hideAllTab.Bool(), false);
            }
        }

        private void bindText(TextCell cell, int position) {
            if (position == stickersSectionRow) {
                cell.setTextAndIcon(getString(R.string.OEChatsStickersAndEmoji), R.drawable.msg_sticker, true);
            } else if (position == menusRow) {
                cell.setTextAndIcon(getString(R.string.OEChatsMenus), R.drawable.msg_list, true);
            } else if (position == mediaRow) {
                cell.setTextAndIcon(getString(R.string.OEChatsMedia), R.drawable.msg_photos, true);
            } else if (position == hidingRow) {
                cell.setTextAndIcon(getString(R.string.OEAppearanceHiding), R.drawable.msg_archive_hide, false);
            }
            cell.setImageLeft(21);
            cell.setOffsetFromImage(71);
        }

        private void bindSettings(TextSettingsCell cell, int position) {
            if (position == inlineMathSettingsRow) {
                cell.setTextAndValue(getString(R.string.OEInlineTitle),
                        getString(ChatsConfig.inlineMathResult.Bool() ? R.string.NotificationsOn : R.string.NotificationsOff), true);
            } else if (position == textStyleRow) {
                cell.setText(getString(R.string.TextStyle), true);
            } else if (position == trackingFilterRow) {
                String updated = LinkCleaner.lastUpdated();
                cell.setTextAndValue(getString(R.string.OEChatsTrackingFilter),
                        updated == null ? "AdGuard" : LocaleController.formatString(R.string.OEChatsTrackingFilterValue, updated), false);
            } else if (position == doubleTapIncomingRow) {
                cell.setTextAndValue(getString(R.string.DoubleTapIncoming),
                        DoubleTap.doubleTapActionMap.get(NaConfig.INSTANCE.getDoubleTapAction().Int()), true);
            } else if (position == doubleTapOutgoingRow) {
                cell.setTextAndValue(getString(R.string.DoubleTapOutgoing),
                        DoubleTap.doubleTapActionMap.get(NaConfig.INSTANCE.getDoubleTapActionOut().Int()), doubleTapReactionRow != -1);
            } else if (position == stickerTimeRow) {
                CharSequence[] options = stickerTimeOptions();
                cell.setTextAndValue(getString(R.string.OEChatsStickerTime),
                        options[clampIndex(ChatsConfig.stickerTimeMode(), options.length)], true);
            } else if (position == bottomButtonRow) {
                CharSequence[] options = bottomButtonOptions();
                cell.setTextAndValue(getString(R.string.OEChatsBottomButton),
                        options[clampIndex(ChatsConfig.bottomButton(), options.length)], false);
            } else if (position == cameraTypeRow) {
                CharSequence[] options = cameraTypeOptions();
                cell.setTextAndValue(getString(R.string.OEChatsCameraType),
                        options[clampIndex(cameraTypeIndex(), options.length)], true);
            } else if (position == videoMessagesCameraRow) {
                CharSequence[] options = videoMessagesCameraOptions();
                cell.setTextAndValue(getString(R.string.CameraInVideoMessages),
                        options[clampIndex(NaConfig.INSTANCE.getCameraInVideoMessages().Int(), options.length)], true);
            } else if (position == doubleTapSeekDurationRow) {
                CharSequence[] options = seekDurationOptions();
                cell.setTextAndValue(getString(R.string.OEChatsDoubleTapSeekDuration),
                        options[clampIndex(ChatsConfig.doubleTapSeekDuration.Int(), options.length)], true);
            } else if (position == videoPlayerDecoderRow) {
                CharSequence[] options = videoPlayerDecoderOptions();
                cell.setTextAndValue(getString(R.string.VideoPlayerDecoder),
                        options[clampIndex(NaConfig.INSTANCE.getPlayerDecoder().Int(), options.length)], true);
            } else if (position == searchHashtagChatRow) {
                CharSequence[] options = searchHashtagPageOptions();
                cell.setTextAndValue(getString(R.string.SearchHashtagDefaultPageChat),
                        options[clampIndex(NaConfig.INSTANCE.getSearchHashtagDefaultPageChat().Int(), options.length)], true);
            } else if (position == searchHashtagChannelRow) {
                CharSequence[] options = searchHashtagPageOptions();
                cell.setTextAndValue(getString(R.string.SearchHashtagDefaultPageChannel),
                        options[clampIndex(NaConfig.INSTANCE.getSearchHashtagDefaultPageChannel().Int(), options.length)], false);
            } else if (position == openLinkConfirmationRow) {
                cell.setTextAndValue(getString(R.string.OEChatsOpenLinkConfirmation),
                        openLinkConfirmationOptions()[openLinkConfirmation()], true);
            } else if (position == transcribeProviderRow) {
                CharSequence[] options = transcribeProviderOptions();
                boolean hasSubRow = cloudflareCredentialsRow != -1 || geminiApiKeyRow != -1
                        || openAiCredentialsRow != -1 || voskModelsRow != -1 || systemSttServiceRow != -1;
                cell.setTextAndValue(getString(R.string.TranscribeProviderShort),
                        options[clampIndex(NaConfig.INSTANCE.getTranscribeProvider().Int(), options.length)], hasSubRow);
            } else if (position == cloudflareCredentialsRow) {
                cell.setText(getString(R.string.CloudflareCredentials), false);
            } else if (position == geminiApiKeyRow) {
                cell.setText(getString(R.string.LlmProviderGeminiKey), false);
            } else if (position == openAiCredentialsRow) {
                cell.setText(getString(R.string.TranscribeProviderOpenAI), false);
            } else if (position == voskModelsRow) {
                cell.setText(getString(R.string.VoskModelsShort), false);
            } else if (position == systemSttServiceRow) {
                cell.setTextAndValue(getString(R.string.SystemSttService), getSystemSttServiceLabel(), false);
            } else if (position == hideStoriesRow) {
                cell.setTextAndValue(getString(R.string.OEAppearanceStories), storiesOptions()[storiesIndex()], true);
            }
        }

        private void bindInfo(TextInfoPrivacyCell cell, int position) {
            boolean bottom = position == rowCount - 1;
            cell.setFixedSize(0);
            if (position == linkConfirmationsDividerRow) {
                cell.setText(getString(R.string.OEChatsStripTrackingInfo));
            } else if (position == cameraDividerRow) {
                cell.setText(getString(R.string.OEChatsStaticZoomInfo));
            } else if (position == playbackDividerRow) {
                cell.setText(getString(R.string.OEChatsPauseOnMinimizeInfo));
            }
            cell.setBackground(Theme.getThemedDrawable(mContext,
                    bottom ? R.drawable.greydivider_bottom : R.drawable.greydivider,
                    Theme.key_windowBackgroundGrayShadow));
        }

        @Override
        public int getItemViewType(int position) {
            if (position == stickerSizeRow) return TYPE_STICKER_SIZE;
            if (position == stickerShapeRow) return TYPE_STICKER_SHAPE;
            if (position == doubleTapRow) return TYPE_DOUBLE_TAP;
            if (position == wideChannelPostsPreviewRow) return TYPE_WIDE_CHANNEL_PREVIEW;
            if (position == doubleTapReactionRow) return TYPE_SET_REACTION;
            if (isHeader(position)) return TYPE_HEADER;
            if (isInfoDivider(position)) return TYPE_INFO_PRIVACY;
            if (isDivider(position)) return TYPE_SHADOW;
            if (position == stickersSectionRow || position == menusRow || position == mediaRow || position == hidingRow) {
                return TYPE_TEXT;
            }
            if (isGroupHeader(position)) return TYPE_EXPANDABLE_SWITCH;
            if (groupHeaderFor(position) != -1) return TYPE_ROUND_CHECK;
            if (isSettings(position)) return TYPE_SETTINGS;
            return TYPE_CHECK;
        }

        private boolean isInfoDivider(int position) {
            return position == linkConfirmationsDividerRow
                    || position == cameraDividerRow
                    || position == playbackDividerRow;
        }

        private boolean isHeader(int position) {
            return position == stickerShapeHeaderRow
                    || position == linksHeaderRow
                    || position == stickersHeaderRow || position == doubleTapHeaderRow
                    || position == chatsHeaderRow || position == messagesHeaderRow
                    || position == channelPostsHeaderRow
                    || position == cameraHeaderRow
                    || position == photoHeaderRow || position == videosHeaderRow
                    || position == linkConfirmationsHeaderRow || position == transcribeHeaderRow
                    || position == inputHeaderRow || position == searchHeaderRow
                    || position == buttonsHeaderRow || position == menusHeaderRow
                    || position == playbackHeaderRow || position == voiceHeaderRow
                    || position == hidingChatListHeaderRow || position == hidingChatsHeaderRow
                    || position == hidingStickersHeaderRow || position == hidingAiHeaderRow
                    || position == hidingSettingsHeaderRow;
        }

        private boolean isDivider(int position) {
            return position == stickerSizeDividerRow || position == stickerShapeDividerRow
                    || position == linksDividerRow || position == stickersDividerRow
                    || position == doubleTapDividerRow || position == chatsDividerRow
                    || position == messagesDividerRow
                    || position == channelPostsDividerRow
                    || position == cameraDividerRow || position == photoDividerRow
                    || position == videosDividerRow || position == linkConfirmationsDividerRow
                    || position == transcribeDividerRow
                    || position == inputDividerRow || position == searchDividerRow
                    || position == buttonsDividerRow || position == menusDividerRow
                    || position == playbackDividerRow || position == voiceDividerRow
                    || position == hidingChatListDividerRow || position == hidingChatsDividerRow
                    || position == hidingStickersDividerRow || position == hidingAiDividerRow
                    || position == hidingSettingsDividerRow;
        }

        private boolean isGroupHeader(int position) {
            return position == repliesGroupRow || position == hideReactionsGroupRow
                    || position == unlimitedGroupRow
                    || position == quickTransitionGroupRow || position == chatMenuGroupRow
                    || position == messageMenuGroupRow
                    || position == mediaViewerMenuGroupRow || position == actionBarButtonsGroupRow
                    || position == extendedSettingsGroupRow || position == pauseGroupRow
                    || position == premiumElementsGroupRow || position == deleteMenuGroupRow
                    || position == askWhenGroupRow || position == stripTrackingGroupRow
                    || position == hideAiGroupRow || position == hideSettingsGroupRow;
        }

        private boolean isSettings(int position) {
            return position == inlineMathSettingsRow || position == doubleTapIncomingRow || position == doubleTapOutgoingRow
                    || position == bottomButtonRow || position == cameraTypeRow || position == stickerTimeRow
                    || position == videoMessagesCameraRow || position == doubleTapSeekDurationRow
                    || position == videoPlayerDecoderRow
                    || position == searchHashtagChatRow || position == searchHashtagChannelRow
                    || position == openLinkConfirmationRow || position == transcribeProviderRow
                    || position == cloudflareCredentialsRow || position == geminiApiKeyRow
                    || position == openAiCredentialsRow || position == voskModelsRow
                    || position == systemSttServiceRow
                    || position == textStyleRow || position == trackingFilterRow
                    || position == hideStoriesRow;
        }
    }
}
