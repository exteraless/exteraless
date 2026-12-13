package app.exteraless.speech;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.BulletinFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;
import tw.nekomimi.nekogram.ui.cells.HeaderCell;

public class VoskSettingsActivity extends BaseNekoSettingsActivity implements VoskManager.DownloadListener {

    private final List<VoskModel> models = VoskModels.all();
    private final ArrayList<VoskModel> downloadedModels = new ArrayList<>();
    private final ArrayList<VoskModel> availableModels = new ArrayList<>();

    private int downloadedHeaderRow;
    private int downloadedStartRow;
    private int downloadedEndRow;
    private int downloadedDividerRow;

    private int availableHeaderRow;
    private int availableStartRow;
    private int availableEndRow;
    private int languagesInfoRow;

    @Override
    public boolean onFragmentCreate() {
        VoskManager.addListener(this);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        VoskManager.removeListener(this);
        super.onFragmentDestroy();
    }

    @Override
    public void onResume() {
        updateRows();
        super.onResume();
    }

    @Override
    public int getSearchGuid() {
        return 37000;
    }

    @Override
    public int getSearchIcon() {
        return R.drawable.msg_voice_unmuted;
    }

    @Override
    public String getSearchPrefix() {
        return "Vosk";
    }

    @Override
    protected String getKey() {
        return "exteraless_vosk";
    }

    @Override
    protected void updateRows() {
        super.updateRows();
        downloadedModels.clear();
        availableModels.clear();
        for (VoskModel model : models) {
            if (VoskManager.isInstalled(model.code)) {
                downloadedModels.add(model);
            } else {
                availableModels.add(model);
            }
        }

        if (!downloadedModels.isEmpty()) {
            downloadedHeaderRow = addRow("languages", "downloaded");
            downloadedStartRow = rowCount;
            rowCount += downloadedModels.size();
            downloadedEndRow = rowCount;
            downloadedDividerRow = availableModels.isEmpty() ? -1 : addRow();
        } else {
            downloadedHeaderRow = downloadedStartRow = downloadedEndRow = downloadedDividerRow = -1;
        }

        if (!availableModels.isEmpty()) {
            availableHeaderRow = downloadedModels.isEmpty() ? addRow("languages") : addRow("availableHeader");
            availableStartRow = rowCount;
            rowCount += availableModels.size();
            availableEndRow = rowCount;
        } else {
            availableHeaderRow = availableStartRow = availableEndRow = -1;
        }

        languagesInfoRow = addRow();
    }

    private void updateRowsAndNotify() {
        updateRows();
        if (listAdapter != null) {
            listAdapter.notifyDataSetChanged();
        }
    }

    private VoskModel modelAt(int position) {
        if (downloadedStartRow != -1 && position >= downloadedStartRow && position < downloadedEndRow) {
            return downloadedModels.get(position - downloadedStartRow);
        }
        if (availableStartRow != -1 && position >= availableStartRow && position < availableEndRow) {
            return availableModels.get(position - availableStartRow);
        }
        return null;
    }

    private int positionOf(String code) {
        if (code == null) {
            return -1;
        }
        if (downloadedStartRow != -1) {
            for (int i = 0; i < downloadedModels.size(); i++) {
                if (code.equals(downloadedModels.get(i).code)) {
                    return downloadedStartRow + i;
                }
            }
        }
        if (availableStartRow != -1) {
            for (int i = 0; i < availableModels.size(); i++) {
                if (code.equals(availableModels.get(i).code)) {
                    return availableStartRow + i;
                }
            }
        }
        return -1;
    }

    @Override
    protected String getActionBarTitle() {
        return getString(R.string.VoskTitle);
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new ListAdapter(context);
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        VoskModel model = modelAt(position);
        if (model == null) {
            return;
        }
        if (model.code.equals(VoskManager.getDownloadingCode())) {
            VoskManager.cancelDownload();
            return;
        }
        if (VoskManager.isInstalled(model.code)) {
            VoskManager.setLanguage(model.code);
            if (listAdapter != null && downloadedStartRow != -1) {
                listAdapter.notifyItemRangeChanged(downloadedStartRow, downloadedModels.size());
            }
            return;
        }
        if (VoskManager.getDownloadingCode() != null) {
            BulletinFactory.of(this).createErrorBulletin(getString(R.string.VoskDownloadBusy)).show();
            return;
        }
        VoskManager.download(model);
        if (listAdapter != null) {
            listAdapter.notifyItemChanged(position);
        }
    }

    @Override
    protected boolean onItemLongClick(View view, int position, float x, float y) {
        VoskModel model = modelAt(position);
        if (model == null || !VoskManager.isInstalled(model.code) || getParentActivity() == null) {
            return false;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity(), resourcesProvider);
        builder.setTitle(VoskModels.displayName(model));
        builder.setMessage(getString(R.string.VoskDeleteModelConfirm));
        builder.setPositiveButton(getString(R.string.Delete), (dialog, which) -> {
            VoskManager.delete(model.code);
            updateRowsAndNotify();
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        AlertDialog dialog = builder.create();
        showDialog(dialog);
        View button = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (button instanceof android.widget.TextView) {
            ((android.widget.TextView) button).setTextColor(getThemedColor(Theme.key_text_RedBold));
        }
        return true;
    }

    @Override
    public void onProgress(long done, long total) {
        String code = VoskManager.getDownloadingCode();
        if (code == null || listAdapter == null) {
            return;
        }
        int position = positionOf(code);
        if (position != -1) {
            listAdapter.notifyItemChanged(position, PARTIAL);
        }
    }

    @Override
    public void onFinished(VoskModel model, Throwable error) {
        if (error != null && !(error instanceof InterruptedException)) {
            BulletinFactory.of(this).createErrorBulletin(getString(R.string.VoskDownloadFailed)).show();
        } else if (error == null) {
            VoskManager.setLanguage(model.code);
        }
        updateRowsAndNotify();
    }

    private CharSequence stateOf(VoskModel model) {
        if (model.code.equals(VoskManager.getDownloadingCode())) {
            long total = VoskManager.getTotalBytes();
            int percent = total > 0 ? (int) (VoskManager.getDownloadedBytes() * 100 / total) : 0;
            return String.format(Locale.US, "%d%%", percent);
        }
        if (VoskManager.isInstalled(model.code)) {
            return model.code.equals(VoskManager.getLanguage())
                    ? getString(R.string.VoskModelSelected)
                    : AndroidUtilities.formatFileSize(VoskManager.installedSize(model.code));
        }
        return AndroidUtilities.formatFileSize(model.size);
    }

    private class ListAdapter extends BaseListAdapter {

        public ListAdapter(Context context) {
            super(context);
        }

        @Override
        public int getItemViewType(int position) {
            if ((downloadedHeaderRow != -1 && position == downloadedHeaderRow)
                    || (availableHeaderRow != -1 && position == availableHeaderRow)) {
                return TYPE_HEADER;
            }
            if (downloadedDividerRow != -1 && position == downloadedDividerRow) {
                return TYPE_SHADOW;
            }
            if (position == languagesInfoRow) {
                return TYPE_INFO_PRIVACY;
            }
            return TYPE_SETTINGS;
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, boolean partial) {
            switch (holder.getItemViewType()) {
                case TYPE_HEADER: {
                    HeaderCell cell = (HeaderCell) holder.itemView;
                    if (downloadedHeaderRow != -1 && position == downloadedHeaderRow) {
                        cell.setText(getString(R.string.VoskDownloaded));
                    } else if (availableHeaderRow != -1 && position == availableHeaderRow) {
                        cell.setText(getString(downloadedModels.isEmpty()
                                ? R.string.VoskLanguages : R.string.VoskAvailable));
                    }
                    break;
                }
                case TYPE_INFO_PRIVACY: {
                    ((TextInfoPrivacyCell) holder.itemView).setText(getString(R.string.VoskLanguagesInfo));
                    break;
                }
                case TYPE_SETTINGS: {
                    TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                    VoskModel model = modelAt(position);
                    if (model == null) {
                        break;
                    }
                    boolean divider = (downloadedEndRow != -1 && position < downloadedEndRow)
                            ? position != downloadedEndRow - 1
                            : position != availableEndRow - 1;
                    cell.setTextAndValue(VoskModels.displayName(model), stateOf(model), partial, divider);
                    boolean selected = VoskManager.isInstalled(model.code)
                            && model.code.equals(VoskManager.getLanguage());
                    cell.setTextValueColor(Theme.getColor(selected
                            ? Theme.key_windowBackgroundWhiteBlueText4
                            : Theme.key_windowBackgroundWhiteGrayText2, resourcesProvider));
                    break;
                }
            }
        }
    }
}
