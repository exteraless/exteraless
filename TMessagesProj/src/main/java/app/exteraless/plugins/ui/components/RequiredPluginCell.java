package app.exteraless.plugins.ui.components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.SimpleTextView;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.ProgressButton;
import org.telegram.ui.Components.ScaleStateListAnimator;

@SuppressLint("ViewConstructor")
public class RequiredPluginCell extends LinearLayout {

    private static final int HEIGHT_DP = 64;
    private static final int LEFT_PADDING_DP = 20;
    private static final int RIGHT_PADDING_DP = 16;
    private static final int BUTTON_HEIGHT_DP = 32;
    private static final int BUTTON_GAP_DP = 12;

    private final Theme.ResourcesProvider resourcesProvider;
    private final SimpleTextView textView;
    private final SimpleTextView subtitleView;
    private final ProgressButton actionButton;
    private final Paint dividerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private RequiredPluginInfo info;
    private Utilities.Callback<RequiredPluginInfo> delegate;
    private boolean needDivider;
    private boolean loading;

    private int titleColor;
    private int subtitleColor;
    private int errorColor;
    private int accentColor;
    private int onAccentColor;

    public RequiredPluginCell(Context context) {
        this(context, null);
    }

    public RequiredPluginCell(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        titleColor = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
        subtitleColor = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider);
        errorColor = Theme.getColor(Theme.key_text_RedRegular, resourcesProvider);
        accentColor = Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider);
        onAccentColor = Theme.getColor(Theme.key_featuredStickers_buttonText, resourcesProvider);

        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(dp(LEFT_PADDING_DP), 0, dp(RIGHT_PADDING_DP), 0);

        textView = new SimpleTextView(context);
        textView.setTextSize(16);
        textView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        textView.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        subtitleView = new SimpleTextView(context);
        subtitleView.setTextSize(13);
        subtitleView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        subtitleView.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(VERTICAL);
        texts.addView(textView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        texts.addView(subtitleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 0));

        actionButton = new ProgressButton(context);
        ScaleStateListAnimator.apply(actionButton, 0.05f, 1.5f);
        actionButton.setOnClickListener(v -> {
            if (info != null && delegate != null && !loading) {
                delegate.run(info);
            }
        });

        final boolean rtl = LocaleController.isRTL;
        LinearLayout.LayoutParams textsParams = LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams buttonParams = LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, BUTTON_HEIGHT_DP,
                Gravity.CENTER_VERTICAL, rtl ? 0 : BUTTON_GAP_DP, 0, rtl ? BUTTON_GAP_DP : 0, 0);
        if (rtl) {
            addView(actionButton, buttonParams);
            addView(texts, textsParams);
        } else {
            addView(texts, textsParams);
            addView(actionButton, buttonParams);
        }
        dividerPaint.setStrokeWidth(1);
    }

    public void applyColors(int titleColor, int subtitleColor, int errorColor, int accentColor, int onAccentColor) {
        this.titleColor = titleColor;
        this.subtitleColor = subtitleColor;
        this.errorColor = errorColor;
        this.accentColor = accentColor;
        this.onAccentColor = onAccentColor;
        if (info != null) {
            bind();
        }
        invalidate();
    }

    public void set(RequiredPluginInfo info, Utilities.Callback<RequiredPluginInfo> delegate) {
        if (info == null) {
            return;
        }
        this.info = info;
        this.delegate = delegate;
        bind();
    }

    public RequiredPluginInfo getInfo() {
        return info;
    }

    private boolean isActionable(RequiredPluginInfo info) {
        switch (info.state) {
            case RequiredPluginInfo.STATE_DISABLED:
                return true;
            case RequiredPluginInfo.STATE_MISSING:
            case RequiredPluginInfo.STATE_OUTDATED:
                return !TextUtils.isEmpty(info.downloadUrl);
            default:
                return false;
        }
    }

    private void bind() {
        textView.setTextColor(titleColor);
        textView.setText(info.title());
        subtitleView.setTextColor(info.isSatisfied() ? subtitleColor : errorColor);
        subtitleView.setText(info.subtitle());
        actionButton.setText(info.actionText());
        if (info.isSatisfied()) {
            actionButton.setVisibility(VISIBLE);
            actionButton.setTextColor(accentColor);
            actionButton.setBackground(null);
            actionButton.setClickable(false);
            actionButton.setFocusable(false);
        } else if (isActionable(info)) {
            actionButton.setVisibility(VISIBLE);
            actionButton.setTextColor(onAccentColor);
            actionButton.setProgressColor(onAccentColor);
            actionButton.setBackground(Theme.AdaptiveRipple.createRect(accentColor,
                    ColorUtils.blendARGB(accentColor, onAccentColor, 0.16f), BUTTON_HEIGHT_DP / 2f));
            actionButton.setClickable(true);
            actionButton.setFocusable(true);
        } else {
            actionButton.setVisibility(GONE);
            actionButton.setClickable(false);
            actionButton.setFocusable(false);
        }
        setContentDescription(info.title() + "\n" + info.subtitle());
        requestLayout();
    }

    public void setLoading(boolean loading) {
        this.loading = loading;
        actionButton.setDrawProgress(loading, true);
        actionButton.setEnabled(!loading);
    }

    public void setNeedDivider(boolean divider) {
        needDivider = divider;
        setWillNotDraw(!divider);
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec,
                MeasureSpec.makeMeasureSpec(dp(HEIGHT_DP) + (needDivider ? 1 : 0), MeasureSpec.EXACTLY));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (needDivider) {
            dividerPaint.setColor(ColorUtils.setAlphaComponent(subtitleColor, 0x1A));
            final float y = getMeasuredHeight() - 1;
            final float left = LocaleController.isRTL ? 0 : dp(LEFT_PADDING_DP);
            final float right = getMeasuredWidth() - (LocaleController.isRTL ? dp(LEFT_PADDING_DP) : 0);
            canvas.drawLine(left, y, right, y, dividerPaint);
        }
    }
}
