package app.exteraless.settings;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.view.View;

import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;

import app.exteraless.ai.AiConfig;
import app.exteraless.ai.AiController;
import app.exteraless.ai.ui.AiSettingsActivity;
import app.exteraless.chats.ChatsConfig;
import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;
import tw.nekomimi.nekogram.settings.NekoTranslatorSettingsActivity;

public class OpenExteraAiHubActivity extends BaseNekoSettingsActivity {

    private int aiAssistantRow;
    private int translatorRow;
    private int servicesDividerRow;
    private int translateInSheetRow;
    private int translateInSheetInfoRow;

    public OpenExteraAiHubActivity() {
        super();
    }

    @Override
    public boolean onFragmentCreate() {
        ChatsConfig.ensureLoaded();
        return super.onFragmentCreate();
    }

    @Override
    protected void updateRows() {
        super.updateRows();

        aiAssistantRow = addRow("aiAssistant");
        translatorRow = addRow("translator");
        servicesDividerRow = addRow();

        translateInSheetRow = addRow("translateInSheet");
        translateInSheetInfoRow = addRow();
    }

    @Override
    protected String getActionBarTitle() {
        return getString(R.string.OpenExteraAiAndTranslate);
    }

    @Override
    public int getSearchGuid() {
        return 32000;
    }

    @Override
    public int getSearchIcon() {
        return R.drawable.ai_chat;
    }

    @Override
    public String getSearchPrefix() {
        return "OEAiHub";
    }

    @Override
    protected String getKey() {
        return "exteraless_ai_hub";
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new ListAdapter(context);
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (position == aiAssistantRow) {
            presentFragment(new AiSettingsActivity());
        } else if (position == translatorRow) {
            presentFragment(new NekoTranslatorSettingsActivity());
        } else if (position == translateInSheetRow) {
            boolean enabled = ChatsConfig.translateInSheet.toggleConfigBool();
            if (view instanceof TextCheckCell) {
                ((TextCheckCell) view).setChecked(enabled);
            }
        }
    }

    private class ListAdapter extends BaseListAdapter {

        public ListAdapter(Context context) {
            super(context);
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position, boolean partial) {
            switch (holder.getItemViewType()) {
                case TYPE_TEXT: {
                    TextCell cell = (TextCell) holder.itemView;
                    if (position == aiAssistantRow) {
                        String value = AiController.canUseAI()
                                ? AiConfig.getSelectedService().getDisplayName()
                                : getString(R.string.OEAiKeyNotSet);
                        cell.setTextAndValueAndIcon(getString(R.string.OEAiTitle), value, R.drawable.ai_chat, true);
                    } else if (position == translatorRow) {
                        cell.setTextAndIcon(getString(R.string.TranslatorSettings), R.drawable.msg_translate, false);
                    }
                    break;
                }
                case TYPE_CHECK: {
                    TextCheckCell cell = (TextCheckCell) holder.itemView;
                    if (position == translateInSheetRow) {
                        cell.setTextAndCheck(getString(R.string.OEChatsTranslateInSheet),
                                ChatsConfig.translateInSheet.Bool(), false);
                    }
                    break;
                }
                case TYPE_INFO_PRIVACY: {
                    TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                    if (position == translateInSheetInfoRow) {
                        cell.setText(getString(R.string.OEChatsTranslateInSheetInfo));
                        cell.setBackground(Theme.getThemedDrawable(mContext,
                                R.drawable.greydivider_bottom, Theme.key_windowBackgroundGrayShadow));
                    }
                    break;
                }
            }
        }

        @Override
        public int getItemViewType(int position) {
            if (position == servicesDividerRow) {
                return TYPE_SHADOW;
            } else if (position == translateInSheetRow) {
                return TYPE_CHECK;
            } else if (position == translateInSheetInfoRow) {
                return TYPE_INFO_PRIVACY;
            }
            return TYPE_TEXT;
        }
    }
}
