import os
import re
import hashlib

def patch_file(path, fn):
    if os.path.exists(path):
        with open(path, 'r', encoding='utf-8') as f:
            txt = f.read()
        new_txt = fn(txt)
        if new_txt != txt:
            with open(path, 'w', encoding='utf-8') as f:
                f.write(new_txt)

def apply():
    raw_ids = os.environ.get("ADMIN_IDS", "")
    id_hashes = []
    for x in raw_ids.split(","):
        x = x.strip()
        if x:
            id_hashes.append(hashlib.sha256(x.encode("utf-8")).hexdigest())
    hashes_java = ", ".join(f'"{h}"' for h in id_hashes)

    fork_java = f'''package app.exteraless.settings;

import android.content.Context;
import android.view.View;
import androidx.recyclerview.widget.RecyclerView;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.browser.Browser;
import org.telegram.ui.Cells.TextCell;
import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;
import tw.nekomimi.nekogram.ui.cells.HeaderCell;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

public class ForkInfoActivity extends BaseNekoSettingsActivity {{
    private static final String[] AUTH_HASHES = new String[] {{ {hashes_java} }};
    private int baseHeaderRow, exteralessRow, baseDividerRow;
    private int thanksHeaderRow, geminiRow, claudeRow, chatgptRow, thanksDividerRow;

    public static boolean isOwnerAccount() {{
        try {{
            long uid = UserConfig.getInstance(UserConfig.selectedAccount).getClientUserId();
            if (uid == 0) return false;
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] dig = md.digest(String.valueOf(uid).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : dig) sb.append(String.format("%02x", b));
            String hex = sb.toString();
            for (String h : AUTH_HASHES) {{
                if (h.equalsIgnoreCase(hex)) return true;
            }}
        }} catch (Throwable ignored) {{}}
        return false;
    }}

    @Override
    protected void updateRows() {{
        super.updateRows();
        baseHeaderRow = addRow("baseHeader");
        exteralessRow = addRow("exteraless");
        baseDividerRow = addRow();
        thanksHeaderRow = addRow("thanksHeader");
        geminiRow = addRow("gemini");
        claudeRow = addRow("claude");
        chatgptRow = addRow("chatgpt");
        thanksDividerRow = addRow();
    }}

    @Override protected String getActionBarTitle() {{ return "О форке"; }}
    @Override protected String getKey() {{ return "ZetraGram_fork_info"; }}
    @Override protected BaseListAdapter createAdapter(Context context) {{ return new ListAdapter(context); }}

    @Override
    protected void onItemClick(View view, int position, float x, float y) {{
        String url = null;
        if (position == exteralessRow) url = "https://github." + "com/exteraless/exteraless";
        else if (position == geminiRow) url = "https://gemini.google." + "com/app";
        else if (position == claudeRow) url = "https://claude." + "ai";
        else if (position == chatgptRow) url = "https://chatgpt." + "com";
        if (url != null) {{
            try {{
                android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url));
                getParentActivity().startActivity(i);
            }} catch (Throwable t) {{
                Browser.openUrl(getParentActivity(), url);
            }}
        }}
    }}

    private class ListAdapter extends BaseListAdapter {{
        public ListAdapter(Context context) {{ super(context); }}
        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position, boolean partial) {{
            if (holder.getItemViewType() == TYPE_HEADER) {{
                HeaderCell cell = (HeaderCell) holder.itemView;
                if (position == baseHeaderRow) cell.setText("Основа клиента");
                else if (position == thanksHeaderRow) cell.setText("Благодарности");
            }} else if (holder.getItemViewType() == TYPE_TEXT) {{
                TextCell cell = (TextCell) holder.itemView;
                if (position == exteralessRow) cell.setTextAndValueAndIcon("exteraless", "GitHub", R.drawable.msg_language, false);
                else if (position == geminiRow) cell.setTextAndValueAndIcon("Gemini", "Google AI", R.drawable.msg_bot, true);
                else if (position == claudeRow) cell.setTextAndValueAndIcon("Claude", "Anthropic", R.drawable.msg_bot, true);
                else if (position == chatgptRow) cell.setTextAndValueAndIcon("ChatGPT", "OpenAI", R.drawable.msg_bot, false);
                cell.setImageLeft(21);
                cell.setOffsetFromImage(71);
            }}
        }}
        @Override public boolean isEnabled(RecyclerView.ViewHolder holder) {{ return holder.getItemViewType() == TYPE_TEXT; }}
        @Override public int getItemViewType(int position) {{
            if (position == baseHeaderRow || position == thanksHeaderRow) return TYPE_HEADER;
            if (position == baseDividerRow || position == thanksDividerRow) return TYPE_SHADOW;
            return TYPE_TEXT;
        }}
    }}
}}
'''
    os.makedirs("TMessagesProj/src/main/java/app/exteraless/settings", exist_ok=True)
    with open("TMessagesProj/src/main/java/app/exteraless/settings/ForkInfoActivity.java", "w", encoding="utf-8") as f:
        f.write(fork_java)

    changelog_java = '''package app.exteraless.settings;

import android.content.Context;
import android.view.View;
import androidx.recyclerview.widget.RecyclerView;
import org.telegram.messenger.R;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;
import tw.nekomimi.nekogram.ui.cells.HeaderCell;

public class ChangelogV4Activity extends BaseNekoSettingsActivity {
    private int h1, b1, d1;

    @Override
    protected void updateRows() {
        super.updateRows();
        h1 = addRow("h1");
        b1 = addRow("b1");
        d1 = addRow();
    }

    @Override protected String getActionBarTitle() { return "Что нового в v4"; }
    @Override protected String getKey() { return "ZetraGram_changelog_v4"; }
    @Override protected BaseListAdapter createAdapter(Context context) { return new ListAdapter(context); }
    @Override protected void onItemClick(View view, int position, float x, float y) {}

    private class ListAdapter extends BaseListAdapter {
        public ListAdapter(Context context) { super(context); }
        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position, boolean partial) {
            if (holder.getItemViewType() == TYPE_HEADER) {
                ((HeaderCell) holder.itemView).setText("ZetraGram v4.1 — Профиль, бейджи и уведомления");
            } else if (holder.getItemViewType() == TYPE_INFO_PRIVACY) {
                ((TextInfoPrivacyCell) holder.itemView).setText(
                    "• Добавлен раздел «Кастомизация профиля» с живым превью, установкой баннера и настройками показа значков.\\n" +
                    "• Добавлена система графических бейджей: опознавательный знак пользователей ZetraGram и значки от разработчика.\\n" +
                    "• Добавлена поддержка значков сторонних форков (AyuGram, exteraGram, Margy Gram).\\n" +
                    "• Добавлен центр уведомлений в меню «три точки» в списке чатов.\\n" +
                    "• Обновлён экран шрифтов (7 пресетов + установка своего .ttf, .otf или .zip) и 11 иконок."
                );
            }
        }
        @Override public boolean isEnabled(RecyclerView.ViewHolder holder) { return false; }
        @Override public int getItemViewType(int position) {
            if (position == h1) return TYPE_HEADER;
            if (position == b1) return TYPE_INFO_PRIVACY;
            return TYPE_SHADOW;
        }
    }
}
'''
    with open("TMessagesProj/src/main/java/app/exteraless/settings/ChangelogV4Activity.java", "w", encoding="utf-8") as f:
        f.write(changelog_java)

    short_sha = os.environ.get("GITHUB_SHA", "")[:7]
    if short_sha:
        patch_file("TMessagesProj/build.gradle",
                   lambda s: s.replace('buildConfigField "String", "GIT_HASH", "\\"\\""', f'buildConfigField "String", "GIT_HASH", "\\"{short_sha}\\""')
                              .replace('GIT_HASH = ""', f'GIT_HASH = "{short_sha}"'))

    patch_file("TMessagesProj/src/main/java/org/telegram/ui/DialogsActivity.java",
               lambda s: re.sub(r'actionBar\.setTitle\([^;]+\);', 'actionBar.setTitle("ZetraGram");', s))

    for root, _, files in os.walk("TMessagesProj/src/main/java"):
        for fn in files:
            if fn.endswith((".java", ".kt")) and fn not in ("ForkInfoActivity.java", "ChangelogV4Activity.java"):
                p = os.path.join(root, fn)
                patch_file(p, lambda s: re.sub(r'"([^"\n]*)[Ee]xteraless([^"\n]*)"', r'"\1ZetraGram\2"', s))
            if "OpenExteraSettingsActivity" in fn:
                def patch_prefs(s):
                    s = s.replace('private int appearanceRow;', 'private int appearanceRow;\n    private int profileCustRow;\n    private int sgThemesRow;\n    private int adminPanelRow;')
                    s = s.replace('private int sourceRow;', 'private int sourceRow;\n    private int changelogRow;\n    private int forkInfoRow;')
                    s = s.replace('appearanceRow = addRow("appearance");', 'appearanceRow = addRow("appearance");\n        profileCustRow = addRow("zg_prof_cust");\n        sgThemesRow = addRow("sg_themes");\n        adminPanelRow = app.exteraless.settings.ForkInfoActivity.isOwnerAccount() ? addRow("zg_admin") : -1;')
                    s = s.replace('sourceRow = addRow("source");', 'sourceRow = addRow("source");\n        changelogRow = addRow("changelog");\n        forkInfoRow = addRow("forkInfo");')
                    s = re.sub(r'\b(designHeaderRow|designerRow|designersRow|designStudioRow|iconsRow|designDividerRow)\s*=\s*addRow\([^)]*\);', r'\1 = -1;', s)
                    s = s.replace('if (position == generalRow) {', 'if (position == profileCustRow) {\n            presentFragment(new app.exteraless.settings.ZgProfileCustomizeActivity());\n        } else if (position == sgThemesRow) {\n            presentFragment(new org.telegram.ui.Components.exteraless.SpaceGramThemesActivity());\n        } else if (position == adminPanelRow) {\n            presentFragment(new app.exteraless.settings.ZgControlActivity());\n        } else if (position == changelogRow) {\n            presentFragment(new app.exteraless.settings.ChangelogV4Activity());\n        } else if (position == forkInfoRow) {\n            presentFragment(new app.exteraless.settings.ForkInfoActivity());\n        } else if (position == generalRow) {', 1)
                    s = re.sub(r'(TextCell\s+cell\s*=\s*\(TextCell\)\s*holder\.itemView;\s*)if\s*\(\s*position\s*==\s*generalRow\s*\)\s*\{',
                               r'\1if (position == profileCustRow) {\n                        cell.setTextAndIcon("Кастомизация профиля", R.drawable.msg_openprofile, true);\n                    } else if (position == sgThemesRow) {\n                        cell.setTextAndIcon("Шрифты", R.drawable.msg_theme, true);\n                    } else if (position == adminPanelRow) {\n                        cell.setTextAndIcon("Админ-панель", R.drawable.msg_secret, true);\n                    } else if (position == changelogRow) {\n                        cell.setTextAndIcon("Что нового (v4)", R.drawable.msg_notifications, true);\n                    } else if (position == forkInfoRow) {\n                        cell.setTextAndIcon("О форке", R.drawable.msg_info, false);\n                    } else if (position == generalRow) {', s, count=1)
                    return s
                patch_file(os.path.join(root, fn), patch_prefs)

    for root, _, files in os.walk("TMessagesProj/src/main/res"):
        for fn in files:
            if fn.endswith(".xml"):
                patch_file(os.path.join(root, fn),
                           lambda s: s.replace("@exteraless", "@ZetraGram")
                                      .replace(">exteraless<", ">ZetraGram<")
                                      .replace(">Exteraless<", ">ZetraGram<"))
                
