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
    raw_pass = os.environ.get("ADMIN_PASS", "")
    pass_hash = hashlib.sha256(raw_pass.encode("utf-8")).hexdigest() if raw_pass else ""

    control_java = f'''package app.exteraless.settings;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.InputType;
import android.util.Base64;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import androidx.recyclerview.widget.RecyclerView;
import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Components.BulletinFactory;
import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;
import tw.nekomimi.nekogram.ui.cells.HeaderCell;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

public class ZgControlActivity extends BaseNekoSettingsActivity {{
    private static final String PASS_HASH = "{pass_hash}";
    private static final String REPO = "rowwwex/ZetraGram";
    private boolean unlocked = false;

    private int hAuth, tokenRow, d1;
    private int hBadges, giveBadgeRow, removeBadgeRow, banBannerRow, revokeAdminRow, d2;
    private int hNews, sendNewsRow, d3;

    @Override
    protected void updateRows() {{
        super.updateRows();
        hAuth = addRow("hAuth");
        tokenRow = addRow("token");
        d1 = addRow();
        hBadges = addRow("hBadges");
        giveBadgeRow = addRow("giveBadge");
        removeBadgeRow = addRow("removeBadge");
        banBannerRow = addRow("banBanner");
        revokeAdminRow = addRow("revokeAdmin");
        d2 = addRow();
        hNews = addRow("hNews");
        sendNewsRow = addRow("sendNews");
        d3 = addRow();
    }}

    @Override protected String getActionBarTitle() {{ return "Управление ZetraGram"; }}
    @Override protected String getKey() {{ return "ZetraGram_ctrl"; }}
    @Override protected BaseListAdapter createAdapter(Context context) {{ return new ListAdapter(context); }}

    @Override
    public void onResume() {{
        super.onResume();
        if (!ForkInfoActivity.isOwnerAccount() || ZgBadgeStore.isAdminRevoked(UserConfig.getInstance(UserConfig.selectedAccount).getClientUserId())) {{
            finishFragment();
            return;
        }}
        if (!unlocked) promptMasterPass();
    }}

    private void promptMasterPass() {{
        if (getParentActivity() == null) return;
        EditText input = new EditText(getParentActivity());
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setHint("Мастер-пароль");
        new AlertDialog.Builder(getParentActivity())
            .setTitle("Проверка доступа")
            .setView(input)
            .setCancelable(false)
            .setNegativeButton("Отмена", (d, w) -> finishFragment())
            .setPositiveButton("Войти", (d, w) -> {{
                if (checkPass(input.getText().toString())) {{
                    unlocked = true;
                }} else {{
                    finishFragment();
                }}
            }}).show();
    }}

    private boolean checkPass(String raw) {{
        if (PASS_HASH.isEmpty()) return true;
        try {{
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] dig = md.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : dig) sb.append(String.format("%02x", b));
            return PASS_HASH.equalsIgnoreCase(sb.toString());
        }} catch (Throwable t) {{ return false; }}
    }}

private String getToken() {{
        return ApplicationLoader.applicationContext.getSharedPreferences("zg_admin_sec", 0).getString("gh_token", "");
    }}

    @Override
    protected void onItemClick(View view, int position, float x, float y) {{
        if (!unlocked || getParentActivity() == null) return;
        if (position == tokenRow) {{
            EditText et = new EditText(getParentActivity());
            et.setHint("ghp_...");
            et.setText(getToken());
            new AlertDialog.Builder(getParentActivity()).setTitle("GitHub Token").setView(et)
                .setPositiveButton("Сохранить", (d, w) -> {{
                    ApplicationLoader.applicationContext.getSharedPreferences("zg_admin_sec", 0).edit().putString("gh_token", et.getText().toString().trim()).apply();
                    BulletinFactory.of(this).createSuccessBulletin("Токен сохранён").show();
                }}).setNegativeButton("Отмена", null).show();
        }} else if (position == giveBadgeRow) {{
            LinearLayout box = new LinearLayout(getParentActivity());
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(10), AndroidUtilities.dp(20), 0);
            EditText idEt = new EditText(getParentActivity()); idEt.setHint("Telegram ID пользователя"); idEt.setInputType(InputType.TYPE_CLASS_NUMBER);
            EditText txtEt = new EditText(getParentActivity()); txtEt.setHint("Текст бейджа (напр. Первый пользователь)");
            box.addView(idEt); box.addView(txtEt);
            new AlertDialog.Builder(getParentActivity()).setTitle("Выдать бейдж").setView(box)
                .setPositiveButton("Выдать", (d, w) -> modifyJson("badges.json", obj -> {{
                    String uid = idEt.getText().toString().trim();
                    String lbl = txtEt.getText().toString().trim();
                    if (!uid.isEmpty() && !lbl.isEmpty()) obj.getJSONObject("users").put(uid, lbl);
                }})).setNegativeButton("Отмена", null).show();
        }} else if (position == removeBadgeRow) {{
            EditText idEt = new EditText(getParentActivity()); idEt.setHint("Telegram ID пользователя"); idEt.setInputType(InputType.TYPE_CLASS_NUMBER);
            new AlertDialog.Builder(getParentActivity()).setTitle("Забрать бейдж").setView(idEt)
                .setPositiveButton("Удалить", (d, w) -> modifyJson("badges.json", obj -> {{
                    obj.getJSONObject("users").remove(idEt.getText().toString().trim());
                }})).setNegativeButton("Отмена", null).show();
        }} else if (position == banBannerRow) {{
            EditText idEt = new EditText(getParentActivity()); idEt.setHint("ID пользователя для сноса баннера"); idEt.setInputType(InputType.TYPE_CLASS_NUMBER);
            new AlertDialog.Builder(getParentActivity()).setTitle("Снести баннер по ID").setView(idEt)
                .setPositiveButton("Заблокировать", (d, w) -> modifyJson("badges.json", obj -> {{
                    String uid = idEt.getText().toString().trim();
                    if (!uid.isEmpty()) obj.getJSONArray("banned_banners").put(uid);
                }})).setNegativeButton("Отмена", null).show();
        }} else if (position == revokeAdminRow) {{
            EditText idEt = new EditText(getParentActivity()); idEt.setHint("ID админа для отзыва прав"); idEt.setInputType(InputType.TYPE_CLASS_NUMBER);
            new AlertDialog.Builder(getParentActivity()).setTitle("Отозвать права админа").setView(idEt)
                .setPositiveButton("Отозвать", (d, w) -> modifyJson("badges.json", obj -> {{
                    String uid = idEt.getText().toString().trim();
                    if (!uid.isEmpty()) obj.getJSONArray("revoked_admins").put(uid);
                }})).setNegativeButton("Отмена", null).show();
        }} else if (position == sendNewsRow) {{
            EditText msgEt = new EditText(getParentActivity()); msgEt.setHint("Текст уведомления для всех");
            new AlertDialog.Builder(getParentActivity()).setTitle("Отправить уведомление").setView(msgEt)
                .setPositiveButton("Отправить", (d, w) -> modifyJson("announcements.json", obj -> {{
                    String text = msgEt.getText().toString().trim();
                    if (!text.isEmpty()) {{
                        JSONObject item = new JSONObject();
                        item.put("id", System.currentTimeMillis());
                        item.put("text", text);
                        obj.getJSONArray("items").put(item);
                    }}
                }})).setNegativeButton("Отмена", null).show();
        }}
    }}

    interface JsonMutator {{ void apply(JSONObject obj) throws Exception; }}

    public static void pushJsonToRepo(Context ctx, String path, JsonMutator mutator, Runnable onOk) {{
        String token = ctx.getSharedPreferences("zg_admin_sec", 0).getString("gh_token", "");
        if (token.isEmpty()) return;
        new Thread(() -> {{
            try {{
                URL u = new URL("https://api.github." + "com/repos/" + REPO + "/contents/" + path);
                HttpURLConnection c = (HttpURLConnection) u.openConnection();
                c.setRequestProperty("Authorization", "Bearer " + token);
                c.setRequestProperty("Accept", "application/vnd.github+json");
                BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder(); String line;
                while ((line = br.readLine()) != null) sb.append(line);
                JSONObject meta = new JSONObject(sb.toString());
                String sha = meta.getString("sha");
                String decoded = new String(Base64.decode(meta.getString("content").replace("\\n", ""), Base64.DEFAULT), StandardCharsets.UTF_8);
                JSONObject data = new JSONObject(decoded);
                mutator.apply(data);
                JSONObject body = new JSONObject();
                body.put("message", "Update " + path);
                body.put("content", Base64.encodeToString(data.toString(2).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
                body.put("sha", sha);
                HttpURLConnection put = (HttpURLConnection) u.openConnection();
                put.setRequestMethod("PUT");
                put.setRequestProperty("Authorization", "Bearer " + token);
                put.setRequestProperty("Content-Type", "application/json");
                put.setDoOutput(true);
                try (OutputStream os = put.getOutputStream()) {{ os.write(body.toString().getBytes(StandardCharsets.UTF_8)); }}
                if (put.getResponseCode() >= 200 && put.getResponseCode() < 300) {{
                    ZgBadgeStore.refreshAsync();
                    if (onOk != null) AndroidUtilities.runOnUIThread(onOk);
                }}
            }} catch (Throwable ignored) {{}}
        }}).start();
    }}

    private void modifyJson(String path, JsonMutator mutator) {{
        pushJsonToRepo(getParentActivity(), path, mutator, () -> BulletinFactory.of(this).createSuccessBulletin("Обновлено в репозитории").show());
    }}
    
      private class ListAdapter extends BaseListAdapter {{
        public ListAdapter(Context context) {{ super(context); }}
        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position, boolean partial) {{
            if (holder.getItemViewType() == TYPE_HEADER) {{
                HeaderCell cell = (HeaderCell) holder.itemView;
                if (position == hAuth) cell.setText("Доступ");
                else if (position == hBadges) cell.setText("Бейджи и модерация");
                else if (position == hNews) cell.setText("Уведомления клиентам");
            }} else if (holder.getItemViewType() == TYPE_TEXT) {{
                TextCell cell = (TextCell) holder.itemView;
                if (position == tokenRow) cell.setTextAndValueAndIcon("GitHub Token", getToken().isEmpty() ? "Не задан" : "Активен", R.drawable.msg_secret, false);
                else if (position == giveBadgeRow) cell.setTextAndIcon("Выдать бейдж по ID", R.drawable.msg_add, true);
                else if (position == removeBadgeRow) cell.setTextAndIcon("Забрать бейдж по ID", R.drawable.msg_delete, true);
                else if (position == banBannerRow) cell.setTextAndIcon("Снести баннер по ID", R.drawable.msg_block, true);
                else if (position == revokeAdminRow) cell.setTextAndIcon("Отозвать права админа", R.drawable.msg_cancel, false);
                else if (position == sendNewsRow) cell.setTextAndIcon("Отправить уведомление", R.drawable.msg_send, false);
                cell.setImageLeft(21);
                cell.setOffsetFromImage(71);
            }}
        }}
        @Override public boolean isEnabled(RecyclerView.ViewHolder holder) {{ return holder.getItemViewType() == TYPE_TEXT; }}
        @Override public int getItemViewType(int position) {{
            if (position == hAuth || position == hBadges || position == hNews) return TYPE_HEADER;
            if (position == d1 || position == d2 || position == d3) return TYPE_SHADOW;
            return TYPE_TEXT;
        }}
    }}
}}
'''

    store_java = '''package app.exteraless.settings;

import android.app.AlertDialog;
import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.UserConfig;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class ZgBadgeStore {
    private static final Map<String, String> customBadges = new HashMap<>();
    private static final Set<String> otherModUsers = new HashSet<>();
    private static final Set<String> bannedBanners = new HashSet<>();
    private static final Set<String> revokedAdmins = new HashSet<>();
    private static JSONArray newsItems = new JSONArray();
    private static boolean loaded = false;

    public static void ensureLoaded() {
        if (!loaded) {
            loaded = true;
            refreshAsync();
        }
    }

    public static void refreshAsync() {
        new Thread(() -> {
            try {
                JSONObject b = fetchJson("https://raw.githubusercontent." + "com/rowwwex/ZetraGram/main/badges.json");
                if (b != null) {
                    customBadges.clear();
                    JSONObject u = b.optJSONObject("users");
                    if (u != null) {
                        java.util.Iterator<String> keys = u.keys();
                        while (keys.hasNext()) { String k = keys.next(); customBadges.put(k, u.optString(k)); }
                    }
                    bannedBanners.clear();
                    JSONArray bb = b.optJSONArray("banned_banners");
                    if (bb != null) for (int i = 0; i < bb.length(); i++) bannedBanners.add(bb.optString(i));
                    revokedAdmins.clear();
                    JSONArray ra = b.optJSONArray("revoked_admins");
                    if (ra != null) for (int i = 0; i < ra.length(); i++) revokedAdmins.add(ra.optString(i));
                }
                JSONObject a = fetchJson("https://raw.githubusercontent." + "com/rowwwex/ZetraGram/main/announcements.json");
                if (a != null && a.optJSONArray("items") != null) newsItems = a.optJSONArray("items");
                loadExternal("https://raw.githubusercontent." + "com/AyuGram/AyuGram4A/dev/badges.json");
                loadExternal("https://raw.githubusercontent." + "com/exteraSquad/exteraGram/main/badges.json");
            } catch (Throwable ignored) {}
        }).start();
    }

    private static void loadExternal(String url) {
        try {
            JSONObject obj = fetchJson(url);
            if (obj == null) return;
            java.util.Iterator<String> keys = obj.keys();
            while (keys.hasNext()) otherModUsers.add(keys.next());
        } catch (Throwable ignored) {}
    }

    private static JSONObject fetchJson(String urlStr) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(); String line;
            while ((line = br.readLine()) != null) sb.append(line);
            return new JSONObject(sb.toString());
        } catch (Throwable t) { return null; }
    }

    public static String getBadgeLabel(long uid) {
        ensureLoaded();
        String key = String.valueOf(uid);
        if (customBadges.containsKey(key)) return customBadges.get(key);
        if (uid == UserConfig.getInstance(UserConfig.selectedAccount).getClientUserId()) return "ZetraGram";
        if (otherModUsers.contains(key)) return "OtherGram";
        return null;
    }

    public static boolean isBannerBanned(long uid) { return bannedBanners.contains(String.valueOf(uid)); }
    public static boolean isAdminRevoked(long uid) { return revokedAdmins.contains(String.valueOf(uid)); }

    public static void showNotificationsDialog(Context ctx) {
        ensureLoaded();
        if (ctx == null) return;
        boolean isAdmin = ForkInfoActivity.isOwnerAccount() && !isAdminRevoked(UserConfig.getInstance(UserConfig.selectedAccount).getClientUserId());
        if (newsItems.length() == 0) {
            new AlertDialog.Builder(ctx).setTitle("Уведомления ZetraGram").setMessage("Пока нет новых уведомлений от разработчика.").setPositiveButton("ОК", null).show();
            return;
        }
        String[] titles = new String[newsItems.length()];
        for (int i = 0; i < newsItems.length(); i++) {
            titles[i] = "• " + newsItems.optJSONObject(i).optString("text");
        }
        AlertDialog.Builder b = new AlertDialog.Builder(ctx).setTitle("Уведомления ZetraGram").setPositiveButton("Закрыть", null);
        if (isAdmin) {
            b.setItems(titles, (d, which) -> {
                long targetId = newsItems.optJSONObject(which).optLong("id");
                new AlertDialog.Builder(ctx).setTitle("Удалить уведомление?").setMessage(titles[which])
                    .setPositiveButton("Удалить", (d2, w2) -> ZgControlActivity.pushJsonToRepo(ctx, "announcements.json", obj -> {
                        JSONArray arr = obj.getJSONArray("items");
                        JSONArray next = new JSONArray();
                        for (int k = 0; k < arr.length(); k++) {
                            if (arr.getJSONObject(k).optLong("id") != targetId) next.put(arr.getJSONObject(k));
                        }
                        obj.put("items", next);
                    }, null)).setNegativeButton("Отмена", null).show();
            });
        } else {
            b.setItems(titles, null);
        }
        b.show();
    }
}
'''

    os.makedirs("TMessagesProj/src/main/java/app/exteraless/settings", exist_ok=True)
    with open("TMessagesProj/src/main/java/app/exteraless/settings/ZgControlActivity.java", "w", encoding="utf-8") as f:
        f.write(control_java)
    with open("TMessagesProj/src/main/java/app/exteraless/settings/ZgBadgeStore.java", "w", encoding="utf-8") as f:
        f.write(store_java)

    patch_file("TMessagesProj/src/main/java/org/telegram/ui/DialogsActivity.java",
               lambda s: s.replace("menu.addItem(1, R.drawable.msg_markread",
                                   "menu.addItem(7492, R.drawable.msg_notifications, \"Уведомления ZetraGram\");\n        menu.addItem(1, R.drawable.msg_markread")
                          .replace("if (id == 1) {",
                                   "if (id == 7492) {\n                app.exteraless.settings.ZgBadgeStore.showNotificationsDialog(getParentActivity());\n            } else if (id == 1) {"))
    patch_file("TMessagesProj/src/main/java/org/telegram/ui/ProfileActivity.java",
               lambda s: s.replace("nameTextView[a].setText(UserObject.getUserName(user));",
                                   "String zgB = app.exteraless.settings.ZgBadgeStore.getBadgeLabel(user.id); nameTextView[a].setText(zgB != null ? UserObject.getUserName(user) + \"  [\" + zgB + \"]\" : UserObject.getUserName(user));"))
