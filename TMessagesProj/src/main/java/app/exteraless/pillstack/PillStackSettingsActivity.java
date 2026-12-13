package app.exteraless.pillstack;

import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Locale;

import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;
import tw.nekomimi.nekogram.ui.cells.HeaderCell;

/**
 * Экран настроек Pill Stack: какие пилюли показывать, в каком порядке,
 * плюс параметры курсов и погоды.
 *
 * Полное имя класса — часть контракта с общим экраном настроек, не переименовывать.
 */
public class PillStackSettingsActivity extends BaseNekoSettingsActivity {

    private static final int TYPE_PILL = 100;

    private final ArrayList<Integer> activePills = new ArrayList<>();
    private final ArrayList<Integer> hiddenPills = new ArrayList<>();

    private ItemTouchHelper itemTouchHelper;

    private int infiniteScrollingRow;
    private int scrollingDividerRow;

    private int activeHeaderRow;
    private int activeStartRow;
    private int activeEndRow;
    private int activeEmptyRow;
    private int activeDividerRow;

    private int hiddenHeaderRow;
    private int hiddenStartRow;
    private int hiddenEndRow;
    private int hiddenEmptyRow;
    private int addRateRow;
    private int hiddenInfoRow;

    private int weatherRow;
    private int weatherDividerRow;

    private int resetRow;
    private int resetDividerRow;

    public PillStackSettingsActivity() {
        super();
        PillStackConfig.init();
    }

    @Override
    protected String getActionBarTitle() {
        return getString(R.string.PillStackTitle);
    }

    @Override
    public int getSearchGuid() {
        return 25000;
    }

    @Override
    public int getSearchIcon() {
        return R.drawable.msg_pin;
    }

    @Override
    public String getSearchPrefix() {
        return "PillStack";
    }

    @Override
    protected String getKey() {
        return "pillstack";
    }

    @Override
    protected void updateRows() {
        super.updateRows();

        PillStackConfig.sanitizePills();
        activePills.clear();
        activePills.addAll(PillStackConfig.getActivePills());
        hiddenPills.clear();
        hiddenPills.addAll(PillStackConfig.getHiddenPills());

        if (activePills.size() > 1) {
            infiniteScrollingRow = addRow("infiniteScrolling");
            scrollingDividerRow = addRow();
        } else {
            infiniteScrollingRow = scrollingDividerRow = -1;
        }

        activeHeaderRow = addRow("activePills");
        if (activePills.isEmpty()) {
            activeStartRow = activeEndRow = -1;
            activeEmptyRow = addRow();
        } else {
            activeEmptyRow = -1;
            activeStartRow = rowCount;
            rowCount += activePills.size();
            activeEndRow = rowCount;
        }
        activeDividerRow = addRow();

        hiddenHeaderRow = addRow("hiddenPills");
        if (hiddenPills.isEmpty()) {
            hiddenStartRow = hiddenEndRow = -1;
            hiddenEmptyRow = addRow();
        } else {
            hiddenEmptyRow = -1;
            hiddenStartRow = rowCount;
            rowCount += hiddenPills.size();
            hiddenEndRow = rowCount;
        }
        addRateRow = RateInstances.canAddMore() ? addRow("addRate") : -1;
        hiddenInfoRow = addRow();

        if (activePills.contains(PillType.WEATHER.id)) {
            // сами настройки погоды живут на отдельном экране (как в exteraGram)
            weatherRow = addRow("weather");
            weatherDividerRow = addRow();
        } else {
            weatherRow = weatherDividerRow = -1;
        }

        resetRow = addRow("reset");
        resetDividerRow = addRow();
    }

    @Override
    public View createView(Context context) {
        View view = super.createView(context);
        itemTouchHelper = new ItemTouchHelper(new ReorderCallback());
        itemTouchHelper.attachToRecyclerView(listView);
        return view;
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new ListAdapter(context);
    }

    private void saveLayout() {
        PillStackConfig.saveLayout(activePills, hiddenPills);
        PillStackEvents.notifyLayoutChanged();
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (infiniteScrollingRow != -1 && position == infiniteScrollingRow) {
            boolean value = PillStackConfig.infiniteScrolling.toggleConfigBool();
            if (view instanceof TextCheckCell) {
                ((TextCheckCell) view).setChecked(value);
            }
            return;
        }
        if (weatherRow != -1 && position == weatherRow) {
            presentFragment(new app.exteraless.pillstack.pills.weather.WeatherSettingsActivity(true));
            return;
        }
        if (addRateRow != -1 && position == addRateRow) {
            RateInstances.Instance created = RateInstances.create(RateInstances.defaultBase(), PillCurrencies.AUTO);
            if (created == null) {
                return;
            }
            hiddenPills.remove(Integer.valueOf(created.id));
            if (!activePills.contains(created.id)) {
                activePills.add(created.id);
            }
            saveLayout();
            updateRowsAndNotify();
            PillStackEvents.notifyLayoutChanged();
            return;
        }
        if (position == resetRow) {
            showResetConfirmDialog();
            return;
        }
        if (activeStartRow != -1 && position >= activeStartRow && position < activeEndRow) {
            int id = activePills.get(position - activeStartRow);
            activePills.remove(Integer.valueOf(id));
            hiddenPills.add(id);
            saveLayout();
            updateRowsAndNotify();
            return;
        }
        if (hiddenStartRow != -1 && position >= hiddenStartRow && position < hiddenEndRow) {
            int id = hiddenPills.get(position - hiddenStartRow);
            hiddenPills.remove(Integer.valueOf(id));
            activePills.add(id);
            saveLayout();
            updateRowsAndNotify();
        }
    }

    @Override
    protected boolean onItemLongClick(View view, int position, float x, float y) {
        int id = -1;
        if (activeStartRow != -1 && position >= activeStartRow && position < activeEndRow) {
            id = activePills.get(position - activeStartRow);
        } else if (hiddenStartRow != -1 && position >= hiddenStartRow && position < hiddenEndRow) {
            id = hiddenPills.get(position - hiddenStartRow);
        }
        if (id == -1 || !RateInstances.isRateInstance(id)) {
            return false;
        }
        showRemoveRateDialog(id);
        return true;
    }

    private void showRemoveRateDialog(int pillId) {
        Context context = getParentActivity();
        if (context == null) {
            return;
        }
        AlertDialog dialog = new AlertDialog.Builder(context, resourcesProvider)
                .setTitle(getString(R.string.PillStackRemoveRate))
                .setPositiveButton(getString(R.string.Delete), (d, which) -> {
                    RateInstances.remove(pillId);
                    activePills.remove(Integer.valueOf(pillId));
                    hiddenPills.remove(Integer.valueOf(pillId));
                    saveLayout();
                    updateRowsAndNotify();
                    PillStackEvents.notifyLayoutChanged();
                })
                .setNegativeButton(getString(R.string.Cancel), null)
                .create();
        showDialog(dialog);
        View button = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (button instanceof TextView) {
            ((TextView) button).setTextColor(getThemedColor(Theme.key_text_RedBold));
        }
    }

    private void showResetConfirmDialog() {
        Context context = getParentActivity();
        if (context == null) {
            return;
        }
        AlertDialog dialog = new AlertDialog.Builder(context, resourcesProvider)
                .setTitle(getString(R.string.PillStackReset))
                .setMessage(getString(R.string.PillStackResetConfirm))
                .setPositiveButton(getString(R.string.Reset), (d, which) -> {
                    PillStackConfig.resetLayout();
                    updateRowsAndNotify();
                    PillStackEvents.notifyLayoutChanged();
                    BulletinFactory.of(this).createSimpleBulletin(R.raw.done, getString(R.string.PillStackResetDone)).show();
                })
                .setNegativeButton(getString(R.string.Cancel), null)
                .create();
        showDialog(dialog);
        View button = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (button instanceof TextView) {
            ((TextView) button).setTextColor(getThemedColor(Theme.key_text_RedBold));
        }
    }

    private void updateRowsAndNotify() {
        updateRows();
        if (listAdapter != null) {
            listAdapter.notifyDataSetChanged();
        }
    }

    private String getWeatherLocationValue() {
        if (PillStackConfig.useCurrentLocation()) {
            return getString(R.string.PillStackWeatherCurrentLocation);
        }
        return getWeatherCustomLocationValue();
    }

    private String getWeatherCustomLocationValue() {
        String address = PillStackConfig.weatherAddress.String();
        if (address != null && !address.isEmpty()) {
            return address;
        }
        if (PillStackConfig.hasCustomWeatherLocation()) {
            return String.format(Locale.US, "%.4f, %.4f",
                    PillStackConfig.customWeatherLatitude(), PillStackConfig.customWeatherLongitude());
        }
        return getString(R.string.PillStackWeatherLocationNotSet);
    }

    /** Перетаскивание внутри секции активных пилюль. */
    private class ReorderCallback extends ItemTouchHelper.Callback {

        @Override
        public boolean isLongPressDragEnabled() {
            return false;
        }

        @Override
        public int getMovementFlags(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
            int position = viewHolder.getAdapterPosition();
            if (activeStartRow == -1 || activePills.size() <= 1 || position < activeStartRow || position >= activeEndRow) {
                return makeMovementFlags(0, 0);
            }
            return makeMovementFlags(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0);
        }

        @Override
        public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder source, @NonNull RecyclerView.ViewHolder target) {
            int from = source.getAdapterPosition();
            int to = target.getAdapterPosition();
            if (activeStartRow == -1 || to < activeStartRow || to >= activeEndRow) {
                return false;
            }
            Collections.swap(activePills, from - activeStartRow, to - activeStartRow);
            listAdapter.notifyItemMoved(from, to);
            return true;
        }

        @Override
        public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
        }

        @Override
        public void clearView(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
            super.clearView(recyclerView, viewHolder);
            viewHolder.itemView.setPressed(false);
            saveLayout();
            if (listAdapter != null && activeStartRow != -1 && !activePills.isEmpty()) {
                listAdapter.notifyItemRangeChanged(activeStartRow, activePills.size());
            }
        }

        @Override
        public void onSelectedChanged(RecyclerView.ViewHolder viewHolder, int actionState) {
            super.onSelectedChanged(viewHolder, actionState);
            if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && viewHolder != null) {
                listView.cancelClickRunnables(false);
                viewHolder.itemView.setPressed(true);
            }
        }
    }

    @SuppressLint("ViewConstructor")
    private class PillRowCell extends FrameLayout {

        private final TextCell textCell;
        private final ImageView deleteButton;
        private final ImageView dragHandle;
        private boolean needDivider;
        private RecyclerView.ViewHolder boundHolder;

        PillRowCell(Context context) {
            super(context);
            setWillNotDraw(false);
            boolean rtl = LocaleController.isRTL;
            int iconColor = Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon, resourcesProvider);
            PorterDuffColorFilter filter = new PorterDuffColorFilter(iconColor, PorterDuff.Mode.MULTIPLY);

            textCell = new TextCell(context, resourcesProvider);
            textCell.setFocusable(false);
            addView(textCell, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

            deleteButton = new ImageView(context);
            deleteButton.setScaleType(ImageView.ScaleType.CENTER);
            deleteButton.setImageResource(R.drawable.msg_delete);
            deleteButton.setColorFilter(filter);
            deleteButton.setBackground(Theme.createSelectorDrawable(
                    Theme.getColor(Theme.key_listSelector, resourcesProvider), 1));
            deleteButton.setContentDescription(getString(R.string.Delete));
            addView(deleteButton, LayoutHelper.createFrame(40, 40,
                    Gravity.CENTER_VERTICAL | (rtl ? Gravity.LEFT : Gravity.RIGHT), 8, 0, 8, 0));

            dragHandle = new ImageView(context);
            dragHandle.setScaleType(ImageView.ScaleType.CENTER);
            dragHandle.setImageResource(R.drawable.list_reorder);
            dragHandle.setColorFilter(filter);
            dragHandle.setOnTouchListener((v, event) -> {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN
                        && itemTouchHelper != null && boundHolder != null) {
                    itemTouchHelper.startDrag(boundHolder);
                    return true;
                }
                return false;
            });
            addView(dragHandle, LayoutHelper.createFrame(40, 40,
                    Gravity.CENTER_VERTICAL | (rtl ? Gravity.LEFT : Gravity.RIGHT), 8, 0, 8, 0));
        }

        void bind(PillRegistry.PillInfo info, int pillId, boolean canReorder, boolean canDelete,
                  boolean divider, RecyclerView.ViewHolder holder) {
            boundHolder = holder;
            needDivider = divider;

            boolean rtl = LocaleController.isRTL;
            int trailingDp = (canReorder && canDelete) ? 96 : (canReorder || canDelete) ? 52 : 0;
            FrameLayout.LayoutParams textLp = (FrameLayout.LayoutParams) textCell.getLayoutParams();
            int leftMargin = rtl ? AndroidUtilities.dp(trailingDp) : 0;
            int rightMargin = rtl ? 0 : AndroidUtilities.dp(trailingDp);
            if (textLp.leftMargin != leftMargin || textLp.rightMargin != rightMargin) {
                textLp.leftMargin = leftMargin;
                textLp.rightMargin = rightMargin;
                textCell.setLayoutParams(textLp);
            }

            textCell.reset();
            textCell.setTextAndValueAndColorfulIcon(info.name.toString(), "", false,
                    info.iconRes, info.iconColorTop, info.iconColorBottom, false);
            textCell.setImageLeft(21);
            textCell.setOffsetFromImage(65);

            dragHandle.setVisibility(canReorder ? VISIBLE : GONE);
            deleteButton.setVisibility(canDelete ? VISIBLE : GONE);
            if (canDelete) {
                FrameLayout.LayoutParams delLp = (FrameLayout.LayoutParams) deleteButton.getLayoutParams();
                int margin = AndroidUtilities.dp(canReorder ? 52 : 8);
                int delLeft = rtl ? margin : 0;
                int delRight = rtl ? 0 : margin;
                if (delLp.leftMargin != delLeft || delLp.rightMargin != delRight) {
                    delLp.leftMargin = delLeft;
                    delLp.rightMargin = delRight;
                    deleteButton.setLayoutParams(delLp);
                }
                deleteButton.setOnClickListener(v -> showRemoveRateDialog(pillId));
            } else {
                deleteButton.setOnClickListener(null);
            }
            invalidate();
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            if (needDivider) {
                canvas.drawLine(LocaleController.isRTL ? 0 : AndroidUtilities.dp(65), getMeasuredHeight() - 1,
                        getMeasuredWidth() - (LocaleController.isRTL ? AndroidUtilities.dp(65) : 0),
                        getMeasuredHeight() - 1, Theme.dividerPaint);
            }
        }
    }

    private class ListAdapter extends BaseListAdapter {

        public ListAdapter(Context context) {
            super(context);
        }

        @Override
        protected boolean isSectionContent(int viewType) {
            return viewType == TYPE_PILL || super.isSectionContent(viewType);
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            if (viewType == TYPE_PILL) {
                PillRowCell cell = new PillRowCell(mContext);
                cell.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite));
                cell.setLayoutParams(new RecyclerView.LayoutParams(
                        RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT));
                return new RecyclerListView.Holder(cell);
            }
            return super.onCreateViewHolder(parent, viewType);
        }

        @Override
        public int getItemViewType(int position) {
            if (infiniteScrollingRow != -1 && position == infiniteScrollingRow) {
                return TYPE_CHECK;
            }
            if (position == activeHeaderRow || position == hiddenHeaderRow) {
                return TYPE_HEADER;
            }
            if (position == hiddenInfoRow) {
                return TYPE_INFO_PRIVACY;
            }
            if ((scrollingDividerRow != -1 && position == scrollingDividerRow)
                    || position == activeDividerRow
                    || (weatherDividerRow != -1 && position == weatherDividerRow)
                    || position == resetDividerRow) {
                return TYPE_SHADOW;
            }
            if ((activeEmptyRow != -1 && position == activeEmptyRow)
                    || (hiddenEmptyRow != -1 && position == hiddenEmptyRow)
                    || position == resetRow) {
                return TYPE_SETTINGS;
            }
            if ((activeStartRow != -1 && position >= activeStartRow && position < activeEndRow)
                    || (hiddenStartRow != -1 && position >= hiddenStartRow && position < hiddenEndRow)) {
                return TYPE_PILL;
            }
            return TYPE_TEXT;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            int position = holder.getAdapterPosition();
            if ((activeEmptyRow != -1 && position == activeEmptyRow)
                    || (hiddenEmptyRow != -1 && position == hiddenEmptyRow)) {
                return false;
            }
            if (holder.getItemViewType() == TYPE_PILL) {
                return true;
            }
            return super.isEnabled(holder);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, boolean partial) {
            switch (holder.getItemViewType()) {
                case TYPE_CHECK: {
                    TextCheckCell cell = (TextCheckCell) holder.itemView;
                    if (infiniteScrollingRow != -1 && position == infiniteScrollingRow) {
                        cell.setTextAndCheck(getString(R.string.PillStackInfiniteScrolling),
                                PillStackConfig.infiniteScrolling.Bool(), false);
                    }
                    break;
                }
                case TYPE_HEADER: {
                    HeaderCell cell = (HeaderCell) holder.itemView;
                    if (position == activeHeaderRow) {
                        cell.setText(getString(R.string.PillStackActivePills));
                    } else if (position == hiddenHeaderRow) {
                        cell.setText(getString(R.string.PillStackHiddenPills));
                    }
                    break;
                }
                case TYPE_INFO_PRIVACY: {
                    TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                    cell.setText(getString(R.string.PillStackPillsSettingsInfo));
                    break;
                }
                case TYPE_SETTINGS: {
                    TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                    if (activeEmptyRow != -1 && position == activeEmptyRow) {
                        cell.setText(getString(R.string.PillStackListEmpty), false);
                        cell.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider));
                    } else if (hiddenEmptyRow != -1 && position == hiddenEmptyRow) {
                        cell.setText(getString(R.string.PillStackListEmpty), addRateRow != -1);
                        cell.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider));
                    } else if (position == resetRow) {
                        cell.setText(getString(R.string.PillStackReset), false);
                        cell.setTextColor(Theme.getColor(Theme.key_text_RedRegular, resourcesProvider));
                    }
                    break;
                }
                case TYPE_PILL: {
                    PillRowCell cell = (PillRowCell) holder.itemView;
                    int id = -1;
                    boolean divider = false;
                    boolean active = false;
                    if (activeStartRow != -1 && position >= activeStartRow && position < activeEndRow) {
                        id = activePills.get(position - activeStartRow);
                        divider = position != activeEndRow - 1;
                        active = true;
                    } else if (hiddenStartRow != -1 && position >= hiddenStartRow && position < hiddenEndRow) {
                        id = hiddenPills.get(position - hiddenStartRow);
                        divider = position != hiddenEndRow - 1 || addRateRow != -1;
                    }
                    PillRegistry.PillInfo info = id == -1 ? null : PillRegistry.getPillInfo(id);
                    if (info != null) {
                        cell.bind(info, id, active && activePills.size() > 1,
                                RateInstances.isRateInstance(id), divider, holder);
                    }
                    break;
                }
                case TYPE_TEXT: {
                    TextCell cell = (TextCell) holder.itemView;
                    if (weatherRow != -1 && position == weatherRow) {
                        cell.reset();
                        cell.setTextAndValueAndIcon(getString(R.string.PillStackWeather),
                                getWeatherLocationValue(), R.drawable.weather_cloudy, false);
                        cell.setColors(Theme.key_windowBackgroundWhiteBlueIcon, Theme.key_windowBackgroundWhiteBlackText);
                        break;
                    }
                    if (addRateRow != -1 && position == addRateRow) {
                        cell.reset();
                        cell.setTextAndValueAndIcon(getString(R.string.PillStackAddRate), null, R.drawable.msg_add, false);
                        cell.setColors(Theme.key_windowBackgroundWhiteBlueIcon, Theme.key_windowBackgroundWhiteBlueText);
                    }
                    break;
                }
            }
        }
    }
}
