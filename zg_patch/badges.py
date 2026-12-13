import os
import re
import hashlib
from PIL import Image, ImageDraw

def patch_file(path, fn):
    if os.path.exists(path):
        with open(path, 'r', encoding='utf-8') as f:
            txt = f.read()
        new_txt = fn(txt)
        if new_txt != txt:
            with open(path, 'w', encoding='utf-8') as f:
                f.write(new_txt)

def generate_badge_icons():
    out_dir = "TMessagesProj/src/main/res/drawable-nodpi"
    os.makedirs(out_dir, exist_ok=True)
    specs = [
        ("zg_badge_creator.png",   (245, 180, 30),  "crown"),
        ("zg_badge_first.png",     (46, 204, 113),  "star"),
        ("zg_badge_friend.png",    (52, 152, 219),  "heart"),
        ("zg_badge_clown.png",     (230, 126, 34),  "smile"),
        ("zg_badge_zetragram.png", (62, 142, 87),   "plane"),
        ("zg_badge_other.png",     (142, 68, 173),  "spark"),
    ]
    for fname, rgb, kind in specs:
        custom_path = os.path.join("TMessagesProj/src/main/assets/zg_badges", fname.replace("zg_badge_", ""))
        if os.path.exists(custom_path):
            Image.open(custom_path).convert("RGBA").resize((64, 64), Image.LANCZOS).save(os.path.join(out_dir, fname))
            continue
        im = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
        d = ImageDraw.Draw(im)
        d.ellipse([4, 4, 60, 60], fill=(*rgb, 255))
        w = (255, 255, 255, 255)
        if kind == "crown":
            d.polygon([(16, 42), (16, 24), (24, 32), (32, 20), (40, 32), (48, 24), (48, 42)], fill=w)
        elif kind == "star":
            d.polygon([(32, 14), (37, 26), (50, 26), (40, 34), (44, 47), (32, 39), (20, 47), (24, 34), (14, 26), (27, 26)], fill=w)
        elif kind == "heart":
            d.ellipse([16, 20, 32, 36], fill=w)
            d.ellipse([32, 20, 48, 36], fill=w)
            d.polygon([(16, 29), (48, 29), (32, 48)], fill=w)
        elif kind == "plane":
            d.polygon([(16, 32), (48, 18), (38, 48), (30, 36)], fill=w)
        elif kind == "smile":
            d.ellipse([21, 22, 27, 28], fill=w)
            d.ellipse([37, 22, 43, 28], fill=w)
            d.arc([20, 24, 44, 44], start=15, end=165, fill=w, width=4)
        else:
            d.polygon([(32, 15), (36, 28), (49, 32), (36, 36), (32, 49), (28, 36), (15, 32), (28, 28)], fill=w)
        im.save(os.path.join(out_dir, fname))

def apply():
    generate_badge_icons()
    raw_pass = os.environ.get("ADMIN_PASS", "")
    pass_hash = hashlib.sha256(raw_pass.encode("utf-8")).hexdigest() if raw_pass else ""

    control_java = f'''package app.exteraless.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.InputType;
import android.util.Base64;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;
import tw.nekomimi.nekogram.ui.cells.HeaderCell;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

public class ZgControlActivity extends BaseNekoSettingsActivity {{
    private static final String PASS_HASH = "{pass_hash}";
    private static final String REPO = "rowwwex/ZetraGram";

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

    private boolean isDeviceUnlocked() {{
        return PASS_HASH.isEmpty() || ApplicationLoader.applicationContext.getSharedPreferences("zg_admin_sec", 0).getBoolean("dev_unlocked", false);
    }}

    @Override
    public void onResume() {{
        super.onResume();
        if (!ForkInfoActivity.isOwnerAccount() || ZgBadgeStore.isAdminRevoked(UserConfig.getInstance(UserConfig.selectedAccount).getClientUserId())) {{
            finishFragment();
            return;
        }}
        if (!isDeviceUnlocked()) promptMasterPass();
    }}

    private void promptMasterPass() {{
        if (getParentActivity() == null) return;
        EditText input = new EditText(getParentActivity());
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setHint("Мастер-пароль (один раз для этого устройства)");
        new AlertDialog.Builder(getParentActivity())
            .setTitle("Проверка доступа")
            .setView(input)
            .setCancelable(false)
            .setNegativeButton("Отмена", (d, w) -> finishFragment())
            .setPositiveButton("Войти", (d, w) -> {{
                if (checkPass(input.getText().toString())) {{
                    ApplicationLoader.applicationContext.getSharedPreferences("zg_admin_sec", 0).edit().putBoolean("dev_unlocked", true).apply();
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
        if (!isDeviceUnlocked() || getParentActivity() == null) return;
        if (position == tokenRow) {{
            EditText et = new EditText(getParentActivity());
            et.setHint("ghp_...");
            et.setText(getToken());
            new AlertDialog.Builder(getParentActivity()).setTitle("GitHub Token (права repo)").setView(et)
                .setPositiveButton("Сохранить", (d, w) -> {{
                    ApplicationLoader.applicationContext.getSharedPreferences("zg_admin_sec", 0).edit().putString("gh_token", et.getText().toString().trim()).apply();
                    if (listView != null && listView.getAdapter() != null) listView.getAdapter().notifyDataSetChanged();
                    BulletinFactory.of(this).createSuccessBulletin("Токен сохранён").show();
                }}).setNegativeButton("Отмена", null).show();
        }} else if (position == giveBadgeRow) {{
            String[] presets = new String[] {{ "Создатель (Корона)", "Первый пользователь (Звезда)", "Друг разработчика (Сердце)", "Долбоёб (Смайл)" }};
            String[] keys = new String[] {{ "creator", "first", "friend", "clown" }};
            new AlertDialog.Builder(getParentActivity()).setTitle("Выбери значок бейджа").setItems(presets, (d, idx) -> {{
                EditText idEt = new EditText(getParentActivity()); idEt.setHint("Telegram ID пользователя"); idEt.setInputType(InputType.TYPE_CLASS_NUMBER);
                new AlertDialog.Builder(getParentActivity()).setTitle(presets[idx]).setView(idEt)
                    .setPositiveButton("Выдать", (d2, w2) -> modifyJson("badges.json", obj -> {{
                        String uid = idEt.getText().toString().trim();
                        if (!uid.isEmpty()) obj.getJSONObject("users").put(uid, keys[idx]);
                    }})).setNegativeButton("Отмена", null).show();
            }}).show();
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

    public static void pushJsonToRepo(Context ctx, String path, JsonMutator mutator, Runnable onOk, java.util.function.Consumer<String> onErr) {{
        String token = ctx.getSharedPreferences("zg_admin_sec", 0).getString("gh_token", "");
        if (token.isEmpty()) {{
            if (onErr != null) onErr.accept("Сначала задай GitHub Token (ghp_...)");
            return;
        }}
        new Thread(() -> {{
            try {{
                URL u = new URL("https://api.github." + "com/repos/" + REPO + "/contents/" + path);
                HttpURLConnection c = (HttpURLConnection) u.openConnection();
                c.setRequestProperty("Authorization", "Bearer " + token);
                c.setRequestProperty("Accept", "application/vnd.github+json");
                int code = c.getResponseCode();
                if (code >= 400) {{
                    if (onErr != null) AndroidUtilities.runOnUIThread(() -> onErr.accept("Ошибка GitHub (" + code + "): проверь токен"));
                    return;
                }}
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
                int putCode = put.getResponseCode();
                if (putCode >= 200 && putCode < 300) {{
                    ZgBadgeStore.refreshAsync();
                    if (onOk != null) AndroidUtilities.runOnUIThread(onOk);
                }} else if (onErr != null) {{
                    AndroidUtilities.runOnUIThread(() -> onErr.accept("Ошибка записи (" + putCode + ")"));
                }}
            }} catch (Throwable t) {{
                if (onErr != null) AndroidUtilities.runOnUIThread(() -> onErr.accept("Ошибка сети"));
            }}
        }}).start();
    }}

    private void modifyJson(String path, JsonMutator mutator) {{
        pushJsonToRepo(getParentActivity(), path, mutator,
            () -> BulletinFactory.of(this).createSuccessBulletin("Сохранено на GitHub").show(),
            err -> BulletinFactory.of(this).createErrorBulletin(err).show());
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

    profile_cust_java = '''package app.exteraless.settings;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;
import tw.nekomimi.nekogram.ui.cells.HeaderCell;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

public class ZgProfileCustomizeActivity extends BaseNekoSettingsActivity {
    private static final int REQ_BANNER = 7495;
    private int previewRow, hBanner, setBannerRow, clearBannerRow, d1;
    private int hBadges, showOwnBadgesRow, showOtherBadgesRow, d2;

    @Override
    protected void updateRows() {
        super.updateRows();
        previewRow = addRow("preview");
        hBanner = addRow("hBanner");
        setBannerRow = addRow("setBanner");
        clearBannerRow = addRow("clearBanner");
        d1 = addRow();
        hBadges = addRow("hBadges");
        showOwnBadgesRow = addRow("showOwn");
        showOtherBadgesRow = addRow("showOther");
        d2 = addRow();
    }

    @Override protected String getActionBarTitle() { return "Кастомизация профиля"; }
    @Override protected String getKey() { return "ZetraGram_prof_cust"; }
    @Override protected BaseListAdapter createAdapter(Context context) { return new ListAdapter(context); }

    private SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("zg_profile_prefs", 0);
    }

    public static File getBannerFile() {
        return new File(ApplicationLoader.applicationContext.getFilesDir(), "zg_profile_banner.jpg");
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (position == setBannerRow) {
            if (getParentActivity() == null) return;
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("image/*");
            getParentActivity().startActivityForResult(i, REQ_BANNER);
        } else if (position == clearBannerRow) {
            File f = getBannerFile();
            if (f.exists()) f.delete();
            if (listView != null && listView.getAdapter() != null) listView.getAdapter().notifyDataSetChanged();
            BulletinFactory.of(this).createSuccessBulletin("Баннер удалён").show();
        } else if (position == showOwnBadgesRow) {
            boolean next = !prefs().getBoolean("show_zg_badges", true);
            prefs().edit().putBoolean("show_zg_badges", next).apply();
            if (view instanceof TextCheckCell) ((TextCheckCell) view).setChecked(next);
            if (listView != null && listView.getAdapter() != null) listView.getAdapter().notifyItemChanged(previewRow);
        } else if (position == showOtherBadgesRow) {
            boolean next = !prefs().getBoolean("show_other_badges", true);
            prefs().edit().putBoolean("show_other_badges", next).apply();
            if (view instanceof TextCheckCell) ((TextCheckCell) view).setChecked(next);
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_BANNER && resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
            try (InputStream is = ApplicationLoader.applicationContext.getContentResolver().openInputStream(data.getData());
                 FileOutputStream fos = new FileOutputStream(getBannerFile())) {
                if (is != null) {
                    byte[] buf = new byte[8192]; int n;
                    while ((n = is.read(buf)) > 0) fos.write(buf, 0, n);
                    if (listView != null && listView.getAdapter() != null) listView.getAdapter().notifyDataSetChanged();
                    BulletinFactory.of(this).createSuccessBulletin("Баннер установлен").show();
                }
            } catch (Throwable ignored) {}
        }
    }

    private View buildPreviewCard(Context ctx) {
        FrameLayout card = new FrameLayout(ctx);
        card.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(10), AndroidUtilities.dp(14), AndroidUtilities.dp(6));

        FrameLayout box = new FrameLayout(ctx);
        int accent = Theme.getColor(Theme.key_chats_actionBackground);
        if (accent == 0) accent = 0xFF3E8E57;
        GradientDrawable gd = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] { Theme.multAlpha(accent, 0.85f), Theme.getColor(Theme.key_windowBackgroundWhite) });
        gd.setCornerRadius(AndroidUtilities.dp(18));
        box.setBackground(gd);
        box.setClipToOutline(true);

        File bf = getBannerFile();
        if (bf.exists()) {
            Bitmap bmp = BitmapFactory.decodeFile(bf.getAbsolutePath());
            if (bmp != null) {
                ImageView bgImg = new ImageView(ctx);
                bgImg.setImageBitmap(bmp);
                bgImg.setScaleType(ImageView.ScaleType.CENTER_CROP);
                bgImg.setAlpha(0.75f);
                box.addView(bgImg, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 148));
            }
        }

        LinearLayout center = new LinearLayout(ctx);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);
        center.setPadding(AndroidUtilities.dp(16), AndroidUtilities.dp(18), AndroidUtilities.dp(16), AndroidUtilities.dp(16));

        FrameLayout ava = new FrameLayout(ctx);
        GradientDrawable avaBg = new GradientDrawable();
        avaBg.setShape(GradientDrawable.OVAL);
        avaBg.setColor(accent);
        ava.setBackground(avaBg);
        TextView avaTxt = new TextView(ctx);
        TLRPC.User me = UserConfig.getInstance(UserConfig.selectedAccount).getCurrentUser();
        String uName = me != null ? UserObject.getUserName(me) : "ZetraGram User";
        avaTxt.setText(uName.isEmpty() ? "Z" : uName.substring(0, 1).toUpperCase());
        avaTxt.setTextColor(0xFFFFFFFF);
        avaTxt.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 22);
        avaTxt.setGravity(Gravity.CENTER);
        ava.addView(avaTxt, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        center.addView(ava, LayoutHelper.createLinear(56, 56));

        LinearLayout nameRow = new LinearLayout(ctx);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER);
        TextView nameTv = new TextView(ctx);
        nameTv.setText(uName);
        nameTv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
        nameTv.setTypeface(AndroidUtilities.bold());
        nameTv.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        nameRow.addView(nameTv);

        long myId = UserConfig.getInstance(UserConfig.selectedAccount).getClientUserId();
        int badgeRes = ZgBadgeStore.getBadgeResId(myId);
        if (badgeRes != 0) {
            ImageView bImg = new ImageView(ctx);
            bImg.setImageResource(badgeRes);
            nameRow.addView(bImg, LayoutHelper.createLinear(18, 18, 6, 0, 0, 0));
        }
        center.addView(nameRow, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 8, 0, 0));

        TextView stTv = new TextView(ctx);
        stTv.setText("в сети");
        stTv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        stTv.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        center.addView(stTv, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));

        box.addView(center, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        card.addView(box, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        return card;
    }

    public class ZgProfileCustomizeActivity extends BaseNekoSettingsActivity {
    private static final int REQ_BANNER = 7495;
    private int previewRow, hBanner, setBannerRow, clearBannerRow, d1;
    private int hBadges, showOwnBadgesRow, showOtherBadgesRow, d2;

    @Override
    protected void updateRows() {
        super.updateRows();
        previewRow = addRow("preview");
        hBanner = addRow("hBanner");
        setBannerRow = addRow("setBanner");
        clearBannerRow = addRow("clearBanner");
        d1 = addRow();
        hBadges = addRow("hBadges");
        showOwnBadgesRow = addRow("showOwn");
        showOtherBadgesRow = addRow("showOther");
        d2 = addRow();
    }

    @Override protected String getActionBarTitle() { return "Кастомизация профиля"; }
    @Override protected String getKey() { return "ZetraGram_prof_cust"; }
    @Override protected BaseListAdapter createAdapter(Context context) { return new ListAdapter(context); }

    private SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("zg_profile_prefs", 0);
    }

    public static File getBannerFile() {
        return new File(ApplicationLoader.applicationContext.getFilesDir(), "zg_profile_banner.jpg");
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (position == setBannerRow) {
            if (getParentActivity() == null) return;
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("image/*");
            getParentActivity().startActivityForResult(i, REQ_BANNER);
        } else if (position == clearBannerRow) {
            File f = getBannerFile();
            if (f.exists()) f.delete();
            if (listView != null && listView.getAdapter() != null) listView.getAdapter().notifyDataSetChanged();
            BulletinFactory.of(this).createSuccessBulletin("Баннер удалён").show();
        } else if (position == showOwnBadgesRow) {
            boolean next = !prefs().getBoolean("show_zg_badges", true);
            prefs().edit().putBoolean("show_zg_badges", next).apply();
            if (view instanceof TextCheckCell) ((TextCheckCell) view).setChecked(next);
            if (listView != null && listView.getAdapter() != null) listView.getAdapter().notifyItemChanged(previewRow);
        } else if (position == showOtherBadgesRow) {
            boolean next = !prefs().getBoolean("show_other_badges", true);
            prefs().edit().putBoolean("show_other_badges", next).apply();
            if (view instanceof TextCheckCell) ((TextCheckCell) view).setChecked(next);
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_BANNER && resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
            try (InputStream is = ApplicationLoader.applicationContext.getContentResolver().openInputStream(data.getData());
                 FileOutputStream fos = new FileOutputStream(getBannerFile())) {
                if (is != null) {
                    byte[] buf = new byte[8192]; int n;
                    while ((n = is.read(buf)) > 0) fos.write(buf, 0, n);
                    if (listView != null && listView.getAdapter() != null) listView.getAdapter().notifyDataSetChanged();
                    BulletinFactory.of(this).createSuccessBulletin("Баннер установлен").show();
                }
            } catch (Throwable ignored) {}
        }
    }

    private View buildPreviewCard(Context ctx) {
        FrameLayout card = new FrameLayout(ctx);
        card.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(10), AndroidUtilities.dp(14), AndroidUtilities.dp(6));

        FrameLayout box = new FrameLayout(ctx);
        int accent = Theme.getColor(Theme.key_chats_actionBackground);
        if (accent == 0) accent = 0xFF3E8E57;
        GradientDrawable gd = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] { Theme.multAlpha(accent, 0.85f), Theme.getColor(Theme.key_windowBackgroundWhite) });
        gd.setCornerRadius(AndroidUtilities.dp(18));
        box.setBackground(gd);
        box.setClipToOutline(true);

        File bf = getBannerFile();
        if (bf.exists()) {
            Bitmap bmp = BitmapFactory.decodeFile(bf.getAbsolutePath());
            if (bmp != null) {
                ImageView bgImg = new ImageView(ctx);
                bgImg.setImageBitmap(bmp);
                bgImg.setScaleType(ImageView.ScaleType.CENTER_CROP);
                bgImg.setAlpha(0.75f);
                box.addView(bgImg, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 148));
            }
        }

        LinearLayout center = new LinearLayout(ctx);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);
        center.setPadding(AndroidUtilities.dp(16), AndroidUtilities.dp(18), AndroidUtilities.dp(16), AndroidUtilities.dp(16));

        FrameLayout ava = new FrameLayout(ctx);
        GradientDrawable avaBg = new GradientDrawable();
        avaBg.setShape(GradientDrawable.OVAL);
        avaBg.setColor(accent);
        ava.setBackground(avaBg);
        TextView avaTxt = new TextView(ctx);
        TLRPC.User me = UserConfig.getInstance(UserConfig.selectedAccount).getCurrentUser();
        String uName = me != null ? UserObject.getUserName(me) : "ZetraGram User";
        avaTxt.setText(uName.isEmpty() ? "Z" : uName.substring(0, 1).toUpperCase());
        avaTxt.setTextColor(0xFFFFFFFF);
        avaTxt.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 22);
        avaTxt.setGravity(Gravity.CENTER);
        ava.addView(avaTxt, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        center.addView(ava, LayoutHelper.createLinear(56, 56));

        LinearLayout nameRow = new LinearLayout(ctx);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER);
        TextView nameTv = new TextView(ctx);
        nameTv.setText(uName);
        nameTv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
        nameTv.setTypeface(AndroidUtilities.bold());
        nameTv.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        nameRow.addView(nameTv);

        long myId = UserConfig.getInstance(UserConfig.selectedAccount).getClientUserId();
        int badgeRes = ZgBadgeStore.getBadgeResId(myId);
        if (badgeRes != 0) {
            ImageView bImg = new ImageView(ctx);
            bImg.setImageResource(badgeRes);
            nameRow.addView(bImg, LayoutHelper.createLinear(18, 18, 6, 0, 0, 0));
        }
        center.addView(nameRow, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 8, 0, 0));

        TextView stTv = new TextView(ctx);
        stTv.setText("в сети");
        stTv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        stTv.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        center.addView(stTv, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));

        box.addView(center, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        card.addView(box, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        return card;
    }

    private class ListAdapter extends BaseListAdapter {
        private final Context ctx;
        public ListAdapter(Context context) { super(context); this.ctx = context; }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            if (viewType == 200) {
                FrameLayout box = new FrameLayout(ctx);
                box.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                return new org.telegram.ui.Components.RecyclerListView.Holder(box);
            }
            return super.onCreateViewHolder(parent, viewType);
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position, boolean partial) {
            int vt = holder.getItemViewType();
            if (vt == 200) {
                FrameLayout box = (FrameLayout) holder.itemView;
                box.removeAllViews();
                box.addView(buildPreviewCard(ctx));
            } else if (vt == TYPE_HEADER) {
                HeaderCell cell = (HeaderCell) holder.itemView;
                if (position == hBanner) cell.setText("Баннер профиля");
                else if (position == hBadges) cell.setText("Отображение значков");
            } else if (vt == TYPE_TEXT) {
                TextCell cell = (TextCell) holder.itemView;
                if (position == setBannerRow) cell.setTextAndValueAndIcon("Установить баннер", getBannerFile().exists() ? "Установлен" : "Выбрать фото", R.drawable.msg_gallery, true);
                else if (position == clearBannerRow) cell.setTextAndIcon("Удалить баннер", R.drawable.msg_delete, false);
                cell.setImageLeft(21);
                cell.setOffsetFromImage(71);
            } else if (vt == TYPE_CHECK) {
                TextCheckCell cell = (TextCheckCell) holder.itemView;
                if (position == showOwnBadgesRow) cell.setTextAndCheck("Показывать значки ZetraGram", prefs().getBoolean("show_zg_badges", true), true);
                else if (position == showOtherBadgesRow) cell.setTextAndCheck("Показывать значки других форков", prefs().getBoolean("show_other_badges", true), false);
            }
        }

        @Override public boolean isEnabled(RecyclerView.ViewHolder holder) { int vt = holder.getItemViewType(); return vt == TYPE_TEXT || vt == TYPE_CHECK; }
        @Override public int getItemViewType(int position) {
            if (position == previewRow) return 200;
            if (position == hBanner || position == hBadges) return TYPE_HEADER;
            if (position == setBannerRow || position == clearBannerRow) return TYPE_TEXT;
            if (position == showOwnBadgesRow || position == showOtherBadgesRow) return TYPE_CHECK;
            return TYPE_SHADOW;
        }
    }
}
'''

    store_java = '''package app.exteraless.settings;
    
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.SimpleTextView;
import java.io.BufferedReader;
import java.io.File;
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

    private static SharedPreferences p() {
        return ApplicationLoader.applicationContext.getSharedPreferences("zg_profile_prefs", 0);
    }

    public static int getBadgeResId(long uid) {
        ensureLoaded();
        String key = String.valueOf(uid);
        if (customBadges.containsKey(key)) {
            if (!p().getBoolean("show_zg_badges", true)) return 0;
            String v = customBadges.get(key);
            if ("creator".equals(v)) return R.drawable.zg_badge_creator;
            if ("first".equals(v)) return R.drawable.zg_badge_first;
            if ("friend".equals(v)) return R.drawable.zg_badge_friend;
            if ("clown".equals(v)) return R.drawable.zg_badge_clown;
            return R.drawable.zg_badge_zetragram;
        }
        if (uid == UserConfig.getInstance(UserConfig.selectedAccount).getClientUserId()) {
            return p().getBoolean("show_zg_badges", true) ? R.drawable.zg_badge_zetragram : 0;
        }
        if (otherModUsers.contains(key)) {
            return p().getBoolean("show_other_badges", true) ? R.drawable.zg_badge_other : 0;
        }
        return 0;
    }

    public static void applyBadgeToTitle(SimpleTextView tv, long uid) {
        if (tv == null) return;
        int res = getBadgeResId(uid);
        if (res != 0) {
            Drawable d = tv.getContext().getResources().getDrawable(res);
            if (d != null) {
                d.setBounds(0, 0, AndroidUtilities.dp(18), AndroidUtilities.dp(18));
                tv.setRightDrawable(d);
                tv.setDrawablePadding(AndroidUtilities.dp(5));
            }
        }
    }

    public static void applyBannerToProfile(View root, long uid) {
        if (root == null || isBannerBanned(uid)) return;
        if (uid != UserConfig.getInstance(UserConfig.selectedAccount).getClientUserId()) return;
        File bf = ZgProfileCustomizeActivity.getBannerFile();
        if (!bf.exists()) return;
        Bitmap bmp = BitmapFactory.decodeFile(bf.getAbsolutePath());
        if (bmp != null) {
            root.setBackground(new BitmapDrawable(root.getResources(), bmp));
        }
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
                    }, null, null)).setNegativeButton("Отмена", null).show();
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
    with open("TMessagesProj/src/main/java/app/exteraless/settings/ZgProfileCustomizeActivity.java", "w", encoding="utf-8") as f:
        f.write(profile_cust_java)
    with open("TMessagesProj/src/main/java/app/exteraless/settings/ZgBadgeStore.java", "w", encoding="utf-8") as f:
        f.write(store_java)

    patch_file("TMessagesProj/src/main/java/org/telegram/ui/DialogsActivity.java",
               lambda s: re.sub(r'(otherItem\.addSubItem\([^;]+;)',
                                r'\1\n        otherItem.addSubItem(7492, R.drawable.msg_notifications, "Уведомления ZetraGram");', s, count=1)
                          .replace("if (id == 1) {",
                                   "if (id == 7492) {\n                app.exteraless.settings.ZgBadgeStore.showNotificationsDialog(getParentActivity());\n            } else if (id == 1) {"))
    patch_file("TMessagesProj/src/main/java/org/telegram/ui/ProfileActivity.java",
               lambda s: s.replace("nameTextView[a].setText(UserObject.getUserName(user));",
                                   "nameTextView[a].setText(UserObject.getUserName(user)); app.exteraless.settings.ZgBadgeStore.applyBadgeToTitle(nameTextView[a], user.id); app.exteraless.settings.ZgBadgeStore.applyBannerToProfile(fragmentView, user.id);"))
