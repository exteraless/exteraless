package app.exteraless.settings;

import static org.telegram.messenger.LocaleController.getString;
import static org.telegram.messenger.LocaleController.formatString;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextDetailSettingsCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.LiteModeSettingsActivity;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.MainTabsLayout;

import app.exteraless.appearance.AppearanceConfig;
import app.exteraless.appearance.AvatarCornersPreviewCell;
import app.exteraless.appearance.AvatarCornersSeekBar;
import app.exteraless.appearance.ChatListPreviewCell;
import app.exteraless.appearance.FabShapeCell;
import app.exteraless.appearance.FoldersPreviewCell;
import app.exteraless.appicons.AppIcons;
import app.exteraless.appicons.AppIconsActivity;
import app.exteraless.icons.BaseIconPacks;
import app.exteraless.icons.IconPack;
import app.exteraless.icons.IconPackStorage;
import app.exteraless.icons.IconPacksActivity;
import app.exteraless.icons.IconPacksConfig;
import app.exteraless.pillstack.PillStackSettingsActivity;
import tw.nekomimi.nekogram.NekoConfig;
import tw.nekomimi.nekogram.config.ConfigItem;
import tw.nekomimi.nekogram.helpers.AppRestartHelper;
import tw.nekomimi.nekogram.helpers.remote.EmojiHelper;
import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;
import tw.nekomimi.nekogram.settings.NekoEmojiSettingsActivity;
import tw.nekomimi.nekogram.ui.cells.HeaderCell;
import xyz.nextalone.nagram.NaConfig;

import app.exteraless.chats.StartupFolder;
import tw.nekomimi.nekogram.folder.FolderIconHelper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Экран «Оформление» раздела openExtera — визуальный порт AppearancePreferencesActivity
 * из exteraGram. Живые превью (аватарки, список чатов, папки) портированы 1:1 из
 * exteraGram 10.10.1 в пакет {@link app.exteraless.appearance}.
 *
 * Настройки, у которых в NagramX уже есть аналог, привязаны к существующим ConfigItem
 * (NaConfig / NekoConfig). Чисто визуальные настройки, которых в NagramX нет,
 * хранятся в {@link AppearanceConfig} и помечены в отчёте как «только UI».
 */
public class OpenExteraAppearanceActivity extends BaseNekoSettingsActivity {

    private static final int TYPE_AVATAR_CORNERS = 100;
    private static final int TYPE_CHAT_LIST = 101;
    private static final int TYPE_FOLDERS = 102;
    private static final int TYPE_SECTION_SLIDER = 103;
    /** Сворачиваемая группа со счётчиком и шевроном. */
    private static final int TYPE_EXPANDABLE_SWITCH = 104;
    /** Круглая галочка внутри группы. */
    private static final int TYPE_ROUND_CHECK = 105;
    /** Две карточки-превью формы плавающей кнопки. */
    private static final int TYPE_FAB_SHAPE = 106;

    // Appearance
    private int appearanceHeaderRow;
    private int fabShapeRow;
    private int useSystemFontsRow;
    private int gooeyAvatarRow;
    private int customThemesRow;
    private int appearanceDividerRow;

    // Sections (UI only)
    private int sectionsHeaderRow;
    private int sectionRadiusRow;
    private int separateHeadersRow;
    private int dividerStyleRow;
    private int sectionsDividerRow;

    // Blur
    private int blurHeaderRow;
    private int glassOutlineRow;
    private int glassMessageMenuRow;
    private int forceBlurRow;
    private int disableAvatarBlurRow;
    private int blurDividerRow;

    // Avatar corners
    private int avatarCornersPreviewRow;
    private int singleCornerRadiusRow;
    private int avatarsDividerRow;

    // Chat list
    private int chatListHeaderRow;
    private int chatListPreviewRow;
    private int forceSnowRow;
    private int centerTitleRow;
    private int savedButtonRow;
    private int pinInSelectionRow;
    // Material Design 3: сворачиваемая группа и пять вложенных стилей.
    private int md3GroupRow;
    private int md3LoadingRow;
    private int md3SliderRow;
    private int md3SwitchRow;
    private int md3ChatHeaderRow;
    private int md3NavBarRow;
    private int md3ListItemsRow;
    private int md3PlayerRow;
    private int md3MiniPlayerRow;
    private int md3QrScannerRow;
    private boolean md3Expanded;
    private int iosGroupRow;
    private int iosNavBarRow;
    private int iosChatHeaderRow;
    private boolean iosExpanded;
    private int senderMiniAvatarsRow;
    private int titleTextRow;
    private int sortByUnreadRow;
    private int unlimitedPinnedRow;
    private int hideArchiveRow;
    private int archiveOnPullRow;
    private int disableUnarchiveSwipeRow;
    private int chatListDividerRow;

    // Folders
    private int foldersHeaderRow;
    private int foldersPreviewRow;
    private int tabTitleStyleRow;
    private int startupFolderRow;
    private int tabCounterRow;
    private int localPremiumFolderIconsRow;
    private int foldersDividerRow;

    // Links
    private int linksHeaderRow;
    private int appNavigationRow;
    private int iconPacksRow;
    private int appIconRow;
    private int emojiSetsRow;
    private int pillStackRow;
    private int playerStyleRow;
    private int hidingRow;
    private int linksDividerRow;

    private AvatarCornersPreviewCell avatarCornersPreviewCell;
    private ChatListPreviewCell chatListPreviewCell;
    private FoldersPreviewCell foldersPreviewCell;
    private FabShapeCell fabShapeCell;

    /**
     * Отложенный rebuild после слайдера радиуса секций. exteraGram
     * (handleSectionRadiusChange :335-343) зовёт rebuildFragments на каждое изменение,
     * но у него слайдер — Material-виджет с редкими колбэками; наш SeekBarView отдаёт
     * значение на каждый dp, и пересборка всех фрагментов на каждом шаге даёт рывки.
     */
    private final Runnable sectionRadiusRebuild = this::rebuildAll;

    public OpenExteraAppearanceActivity() {
        super();
        AppearanceConfig.init();
    }

    @Override
    protected List<CollapsibleGroup> collapsibleGroups() {
        return Arrays.asList(
                new CollapsibleGroup(() -> md3Expanded, expanded -> md3Expanded = expanded),
                new CollapsibleGroup(() -> iosExpanded, expanded -> iosExpanded = expanded));
    }

    @Override
    protected void updateRows() {
        super.updateRows();

        avatarCornersPreviewRow = addRow("avatarCorners");
        singleCornerRadiusRow = addRow("singleCornerRadius");
        avatarsDividerRow = addRow();

        chatListHeaderRow = addRow("chatListHeader");
        chatListPreviewRow = addRow("chatListPreview");
        titleTextRow = addRow("titleText");
        centerTitleRow = addRow("centerTitle");
        savedButtonRow = addRow("savedButton");
        senderMiniAvatarsRow = addRow("senderMiniAvatars");
        pinInSelectionRow = addRow("pinInSelection");
        sortByUnreadRow = addRow("sortByUnread", "SortByUnread");
        unlimitedPinnedRow = addRow("unlimitedPinnedDialogs", "UnlimitedPinnedDialogs");
        hideArchiveRow = addRow("OEGeneralHideArchive", "hideArchive");
        if (NaConfig.INSTANCE.getHideArchive().Bool()) {
            archiveOnPullRow = -1;
            disableUnarchiveSwipeRow = -1;
        } else {
            archiveOnPullRow = addRow("OEGeneralArchiveOnPull", "archiveOnPull");
            disableUnarchiveSwipeRow = addRow("OEGeneralDisableUnarchiveSwipe", "disableUnarchiveSwipe");
        }
        chatListDividerRow = addRow();

        foldersHeaderRow = addRow("foldersHeader");
        foldersPreviewRow = addRow("foldersPreview");
        tabTitleStyleRow = addRow("tabTitleStyle");
        startupFolderRow = getMessagesController().getDialogFilters().size() > 1 ? addRow("OEStartupFolder", "startupFolder") : -1;
        tabCounterRow = addRow("tabCounter");
        localPremiumFolderIconsRow = addRow("localPremiumFolderIcons");
        foldersDividerRow = addRow();

        // Порядок как в 12.9.0: строки-переходы идут сразу после «Chat Folders»,
        // до секции общего вида.
        linksHeaderRow = addRow("linksHeader");
        appNavigationRow = addRow("appNavigation");
        iconPacksRow = addRow("iconPacks");
        appIconRow = addRow("AppIcon", "appIcon");
        emojiSetsRow = addRow("EmojiSets", "emojiSets");
        pillStackRow = addRow("pillStack");
        playerStyleRow = addRow("OEPlayerStyleTitle", "playerStyle");
        hidingRow = addRow("hiding");
        linksDividerRow = addRow();

        appearanceHeaderRow = addRow("appearanceHeader");
        fabShapeRow = addRow("fabShape");
        useSystemFontsRow = addRow("useSystemFonts");
        // Material Design 3 — сворачиваемая группа, как у exteraGram
        // (AppearancePreferencesActivity: asExteraExpandableSwitch + пять asRoundCheckbox).
        // Прежние отдельные селекторы «стиль переключателей» и «стиль слайдеров»
        // стали двумя галочками внутри неё.
        md3GroupRow = addRow("md3Styles");
        if (md3Expanded) {
            md3LoadingRow = addRow("md3Loading");
            md3SliderRow = addRow("md3Slider");
            md3SwitchRow = addRow("md3Switch");
            md3ChatHeaderRow = addRow("md3ChatHeader");
            md3NavBarRow = addRow("md3NavBar");
            md3ListItemsRow = addRow("md3ListItems");
            md3PlayerRow = addRow("md3Player");
            md3MiniPlayerRow = addRow("md3MiniPlayer");
            md3QrScannerRow = addRow("md3QrScanner");
        } else {
            md3LoadingRow = md3SliderRow = md3SwitchRow = md3ChatHeaderRow = md3NavBarRow = md3ListItemsRow = -1;
            md3PlayerRow = md3MiniPlayerRow = md3QrScannerRow = -1;
        }
        iosGroupRow = addRow("iosStyles");
        if (iosExpanded) {
            iosNavBarRow = addRow("iosNavBar");
            iosChatHeaderRow = addRow("iosChatHeader");
        } else {
            iosNavBarRow = iosChatHeaderRow = -1;
        }
        gooeyAvatarRow = addRow("gooeyAvatar");
        forceSnowRow = addRow("forceSnow");
        customThemesRow = addRow("customThemes");
        appearanceDividerRow = addRow();

        sectionsHeaderRow = addRow("sectionsHeader");
        sectionRadiusRow = addRow("sectionRadius");
        separateHeadersRow = addRow("separateHeaders");
        dividerStyleRow = addRow("dividerStyle");
        sectionsDividerRow = addRow();

        blurHeaderRow = addRow("blurHeader");
        glassOutlineRow = addRow("glassOutline");
        glassMessageMenuRow = addRow("glassMessageMenu");
        forceBlurRow = addRow("forceBlur");
        disableAvatarBlurRow = addRow("disableAvatarBlur");
        blurDividerRow = addRow();

    }

    @Override
    protected String getActionBarTitle() {
        return getString(R.string.OEAppearanceTitle);
    }

    @Override
    public int getSearchGuid() {
        return 21000;
    }

    @Override
    public int getSearchIcon() {
        return R.drawable.msg_theme;
    }

    @Override
    public String getSearchPrefix() {
        return "OEAppearance";
    }

    @Override
    protected String getKey() {
        return "exteraless_appearance";
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new ListAdapter(context);
    }

    /**
     * Пересобрать список строк. Нужен там, где меняется их состав: базовый класс
     * зовёт updateRows() только в onFragmentCreate, поэтому одного
     * notifyDataSetChanged недостаточно.
     */
    private void rebuildRowsAndNotify() {
        updateRows();
        if (listAdapter != null) {
            listAdapter.notifyDataSetChanged();
        }
    }

    private void rebuildAll() {
        if (parentLayout != null) {
            parentLayout.rebuildAllFragmentViews(false, false);
        }
    }

    private void showPowerSaverNotice() {
        if (!LiteMode.isPowerSaverApplied() || getParentActivity() == null) {
            return;
        }
        BulletinFactory.of(this)
                .createSimpleBulletin(R.raw.info,
                        formatString(R.string.OEAppearancePowerSaverActive, LiteMode.getPowerSaverLevel()),
                        getString(R.string.OEAppearancePowerSaverSettings),
                        () -> presentFragment(new LiteModeSettingsActivity()))
                .show();
    }

    /**
     * Пересобрать чужие экраны и обновить этот.
     *
     * rebuildAllFragmentViews(false, ...) намеренно пропускает последний фрагмент
     * стека — то есть ровно тот, который открыт. Свои строки поэтому обновляем
     * сами: галочки внутри группы и счётчик «N/8» ставятся при привязке, а стиль
     * переключателей и слайдеров читается при отрисовке.
     */
    private void notifyRow(int row) {
        if (listAdapter != null && row >= 0) {
            listAdapter.notifyItemChanged(row);
        }
    }

    private void rebuildAllAndSelf(View clicked, boolean checked) {
        if (clicked instanceof org.telegram.ui.Cells.CheckBoxCell) {
            ((org.telegram.ui.Cells.CheckBoxCell) clicked).setChecked(checked, true);
        }
        if (listAdapter != null && md3GroupRow >= 0) {
            listAdapter.notifyItemChanged(md3GroupRow);
        }
        if (listAdapter != null && iosGroupRow >= 0) {
            listAdapter.notifyItemChanged(iosGroupRow);
        }
        if (listView != null) {
            for (int i = 0; i < listView.getChildCount(); i++) {
                listView.getChildAt(i).invalidate();
            }
        }
        rebuildAll();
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
                                AppRestartHelper.triggerRebirth(activity,
                                        new Intent(activity, LaunchActivity.class));
                            }
                        })
                .show();
    }

    private void showSelector(int position, String title, CharSequence[] items, ConfigItem item, Runnable after) {
        if (getParentActivity() == null) {
            return;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle(title);
        builder.setItems(items, (dialog, which) -> {
            item.setConfigInt(which);
            if (listAdapter != null) {
                listAdapter.notifyItemChanged(position);
            }
            if (after != null) {
                after.run();
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private CharSequence[] titleTextOptions() {
        return new CharSequence[]{
                getString(R.string.OEAppearanceTitleTextApp),
                getString(R.string.OEAppearanceTitleTextUsername),
                getString(R.string.OEAppearanceTitleTextName),
                getString(R.string.FilterChats),
                getString(R.string.OEAppearanceTitleTextCustom)
        };
    }

    private void showTitleTextSelector(Runnable onChanged) {
        if (getParentActivity() == null) {
            return;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle(getString(R.string.OEAppearanceTitleText));
        builder.setItems(titleTextOptions(), (dialog, which) -> {
            if (which == AppearanceConfig.TITLE_TEXT_CUSTOM) {
                showCustomTitleDialog(onChanged);
            } else {
                setTitleText(which, onChanged);
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private void setTitleText(int value, Runnable onChanged) {
        AppearanceConfig.titleText.setConfigInt(value);
        if (listAdapter != null) {
            listAdapter.notifyItemChanged(titleTextRow);
        }
        onChanged.run();
    }

    private void showCustomTitleDialog(Runnable onChanged) {
        Context context = getParentActivity();
        if (context == null) {
            return;
        }
        ConfigItem customTitle = NaConfig.INSTANCE.getCustomTitle();

        EditTextBoldCursor editText = new EditTextBoldCursor(context);
        editText.lineYFix = true;
        editText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        if (!customTitle.defaultValue.equals(customTitle.String())) {
            editText.setText(customTitle.String());
        }
        editText.setTextColor(getThemedColor(Theme.key_dialogTextBlack));
        editText.setHintColor(getThemedColor(Theme.key_groupcreate_hintText));
        editText.setHintText(getString(R.string.OEAppearanceTitleTextApp));
        editText.setFocusable(true);
        editText.setSingleLine(true);
        editText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        editText.setBackground(null);
        editText.setLineColors(getThemedColor(Theme.key_windowBackgroundWhiteInputField),
                getThemedColor(Theme.key_windowBackgroundWhiteInputFieldActivated),
                getThemedColor(Theme.key_text_RedRegular));
        editText.setCursorColor(getThemedColor(Theme.key_windowBackgroundWhiteInputFieldActivated));
        editText.setPadding(0, AndroidUtilities.dp(6), 0, AndroidUtilities.dp(6));

        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.addView(editText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT,
                LayoutHelper.WRAP_CONTENT, 24f, 0f, 24f, 10f));

        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        builder.setTitle(getString(R.string.OEAppearanceTitleText));
        builder.makeCustomMaxHeight();
        builder.setView(container);
        builder.setWidth(AndroidUtilities.dp(292));
        builder.setPositiveButton(getString(R.string.Done), (dialog, which) -> {
            String value = editText.getText() == null ? "" : editText.getText().toString().trim();
            if (TextUtils.isEmpty(value)) {
                customTitle.setConfigString((String) customTitle.defaultValue);
                setTitleText(0, onChanged);
            } else {
                customTitle.setConfigString(value);
                setTitleText(AppearanceConfig.TITLE_TEXT_CUSTOM, onChanged);
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);

        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> {
            editText.requestFocus();
            editText.setSelection(editText.length());
            AndroidUtilities.showKeyboard(editText);
        });
        showDialog(dialog, d -> AndroidUtilities.hideKeyboard(editText));
    }

    /**
     * Порядок пунктов «Folder Title» — «Names with Icons», «Names only», «Icons only»;
     * у NekoConfig.tabsTitleType значения 0 TEXT, 1 ICON, 2 MIX.
     * Массив переводит индекс диалога в значение конфига.
     */
    private static final int[] TAB_TITLE_ORDER = {2, 0, 1};

    private CharSequence startupFolderName(MessagesController.DialogFilter filter) {
        return filter.isDefault() ? getString(R.string.FilterAllChats) : filter.name;
    }

    private CharSequence startupFolderValue() {
        int mode = StartupFolder.getMode(currentAccount);
        if (mode == StartupFolder.MODE_LAST) {
            return getString(R.string.OEStartupFolderLast);
        }
        ArrayList<MessagesController.DialogFilter> filters = getMessagesController().getDialogFilters();
        int index = StartupFolder.targetIndex(currentAccount, filters);
        return index >= 0 ? startupFolderName(filters.get(index)) : getString(R.string.OEStartupFolderFirst);
    }

    private void showStartupFolderDialog(int position) {
        if (getParentActivity() == null) {
            return;
        }
        ArrayList<Integer> modes = new ArrayList<>();
        ArrayList<CharSequence> titles = new ArrayList<>();
        ArrayList<Integer> icons = new ArrayList<>();
        modes.add(StartupFolder.MODE_FIRST);
        titles.add(getString(R.string.OEStartupFolderFirst));
        icons.add(R.drawable.msg_folders);
        modes.add(StartupFolder.MODE_LAST);
        titles.add(getString(R.string.OEStartupFolderLast));
        icons.add(R.drawable.msg_recent);
        for (MessagesController.DialogFilter filter : getMessagesController().getDialogFilters()) {
            if (filter.isDefault() && NekoConfig.hideAllTab.Bool()) {
                continue;
            }
            modes.add(filter.id);
            titles.add(startupFolderName(filter));
            icons.add(filter.isDefault() ? R.drawable.filter_all : FolderIconHelper.getTabIcon(filter.emoticon));
        }
        int[] iconIds = new int[icons.size()];
        for (int i = 0; i < iconIds.length; i++) {
            iconIds[i] = icons.get(i);
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle(getString(R.string.OEStartupFolder));
        builder.setItems(titles.toArray(new CharSequence[0]), iconIds, (dialog, which) -> {
            StartupFolder.setMode(currentAccount, modes.get(which));
            if (listAdapter != null) {
                listAdapter.notifyItemChanged(position);
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        AlertDialog dialog = builder.create();
        showDialog(dialog);
        int selected = modes.indexOf(StartupFolder.getMode(currentAccount));
        if (selected >= 0) {
            int accent = getThemedColor(Theme.key_windowBackgroundWhiteBlueText);
            dialog.setItemColor(selected, accent, accent);
        }
    }

    private CharSequence[] tabTitleOptions() {
        return new CharSequence[]{
                getString(R.string.OEAppearanceTabTitleStyleTextWithIcons),
                getString(R.string.OEAppearanceTabTitleStyleTextOnly),
                getString(R.string.OEAppearanceTabTitleStyleIconsOnly)
        };
    }

    /** Значение конфига -> индекс в {@link #tabTitleOptions()}. */
    private static int tabTitleIndex(int configValue) {
        for (int i = 0; i < TAB_TITLE_ORDER.length; i++) {
            if (TAB_TITLE_ORDER[i] == configValue) {
                return i;
            }
        }
        return 0;
    }

    private void onDividerStyleChanged() {
        // 0 — скрыт, 1 — линия, 2 — сегменты. Скрытый привязываем к реальному NaConfig.hideDividers,
        // чтобы не разъезжался экран NekoGeneralSettingsActivity.
        NaConfig.INSTANCE.getHideDividers().setConfigBool(AppearanceConfig.dividerStyle.Int() == 0);
        // Theme.getColor читает закешированное значение — сбросить кэш обязательно.
        AppearanceConfig.invalidateDividerStyle();
        // «Сегменты» рисуются раздельными карточками, и заголовок обязан быть своей карточкой,
        // иначе секция склеивается — настройка дожимается принудительно.
        if (AppearanceConfig.dividerStyle.Int() == AppearanceConfig.DIVIDER_SEGMENTS
                && !AppearanceConfig.separateHeaders.Bool()) {
            AppearanceConfig.separateHeaders.setConfigBool(true);
        }
        if (listAdapter != null) {
            listAdapter.notifyItemChanged(separateHeadersRow);
        }
        // Цвет разделителя лежит в общей теме,
        // без applyCommonTheme новые значения не подхватят уже созданные ячейки.
        Theme.applyCommonTheme();
        if (listView != null) {
            listView.invalidate();
            listView.invalidateItemDecorations();
        }
        invalidatePreviews();
        rebuildAll();
    }

    /**
     * Новый радиус надо занести в декоратор
     * списка и перерисовать его, иначе на текущем экране ничего не меняется.
     */
    private void onSectionRadiusChanged(int value) {
        AppearanceConfig.sectionRadius.setConfigInt(value);
        if (listView != null) {
            listView.setSections(AndroidUtilities.dp(12), AndroidUtilities.dp(value), true);
            listView.invalidate();
            listView.invalidateItemDecorations();
        }
        AndroidUtilities.cancelRunOnUIThread(sectionRadiusRebuild);
        AndroidUtilities.runOnUIThread(sectionRadiusRebuild, 350);
    }

    /** Все живые превью экрана — их надо дёргать на смене темы и стиля разделителя. */
    private void invalidatePreviews() {
        if (avatarCornersPreviewCell != null) avatarCornersPreviewCell.invalidate();
        if (chatListPreviewCell != null) chatListPreviewCell.invalidate();
        if (foldersPreviewCell != null) foldersPreviewCell.invalidate();
        if (fabShapeCell != null) fabShapeCell.invalidate();
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (position == iconPacksRow) {
            presentFragment(new IconPacksActivity());
            return;
        } else if (position == appIconRow) {
            presentFragment(new AppIconsActivity());
            return;
        } else if (position == pillStackRow) {
            presentFragment(new PillStackSettingsActivity());
            return;
        } else if (position == playerStyleRow) {
            app.exteraless.player.PlayerSheet.openStyleEditor(this);
            return;
        } else if (position == appNavigationRow) {
            presentFragment(new OpenExteraAppNavigationActivity());
            return;
        } else if (position == emojiSetsRow) {
            presentFragment(new NekoEmojiSettingsActivity());
            return;
        } else if (position == hidingRow) {
            presentFragment(new OpenExteraChatsActivity(OpenExteraChatsActivity.SCREEN_HIDING));
            return;
        } else if (position == md3GroupRow) {
            md3Expanded = !md3Expanded;
            rebuildRowsAndNotify();
            return;
        } else if (position == md3LoadingRow) {
            AppearanceConfig.newLoadingStyle.setConfigBool(!AppearanceConfig.newLoadingStyle.Bool());
            rebuildAllAndSelf(view, AppearanceConfig.newLoadingStyle.Bool());
            return;
        } else if (position == md3SliderRow) {
            // Стиль слайдера читается в SeekBarView.getEffectiveSliderStyle() на каждой отрисовке,
            // стиль переключателя — в Switch на каждой; перезапуск не нужен, хватает пересборки
            // вьюх — так же делает NekoGeneralSettingsActivity.
            NaConfig.INSTANCE.getSliderStyle().setConfigInt(
                    isMd3(NaConfig.INSTANCE.getSliderStyle().Int()) ? 0 : STYLE_MD3);
            if (avatarCornersPreviewCell != null) {
                avatarCornersPreviewCell.invalidate();
            }
            rebuildAllAndSelf(view, isMd3(NaConfig.INSTANCE.getSliderStyle().Int()));
            return;
        } else if (position == md3SwitchRow) {
            NaConfig.INSTANCE.getSwitchStyle().setConfigInt(
                    isMd3Switch(NaConfig.INSTANCE.getSwitchStyle().Int()) ? 0 : SWITCH_STYLE_M3);
            rebuildAllAndSelf(view, isMd3Switch(NaConfig.INSTANCE.getSwitchStyle().Int()));
            return;
        } else if (position == md3ChatHeaderRow) {
            boolean enable = !AppearanceConfig.newChatHeaderStyle.Bool();
            AppearanceConfig.newChatHeaderStyle.setConfigBool(enable);
            if (enable) {
                AppearanceConfig.iosChatHeader.setConfigBool(false);
                notifyRow(iosChatHeaderRow);
            }
            rebuildAllAndSelf(view, enable);
            return;
        } else if (position == md3NavBarRow) {
            boolean enable = !AppearanceConfig.newNavigationBarStyle.Bool();
            AppearanceConfig.newNavigationBarStyle.setConfigBool(enable);
            if (enable) {
                AppearanceConfig.iosNavigationBarStyle.setConfigBool(false);
                notifyRow(iosNavBarRow);
                leaveFloatingBottomNavigation();
            }
            rebuildAllAndSelf(view, enable);
            return;
        } else if (position == md3ListItemsRow) {
            AppearanceConfig.m3ListItems.setConfigBool(!AppearanceConfig.m3ListItems.Bool());
            onM3ListItemsChanged();
            rebuildAllAndSelf(view, AppearanceConfig.m3ListItems.Bool());
            return;
        } else if (position == md3PlayerRow) {
            AppearanceConfig.md3Player.setConfigBool(!AppearanceConfig.md3Player.Bool());
            rebuildAllAndSelf(view, AppearanceConfig.md3Player.Bool());
            return;
        } else if (position == md3MiniPlayerRow) {
            AppearanceConfig.md3MiniPlayer.setConfigBool(!AppearanceConfig.md3MiniPlayer.Bool());
            rebuildAllAndSelf(view, AppearanceConfig.md3MiniPlayer.Bool());
            return;
        } else if (position == md3QrScannerRow) {
            AppearanceConfig.md3QrScanner.setConfigBool(!AppearanceConfig.md3QrScanner.Bool());
            rebuildAllAndSelf(view, AppearanceConfig.md3QrScanner.Bool());
            return;
        } else if (position == iosGroupRow) {
            iosExpanded = !iosExpanded;
            rebuildRowsAndNotify();
            return;
        } else if (position == iosNavBarRow) {
            boolean enable = !AppearanceConfig.iosNavigationBarStyle.Bool();
            AppearanceConfig.iosNavigationBarStyle.setConfigBool(enable);
            if (enable) {
                AppearanceConfig.newNavigationBarStyle.setConfigBool(false);
                notifyRow(md3NavBarRow);
            }
            rebuildAllAndSelf(view, enable);
            return;
        } else if (position == iosChatHeaderRow) {
            boolean enable = !AppearanceConfig.iosChatHeader.Bool();
            AppearanceConfig.iosChatHeader.setConfigBool(enable);
            if (enable) {
                AppearanceConfig.newChatHeaderStyle.setConfigBool(false);
                notifyRow(md3ChatHeaderRow);
            }
            rebuildAllAndSelf(view, enable);
            return;
        } else if (position == dividerStyleRow) {
            showSelector(position, getString(R.string.OEAppearanceDividerStyle), new CharSequence[]{
                    getString(R.string.OEAppearanceDividerHidden),
                    getString(R.string.OEAppearanceDividerLine),
                    getString(R.string.OEAppearanceDividerSegments)
            }, AppearanceConfig.dividerStyle, this::onDividerStyleChanged);
            return;
        } else if (position == glassOutlineRow) {
            showSelector(position, getString(R.string.OEAppearanceGlassOutline), new CharSequence[]{
                    getString(R.string.OEAppearanceGlassOutlineGlare),
                    getString(R.string.OEAppearanceGlassOutlineSolid),
                    getString(R.string.OEAppearanceGlassOutlineHidden)
            }, AppearanceConfig.glassOutlineStyle, null);
            return;
        } else if (position == startupFolderRow) {
            showStartupFolderDialog(position);
            return;
        } else if (position == tabTitleStyleRow) {
            if (getParentActivity() == null) {
                return;
            }
            // Порядок пунктов диалога свой, значения NekoConfig.tabsTitleType тоже
            // (0 TEXT, 1 ICON, 2 MIX),
            // поэтому индекс диалога отображается через TAB_TITLE_ORDER.
            AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
            builder.setTitle(getString(R.string.OEAppearanceTabTitleStyle));
            builder.setItems(tabTitleOptions(), (dialog, which) -> {
                NekoConfig.tabsTitleType.setConfigInt(TAB_TITLE_ORDER[clamp(which, TAB_TITLE_ORDER.length)]);
                if (listAdapter != null) {
                    listAdapter.notifyItemChanged(position);
                }
                if (foldersPreviewCell != null) {
                    foldersPreviewCell.updateTabTitle(true);
                    foldersPreviewCell.updateTabIcons(true);
                }
                getNotificationCenter().postNotificationName(NotificationCenter.dialogFiltersUpdated);
            });
            builder.setNegativeButton(getString(R.string.Cancel), null);
            showDialog(builder.create());
            return;
        } else if (position == tabCounterRow) {
            showSelector(position, getString(R.string.OEAppearanceTabCounter), new CharSequence[]{
                    getString(R.string.OEAppearanceTabCounterAll),
                    getString(R.string.OEAppearanceTabCounterUnmuted),
                    getString(R.string.OEAppearanceTabCounterOff)
            }, NaConfig.INSTANCE.getIgnoreUnreadCount(), () -> {
                if (foldersPreviewCell != null) {
                    foldersPreviewCell.updateTabCounter(true);
                }
                showRestartHint();
            });
            return;
        } else if (position == centerTitleRow) {
            // Обычный переключатель, а не селектор из четырёх пунктов:
            // центровка либо есть, либо нет.
            AppearanceConfig.setCenterTitle(!AppearanceConfig.centerTitle());
            if (view instanceof org.telegram.ui.Cells.TextCheckCell) {
                ((org.telegram.ui.Cells.TextCheckCell) view)
                        .setChecked(AppearanceConfig.INSTANCE.centerTitle());
            }
            if (chatListPreviewCell != null) {
                chatListPreviewCell.updateCentered(true);
            }
            rebuildAll();
            return;
        } else if (position == titleTextRow) {
            Runnable onTitleTextChanged = () -> {
                if (chatListPreviewCell != null) {
                    chatListPreviewCell.updateTitle(true);
                    // Эмодзи-статус стоит вплотную к заголовку, и его позиция зависит от длины
                    // текста.
                    chatListPreviewCell.updateStatus(true);
                }
                getNotificationCenter().postNotificationName(
                        NotificationCenter.currentUserPremiumStatusChanged);
                // Сам заголовок списка чатов ставится один раз в DialogsActivity.createView
                // (:3645), по уведомлению он не переустанавливается — нужна пересборка вьюх.
                rebuildAll();
            };
            showTitleTextSelector(onTitleTextChanged);
            return;
        } else if (position == forceSnowRow) {
            boolean enabled = NekoConfig.actionBarDecoration.Int() != 1;
            NekoConfig.actionBarDecoration.setConfigInt(enabled ? 1 : 0);
            NaConfig.INSTANCE.getChatDecoration().setConfigInt(enabled ? 1 : 0);
            if (view instanceof TextCheckCell) {
                ((TextCheckCell) view).setChecked(enabled);
            }
            rebuildAll();
            if (enabled) {
                showPowerSaverNotice();
            }
            return;
        } else if (position == forceBlurRow) {
            boolean enabled = !LiteMode.isEnabledSetting(LiteMode.FLAG_CHAT_BLUR);
            LiteMode.toggleFlag(LiteMode.FLAG_CHAT_BLUR, enabled);
            if (view instanceof TextCheckCell) {
                ((TextCheckCell) view).setChecked(enabled);
            }
            rebuildAll();
            if (enabled) {
                showPowerSaverNotice();
            }
            return;
        } else if (position == glassMessageMenuRow) {
            boolean enabled = AppearanceConfig.glassMessageMenu.toggleConfigBool();
            if (view instanceof TextCheckCell) {
                ((TextCheckCell) view).setChecked(enabled);
            }
            // Стеклянное меню рисуется поверх
            // блюра, и без него настройка не даёт ничего видимого, поэтому предлагаем включить.
            if (enabled && !LiteMode.isEnabledSetting(LiteMode.FLAG_CHAT_BLUR) && getParentActivity() != null) {
                BulletinFactory.of(this)
                        .createSimpleBulletin(R.raw.info,
                                getString(R.string.OEAppearanceGlassMessageMenuBlurOff),
                                getString(R.string.Enable),
                                () -> {
                                    LiteMode.toggleFlag(LiteMode.FLAG_CHAT_BLUR, true);
                                    notifyRow(forceBlurRow);
                                    rebuildAll();
                                    showPowerSaverNotice();
                                })
                        .show();
            } else if (enabled) {
                showPowerSaverNotice();
            }
            return;
        } else if (position == separateHeadersRow
                && AppearanceConfig.sectionsSeparatedHeadersForced()) {
            // При «Сегментах» строка нарисована выключенной,
            // клик по ней ничего не меняет.
            return;
        }

        ConfigItem item = null;
        boolean rebuild = false;
        boolean restart = false;
        boolean clearTypefaces = false;

        if (position == useSystemFontsRow) {
            item = NekoConfig.typeface;
            restart = true;
            clearTypefaces = true;
        } else if (position == gooeyAvatarRow) {
            item = AppearanceConfig.gooeyAvatarAnimation;
        } else if (position == customThemesRow) {
            item = AppearanceConfig.customThemes;
        } else if (position == separateHeadersRow) {
            item = AppearanceConfig.separateHeaders;
        } else if (position == disableAvatarBlurRow) {
            item = NaConfig.INSTANCE.getDisableAvatarBlur();
            rebuild = true;
        } else if (position == singleCornerRadiusRow) {
            item = AppearanceConfig.singleCornerRadius;
            rebuild = true;
        } else if (position == senderMiniAvatarsRow) {
            item = AppearanceConfig.senderMiniAvatars;
        } else if (position == savedButtonRow) {
            item = AppearanceConfig.savedMessagesHeaderButton;
        } else if (position == pinInSelectionRow) {
            item = AppearanceConfig.pinInSelectionBar;
        } else if (position == sortByUnreadRow) {
            item = NaConfig.INSTANCE.getSortByUnread();
        } else if (position == unlimitedPinnedRow) {
            item = NekoConfig.unlimitedPinnedDialogs;
        } else if (position == hideArchiveRow) {
            item = NaConfig.INSTANCE.getHideArchive();
        } else if (position == archiveOnPullRow) {
            item = NekoConfig.openArchiveOnPull;
        } else if (position == disableUnarchiveSwipeRow) {
            item = NaConfig.INSTANCE.getDoNotUnarchiveBySwipe();
        } else if (position == localPremiumFolderIconsRow) {
            item = AppearanceConfig.localPremiumFolderIcons;
        }

        if (item == null) {
            return;
        }

        boolean value = item.toggleConfigBool();
        if (position == sortByUnreadRow) {
            getMessagesController().sortDialogs(null);
            getNotificationCenter().postNotificationName(NotificationCenter.dialogsNeedReload, true);
        }
        if (position == hideArchiveRow) {
            getMessagesController().checkArchiveFolder();
            getNotificationCenter().postNotificationName(NotificationCenter.dialogsNeedReload, true);
            rebuildRowsAndNotify();
        }
        if (position == localPremiumFolderIconsRow) {
            for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
                if (UserConfig.isValidAccount(account)) {
                    NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.localFolderIconsChanged);
                }
            }
            notifyRow(foldersDividerRow);
        }
        if (clearTypefaces) {
            AndroidUtilities.clearTypefaceCache();
        }
        if (view instanceof TextCheckCell) {
            ((TextCheckCell) view).setChecked(value);
        }
        if (rebuild) {
            rebuildAll();
        }
        if (restart) {
            showRestartHint();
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
                case TYPE_EXPANDABLE_SWITCH:
                    view = new org.telegram.ui.Cells.TextCheckCell2(mContext);
                    view.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite));
                    break;
                case TYPE_ROUND_CHECK: {
                    // Тип 4 — круглая галочка с отступом под вложенный пункт,
                    // ровно как у exteraGram в UniversalAdapter (view type 35).
                    org.telegram.ui.Cells.CheckBoxCell checkBoxCell =
                            new org.telegram.ui.Cells.CheckBoxCell(mContext, 4, 21, resourcesProvider);
                    checkBoxCell.getCheckBoxRound().setColor(Theme.key_switch2TrackChecked,
                            Theme.key_radioBackground, Theme.key_checkboxCheck);
                    checkBoxCell.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite));
                    view = checkBoxCell;
                    break;
                }
                case TYPE_AVATAR_CORNERS:
                    avatarCornersPreviewCell = new AvatarCornersPreviewCell(mContext,
                            OpenExteraAppearanceActivity.this::rebuildAll);
                    avatarCornersPreviewCell.setNeedDivider(true);
                    view = avatarCornersPreviewCell;
                    break;
                case TYPE_CHAT_LIST:
                    chatListPreviewCell = new ChatListPreviewCell(mContext);
                    view = chatListPreviewCell;
                    break;
                case TYPE_FOLDERS:
                    foldersPreviewCell = new FoldersPreviewCell(mContext, resourcesProvider);
                    view = foldersPreviewCell;
                    break;
                case TYPE_FAB_SHAPE:
                    fabShapeCell = new FabShapeCell(mContext,
                            OpenExteraAppearanceActivity.this::rebuildAll);
                    fabShapeCell.setNeedDivider(true);
                    view = fabShapeCell;
                    break;
                case TYPE_DETAIL_SETTINGS: {
                    // Базовый класс делает такую же ячейку, но многострочной; exteraGram
                    // (asButtonWithSubtext(..., 64, 60) :456-458) держит ровно 64 dp.
                    TextDetailSettingsCell detailCell = new TextDetailSettingsCell(mContext);
                    detailCell.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite));
                    detailCell.setMultilineDetail(false);
                    view = detailCell;
                    break;
                }
                case TYPE_SECTION_SLIDER:
                    AvatarCornersSeekBar slider = new AvatarCornersSeekBar(mContext,
                            OpenExteraAppearanceActivity.this::onSectionRadiusChanged,
                            0, AppearanceConfig.AVATAR_CORNERS_MAX,
                            getString(R.string.OEAppearanceSectionRadius),
                            getString(R.string.OEAppearanceSectionRadiusOff),
                            getString(R.string.OEAppearanceSectionRadiusMax));
                    slider.setValueSuffix("dp");
                    slider.setValue(AppearanceConfig.sectionRadius.Int());
                    slider.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite));
                    view = slider;
                    break;
                default:
                    return super.onCreateViewHolder(parent, viewType);
            }
            view.setLayoutParams(new RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT));
            return new RecyclerListView.Holder(view);
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position, boolean partial) {
            switch (holder.getItemViewType()) {
                case TYPE_HEADER: {
                    HeaderCell cell = (HeaderCell) holder.itemView;
                    if (position == appearanceHeaderRow) {
                        cell.setText(getString(R.string.OEAppearanceGeneral));
                    } else if (position == sectionsHeaderRow) {
                        cell.setText(getString(R.string.OEAppearanceSections));
                    } else if (position == blurHeaderRow) {
                        cell.setText(getString(R.string.OEAppearanceBlur));
                    } else if (position == chatListHeaderRow) {
                        cell.setText(getString(R.string.OEAppearanceChatList));
                    } else if (position == foldersHeaderRow) {
                        cell.setText(getString(R.string.OEAppearanceFolders));
                    } else if (position == linksHeaderRow) {
                        cell.setText(getString(R.string.OEAppearanceInterface));
                    }
                    break;
                }
                case TYPE_CHECK: {
                    TextCheckCell cell = (TextCheckCell) holder.itemView;
                    // Ячейки переиспользуются, поэтому «включённость» надо возвращать явно:
                    // иначе строка, побывавшая заблокированной, останется полупрозрачной.
                    cell.setEnabled(position != separateHeadersRow
                            || !AppearanceConfig.sectionsSeparatedHeadersForced(), null);
                    if (position == centerTitleRow) {
                        cell.setTextAndCheck(getString(R.string.OEAppearanceCenterTitle),
                                AppearanceConfig.INSTANCE.centerTitle(), true);
                    } else if (position == useSystemFontsRow) {
                        cell.setTextAndCheck(getString(R.string.OEAppearanceUseSystemFonts), NekoConfig.typeface.Bool(), true);
                    } else if (position == gooeyAvatarRow) {
                        cell.setTextAndCheck(getString(R.string.OEAppearanceGooeyAvatar), AppearanceConfig.gooeyAvatarAnimation.Bool(), true);
                    } else if (position == customThemesRow) {
                        cell.setTextAndCheck(getString(R.string.OEAppearanceCustomThemes), AppearanceConfig.customThemes.Bool(), false);
                    } else if (position == separateHeadersRow) {
                        cell.setTextAndCheck(getString(R.string.OEAppearanceSeparateHeaders), AppearanceConfig.sectionsSeparatedHeaders(), true);
                    } else if (position == glassMessageMenuRow) {
                        cell.setTextAndValueAndCheck(getString(R.string.OEAppearanceGlassMessageMenu), getString(R.string.OEAppearanceGlassMessageMenuInfo), AppearanceConfig.glassMessageMenu.Bool(), true, true);
                    } else if (position == forceBlurRow) {
                        cell.setTextAndCheck(getString(R.string.OEAppearanceForceBlur), LiteMode.isEnabledSetting(LiteMode.FLAG_CHAT_BLUR), true);
                    } else if (position == disableAvatarBlurRow) {
                        cell.setTextAndCheck(getString(R.string.OEAppearanceDisableAvatarBlur), NaConfig.INSTANCE.getDisableAvatarBlur().Bool(), false);
                    } else if (position == singleCornerRadiusRow) {
                        cell.setTextAndCheck(getString(R.string.OEAppearanceSingleCornerRadius), AppearanceConfig.singleCornerRadius.Bool(), false);
                    } else if (position == forceSnowRow) {
                        cell.setTextAndValueAndCheck(getString(R.string.OEAppearanceForceSnow), getString(R.string.OEAppearanceForceSnowInfo), NekoConfig.actionBarDecoration.Int() == 1, true, true);
                    } else if (position == localPremiumFolderIconsRow) {
                        cell.setTextAndCheck(getString(R.string.OEAppearanceLocalPremiumFolderIcons),
                                AppearanceConfig.localPremiumFolderIcons(), false);
                    } else if (position == senderMiniAvatarsRow) {
                        cell.setTextAndCheck(getString(R.string.OEAppearanceSenderMiniAvatars), AppearanceConfig.senderMiniAvatars.Bool(), true);
                    } else if (position == savedButtonRow) {
                        cell.setTextAndValueAndCheck(getString(R.string.OEAppearanceSavedButton), getString(R.string.OEAppearanceSavedButtonInfo), AppearanceConfig.savedMessagesHeaderButton.Bool(), true, true);
                    } else if (position == pinInSelectionRow) {
                        cell.setTextAndValueAndCheck(getString(R.string.OEAppearancePinInSelection), getString(R.string.OEAppearancePinInSelectionInfo), AppearanceConfig.pinInSelectionBar.Bool(), true, true);
                    } else if (position == sortByUnreadRow) {
                        cell.setTextAndCheck(getString(R.string.SortByUnread), NaConfig.INSTANCE.getSortByUnread().Bool(), true);
                    } else if (position == unlimitedPinnedRow) {
                        cell.setTextAndValueAndCheck(getString(R.string.UnlimitedPinnedDialogs), getString(R.string.UnlimitedPinnedDialogsAbout), NekoConfig.unlimitedPinnedDialogs.Bool(), true, true);
                    } else if (position == hideArchiveRow) {
                        cell.setTextAndCheck(getString(R.string.OEGeneralHideArchive), NaConfig.INSTANCE.getHideArchive().Bool(), !NaConfig.INSTANCE.getHideArchive().Bool());
                    } else if (position == archiveOnPullRow) {
                        cell.setTextAndCheck(getString(R.string.OEGeneralArchiveOnPull), NekoConfig.openArchiveOnPull.Bool(), true);
                    } else if (position == disableUnarchiveSwipeRow) {
                        cell.setTextAndCheck(getString(R.string.OEGeneralDisableUnarchiveSwipe), NaConfig.INSTANCE.getDoNotUnarchiveBySwipe().Bool(), false);
                    }
                    break;
                }
                case TYPE_EXPANDABLE_SWITCH: {
                    org.telegram.ui.Cells.TextCheckCell2 cell =
                            (org.telegram.ui.Cells.TextCheckCell2) holder.itemView;
                    // Иначе выключенная группа горит красным: Switch по умолчанию
                    // идёт в «разрешительных» цветах экрана прав участника.
                    cell.useStandardSwitchColors();
                    if (position == iosGroupRow) {
                        cell.setTextAndCheck(getString(R.string.OEAppearanceIosDesign),
                                iosSelectedCount() > 0, true);
                        cell.setCollapseArrow(iosSelectedCount() + "/" + IOS_STYLE_COUNT, !iosExpanded,
                                OpenExteraAppearanceActivity.this::toggleAllIosStyles);
                        break;
                    }
                    cell.setTextAndCheck(getString(R.string.OEAppearanceMaterialDesign3),
                            md3SelectedCount() > 0, true);
                    // Правая зона (76 dp за разделителем) — сам переключатель, как у exteraGram:
                    // туда уходит клик по мастер-тумблеру. Тело строки сворачивает группу.
                    cell.setCollapseArrow(md3SelectedCount() + "/" + MD3_STYLE_COUNT, !md3Expanded,
                            OpenExteraAppearanceActivity.this::toggleAllMd3StylesFromCell);
                    break;
                }
                case TYPE_ROUND_CHECK: {
                    org.telegram.ui.Cells.CheckBoxCell cell =
                            (org.telegram.ui.Cells.CheckBoxCell) holder.itemView;
                    if (position == md3LoadingRow) {
                        cell.setText(getString(R.string.OEAppearanceNewLoadingStyle), "",
                                AppearanceConfig.newLoadingStyle.Bool(), true, true);
                    } else if (position == md3SliderRow) {
                        cell.setText(getString(R.string.OEAppearanceSliderStyle), "",
                                isMd3(NaConfig.INSTANCE.getSliderStyle().Int()), true, true);
                    } else if (position == md3SwitchRow) {
                        cell.setText(getString(R.string.OEAppearanceSwitchStyle), "",
                                isMd3Switch(NaConfig.INSTANCE.getSwitchStyle().Int()), true, true);
                    } else if (position == md3ChatHeaderRow) {
                        cell.setText(getString(R.string.OEAppearanceNewChatHeaderStyle), "",
                                AppearanceConfig.newChatHeaderStyle.Bool(), true, true);
                    } else if (position == md3NavBarRow) {
                        cell.setText(getString(R.string.OEAppearanceNewNavigationBarStyle), "",
                                AppearanceConfig.newNavigationBarStyle.Bool(), true, true);
                    } else if (position == md3ListItemsRow) {
                        cell.setText(getString(R.string.OEAppearanceM3ListItems), "",
                                AppearanceConfig.m3ListItems.Bool(), true, true);
                    } else if (position == md3PlayerRow) {
                        cell.setText(getString(R.string.OEAppearanceMd3Player), "",
                                AppearanceConfig.md3Player.Bool(), true, true);
                    } else if (position == md3MiniPlayerRow) {
                        cell.setText(getString(R.string.OEAppearanceMd3MiniPlayer), "",
                                AppearanceConfig.md3MiniPlayer.Bool(), true, true);
                    } else if (position == md3QrScannerRow) {
                        cell.setText(getString(R.string.OEAppearanceMd3QrScanner), "",
                                AppearanceConfig.md3QrScanner.Bool(), true, true);
                    } else if (position == iosNavBarRow) {
                        cell.setText(getString(R.string.OEAppearanceIosNavigationBarStyle), "",
                                AppearanceConfig.iosNavigationBarStyle.Bool(), true, true);
                    } else if (position == iosChatHeaderRow) {
                        cell.setText(getString(R.string.OEAppearanceIosChatHeader), "",
                                AppearanceConfig.iosChatHeader.Bool(), true, true);
                    }
                    cell.setPad(1);
                    // По умолчанию ячейка этого типа красит текст серым; у exteraGram
                    // вложенные пункты того же цвета, что и обычные строки.
                    cell.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
                    break;
                }
                case TYPE_SETTINGS: {
                    TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                    if (position == dividerStyleRow) {
                        String[] v = {getString(R.string.OEAppearanceDividerHidden), getString(R.string.OEAppearanceDividerLine), getString(R.string.OEAppearanceDividerSegments)};
                        cell.setTextAndValue(getString(R.string.OEAppearanceDividerStyle), v[clamp(AppearanceConfig.dividerStyle.Int(), v.length)], false);
                    } else if (position == glassOutlineRow) {
                        String[] v = {getString(R.string.OEAppearanceGlassOutlineGlare), getString(R.string.OEAppearanceGlassOutlineSolid), getString(R.string.OEAppearanceGlassOutlineHidden)};
                        cell.setTextAndValue(getString(R.string.OEAppearanceGlassOutline), v[clamp(AppearanceConfig.glassOutlineStyle.Int(), v.length)], true);
                    } else if (position == startupFolderRow) {
                        cell.setTextAndValue(getString(R.string.OEStartupFolder), startupFolderValue(), true);
                    } else if (position == tabTitleStyleRow) {
                        CharSequence[] v = tabTitleOptions();
                        cell.setTextAndValue(getString(R.string.OEAppearanceTabTitleStyle), v[tabTitleIndex(NekoConfig.tabsTitleType.Int())], true);
                    } else if (position == tabCounterRow) {
                        String[] v = {getString(R.string.OEAppearanceTabCounterAll),
                                getString(R.string.OEAppearanceTabCounterUnmuted),
                                getString(R.string.OEAppearanceTabCounterOff)};
                        cell.setTextAndValue(getString(R.string.OEAppearanceTabCounter), v[clamp(NaConfig.INSTANCE.getIgnoreUnreadCount().Int(), v.length)], true);
                    } else if (position == titleTextRow) {
                        CharSequence[] v = titleTextOptions();
                        int titleText = clamp(AppearanceConfig.titleText.Int(), v.length);
                        cell.setTextAndValue(getString(R.string.OEAppearanceTitleText),
                                titleText == AppearanceConfig.TITLE_TEXT_CUSTOM ? NaConfig.INSTANCE.getCustomTitle().String() : v[titleText], true);
                    }
                    break;
                }
                case TYPE_DETAIL_SETTINGS: {
                    // Иконка слева, подпись под заголовком.
                    TextDetailSettingsCell cell = (TextDetailSettingsCell) holder.itemView;
                    if (position == appNavigationRow) {
                        cell.setTextAndValueAndIcon(getString(R.string.OEAppearanceNavigation), getString(R.string.OEAppearanceNavigationSub), R.drawable.msg_newphone, true);
                    } else if (position == iconPacksRow) {
                        cell.setTextAndValueAndIcon(getString(R.string.OEAppearanceIconPacks), activeIconPackName(), R.drawable.msg_sticker, true);
                    } else if (position == appIconRow) {
                        cell.setTextAndValueAndIcon(getString(R.string.AppIcon), AppIcons.title(AppIcons.current()), R.drawable.msg_theme, true);
                    } else if (position == emojiSetsRow) {
                        cell.setTextAndValueAndIcon(getString(R.string.EmojiSets), activeEmojiSetName(), R.drawable.msg_emoji_smiles, true);
                    } else if (position == pillStackRow) {
                        cell.setTextAndValueAndIcon(getString(R.string.OEAppearancePillStack), getString(R.string.OEAppearancePillStackInfo), R.drawable.outline_header_search, true);
                    } else if (position == playerStyleRow) {
                        cell.setTextAndValueAndIcon(getString(R.string.OEPlayerStyleTitle), getString(R.string.OEPlayerStyleInfo), R.drawable.msg_filled_data_music, true);
                    } else if (position == hidingRow) {
                        cell.setTextAndValueAndIcon(getString(R.string.OEAppearanceHiding), getString(R.string.OEAppearanceHidingInfo), R.drawable.msg_archive_hide, false);
                    }
                    break;
                }
                case TYPE_INFO_PRIVACY: {
                    TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                    if (position == avatarsDividerRow) {
                        cell.setText(getString(R.string.OEAppearanceSingleCornerRadiusInfo));
                    } else if (position == chatListDividerRow) {
                        cell.setText(getString(R.string.OEAppearanceChatListInfo));
                    } else if (position == foldersDividerRow) {
                        cell.setText(getString(R.string.OELocalFolderIconDeviceOnly));
                    }
                    cell.setBackground(Theme.getThemedDrawable(mContext,
                            R.drawable.greydivider,
                            Theme.key_windowBackgroundGrayShadow));
                    break;
                }
            }
        }

        /**
         * Свои типы ячеек базовый адаптер считает некликабельными.
         *
         * Для превью это верно, а группа Material Design 3 и галочки внутри неё
         * обработчики имеют: RecyclerListView не только не доводил до них клик,
         * но и звал setEnabled(false) на строке (onChildAttachedToWindow) — из-за
         * чего вся группа выглядела погашенной.
         */
        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            final int type = holder.getItemViewType();
            if (type == TYPE_EXPANDABLE_SWITCH || type == TYPE_ROUND_CHECK) {
                return true;
            }
            return super.isEnabled(holder);
        }

        @Override
        public int getItemViewType(int position) {
            if (position == avatarCornersPreviewRow) {
                return TYPE_AVATAR_CORNERS;
            } else if (position == chatListPreviewRow) {
                return TYPE_CHAT_LIST;
            } else if (position == foldersPreviewRow) {
                return TYPE_FOLDERS;
            } else if (position == sectionRadiusRow) {
                return TYPE_SECTION_SLIDER;
            } else if (position == appearanceHeaderRow || position == sectionsHeaderRow
                    || position == blurHeaderRow || position == chatListHeaderRow
                    || position == foldersHeaderRow || position == linksHeaderRow) {
                return TYPE_HEADER;
            } else if (position == avatarsDividerRow || position == chatListDividerRow
                    || (position == foldersDividerRow && AppearanceConfig.localPremiumFolderIcons())) {
                return TYPE_INFO_PRIVACY;
            } else if (position == appearanceDividerRow || position == sectionsDividerRow
                    || position == blurDividerRow || position == linksDividerRow
                    || position == foldersDividerRow) {
                return TYPE_SHADOW;
            } else if (position == fabShapeRow) {
                return TYPE_FAB_SHAPE;
            } else if (position == appNavigationRow || position == iconPacksRow
                    || position == appIconRow || position == emojiSetsRow
                    || position == pillStackRow || position == playerStyleRow || position == hidingRow) {
                return TYPE_DETAIL_SETTINGS;
            } else if (position == md3GroupRow || position == iosGroupRow) {
                return TYPE_EXPANDABLE_SWITCH;
            } else if (position == md3LoadingRow || position == md3SliderRow
                    || position == md3SwitchRow || position == md3ChatHeaderRow
                    || position == md3NavBarRow || position == md3ListItemsRow
                    || position == md3PlayerRow || position == md3MiniPlayerRow
                    || position == md3QrScannerRow
                    || position == iosNavBarRow || position == iosChatHeaderRow) {
                return TYPE_ROUND_CHECK;
            } else if (position == dividerStyleRow || position == glassOutlineRow
                    || position == tabTitleStyleRow
                    || position == startupFolderRow
                    || position == tabCounterRow || position == titleTextRow) {
                return TYPE_SETTINGS;
            }
            return TYPE_CHECK;
        }
    }

    /** Сколько стилей MD3 включено. Счётчик «N/9» рядом с шевроном. */
    private static final int MD3_STYLE_COUNT = 9;
    /** Значение селектора NagramX, соответствующее Material Design 3. */
    private static final int STYLE_MD3 = 2;

    private static final int SWITCH_STYLE_M3 = org.telegram.ui.Components.Switch.SWITCH_STYLE_M3;

    private static boolean isMd3(int styleValue) {
        return styleValue == STYLE_MD3;
    }

    private static boolean isMd3Switch(int styleValue) {
        return styleValue == STYLE_MD3 || styleValue == SWITCH_STYLE_M3;
    }

    private int md3SelectedCount() {
        int n = 0;
        if (AppearanceConfig.newLoadingStyle.Bool()) n++;
        if (isMd3(NaConfig.INSTANCE.getSliderStyle().Int())) n++;
        if (isMd3Switch(NaConfig.INSTANCE.getSwitchStyle().Int())) n++;
        if (AppearanceConfig.newChatHeaderStyle.Bool()) n++;
        if (AppearanceConfig.newNavigationBarStyle.Bool()) n++;
        if (AppearanceConfig.m3ListItems.Bool()) n++;
        if (AppearanceConfig.md3Player.Bool()) n++;
        if (AppearanceConfig.md3MiniPlayer.Bool()) n++;
        if (AppearanceConfig.md3QrScanner.Bool()) n++;
        return n;
    }

    private void onM3ListItemsChanged() {
        AppearanceConfig.invalidateDividerStyle();
        Theme.applyCommonTheme();
        if (listAdapter != null && separateHeadersRow >= 0) {
            listAdapter.notifyItemChanged(separateHeadersRow);
        }
        if (listView != null) {
            listView.invalidateItemDecorations();
        }
    }

    /**
     * Клик по мастер-переключателю группы: если включено хоть что-то — гасим всё,
     * иначе включаем всё. Так же ведёт себя handleMD3StylesSwitchClick exteraGram.
     */
    private void toggleAllMd3StylesFromCell() {
        toggleAllMd3Styles();
    }

    private static void leaveFloatingBottomNavigation() {
        if (MainTabsLayout.isBottomNavigationFloating()) {
            MainTabsLayout.setBottomNavigationMode(MainTabsLayout.BOTTOM_NAVIGATION_MODE_SHOW);
        }
    }

    private static final int IOS_STYLE_COUNT = 2;

    private int iosSelectedCount() {
        int n = 0;
        if (AppearanceConfig.iosNavigationBarStyle.Bool()) n++;
        if (AppearanceConfig.iosChatHeader.Bool()) n++;
        return n;
    }

    private void toggleAllIosStyles() {
        boolean enable = iosSelectedCount() == 0;
        AppearanceConfig.iosNavigationBarStyle.setConfigBool(enable);
        AppearanceConfig.iosChatHeader.setConfigBool(enable);
        if (enable) {
            AppearanceConfig.newNavigationBarStyle.setConfigBool(false);
            AppearanceConfig.newChatHeaderStyle.setConfigBool(false);
        }
        rebuildAll();
        rebuildRowsAndNotify();
    }

    private void toggleAllMd3Styles() {
        boolean enable = md3SelectedCount() == 0;
        AppearanceConfig.newLoadingStyle.setConfigBool(enable);
        AppearanceConfig.newChatHeaderStyle.setConfigBool(enable);
        AppearanceConfig.newNavigationBarStyle.setConfigBool(enable);
        AppearanceConfig.m3ListItems.setConfigBool(enable);
        AppearanceConfig.md3Player.setConfigBool(enable);
        AppearanceConfig.md3MiniPlayer.setConfigBool(enable);
        AppearanceConfig.md3QrScanner.setConfigBool(enable);
        onM3ListItemsChanged();
        if (enable) {
            AppearanceConfig.iosNavigationBarStyle.setConfigBool(false);
            AppearanceConfig.iosChatHeader.setConfigBool(false);
            leaveFloatingBottomNavigation();
        }
        NaConfig.INSTANCE.getSliderStyle().setConfigInt(enable ? STYLE_MD3 : 0);
        NaConfig.INSTANCE.getSwitchStyle().setConfigInt(enable ? SWITCH_STYLE_M3 : 0);
        if (avatarCornersPreviewCell != null) {
            avatarCornersPreviewCell.invalidate();
        }
        // Перезапуск не нужен: все восемь стилей читаются при отрисовке или при создании вьюх.
        rebuildAll();
        rebuildRowsAndNotify();
    }

    private String activeIconPackName() {
        IconPacksConfig.init();
        if (IconPacksConfig.enabled()) {
            ArrayList<String> names = new ArrayList<>();
            for (String id : IconPacksConfig.getActivePackIds()) {
                IconPack pack = IconPackStorage.findPackById(id);
                if (pack != null && !TextUtils.isEmpty(pack.getName())) {
                    names.add(pack.getName());
                }
            }
            if (!names.isEmpty()) {
                return TextUtils.join(", ", names);
            }
        }
        return BaseIconPacks.getName(BaseIconPacks.getSelected());
    }

    private String activeEmojiSetName() {
        if (NekoConfig.useSystemEmoji.Bool()) {
            return getString(R.string.OEAppearanceUseSystemEmoji);
        }
        EmojiHelper helper = EmojiHelper.getInstance();
        if (helper.getEmojiPacks().isEmpty()) {
            helper.loadEmojiPackInfo();
        }
        return helper.getSelectedPackName();
    }

    private static int clamp(int value, int size) {
        if (value < 0) return 0;
        if (value >= size) return size - 1;
        return value;
    }

    @Override
    public void onResume() {
        super.onResume();
        AndroidUtilities.runOnUIThread(this::invalidatePreviews);
        if (foldersPreviewCell != null) {
            foldersPreviewCell.updateAllChatsTabName(false);
        }
        if (listAdapter != null && emojiSetsRow >= 0) {
            listAdapter.notifyItemChanged(emojiSetsRow);
        }
    }

    @Override
    public void onFragmentDestroy() {
        // Отложенная пересборка после слайдера радиуса переживёт закрытие экрана, если её не снять.
        AndroidUtilities.cancelRunOnUIThread(sectionRadiusRebuild);
        super.onFragmentDestroy();
    }
}
