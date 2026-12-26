package com.brouken.player.widget;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.util.SizeF;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.RemoteViews;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import com.brouken.player.GlassDrawable;
import com.brouken.player.R;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A widget's settings, laid out like those of Samsung's own widgets (and Garasu's): the widget over the
 * wallpaper, and below it whether it has a background, how see-through that is, and its color. The home
 * screen opens it (hold the widget, then Settings).
 */
public class WidgetSettingsActivity extends Activity {

    private static final ExecutorService drawing = Executors.newSingleThreadExecutor();

    private int widgetId;
    private int kind;
    private SizeF size;
    private WidgetLook look;
    private FrameLayout preview;
    private SeekBar level;
    private RadioGroup colors;
    private Button access;
    private int drawn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // (when the home screen opens it for a new widget: leaving it doesn't add the widget)
        setResult(RESULT_CANCELED);

        widgetId = getIntent().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        final AppWidgetManager manager = AppWidgetManager.getInstance(this);
        final AppWidgetProviderInfo info = manager != null ? manager.getAppWidgetInfo(widgetId) : null;
        // (only Prism Player's own widgets)
        if (info == null || !getPackageName().equals(info.provider.getPackageName())) {
            finish();
            return;
        }
        kind = MusicWidget.class.getName().equals(info.provider.getClassName()) ? PrismWidgets.MUSIC : PrismWidgets.VIDEO;
        final List<SizeF> sizes = PrismWidgets.sizes(manager, widgetId);
        final boolean sideways = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        SizeF pick = sizes.get(0);
        for (SizeF candidate : sizes) {
            if (sideways ? candidate.getWidth() > pick.getWidth() : candidate.getWidth() < pick.getWidth()) {
                pick = candidate;
            }
        }
        size = pick;
        look = WidgetLook.load(this, widgetId);
        setContentView(build());
        update();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // (back from Android's settings, where the access may have been given)
        if (look != null) {
            updateAccess();
            drawPreview();
        }
    }

    private View build() {
        final FrameLayout root = new FrameLayout(this);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                final Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            } else {
                v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        final ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        root.addView(scroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        final LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        column.setPadding(dp(20), dp(24), dp(20), dp(24));
        scroll.addView(column, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        final int most = dp(560);
        column.addView(content, new LinearLayout.LayoutParams(Math.min(most, getResources().getDisplayMetrics().widthPixels - dp(40)),
                ViewGroup.LayoutParams.WRAP_CONTENT));

        final TextView title = label(getString(R.string.prism_widget_settings), 22, true);
        content.addView(title);

        // The widget, at its size (smaller where it doesn't fit), over the wallpaper
        final int width = dp(size.getWidth());
        final int height = dp(size.getHeight());
        final float scale = Math.min(1f, Math.min((Math.min(most, getResources().getDisplayMetrics().widthPixels - dp(40))) / (float) width,
                getResources().getDisplayMetrics().heightPixels * 0.42f / height));
        final FrameLayout box = new FrameLayout(this);
        final LinearLayout.LayoutParams boxParams = new LinearLayout.LayoutParams(Math.round(width * scale), Math.round(height * scale));
        boxParams.gravity = Gravity.CENTER_HORIZONTAL;
        boxParams.topMargin = dp(24);
        boxParams.bottomMargin = dp(28);
        content.addView(box, boxParams);
        preview = new FrameLayout(this);
        preview.setPivotX(0);
        preview.setPivotY(0);
        preview.setScaleX(scale);
        preview.setScaleY(scale);
        preview.setClipToOutline(true);
        final GradientDrawable outline = new GradientDrawable();
        outline.setCornerRadius(dp(24));
        outline.setColor(Color.TRANSPARENT);
        preview.setBackground(outline);
        box.addView(preview, new FrameLayout.LayoutParams(width, height));

        // The settings
        final LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20), dp(16), dp(20), dp(18));
        card.setBackground(GlassDrawable.frosted(this, GlassDrawable.SHAPE_ROUND_RECT, 26, false));
        content.addView(card, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final LinearLayout backgroundRow = new LinearLayout(this);
        backgroundRow.setGravity(Gravity.CENTER_VERTICAL);
        backgroundRow.addView(label(getString(R.string.prism_widget_background), 16, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        final Switch visible = new Switch(this);
        visible.setChecked(look.visible);
        visible.setOnCheckedChangeListener((button, checked) -> {
            look = look.withVisible(checked);
            update();
        });
        backgroundRow.addView(visible);
        card.addView(backgroundRow);

        card.addView(spaced(label(getString(R.string.prism_widget_transparency), 14, false), 14));
        level = new SeekBar(this);
        level.setMax(WidgetLook.SOLID);
        level.setProgress(WidgetLook.SOLID - look.level);
        level.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    look = look.withLevel(WidgetLook.SOLID - progress);
                    update();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        card.addView(level);

        card.addView(spaced(label(getString(R.string.prism_widget_color), 14, false), 12));
        colors = new RadioGroup(this);
        colors.setOrientation(RadioGroup.VERTICAL);
        final int[] names = {R.string.prism_widget_match_dark, R.string.prism_widget_white, R.string.prism_widget_black};
        final int[] values = {WidgetLook.MATCH_DARK_MODE, WidgetLook.WHITE, WidgetLook.BLACK};
        for (int i = 0; i < names.length; i++) {
            final RadioButton option = new RadioButton(this);
            option.setId(View.generateViewId());
            option.setText(names[i]);
            option.setTextColor(Color.WHITE);
            option.setButtonTintList(ColorStateList.valueOf(Color.WHITE));
            final int value = values[i];
            option.setOnClickListener(v -> {
                look = look.withBackground(value);
                update();
            });
            colors.addView(option);
            if (look.background == value) {
                option.setChecked(true);
            }
        }
        card.addView(colors);

        if (kind == PrismWidgets.MUSIC) {
            final LinearLayout accessCard = new LinearLayout(this);
            accessCard.setOrientation(LinearLayout.VERTICAL);
            accessCard.setPadding(dp(20), dp(16), dp(20), dp(18));
            accessCard.setBackground(GlassDrawable.frosted(this, GlassDrawable.SHAPE_ROUND_RECT, 26, false));
            final LinearLayout.LayoutParams accessParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            accessParams.topMargin = dp(14);
            content.addView(accessCard, accessParams);
            accessCard.addView(label(getString(R.string.prism_widget_access_title), 16, true));
            final TextView summary = spaced(label(getString(R.string.prism_widget_access_summary), 13, false), 6);
            summary.setAlpha(0.8f);
            accessCard.addView(summary);
            access = pill("");
            access.setOnClickListener(v -> startActivity(MediaSessions.accessSettings(this)));
            final LinearLayout.LayoutParams pillParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
            pillParams.topMargin = dp(12);
            pillParams.gravity = Gravity.END;
            accessCard.addView(access, pillParams);
            updateAccess();
        }

        final LinearLayout buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.END);
        final LinearLayout.LayoutParams buttonsParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        buttonsParams.topMargin = dp(18);
        content.addView(buttons, buttonsParams);
        final Button cancel = pill(getString(R.string.prism_widget_cancel));
        cancel.setOnClickListener(v -> finish());
        buttons.addView(cancel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(46)));
        final Button save = pill(getString(R.string.prism_widget_save));
        save.setOnClickListener(v -> save());
        final LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(46));
        saveParams.setMarginStart(dp(10));
        buttons.addView(save, saveParams);
        return root;
    }

    /** The settings that only mean something with a background are greyed out without one. */
    private void update() {
        level.setEnabled(look.visible);
        level.setAlpha(look.visible ? 1f : 0.4f);
        for (int i = 0; i < colors.getChildCount(); i++) {
            colors.getChildAt(i).setEnabled(look.visible);
        }
        colors.setAlpha(look.visible ? 1f : 0.4f);
        drawPreview();
    }

    private void updateAccess() {
        if (access == null) {
            return;
        }
        final boolean allowed = MediaSessions.hasAccess(this);
        access.setText(allowed ? R.string.prism_widget_access_on : R.string.prism_widget_access_allow);
        access.setAlpha(allowed ? 0.6f : 1f);
    }

    private void drawPreview() {
        final WidgetLook shown = look;
        final int ticket = ++drawn;
        drawing.execute(() -> {
            final RemoteViews views;
            try {
                views = PrismWidgets.preview(getApplicationContext(), kind, size, shown);
            } catch (RuntimeException e) {
                return;
            }
            runOnUiThread(() -> {
                if (ticket != drawn || isFinishing()) {
                    return;
                }
                try {
                    final View view = views.apply(this, preview);
                    preview.removeAllViews();
                    preview.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
                } catch (RuntimeException ignored) {
                }
            });
        });
    }

    private void save() {
        WidgetLook.save(this, widgetId, look);
        PrismWidgets.update(this, kind, new int[]{widgetId}, null);
        setResult(RESULT_OK, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId));
        finish();
    }

    private TextView label(String text, int sp, boolean bold) {
        final TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(Color.WHITE);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) {
            view.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        }
        view.setShadowLayer(dp(4), 0, dp(1), 0x66000000);
        return view;
    }

    private TextView spaced(TextView view, int topDp) {
        view.setPadding(0, dp(topDp), 0, 0);
        return view;
    }

    private Button pill(String text) {
        final Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextColor(Color.WHITE);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        button.setPadding(dp(22), 0, dp(22), 0);
        button.setMinWidth(dp(96));
        button.setStateListAnimator(null);
        button.setBackground(GlassDrawable.frosted(this, GlassDrawable.SHAPE_CAPSULE, 0, false));
        GlassDrawable.makePressable(button);
        return button;
    }

    private int dp(float value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }
}
