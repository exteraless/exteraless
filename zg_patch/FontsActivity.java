package org.telegram.ui.Components.exteraless;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.TextUtils;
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
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class SpaceGramThemesActivity extends BaseNekoSettingsActivity {

    private static final int REQ_PICK_FONT = 7491;

    private static class FontItem {
        final int mode;
        final String title;
        final String subtitle;
        FontItem(int mode, String title, String subtitle) {
            this.mode = mode;
            this.title = title;
            this.subtitle = subtitle;
        }
    }

    private final FontItem[] items = new FontItem[] {
        new FontItem(0,  "Системный",       "Стандартный шрифт системы"),
        new FontItem(1,  "Euclid Circular", "Ровная современная геометрия"),
        new FontItem(2,  "Geoform Heavy",   "Массивный геометрический жирный"),
        new FontItem(3,  "Inter",           "Строгий минимализм и чёткость"),
        new FontItem(4,  "Тонкий",          "Лёгкий и воздушный тонкий шрифт"),
        new FontItem(5,  "С засечками",     "Классический книжный стиль с засечками"),
        new FontItem(6,  "Моноширинный",    "Одинаковая ширина всех букв и цифр"),
        new FontItem(7,  "Рукописный",      "Живой аккуратный рукописный стиль"),
        new FontItem(99, "Выбрать .ttf, .otf или .zip", "Свой файл шрифта из памяти"),
    };

    @Override protected String getActionBarTitle() { return "Шрифты"; }
    @Override protected void updateRows() { rowCount = items.length; }
    @Override protected BaseListAdapter createAdapter(Context context) { return new ListAdapter(context); }
    @Override protected void onItemClick(View view, int position, float x, float y) {}

    private int getCurrentFontMode() {
        Context ctx = ApplicationLoader.applicationContext;
        return ctx != null ? ctx.getSharedPreferences("spacegram_prefs", 0).getInt("font_style", 0) : 0;
    }

    private void applyFontMode(int mode) {
        Context ctx = ApplicationLoader.applicationContext != null ? ApplicationLoader.applicationContext : getParentActivity();
        if (ctx == null) return;
        ctx.getSharedPreferences("spacegram_prefs", 0).edit().putInt("font_style", mode).commit();
        AndroidUtilities.resetCustomFont();
        if (parentLayout != null) {
            parentLayout.rebuildAllFragmentViews(true, true);
            AndroidUtilities.applyFontToViewTree(parentLayout.getView());
        }
        if (listView != null && listView.getAdapter() != null) {
            listView.getAdapter().notifyDataSetChanged();
        }
    }

    private void openFontPicker() {
        Activity act = getParentActivity();
        if (act == null) return;
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            act.startActivityForResult(intent, REQ_PICK_FONT);
        } catch (Throwable ignored) {}
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_PICK_FONT && resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
            installFontFromUri(data.getData());
        }
    }

private void installFontFromUri(Uri uri) {
        Context ctx = ApplicationLoader.applicationContext != null ? ApplicationLoader.applicationContext : getParentActivity();
        if (ctx == null) return;
        File outFile = new File(ctx.getFilesDir(), "zg_custom_font.ttf");
        File tmpFile = new File(ctx.getFilesDir(), "zg_tmp_import");
        try (InputStream is = ctx.getContentResolver().openInputStream(uri);
             FileOutputStream fos = new FileOutputStream(tmpFile)) {
            if (is == null) return;
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) fos.write(buf, 0, n);
        } catch (Throwable e) {
            return;
        }
        boolean extracted = false;
        try (ZipInputStream zis = new ZipInputStream(new java.io.FileInputStream(tmpFile))) {
            ZipEntry ze;
            while ((ze = zis.getNextEntry()) != null) {
                String name = ze.getName().toLowerCase();
                if (!ze.isDirectory() && (name.endsWith(".ttf") || name.endsWith(".otf")) && !name.contains("__macosx")) {
                    try (FileOutputStream fos = new FileOutputStream(outFile)) {
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = zis.read(buf)) > 0) fos.write(buf, 0, n);
                    }
                    extracted = true;
                    break;
                }
            }
        } catch (Throwable ignored) {}
        if (!extracted) {
            tmpFile.renameTo(outFile);
        } else {
            tmpFile.delete();
        }
        try {
            Typeface test = Typeface.createFromFile(outFile);
            if (test != null) {
                applyFontMode(99);
                BulletinFactory.of(this).createSuccessBulletin("Шрифт применён").show();
            }
        } catch (Throwable e) {
            BulletinFactory.of(this).createErrorBulletin("Неверный файл шрифта").show();
        }
    }

    private class FontCardView extends LinearLayout {
        private final TextView aaView;
        private final TextView titleView;
        private final TextView subView;
        private final ImageView checkView;
        private FontItem currentItem;

        FontCardView(Context context) {
            super(context);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(AndroidUtilities.dp(18), AndroidUtilities.dp(14), AndroidUtilities.dp(16), AndroidUtilities.dp(14));

            aaView = new TextView(context);
            aaView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 28);
            aaView.setGravity(Gravity.CENTER);
            addView(aaView, LayoutHelper.createLinear(44, 44, 0, 0, 14, 0));

            LinearLayout col = new LinearLayout(context);
            col.setOrientation(VERTICAL);

            titleView = new TextView(context);
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            titleView.setSingleLine(true);
            titleView.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

            subView = new TextView(context);
            subView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            subView.setSingleLine(true);
            subView.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(subView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));

            addView(col, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f));

            checkView = new ImageView(context);
            checkView.setImageResource(R.drawable.msg_check_s);
            addView(checkView, LayoutHelper.createLinear(24, 24, 8, 0, 0, 0));

            setOnClickListener(v -> {
                if (currentItem == null) return;
                if (currentItem.mode == 99) openFontPicker();
                else applyFontMode(currentItem.mode);
            });
        }

        void bind(FontItem item) {
            this.currentItem = item;
            boolean isPicker = item.mode == 99;
            boolean active = getCurrentFontMode() == item.mode;
            int accent = Theme.getColor(Theme.key_chats_actionBackground);
            if (accent == 0) accent = 0xFF3E8E57;

            Typeface tf = isPicker ? AndroidUtilities.getCustomFontByMode(99, false) : AndroidUtilities.getCustomFontByMode(item.mode, false);
            if (tf == null) tf = Typeface.DEFAULT;
            Typeface tfBold = Typeface.create(tf, Typeface.BOLD);

            aaView.setText(isPicker ? "+" : "Aa");
            aaView.setTypeface(tfBold);
            aaView.setTextColor(isPicker ? accent : Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));

            titleView.setText(item.title);
            titleView.setTypeface(tfBold);
            titleView.setTextColor(isPicker ? accent : Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));

            subView.setText(item.subtitle);
            subView.setTypeface(tf);
            subView.setTextColor(isPicker ? accent : Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));

            checkView.setVisibility(active ? VISIBLE : GONE);
            checkView.setColorFilter(accent);

            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(AndroidUtilities.dp(14));
            if (isPicker) {
                bg.setColor(Theme.multAlpha(accent, 0.16f));
                bg.setStroke(AndroidUtilities.dp(1.5f), accent);
            } else {
                bg.setColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                if (active) bg.setStroke(AndroidUtilities.dp(1.5f), accent);
            }
            setBackground(bg);
        }
    }

    private class ListAdapter extends BaseListAdapter {
        private final Context ctx;
        ListAdapter(Context context) { super(context); this.ctx = context; }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            FrameLayout wrap = new FrameLayout(ctx);
            wrap.setTag(RecyclerListView.TAG_NOT_SECTION);
            wrap.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            wrap.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(5), AndroidUtilities.dp(12), AndroidUtilities.dp(5));
            wrap.addView(new FontCardView(ctx), LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            return new RecyclerListView.Holder(wrap);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, boolean partial) {
            if (position >= 0 && position < items.length) {
                ((FontCardView) ((FrameLayout) holder.itemView).getChildAt(0)).bind(items[position]);
            }
        }

        @Override
        public int getItemViewType(int position) { return 100; }
    }
}
