package app.exteraless.settings;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.BulletinFactory;

import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.IntConsumer;

import app.exteraless.chats.ChatsConfig;
import app.exteraless.math.InlineOptions;
import app.exteraless.math.InlineResults;
import app.exteraless.math.MathExpression;
import app.exteraless.pillstack.ExchangeRates;
import tw.nekomimi.nekogram.config.ConfigItem;
import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;
import tw.nekomimi.nekogram.ui.cells.HeaderCell;

/** Settings and a live cheat sheet for the results shown after "=" in the message field. */
public class InlineResultsActivity extends BaseNekoSettingsActivity {

    private static final String[][] EXAMPLES = {
            {"(120 + 80) / 4 =", "√144 + 2^3 =", "max(12, 40, 7) =", "sin(30) =", "hex(255) =", "dec(ff, 16) =", "0xff + 1 ="},
            {"2300 - 15% =", "12% of 1200 =", "300k / 12 ="},
            {"100€ =", "500 stars =", "100 dollars to euros =", "5k ₽ to $ ="},
            {"72°F =", "10 miles =", "5 kg to lb =", "100 km/h to mph =", "90 min =", "2 h + 45 min ="},
            {"6pm est =", "12:00 in tokyo =", "now in new york ="},
    };
    private static final String[][] EXAMPLES_CYRILLIC = {
            {"(120 + 80) / 4 =", "√144 + 2^3 =", "max(12, 40, 7) =", "sin(30) =", "hex(255) =", "dec(ff, 16) =", "0xff + 1 ="},
            {"2300 - 15% =", "12% от 1200 =", "300к / 12 ="},
            {"100€ =", "500 звёзд =", "100 долларов в евро =", "5к ₽ в $ ="},
            {"72°F =", "10 миль =", "5 кг в фунтах =", "100 км/ч в mph =", "90 мин =", "2 ч + 45 мин ="},
            {"18:00 utc =", "12:00 в токио =", "сейчас в нью-йорке ="},
    };
    private static final int[] GROUP_TITLES = {
            R.string.OEInlineDocArithmetic,
            R.string.OEInlineDocPercent,
            R.string.OEInlineCurrencies,
            R.string.OEInlineUnits,
            R.string.OEInlineTimeZones,
    };

    private boolean buildingSearchRows;

    private int masterRow = -1;
    private int masterDividerRow = -1;

    private int featuresHeaderRow = -1;
    private int calculatorRow = -1;
    private int currenciesRow = -1;
    private int unitsRow = -1;
    private int timeZonesRow = -1;
    private int featuresDividerRow = -1;

    private int settingsHeaderRow = -1;
    private int groupingRow = -1;
    private int angleRow = -1;
    private int measureRow = -1;
    private int targetCurrencyRow = -1;
    private int botRow = -1;
    private int settingsDividerRow = -1;

    private final int[] exampleHeaderRows = new int[GROUP_TITLES.length];
    private final int[] exampleStartRows = new int[GROUP_TITLES.length];
    private final int[] exampleEndRows = new int[GROUP_TITLES.length];
    private final int[] exampleDividerRows = new int[GROUP_TITLES.length];
    private final ArrayList<String> exampleInputs = new ArrayList<>();
    private final ArrayList<String> exampleOutputs = new ArrayList<>();

    public InlineResultsActivity() {
        super();
        ChatsConfig.ensureLoaded();
    }

    @Override
    protected String getActionBarTitle() {
        return getString(R.string.OEInlineTitle);
    }

    @Override
    public int getSearchGuid() {
        return 36000;
    }

    @Override
    public int getSearchIcon() {
        return R.drawable.msg_settings;
    }

    @Override
    public String getSearchPrefix() {
        return "OEChats";
    }

    @Override
    protected String getKey() {
        return "exteraless_inline_results";
    }

    @Override
    public void buildRowsForSearch() {
        buildingSearchRows = true;
        try {
            super.buildRowsForSearch();
        } finally {
            buildingSearchRows = false;
            updateRows();
        }
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new ListAdapter(context);
    }

    @Override
    protected void updateRows() {
        super.updateRows();
        ChatsConfig.ensureLoaded();

        Arrays.fill(exampleHeaderRows, -1);
        Arrays.fill(exampleStartRows, -1);
        Arrays.fill(exampleEndRows, -1);
        Arrays.fill(exampleDividerRows, -1);
        exampleInputs.clear();
        exampleOutputs.clear();

        masterRow = addRow("OEInlineTitle", "inlineMathResult", "OEInlineShow");
        masterDividerRow = addRow();

        if (buildingSearchRows || ChatsConfig.inlineMathResult.Bool()) {
            featuresHeaderRow = addRow("featuresHeader");
            calculatorRow = addRow("OEInlineCalculator");
            currenciesRow = addRow("OEInlineCurrencies");
            unitsRow = addRow("OEInlineUnits");
            timeZonesRow = addRow("OEInlineTimeZones");
            featuresDividerRow = addRow();

            settingsHeaderRow = addRow("settingsHeader");
            groupingRow = addRow("OEInlineGrouping");
            angleRow = addRow("OEInlineAngle");
            measureRow = (buildingSearchRows || ChatsConfig.inlineMathUnits.Bool()) ? addRow("OEInlineMeasure") : -1;
            if (buildingSearchRows || ChatsConfig.inlineMathCurrency.Bool()) {
                targetCurrencyRow = addRow("OEInlineTargetCurrency");
                botRow = addRow("OEChatsInlineMathCurrency");
            } else {
                targetCurrencyRow = botRow = -1;
            }
            settingsDividerRow = addRow();
        } else {
            featuresHeaderRow = calculatorRow = currenciesRow = unitsRow = timeZonesRow = featuresDividerRow = -1;
            settingsHeaderRow = groupingRow = angleRow = measureRow = targetCurrencyRow = botRow = settingsDividerRow = -1;
        }

        if (!buildingSearchRows) {
            String[][] examples = examples();
            InlineOptions options = InlineResults.options(decimalSeparator(), this::onRatesUpdated, true);
            for (int group = 0; group < examples.length; group++) {
                exampleHeaderRows[group] = addRow();
                exampleStartRows[group] = rowCount;
                for (int i = 0; i < examples[group].length; i++) {
                    String example = examples[group][i];
                    MathExpression.Suggestion result = MathExpression.suggestionAt(example, example.length(), options);
                    exampleInputs.add(example);
                    exampleOutputs.add(result == null ? "" : result.value);
                    addRow();
                }
                exampleEndRows[group] = rowCount;
                exampleDividerRows[group] = addRow();
            }
        }
    }

    private void onRatesUpdated() {
        AndroidUtilities.runOnUIThread(() -> {
            if (!isFinished) {
                reloadList();
            }
        });
    }

    private void reloadList() {
        updateRows();
        if (listAdapter != null) {
            listAdapter.notifyDataSetChanged();
        }
    }

    private String angleValue() {
        return getString(ChatsConfig.inlineMathDegrees.Bool() ? R.string.OEInlineAngleDegrees : R.string.OEInlineAngleRadians);
    }

    private String measureValue() {
        switch (ChatsConfig.inlineMathMeasureSystem.Int()) {
            case InlineResults.MEASURE_METRIC:
                return getString(R.string.OEInlineMeasureMetric);
            case InlineResults.MEASURE_IMPERIAL:
                return getString(R.string.OEInlineMeasureImperial);
            default:
                return getString(R.string.OEInlineAuto);
        }
    }

    private String currencyValue() {
        String selected = ChatsConfig.inlineMathTargetCurrency.String();
        return selected == null || selected.isEmpty() ? getString(R.string.OEInlineAuto) : selected;
    }

    private String[][] examples() {
        Locale locale = org.telegram.messenger.LocaleController.getInstance().getCurrentLocale();
        String language = locale == null ? "" : locale.getLanguage();
        return language.equals("ru") || language.equals("uk") || language.equals("be") ? EXAMPLES_CYRILLIC : EXAMPLES;
    }

    private char decimalSeparator() {
        Locale locale = org.telegram.messenger.LocaleController.getInstance().getCurrentLocale();
        return DecimalFormatSymbols.getInstance(locale == null ? Locale.US : locale).getDecimalSeparator();
    }

    private int exampleIndexFor(int position) {
        int offset = 0;
        for (int group = 0; group < exampleStartRows.length; group++) {
            int start = exampleStartRows[group];
            int end = exampleEndRows[group];
            if (start != -1 && position >= start && position < end) {
                return offset + (position - start);
            }
            if (start != -1 && end > start) {
                offset += end - start;
            }
        }
        return -1;
    }

    private void toggle(ConfigItem item) {
        item.setConfigBool(!item.Bool());
        reloadList();
    }

    private void pick(CharSequence title, CharSequence[] options, IntConsumer onPick) {
        if (getParentActivity() == null) {
            return;
        }
        showDialog(new AlertDialog.Builder(getParentActivity(), resourcesProvider)
                .setTitle(title)
                .setItems(options, (dialog, which) -> {
                    onPick.accept(which);
                    reloadList();
                })
                .create());
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (position == masterRow) {
            toggle(ChatsConfig.inlineMathResult);
        } else if (position == calculatorRow) {
            toggle(ChatsConfig.inlineMathCalculator);
        } else if (position == currenciesRow) {
            toggle(ChatsConfig.inlineMathCurrency);
        } else if (position == unitsRow) {
            toggle(ChatsConfig.inlineMathUnits);
        } else if (position == timeZonesRow) {
            toggle(ChatsConfig.inlineMathTimeZones);
        } else if (position == groupingRow) {
            toggle(ChatsConfig.inlineMathGrouping);
        } else if (position == botRow) {
            toggle(ChatsConfig.inlineMathCalcmula);
        } else if (position == angleRow) {
            pick(getString(R.string.OEInlineAngle), new CharSequence[]{getString(R.string.OEInlineAngleDegrees), getString(R.string.OEInlineAngleRadians)},
                    which -> ChatsConfig.inlineMathDegrees.setConfigBool(which == 0));
        } else if (position == measureRow) {
            pick(getString(R.string.OEInlineMeasure), new CharSequence[]{getString(R.string.OEInlineAuto), getString(R.string.OEInlineMeasureMetric), getString(R.string.OEInlineMeasureImperial)},
                    which -> ChatsConfig.inlineMathMeasureSystem.setConfigInt(which));
        } else if (position == targetCurrencyRow) {
            pickCurrency();
        } else {
            int exampleIdx = exampleIndexFor(position);
            if (exampleIdx >= 0 && exampleIdx < exampleInputs.size()) {
                AndroidUtilities.addToClipboard(exampleInputs.get(exampleIdx));
                BulletinFactory.of(this).createCopyBulletin(getString(R.string.TextCopied)).show();
            }
        }
    }

    private void pickCurrency() {
        ArrayList<String> codes = new ArrayList<>(Arrays.asList(ExchangeRates.MAIN_CURRENCIES));
        codes.remove("TON");
        codes.add("GRAM");
        CharSequence[] options = new CharSequence[codes.size() + 1];
        options[0] = getString(R.string.OEInlineAuto);
        for (int i = 0; i < codes.size(); i++) {
            options[i + 1] = codes.get(i);
        }
        pick(getString(R.string.OEInlineTargetCurrency), options,
                which -> ChatsConfig.inlineMathTargetCurrency.setConfigString(which == 0 ? "" : codes.get(which - 1)));
    }

    private class ListAdapter extends BaseListAdapter {

        public ListAdapter(Context context) {
            super(context);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, boolean partial) {
            switch (holder.getItemViewType()) {
                case TYPE_HEADER: {
                    HeaderCell cell = (HeaderCell) holder.itemView;
                    if (position == featuresHeaderRow) {
                        cell.setText(getString(R.string.OEInlineFeatures));
                    } else if (position == settingsHeaderRow) {
                        cell.setText(getString(R.string.Settings));
                    } else {
                        for (int group = 0; group < exampleHeaderRows.length; group++) {
                            if (position == exampleHeaderRows[group]) {
                                cell.setText(getString(GROUP_TITLES[group]));
                                break;
                            }
                        }
                    }
                    break;
                }
                case TYPE_CHECK: {
                    TextCheckCell cell = (TextCheckCell) holder.itemView;
                    if (position == masterRow) {
                        cell.setTextAndCheck(getString(R.string.OEInlineShow), ChatsConfig.inlineMathResult.Bool(), false);
                    } else if (position == calculatorRow) {
                        cell.setTextAndCheck(getString(R.string.OEInlineCalculator), ChatsConfig.inlineMathCalculator.Bool(), true);
                    } else if (position == currenciesRow) {
                        cell.setTextAndCheck(getString(R.string.OEInlineCurrencies), ChatsConfig.inlineMathCurrency.Bool(), true);
                    } else if (position == unitsRow) {
                        cell.setTextAndCheck(getString(R.string.OEInlineUnits), ChatsConfig.inlineMathUnits.Bool(), true);
                    } else if (position == timeZonesRow) {
                        cell.setTextAndCheck(getString(R.string.OEInlineTimeZones), ChatsConfig.inlineMathTimeZones.Bool(), false);
                    } else if (position == groupingRow) {
                        cell.setTextAndCheck(getString(R.string.OEInlineGrouping), ChatsConfig.inlineMathGrouping.Bool(), true);
                    } else if (position == botRow) {
                        cell.setTextAndCheck(getString(R.string.OEChatsInlineMathCurrency), ChatsConfig.inlineMathCalcmula.Bool(), false);
                    }
                    break;
                }
                case TYPE_SETTINGS: {
                    TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                    if (position == angleRow) {
                        cell.setTextAndValue(getString(R.string.OEInlineAngle), angleValue(),
                                measureRow != -1 || targetCurrencyRow != -1);
                    } else if (position == measureRow) {
                        cell.setTextAndValue(getString(R.string.OEInlineMeasure), measureValue(),
                                targetCurrencyRow != -1);
                    } else if (position == targetCurrencyRow) {
                        cell.setTextAndValue(getString(R.string.OEInlineTargetCurrency), currencyValue(), true);
                    } else {
                        int exampleIdx = exampleIndexFor(position);
                        if (exampleIdx >= 0 && exampleIdx < exampleInputs.size()) {
                            boolean divider = true;
                            for (int group = 0; group < exampleEndRows.length; group++) {
                                if (position == exampleEndRows[group] - 1) {
                                    divider = false;
                                    break;
                                }
                            }
                            cell.setTextAndValue(exampleInputs.get(exampleIdx), exampleOutputs.get(exampleIdx), divider);
                        }
                    }
                    break;
                }
                case TYPE_INFO_PRIVACY: {
                    TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                    boolean bottom = position == rowCount - 1;
                    if (position == masterDividerRow) {
                        cell.setText(getString(R.string.OEChatsInlineMathInfo));
                    } else if (position == settingsDividerRow) {
                        cell.setText(getString(R.string.OEChatsInlineMathCurrencyInfo));
                    } else if (position == exampleDividerRows[exampleDividerRows.length - 1]) {
                        cell.setText(getString(R.string.OEInlineTapToCopy));
                    }
                    cell.setBackground(Theme.getThemedDrawable(mContext,
                            bottom ? R.drawable.greydivider_bottom : R.drawable.greydivider,
                            Theme.key_windowBackgroundGrayShadow));
                    break;
                }
                case TYPE_SHADOW: {
                    holder.itemView.setBackground(Theme.getThemedDrawable(mContext,
                            position == rowCount - 1 ? R.drawable.greydivider_bottom : R.drawable.greydivider,
                            Theme.key_windowBackgroundGrayShadow));
                    break;
                }
            }
        }

        @Override
        public int getItemViewType(int position) {
            if (position == featuresHeaderRow || position == settingsHeaderRow) {
                return TYPE_HEADER;
            }
            for (int headerRow : exampleHeaderRows) {
                if (position == headerRow) {
                    return TYPE_HEADER;
                }
            }
            if (position == masterDividerRow
                    || (position == settingsDividerRow && ChatsConfig.inlineMathCurrency.Bool())
                    || position == exampleDividerRows[exampleDividerRows.length - 1]) {
                return TYPE_INFO_PRIVACY;
            }
            if (position == featuresDividerRow || position == settingsDividerRow) {
                return TYPE_SHADOW;
            }
            for (int dividerRow : exampleDividerRows) {
                if (position == dividerRow) {
                    return TYPE_SHADOW;
                }
            }
            if (position == masterRow || position == calculatorRow || position == currenciesRow
                    || position == unitsRow || position == timeZonesRow || position == groupingRow
                    || position == botRow) {
                return TYPE_CHECK;
            }
            return TYPE_SETTINGS;
        }
    }
}
