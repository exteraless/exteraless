package app.exteraless.settings;

import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.radolyn.ayugram.database.AyuData;
import com.radolyn.ayugram.messages.AyuMessagesController;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.tl.TL_account;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.CheckBoxCell;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextCheckCell2;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ColorPicker;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import app.exteraless.backup.AyuDatabaseImport;
import app.exteraless.drawer.MainMenuItem;
import app.exteraless.drawer.MainMenuLayout;
import app.exteraless.general.GeneralConfig;
import app.exteraless.pillstack.PillStackConfig;
import app.exteraless.pillstack.PillType;
import app.exteraless.privacy.BotAccountRouter;
import tw.nekomimi.nekogram.NekoConfig;
import tw.nekomimi.nekogram.config.ConfigItem;
import tw.nekomimi.nekogram.filters.AyuFilter;
import tw.nekomimi.nekogram.filters.RegexFiltersSettingActivity;
import tw.nekomimi.nekogram.helpers.PasscodeHelper;
import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;
import tw.nekomimi.nekogram.settings.GhostModeActivity;
import tw.nekomimi.nekogram.settings.NekoPasscodeSettingsActivity;
import tw.nekomimi.nekogram.ui.cells.HeaderCell;
import xyz.nextalone.nagram.NaConfig;

public class OpenExteraAyuMomentsActivity extends BaseNekoSettingsActivity {

    private static final int TYPE_EXPANDABLE_SWITCH = 104;
    private static final int TYPE_ROUND_CHECK = 105;
    private static final int SAVE_DELETED_SCOPE_TOTAL = 5;
    private static final int SAVE_MEDIA_TOTAL = 5;
    private static final int DATABASE_IMPORT_REQUEST_CODE = 41;

    /** Булевы функции секции; режим призрака гасится отдельно — он не один ConfigItem. */
    private static final ConfigItem[] AYU_FEATURE_CONFIGS = {
            NaConfig.INSTANCE.getRegexFiltersEnabled(),
            NaConfig.INSTANCE.getRegexFiltersEnableInChats(),
            NaConfig.INSTANCE.getSaveLocalLastSeen(),
            NaConfig.INSTANCE.getSaveReadDate(),
            NaConfig.INSTANCE.getEnableSaveDeletedMessages(),
            NaConfig.INSTANCE.getEnableSaveEditsHistory(),
            NaConfig.INSTANCE.getSaveInArchivedChats(),
            NaConfig.INSTANCE.getMessageSavingSaveMedia(),
            NaConfig.INSTANCE.getSaveDeletedMessageForBotUser(),
            NaConfig.INSTANCE.getSaveDeletedMessageForBot(),
            NaConfig.INSTANCE.getReplyToDeletedAsQuote(),
            NaConfig.INSTANCE.getTranslucentDeletedMessages(),
            NaConfig.INSTANCE.getUseDeletedIcon(),
            NaConfig.INSTANCE.getForwardProtectedAsCopy(),
            NaConfig.INSTANCE.getAskBeforeOpeningStory(),
            NaConfig.INSTANCE.getGhostScheduledSend(),
            NaConfig.INSTANCE.getSilentMessageByDefault(),
            NekoConfig.showGhostInDrawer,
            NekoConfig.showGhostModeStatus,
    };

    private int headerRow;
    private int ghostRow;
    private int ghostDividerRow;
    private int savingHeaderRow;
    private int savingDividerRow;
    private int deletedHeaderRow;
    private int deletedDividerRow;
    private int activityHeaderRow;
    private int activityDividerRow;
    private int filtersHeaderRow;
    private int filtersDividerRow;
    private int protectionHeaderRow;
    private int hidePhoneRow;
    private int falseBottomRow;
    private int sensitiveContentRow;
    private int botPrivacyAccountRow;
    private int protectionInfoRow;
    private int databaseHeaderRow;
    private int regexRow;
    private int saveLastSeenRow;
    private int saveReadDateRow;
    private int saveDeletedRow;
    private int saveDeletedScopeRow;
    private boolean saveDeletedScopeExpanded;
    private int saveEditsRow;
    private int deletedExceptionsModeRow;
    private int editedExceptionsModeRow;
    private int saveInArchivedRow;
    private int saveMediaRow;
    private int saveMediaPrivateChatsRow;
    private int saveMediaPublicChannelsRow;
    private int saveMediaPrivateChannelsRow;
    private int saveMediaPublicGroupsRow;
    private int saveMediaPrivateGroupsRow;
    private boolean saveMediaExpanded;
    private int botUserRow;
    private int botChatRow;
    private int saveDeletedPrivateRow;
    private int saveDeletedGroupsRow;
    private int saveDeletedChannelsRow;
    private int replyToDeletedRow;
    private int translucentRow;
    private int deletedIconRow;
    private int deletedMarkRow;
    private int deletedMarkColorRow;
    private int forwardProtectedRow;
    private int exportDbRow;
    private int importDbRow;
    private int disableAllRow;
    private int clearDbRow;
    private int dividerRow;

    private boolean sensitiveEnabled;
    private boolean sensitiveCanChange;

    public OpenExteraAyuMomentsActivity() {
        super();
    }

    @Override
    public boolean onFragmentCreate() {
        GeneralConfig.init();
        AyuData.loadSizes(this::refreshAyuDataSize);
        return super.onFragmentCreate();
    }

    @Override
    public void onResume() {
        updateRows();
        super.onResume();
        checkSensitiveContent();
    }

    @Override
    protected List<CollapsibleGroup> collapsibleGroups() {
        return Arrays.asList(
                new CollapsibleGroup(() -> saveDeletedScopeExpanded, expanded -> saveDeletedScopeExpanded = expanded),
                new CollapsibleGroup(() -> saveMediaExpanded, expanded -> saveMediaExpanded = expanded));
    }

    @Override
    protected void updateRows() {
        super.updateRows();

        headerRow = addRow("ayuHeader");
        ghostRow = addRow("ayuGhost");
        ghostDividerRow = addRow();

        boolean saveDeleted = NaConfig.INSTANCE.getEnableSaveDeletedMessages().Bool();
        boolean saveEdits = NaConfig.INSTANCE.getEnableSaveEditsHistory().Bool();
        saveDeletedScopeRow = saveMediaRow = botUserRow = botChatRow = translucentRow = -1;
        deletedExceptionsModeRow = editedExceptionsModeRow = saveInArchivedRow = -1;
        saveDeletedPrivateRow = saveDeletedGroupsRow = saveDeletedChannelsRow = -1;
        replyToDeletedRow = deletedIconRow = deletedMarkRow = deletedMarkColorRow = -1;
        saveMediaPrivateChatsRow = saveMediaPublicChannelsRow = saveMediaPrivateChannelsRow = -1;
        saveMediaPublicGroupsRow = saveMediaPrivateGroupsRow = -1;
        deletedHeaderRow = deletedDividerRow = -1;

        savingHeaderRow = addRow("ayuSavingHeader");
        saveDeletedRow = addRow(NaConfig.INSTANCE.getEnableSaveDeletedMessages().getKey());
        if (saveDeleted) {
            saveDeletedScopeRow = addRow("OEAyuWhereToSave");
            if (saveDeletedScopeExpanded) {
                saveDeletedPrivateRow = addRow(NaConfig.INSTANCE.getSaveDeletedInPrivateChats().getKey());
                saveDeletedGroupsRow = addRow(NaConfig.INSTANCE.getSaveDeletedInGroups().getKey());
                saveDeletedChannelsRow = addRow(NaConfig.INSTANCE.getSaveDeletedInChannels().getKey());
                botUserRow = addRow(NaConfig.INSTANCE.getSaveDeletedMessageForBotUser().getKey());
                botChatRow = addRow(NaConfig.INSTANCE.getSaveDeletedMessageForBot().getKey());
            }
            deletedExceptionsModeRow = addRow(NaConfig.INSTANCE.getSaveDeletedExceptionsMode().getKey());
        }
        saveEditsRow = addRow(NaConfig.INSTANCE.getEnableSaveEditsHistory().getKey());
        if (saveEdits) {
            editedExceptionsModeRow = addRow(NaConfig.INSTANCE.getSaveEditedExceptionsMode().getKey());
        }
        if (saveDeleted || saveEdits) {
            saveInArchivedRow = addRow("saveInArchived");
        }
        if (saveDeleted) {
            saveMediaRow = addRow(NaConfig.INSTANCE.getMessageSavingSaveMedia().getKey());
            if (saveMediaExpanded) {
                saveMediaPrivateChatsRow = addRow("MessageSavingSaveMediaInPrivateChats",
                        NaConfig.INSTANCE.getSaveMediaInPrivateChats().getKey());
                saveMediaPublicChannelsRow = addRow("MessageSavingSaveMediaInPublicChannels",
                        NaConfig.INSTANCE.getSaveMediaInPublicChannels().getKey());
                saveMediaPrivateChannelsRow = addRow("MessageSavingSaveMediaInPrivateChannels",
                        NaConfig.INSTANCE.getSaveMediaInPrivateChannels().getKey());
                saveMediaPublicGroupsRow = addRow("MessageSavingSaveMediaInPublicGroups",
                        NaConfig.INSTANCE.getSaveMediaInPublicGroups().getKey());
                saveMediaPrivateGroupsRow = addRow("MessageSavingSaveMediaInPrivateGroups",
                        NaConfig.INSTANCE.getSaveMediaInPrivateGroups().getKey());
            }
        }
        savingDividerRow = addRow();

        if (saveDeleted) {
            deletedHeaderRow = addRow("ayuDeletedHeader");
            replyToDeletedRow = addRow(NaConfig.INSTANCE.getReplyToDeletedAsQuote().getKey());
            translucentRow = addRow(NaConfig.INSTANCE.getTranslucentDeletedMessages().getKey());
            deletedIconRow = addRow(NaConfig.INSTANCE.getUseDeletedIcon().getKey());
            if (!NaConfig.INSTANCE.getUseDeletedIcon().Bool()) {
                deletedMarkRow = addRow(NaConfig.INSTANCE.getCustomDeletedMark().getKey());
            }
            deletedMarkColorRow = addRow(NaConfig.INSTANCE.getDeletedMarkColor().getKey());
            deletedDividerRow = addRow();
        }

        activityHeaderRow = addRow("ayuActivityHeader");
        saveLastSeenRow = addRow(NaConfig.INSTANCE.getSaveLocalLastSeen().getKey());
        saveReadDateRow = addRow(NaConfig.INSTANCE.getSaveReadDate().getKey());
        activityDividerRow = addRow();

        filtersHeaderRow = addRow("ayuFiltersHeader");
        regexRow = addRow(NaConfig.INSTANCE.getRegexFiltersEnabled().getKey());
        forwardProtectedRow = addRow(NaConfig.INSTANCE.getForwardProtectedAsCopy().getKey());
        filtersDividerRow = addRow();

        protectionHeaderRow = addRow("ayuProtectionHeader");
        hidePhoneRow = addRow("hidePhone", "OEGeneralHidePhone");
        falseBottomRow = PasscodeHelper.isSettingsHidden()
                ? -1
                : addRow("OEPrivacyFalseBottom", "falseBottom");
        sensitiveContentRow = addRow("sensitiveDisableFiltering", "SensitiveDisableFiltering");
        botPrivacyAccountRow = addRow("botPrivacyAccount", "OEBotPrivacyAccount");
        protectionInfoRow = addRow();

        databaseHeaderRow = addRow("ayuDatabaseHeader");
        exportDbRow = addRow("databaseExport");
        importDbRow = addRow("databaseImport");
        clearDbRow = addRow("ayuClearDatabase");
        disableAllRow = addRow("ayuDisableAll");
        dividerRow = addRow();
    }

    @Override
    protected String getActionBarTitle() {
        return getString(R.string.OpenExteraPrivacy);
    }

    @Override
    public int getSearchGuid() {
        return 27000;
    }

    @Override
    public int getSearchIcon() {
        return R.drawable.ayu_ghost;
    }

    @Override
    public String getSearchPrefix() {
        return "OEAyu";
    }

    @Override
    protected String getKey() {
        return "exteraless_ayumoments";
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new ListAdapter(context);
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (position == ghostRow) {
            presentFragment(new GhostModeActivity());
        } else if (position == regexRow) {
            // Как в эталоне: тап по тексту ведёт в список фильтров, тап по переключателю — включает.
            boolean onSwitch = LocaleController.isRTL
                    ? x <= AndroidUtilities.dp(76)
                    : x >= view.getMeasuredWidth() - AndroidUtilities.dp(76);
            if (onSwitch) {
                toggleAyuConfig(view, NaConfig.INSTANCE.getRegexFiltersEnabled(), false);
                if (view instanceof TextCheckCell) {
                    ((TextCheckCell) view).setValueText(regexFiltersStatus());
                }
            } else {
                presentFragment(new RegexFiltersSettingActivity());
            }
        } else if (position == saveLastSeenRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getSaveLocalLastSeen(), false);
        } else if (position == saveReadDateRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getSaveReadDate(), false);
        } else if (position == saveDeletedRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getEnableSaveDeletedMessages(), true);
        } else if (position == saveDeletedScopeRow) {
            saveDeletedScopeExpanded = !saveDeletedScopeExpanded;
            rebuildRowsAndNotify();
        } else if (position == saveDeletedPrivateRow) {
            toggleSaveDeletedScopeKind(view, NaConfig.INSTANCE.getSaveDeletedInPrivateChats());
        } else if (position == saveDeletedGroupsRow) {
            toggleSaveDeletedScopeKind(view, NaConfig.INSTANCE.getSaveDeletedInGroups());
        } else if (position == saveDeletedChannelsRow) {
            toggleSaveDeletedScopeKind(view, NaConfig.INSTANCE.getSaveDeletedInChannels());
        } else if (position == botUserRow) {
            toggleSaveDeletedScopeKind(view, NaConfig.INSTANCE.getSaveDeletedMessageForBotUser());
        } else if (position == botChatRow) {
            toggleSaveDeletedScopeKind(view, NaConfig.INSTANCE.getSaveDeletedMessageForBot());
        } else if (position == deletedExceptionsModeRow) {
            showSaveExceptionsModeDialog(NaConfig.INSTANCE.getSaveDeletedExceptionsMode(), deletedExceptionsModeRow);
        } else if (position == saveEditsRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getEnableSaveEditsHistory(), true);
        } else if (position == editedExceptionsModeRow) {
            showSaveExceptionsModeDialog(NaConfig.INSTANCE.getSaveEditedExceptionsMode(), editedExceptionsModeRow);
        } else if (position == saveInArchivedRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getSaveInArchivedChats(), false);
        } else if (position == saveMediaRow) {
            saveMediaExpanded = !saveMediaExpanded;
            rebuildRowsAndNotify();
        } else if (position == saveMediaPrivateChatsRow) {
            toggleSaveMediaKind(view, NaConfig.INSTANCE.getSaveMediaInPrivateChats());
        } else if (position == saveMediaPublicChannelsRow) {
            toggleSaveMediaKind(view, NaConfig.INSTANCE.getSaveMediaInPublicChannels());
        } else if (position == saveMediaPrivateChannelsRow) {
            toggleSaveMediaKind(view, NaConfig.INSTANCE.getSaveMediaInPrivateChannels());
        } else if (position == saveMediaPublicGroupsRow) {
            toggleSaveMediaKind(view, NaConfig.INSTANCE.getSaveMediaInPublicGroups());
        } else if (position == saveMediaPrivateGroupsRow) {
            toggleSaveMediaKind(view, NaConfig.INSTANCE.getSaveMediaInPrivateGroups());
        } else if (position == replyToDeletedRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getReplyToDeletedAsQuote(), false);
        } else if (position == translucentRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getTranslucentDeletedMessages(), false);
        } else if (position == deletedIconRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getUseDeletedIcon(), true);
        } else if (position == deletedMarkRow) {
            showDeletedMarkDialog();
        } else if (position == deletedMarkColorRow) {
            showDeletedMarkColorPicker();
        } else if (position == forwardProtectedRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getForwardProtectedAsCopy(), false);
        } else if (position == hidePhoneRow) {
            boolean enabled = NekoConfig.hidePhone.toggleConfigBool();
            if (view instanceof TextCheckCell) {
                ((TextCheckCell) view).setChecked(enabled);
            }
            getNotificationCenter().postNotificationName(NotificationCenter.mainUserInfoChanged);
            if (getParentLayout() != null) {
                getParentLayout().rebuildAllFragmentViews(false, false);
            }
        } else if (position == falseBottomRow) {
            presentFragment(new NekoPasscodeSettingsActivity());
        } else if (position == sensitiveContentRow) {
            toggleSensitiveContent(view);
        } else if (position == botPrivacyAccountRow) {
            showBotPrivacyDialog();
        } else if (position == exportDbRow) {
            AyuData.exportAyuDatabase(this);
        } else if (position == importDbRow) {
            openDatabasePicker();
        } else if (position == disableAllRow) {
            showDisableAllDialog();
        } else if (position == clearDbRow) {
            showClearAyuDatabaseDialog();
        }
    }

    /**
     * Убирает быстрые переключатели призрака. Раскладку меню трогаем только если она
     * уже своя: пункта нет в раскладке по умолчанию, а запись без нужды сделала бы
     * её кастомной и заморозила текущий состав.
     */
    private void removeGhostShortcuts() {
        PillStackConfig.setPillActive(PillType.GHOST.id, false);
        PillStackConfig.savePillsLayout();

        final int ghostId = MainMenuItem.GHOST_MODE.getId();
        final ArrayList<Integer> layout = MainMenuLayout.getLayoutMutable();
        if (layout.remove((Integer) ghostId)) {
            final ArrayList<Integer> hidden = MainMenuLayout.getHiddenItemsMutable();
            if (!hidden.contains(ghostId)) {
                hidden.add(ghostId);
            }
            MainMenuLayout.save(layout, hidden);
        }
    }

    private void openDatabasePicker() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("*/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(intent, DATABASE_IMPORT_REQUEST_CODE);
        } catch (Exception e) {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.error, getString(R.string.ErrorOccurred)).show();
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode != DATABASE_IMPORT_REQUEST_CODE) {
            super.onActivityResultFragment(requestCode, resultCode, data);
            return;
        }
        if (resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
            AyuDatabaseImport.importFromUri(this, data.getData());
        }
    }

    private void showDisableAllDialog() {
        Context context = getParentActivity();
        if (context == null) {
            return;
        }
        new AlertDialog.Builder(context, getResourceProvider())
                .setTitle(getString(R.string.OEGeneralAyuMomentsDisableAll))
                .setMessage(getString(R.string.AreYouSure))
                .setPositiveButton(getString(R.string.OK), (dialog, which) -> disableAllFeatures())
                .setNegativeButton(getString(R.string.Cancel), (d, w) -> d.dismiss())
                .makeRed(AlertDialog.BUTTON_POSITIVE)
                .show();
    }

    private void disableAllFeatures() {
        for (ConfigItem config : AYU_FEATURE_CONFIGS) {
            if (config.Bool()) {
                config.setConfigBool(false);
            }
        }
        // Через toggle, а не setGhostMode: он же отправляет пакет онлайна,
        // без которого мы останемся невидимыми уже без своего ведома.
        if (NekoConfig.isGhostModeActive()) {
            NekoConfig.toggleGhostMode();
        }
        NotificationCenter.getInstance(currentAccount)
                .postNotificationName(NotificationCenter.mainUserInfoChanged);
        removeGhostShortcuts();
        rebuildRowsAndNotify();
    }

    private void rebuildRowsAndNotify() {
        updateRows();
        if (listAdapter != null) {
            listAdapter.notifyDataSetChanged();
        }
    }

    /** Заголовок берётся из ключа настройки — так же, как это делают ячейки NagramX. */
    private void bindAyuCheck(TextCheckCell cell, ConfigItem config, boolean divider) {
        cell.setTextAndCheck(getString(config.getKey()), config.Bool(), divider);
    }

    /** Переключает пункт AyuMoments; rebuild нужен там, где от него зависит состав строк. */
    private void toggleAyuConfig(View view, ConfigItem config, boolean affectsRows) {
        boolean enabled = config.toggleConfigBool();
        if (view instanceof TextCheckCell) {
            ((TextCheckCell) view).setChecked(enabled);
        }
        if (affectsRows) {
            rebuildRowsAndNotify();
        }
    }

    private void toggleSaveDeletedScopeKind(View view, ConfigItem config) {
        boolean enabled = config.toggleConfigBool();
        if (view instanceof CheckBoxCell) {
            ((CheckBoxCell) view).setChecked(enabled, true);
        }
        if (listAdapter != null && saveDeletedScopeRow >= 0) {
            listAdapter.notifyItemChanged(saveDeletedScopeRow);
        }
    }

    private ConfigItem[] saveDeletedScopeKinds() {
        return new ConfigItem[]{
                NaConfig.INSTANCE.getSaveDeletedInPrivateChats(),
                NaConfig.INSTANCE.getSaveDeletedInGroups(),
                NaConfig.INSTANCE.getSaveDeletedInChannels(),
                NaConfig.INSTANCE.getSaveDeletedMessageForBotUser(),
                NaConfig.INSTANCE.getSaveDeletedMessageForBot(),
        };
    }

    private int saveDeletedScopeSelectedCount() {
        int selected = 0;
        for (ConfigItem config : saveDeletedScopeKinds()) {
            if (config.Bool()) {
                selected++;
            }
        }
        return selected;
    }

    private void toggleAllSaveDeletedScopes() {
        boolean enable = saveDeletedScopeSelectedCount() == 0;
        for (ConfigItem config : saveDeletedScopeKinds()) {
            config.setConfigBool(enable);
        }
        rebuildRowsAndNotify();
    }

    private void toggleSaveMediaKind(View view, ConfigItem config) {
        boolean enabled = config.toggleConfigBool();
        if (view instanceof CheckBoxCell) {
            ((CheckBoxCell) view).setChecked(enabled, true);
        }
        ConfigItem master = NaConfig.INSTANCE.getMessageSavingSaveMedia();
        int selected = saveMediaSelectedCount();
        if (selected == 0 && master.Bool()) {
            master.setConfigBool(false);
        } else if (enabled && !master.Bool()) {
            master.setConfigBool(true);
        }
        if (listAdapter != null && saveMediaRow >= 0) {
            listAdapter.notifyItemChanged(saveMediaRow);
        }
    }

    private ConfigItem[] saveMediaKinds() {
        return new ConfigItem[]{
                NaConfig.INSTANCE.getSaveMediaInPrivateChats(),
                NaConfig.INSTANCE.getSaveMediaInPublicChannels(),
                NaConfig.INSTANCE.getSaveMediaInPrivateChannels(),
                NaConfig.INSTANCE.getSaveMediaInPublicGroups(),
                NaConfig.INSTANCE.getSaveMediaInPrivateGroups(),
        };
    }

    private int saveMediaSelectedCount() {
        int selected = 0;
        for (ConfigItem config : saveMediaKinds()) {
            if (config.Bool()) {
                selected++;
            }
        }
        return selected;
    }

    private void toggleSaveMedia() {
        ConfigItem master = NaConfig.INSTANCE.getMessageSavingSaveMedia();
        boolean enable = !(master.Bool() && saveMediaSelectedCount() > 0);
        master.setConfigBool(enable);
        if (enable && saveMediaSelectedCount() == 0) {
            for (ConfigItem config : saveMediaKinds()) {
                config.setConfigBool(true);
            }
        }
        rebuildRowsAndNotify();
    }

    private int countActiveRegexFilters() {
        int count = 0;
        ArrayList<AyuFilter.FilterModel> shared = AyuFilter.getRegexFilters();
        if (shared != null) {
            for (AyuFilter.FilterModel filter : shared) {
                if (filter != null && filter.enabled) {
                    count++;
                }
            }
        }
        ArrayList<AyuFilter.ChatFilterEntry> entries = AyuFilter.getChatFilterEntries();
        if (entries != null) {
            for (AyuFilter.ChatFilterEntry entry : entries) {
                if (entry == null || entry.filters == null) {
                    continue;
                }
                for (AyuFilter.FilterModel filter : entry.filters) {
                    if (filter != null && filter.enabled) {
                        count++;
                    }
                }
            }
        }
        return count;
    }

    private String regexFiltersStatus() {
        if (!NaConfig.INSTANCE.getRegexFiltersEnabled().Bool()) {
            return getString(R.string.CenterActionBarTitleOff);
        }
        return LocaleController.formatString(R.string.OEAyuFiltersActiveCount, countActiveRegexFilters());
    }

    private void setBotPrivacyMode(boolean useSelectedAccount, boolean alwaysAsk) {
        GeneralConfig.botPrivacyEnabled.setConfigBool(useSelectedAccount && !alwaysAsk);
        GeneralConfig.botPrivacyAlwaysAsk.setConfigBool(alwaysAsk);
        if (listAdapter != null) {
            if (botPrivacyAccountRow >= 0) {
                listAdapter.notifyItemChanged(botPrivacyAccountRow);
            }
            if (protectionInfoRow >= 0) {
                listAdapter.notifyItemChanged(protectionInfoRow);
            }
        }
    }

    private CharSequence botPrivacyValue() {
        if (GeneralConfig.botPrivacyAlwaysAsk.Bool()) {
            return getString(R.string.OEBotPrivacyAlwaysAsk);
        }
        if (!GeneralConfig.botPrivacyEnabled.Bool()) {
            return getString(R.string.OEBotPrivacyOff);
        }
        return BotAccountRouter.accountName(BotAccountRouter.configuredAccount());
    }

    private void showBotPrivacyDialog() {
        if (getParentActivity() == null) {
            return;
        }
        ArrayList<Integer> accounts = new ArrayList<>();
        ArrayList<Long> identities = new ArrayList<>();
        ArrayList<CharSequence> titles = new ArrayList<>();
        titles.add(getString(R.string.OEBotPrivacyOff));
        titles.add(getString(R.string.OEBotPrivacyAlwaysAsk));
        for (int account : BotAccountRouter.accounts()) {
            if (PasscodeHelper.isAccountHidden(account)) {
                continue;
            }
            accounts.add(account);
            identities.add(UserConfig.getInstance(account).getClientUserId());
            titles.add(BotAccountRouter.accountName(account));
        }
        int[] icons = new int[titles.size()];
        Arrays.fill(icons, R.drawable.msg_openprofile);
        icons[0] = R.drawable.msg_cancel;
        icons[1] = R.drawable.msg_help;
        AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle(getString(R.string.OEBotPrivacyAccount));
        builder.setItems(titles.toArray(new CharSequence[0]), icons, (dialog, which) -> {
            if (which == 0) {
                setBotPrivacyMode(false, false);
            } else if (which == 1) {
                setBotPrivacyMode(false, true);
            } else {
                int index = which - 2;
                int account = accounts.get(index);
                if (UserConfig.isValidAccount(account)
                        && !PasscodeHelper.isAccountHidden(account)
                        && UserConfig.getInstance(account).getClientUserId() == identities.get(index)) {
                    GeneralConfig.botPrivacyUserId.setConfigLong(identities.get(index));
                    setBotPrivacyMode(true, false);
                }
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        AlertDialog dialog = builder.create();
        showDialog(dialog);
        int selected = 0;
        if (GeneralConfig.botPrivacyAlwaysAsk.Bool()) {
            selected = 1;
        } else if (GeneralConfig.botPrivacyEnabled.Bool()) {
            int configured = accounts.indexOf(BotAccountRouter.configuredAccount());
            selected = configured >= 0 ? configured + 2 : -1;
        }
        if (selected >= 0) {
            int accent = getThemedColor(Theme.key_windowBackgroundWhiteBlueText);
            dialog.setItemColor(selected, accent, accent);
        }
    }

    private void checkSensitiveContent() {
        TL_account.contentSettings cached = getMessagesController().getContentSettings();
        if (cached != null) {
            applySensitiveContent(cached);
        } else {
            sensitiveEnabled = getMessagesController().showSensitiveContent();
            bindSensitiveCell();
        }
        getMessagesController().getContentSettings(settings -> {
            if (settings != null) {
                applySensitiveContent(settings);
            }
        });
    }

    private void applySensitiveContent(TL_account.contentSettings settings) {
        if (sensitiveEnabled == settings.sensitive_enabled && sensitiveCanChange == settings.sensitive_can_change) {
            return;
        }
        sensitiveEnabled = settings.sensitive_enabled;
        sensitiveCanChange = settings.sensitive_can_change;
        bindSensitiveCell();
    }

    private void bindSensitiveCell() {
        if (listView == null || sensitiveContentRow < 0) {
            return;
        }
        RecyclerView.ViewHolder holder = listView.findViewHolderForAdapterPosition(sensitiveContentRow);
        if (holder != null && holder.itemView instanceof TextCheckCell) {
            TextCheckCell cell = (TextCheckCell) holder.itemView;
            cell.setChecked(sensitiveEnabled);
            cell.setEnabled(sensitiveCanChange, null);
        }
    }

    private void toggleSensitiveContent(View view) {
        if (!sensitiveCanChange || getParentActivity() == null) {
            return;
        }
        sensitiveEnabled = !sensitiveEnabled;
        getMessagesController().setContentSettings(sensitiveEnabled);
        if (view instanceof TextCheckCell) {
            ((TextCheckCell) view).setChecked(sensitiveEnabled);
        }
    }

    private static String ratio(int selected, int total) {
        return String.format(Locale.getDefault(), "%d/%d", selected, total);
    }

    private void refreshAyuDataSize() {
        if (clearDbRow >= 0 && listAdapter != null) {
            listAdapter.notifyItemChanged(clearDbRow);
        }
    }

    private void showSaveExceptionsModeDialog(ConfigItem config, int row) {
        Context context = getParentActivity();
        if (context == null) {
            return;
        }
        String[] modes = {
                getString(R.string.SaveExceptionsAllExceptSelected),
                getString(R.string.SaveExceptionsOnlySelected)
        };
        new AlertDialog.Builder(context, getResourceProvider())
                .setTitle(getString(config.getKey()))
                .setItems(modes, (dialog, which) -> {
                    config.setConfigInt(which);
                    if (listAdapter != null) {
                        listAdapter.notifyItemChanged(row);
                    }
                })
                .setNegativeButton(getString(R.string.Cancel), null)
                .show();
    }

    private String getSaveExceptionsModeValue(ConfigItem config) {
        return getString(config.Int() == 1 ? R.string.SaveExceptionsOnlySelected : R.string.SaveExceptionsAllExceptSelected);
    }

    private void showDeletedMarkDialog() {
        Context context = getParentActivity();
        if (context == null) {
            return;
        }
        ConfigItem config = NaConfig.INSTANCE.getCustomDeletedMark();

        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        builder.setTitle(getString(config.getKey()));

        LinearLayout linearLayout = new LinearLayout(context);
        linearLayout.setOrientation(LinearLayout.VERTICAL);

        EditTextBoldCursor editText = new EditTextBoldCursor(context);
        editText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        editText.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        editText.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText));
        editText.setHandlesColor(Theme.getColor(Theme.key_chat_TextSelectionCursor));
        editText.setFocusable(true);
        editText.setBackground(null);
        editText.setLineColors(Theme.getColor(Theme.key_windowBackgroundWhiteInputField),
                Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated),
                Theme.getColor(Theme.key_text_RedRegular));
        editText.setPadding(0, 0, 0, AndroidUtilities.dp(6));
        editText.setText(config.String());
        editText.requestFocus();
        linearLayout.addView(editText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT,
                LayoutHelper.WRAP_CONTENT, AndroidUtilities.dp(8), 0, AndroidUtilities.dp(10), 0));

        builder.setPositiveButton(getString(R.string.OK), null);
        builder.setView(linearLayout);
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            config.setConfigString(editText.getText().toString());
            dialog.dismiss();
            if (listAdapter != null && deletedMarkRow >= 0) {
                listAdapter.notifyItemChanged(deletedMarkRow);
            }
        }));
        showDialog(dialog);
    }

    private void showDeletedMarkColorPicker() {
        Context context = getParentActivity();
        if (context == null) {
            return;
        }
        ColorPicker colorPicker = new ColorPicker(context, false, (color, num, applyNow) ->
                NaConfig.INSTANCE.getDeletedMarkColor().setConfigInt(color)) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(AndroidUtilities.dp(300), MeasureSpec.EXACTLY));
            }
        };
        int color = NaConfig.INSTANCE.getDeletedMarkColor().Int();
        colorPicker.setColor(color == 0 ? getThemedColor(Theme.key_chat_messageTextIn) : color, 0);
        colorPicker.setType(-1, true, 1, 1, false, 0, false);
        BottomSheet bottomSheet = new BottomSheet(context, false);
        LinearLayout sheetLayout = new LinearLayout(context);
        sheetLayout.setOrientation(LinearLayout.VERTICAL);
        sheetLayout.addView(colorPicker, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        TextView resetButton = new TextView(context);
        resetButton.setText(getString(R.string.DeletedMarkColorDefault));
        resetButton.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        resetButton.setTypeface(AndroidUtilities.bold());
        resetButton.setGravity(Gravity.CENTER);
        resetButton.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlueText4));
        resetButton.setBackground(Theme.createSelectorDrawable(Theme.multAlpha(getThemedColor(Theme.key_windowBackgroundWhiteBlueText4), 0.12f), Theme.RIPPLE_MASK_ROUNDRECT_6DP));
        resetButton.setOnClickListener(v -> {
            NaConfig.INSTANCE.getDeletedMarkColor().setConfigInt(0);
            bottomSheet.dismiss();
        });
        sheetLayout.addView(resetButton, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16, 8, 16, 8));
        bottomSheet.setCustomView(sheetLayout);
        bottomSheet.setOnDismissListener(dialog -> {
            if (listAdapter != null && deletedMarkColorRow >= 0) {
                listAdapter.notifyItemChanged(deletedMarkColorRow);
            }
        });
        bottomSheet.show();
    }

    private String getDeletedMarkColorValue() {
        int color = NaConfig.INSTANCE.getDeletedMarkColor().Int();
        return color == 0
                ? getString(R.string.DeletedMarkColorDefault)
                : String.format(Locale.US, "#%08X", color);
    }

    private void showClearAyuDatabaseDialog() {
        Context context = getParentActivity();
        if (context == null) {
            return;
        }
        new AlertDialog.Builder(context, getResourceProvider())
                .setTitle(getString(R.string.ClearMessageDatabase))
                .setMessage(getString(R.string.AreYouSure))
                .setPositiveButton(getString(R.string.Clear), (dialog, which) -> {
                    AlertDialog progressDialog = new AlertDialog(context, AlertDialog.ALERT_TYPE_SPINNER);
                    progressDialog.setCanCancel(false);
                    progressDialog.show();
                    Utilities.globalQueue.postRunnable(() -> {
                        AyuMessagesController.getInstance().clean();
                        AndroidUtilities.runOnUIThread(() -> {
                            progressDialog.dismiss();
                            BulletinFactory.of(this)
                                    .createSimpleBulletin(R.raw.done, getString(R.string.ClearMessageDatabaseNotification))
                                    .show();
                        });
                        AyuData.loadSizes(this::refreshAyuDataSize);
                    });
                })
                .setNegativeButton(getString(R.string.Cancel), (d, w) -> d.dismiss())
                .makeRed(AlertDialog.BUTTON_POSITIVE)
                .show();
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
                case TYPE_EXPANDABLE_SWITCH:
                    view = new TextCheckCell2(mContext);
                    view.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite));
                    break;
                case TYPE_ROUND_CHECK: {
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
            if (holder.getAdapterPosition() == sensitiveContentRow) {
                return sensitiveCanChange;
            }
            int type = holder.getItemViewType();
            if (type == TYPE_EXPANDABLE_SWITCH || type == TYPE_ROUND_CHECK) {
                return true;
            }
            return super.isEnabled(holder);
        }

        @Override
        protected boolean isSectionContent(int viewType) {
            if (viewType == TYPE_EXPANDABLE_SWITCH || viewType == TYPE_ROUND_CHECK) {
                return true;
            }
            return super.isSectionContent(viewType);
        }

        private boolean sameGroup(TextCheckCell2 cell, int titleRes) {
            final boolean same = Integer.valueOf(titleRes).equals(cell.getTag());
            cell.setTag(titleRes);
            return same;
        }

        private void bindExpandableGroup(TextCheckCell2 cell, int position) {
            cell.useStandardSwitchColors();
            if (position == saveDeletedScopeRow) {
                int selected = saveDeletedScopeSelectedCount();
                cell.setTextAndCheck(getString(R.string.OEAyuWhereToSave), selected > 0, true);
                cell.setCollapseArrow(ratio(selected, SAVE_DELETED_SCOPE_TOTAL), !saveDeletedScopeExpanded,
                        sameGroup(cell, R.string.OEAyuWhereToSave),
                        OpenExteraAyuMomentsActivity.this::toggleAllSaveDeletedScopes);
            } else if (position == saveMediaRow) {
                int selected = saveMediaSelectedCount();
                boolean enabled = NaConfig.INSTANCE.getMessageSavingSaveMedia().Bool() && selected > 0;
                cell.setTextAndCheck(getString(NaConfig.INSTANCE.getMessageSavingSaveMedia().getKey()),
                        enabled, saveMediaExpanded);
                cell.setCollapseArrow(ratio(selected, SAVE_MEDIA_TOTAL), !saveMediaExpanded,
                        sameGroup(cell, R.string.MessageSavingSaveMedia),
                        OpenExteraAyuMomentsActivity.this::toggleSaveMedia);
            }
        }

        private void bindRoundCheck(CheckBoxCell cell, int position) {
            if (position == saveDeletedPrivateRow) {
                cell.setText(getString(R.string.OEAyuDeletedScopePrivate), "",
                        NaConfig.INSTANCE.getSaveDeletedInPrivateChats().Bool(), true, true);
            } else if (position == saveDeletedGroupsRow) {
                cell.setText(getString(R.string.OEAyuDeletedScopeGroups), "",
                        NaConfig.INSTANCE.getSaveDeletedInGroups().Bool(), true, true);
            } else if (position == saveDeletedChannelsRow) {
                cell.setText(getString(R.string.OEAyuDeletedScopeChannels), "",
                        NaConfig.INSTANCE.getSaveDeletedInChannels().Bool(), true, true);
            } else if (position == botUserRow) {
                cell.setText(getString(R.string.OEAyuDeletedScopeBotUsers), "",
                        NaConfig.INSTANCE.getSaveDeletedMessageForBotUser().Bool(), true, true);
            } else if (position == botChatRow) {
                cell.setText(getString(R.string.OEAyuDeletedScopeBotChats), "",
                        NaConfig.INSTANCE.getSaveDeletedMessageForBot().Bool(), true, true);
            } else if (position == saveMediaPrivateChatsRow) {
                cell.setText(getString(R.string.MessageSavingSaveMediaInPrivateChats), "",
                        NaConfig.INSTANCE.getSaveMediaInPrivateChats().Bool(), true, true);
            } else if (position == saveMediaPublicChannelsRow) {
                cell.setText(getString(R.string.MessageSavingSaveMediaInPublicChannels), "",
                        NaConfig.INSTANCE.getSaveMediaInPublicChannels().Bool(), true, true);
            } else if (position == saveMediaPrivateChannelsRow) {
                cell.setText(getString(R.string.MessageSavingSaveMediaInPrivateChannels), "",
                        NaConfig.INSTANCE.getSaveMediaInPrivateChannels().Bool(), true, true);
            } else if (position == saveMediaPublicGroupsRow) {
                cell.setText(getString(R.string.MessageSavingSaveMediaInPublicGroups), "",
                        NaConfig.INSTANCE.getSaveMediaInPublicGroups().Bool(), true, true);
            } else if (position == saveMediaPrivateGroupsRow) {
                cell.setText(getString(R.string.MessageSavingSaveMediaInPrivateGroups), "",
                        NaConfig.INSTANCE.getSaveMediaInPrivateGroups().Bool(), false, true);
            }
            cell.setPad(1);
            cell.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position, boolean partial) {
            switch (holder.getItemViewType()) {
                case TYPE_SHADOW:
                    holder.itemView.setBackground(Theme.getThemedDrawable(mContext,
                            position == dividerRow ? R.drawable.greydivider_bottom : R.drawable.greydivider,
                            Theme.key_windowBackgroundGrayShadow));
                    break;
                case TYPE_EXPANDABLE_SWITCH:
                    bindExpandableGroup((TextCheckCell2) holder.itemView, position);
                    break;
                case TYPE_ROUND_CHECK:
                    bindRoundCheck((CheckBoxCell) holder.itemView, position);
                    break;
                case TYPE_HEADER: {
                    HeaderCell cell = (HeaderCell) holder.itemView;
                    if (position == headerRow) {
                        cell.setText(getString(R.string.OEAyuGhostHeader));
                    } else if (position == savingHeaderRow) {
                        cell.setText(getString(R.string.OEAyuHistoryHeader));
                    } else if (position == deletedHeaderRow) {
                        cell.setText(getString(R.string.OEAyuDeletedAppearanceHeader));
                    } else if (position == activityHeaderRow) {
                        cell.setText(getString(R.string.OEAyuActivityHeader));
                    } else if (position == filtersHeaderRow) {
                        cell.setText(getString(R.string.OEAyuFiltersForwardHeader));
                    } else if (position == protectionHeaderRow) {
                        cell.setText(getString(R.string.OEAyuProtectionHeader));
                    } else if (position == databaseHeaderRow) {
                        cell.setText(getString(R.string.OEAyuDatabaseHeader));
                    }
                    break;
                }
                case TYPE_CHECK: {
                    TextCheckCell cell = (TextCheckCell) holder.itemView;
                    cell.setEnabled(true, null);
                    cell.setIcon(0);
                    if (position == regexRow) {
                        cell.setTextAndValueAndCheck(
                                getString(NaConfig.INSTANCE.getRegexFiltersEnabled().getKey()),
                                regexFiltersStatus(),
                                NaConfig.INSTANCE.getRegexFiltersEnabled().Bool(), true, true);
                    } else if (position == saveLastSeenRow) {
                        bindAyuCheck(cell, NaConfig.INSTANCE.getSaveLocalLastSeen(), true);
                    } else if (position == saveReadDateRow) {
                        cell.setTextAndValueAndCheck(
                                getString(R.string.OEAyuSaveReadDate),
                                getString(R.string.OEAyuSaveReadDateInfo),
                                NaConfig.INSTANCE.getSaveReadDate().Bool(), true, false);
                    } else if (position == saveDeletedRow) {
                        bindAyuCheck(cell, NaConfig.INSTANCE.getEnableSaveDeletedMessages(), true);
                    } else if (position == saveEditsRow) {
                        bindAyuCheck(cell, NaConfig.INSTANCE.getEnableSaveEditsHistory(),
                                editedExceptionsModeRow != -1 || saveInArchivedRow != -1 || saveMediaRow != -1);
                    } else if (position == saveInArchivedRow) {
                        cell.setTextAndCheck(getString(R.string.OEAyuSaveInArchived),
                                NaConfig.INSTANCE.getSaveInArchivedChats().Bool(), saveMediaRow != -1);
                    } else if (position == replyToDeletedRow) {
                        cell.setTextAndValueAndCheck(
                                getString(R.string.ReplyToDeletedAsQuote),
                                getString(R.string.ReplyToDeletedAsQuoteInfo),
                                NaConfig.INSTANCE.getReplyToDeletedAsQuote().Bool(), true, true);
                    } else if (position == translucentRow) {
                        bindAyuCheck(cell, NaConfig.INSTANCE.getTranslucentDeletedMessages(), true);
                    } else if (position == deletedIconRow) {
                        bindAyuCheck(cell, NaConfig.INSTANCE.getUseDeletedIcon(), true);
                    } else if (position == forwardProtectedRow) {
                        cell.setTextAndValueAndCheck(
                                getString(R.string.ForwardProtectedAsCopy),
                                getString(R.string.ForwardProtectedAsCopyInfo),
                                NaConfig.INSTANCE.getForwardProtectedAsCopy().Bool(), true, false);
                    } else if (position == hidePhoneRow) {
                        cell.setTextAndCheck(getString(R.string.OEGeneralHidePhone),
                                NekoConfig.hidePhone.Bool(), true);
                    } else if (position == sensitiveContentRow) {
                        cell.setTextAndValueAndCheck(
                                getString(R.string.SensitiveDisableFiltering),
                                getString(R.string.SensitiveAbout),
                                sensitiveEnabled, true, true);
                        cell.setEnabled(sensitiveCanChange, null);
                    }
                    break;
                }
                case TYPE_TEXT: {
                    TextCell cell = (TextCell) holder.itemView;
                    if (position == ghostRow) {
                        cell.setColors(Theme.key_windowBackgroundWhiteGrayIcon, Theme.key_windowBackgroundWhiteBlackText);
                        cell.setTextAndValueAndIcon(getString(R.string.GhostMode),
                                getString(NekoConfig.isGhostModeActive() ? R.string.CenterActionBarTitleOn : R.string.CenterActionBarTitleOff),
                                R.drawable.ayu_ghost, false);
                    } else if (position == exportDbRow) {
                        cell.setColors(Theme.key_windowBackgroundWhiteGrayIcon, Theme.key_windowBackgroundWhiteBlackText);
                        cell.setTextAndIcon(getString(R.string.OEAyuDatabaseExport), R.drawable.msg_share, true);
                    } else if (position == importDbRow) {
                        cell.setColors(Theme.key_windowBackgroundWhiteGrayIcon, Theme.key_windowBackgroundWhiteBlackText);
                        cell.setTextAndIcon(getString(R.string.OEAyuDatabaseImport), R.drawable.msg_download, true);
                    } else if (position == clearDbRow) {
                        cell.setColors(Theme.key_text_RedRegular, Theme.key_text_RedRegular);
                        cell.setTextAndValueAndIcon(getString(R.string.ClearMessageDatabase),
                                AyuData.totalSize > 0 ? AndroidUtilities.formatFileSize(AyuData.totalSize) : "...",
                                R.drawable.msg_clear, true);
                    } else if (position == disableAllRow) {
                        cell.setColors(Theme.key_text_RedRegular, Theme.key_text_RedBold);
                        cell.setTextAndIcon(getString(R.string.OEGeneralAyuMomentsDisableAll), R.drawable.msg_block, false);
                    }
                    break;
                }
                case TYPE_SETTINGS: {
                    TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                    cell.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
                    if (position == deletedExceptionsModeRow) {
                        ConfigItem config = NaConfig.INSTANCE.getSaveDeletedExceptionsMode();
                        cell.setTextAndValue(getString(config.getKey()), getSaveExceptionsModeValue(config), true);
                    } else if (position == editedExceptionsModeRow) {
                        ConfigItem config = NaConfig.INSTANCE.getSaveEditedExceptionsMode();
                        cell.setTextAndValue(getString(config.getKey()), getSaveExceptionsModeValue(config),
                                saveInArchivedRow != -1 || saveMediaRow != -1);
                    } else if (position == deletedMarkRow) {
                        cell.setTextAndValue(getString(NaConfig.INSTANCE.getCustomDeletedMark().getKey()),
                                NaConfig.INSTANCE.getCustomDeletedMark().String(), true);
                    } else if (position == deletedMarkColorRow) {
                        cell.setTextAndValue(getString(NaConfig.INSTANCE.getDeletedMarkColor().getKey()),
                                getDeletedMarkColorValue(), false);
                    } else if (position == falseBottomRow) {
                        cell.setText(getString(R.string.OEPrivacyFalseBottom), true);
                    } else if (position == botPrivacyAccountRow) {
                        cell.setTextAndValue(getString(R.string.OEBotPrivacyAccount), botPrivacyValue(), false);
                    }
                    break;
                }
                case TYPE_INFO_PRIVACY: {
                    TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                    if (position == protectionInfoRow) {
                        cell.setText(getString(GeneralConfig.botPrivacyAlwaysAsk.Bool()
                                ? R.string.OEBotPrivacyAskPrivacyInfo
                                : R.string.OEBotPrivacyInfo));
                        cell.setBackground(Theme.getThemedDrawable(mContext,
                                R.drawable.greydivider, Theme.key_windowBackgroundGrayShadow));
                    }
                    break;
                }
            }
        }

        @Override
        public int getItemViewType(int position) {
            if (position == headerRow || position == savingHeaderRow || position == deletedHeaderRow
                    || position == activityHeaderRow || position == filtersHeaderRow
                    || position == protectionHeaderRow || position == databaseHeaderRow) {
                return TYPE_HEADER;
            } else if (position == ghostDividerRow || position == savingDividerRow
                    || position == deletedDividerRow || position == activityDividerRow
                    || position == filtersDividerRow || position == dividerRow) {
                return TYPE_SHADOW;
            } else if (position == protectionInfoRow) {
                return TYPE_INFO_PRIVACY;
            } else if (position == ghostRow || position == disableAllRow
                    || position == exportDbRow || position == importDbRow || position == clearDbRow) {
                return TYPE_TEXT;
            } else if (position == deletedExceptionsModeRow || position == editedExceptionsModeRow
                    || position == deletedMarkRow || position == deletedMarkColorRow
                    || position == falseBottomRow || position == botPrivacyAccountRow) {
                return TYPE_SETTINGS;
            } else if (position == saveDeletedScopeRow || position == saveMediaRow) {
                return TYPE_EXPANDABLE_SWITCH;
            } else if (position == saveDeletedPrivateRow || position == saveDeletedGroupsRow
                    || position == saveDeletedChannelsRow || position == botUserRow || position == botChatRow
                    || position == saveMediaPrivateChatsRow || position == saveMediaPublicChannelsRow
                    || position == saveMediaPrivateChannelsRow || position == saveMediaPublicGroupsRow
                    || position == saveMediaPrivateGroupsRow) {
                return TYPE_ROUND_CHECK;
            }
            return TYPE_CHECK;
        }
    }
}
