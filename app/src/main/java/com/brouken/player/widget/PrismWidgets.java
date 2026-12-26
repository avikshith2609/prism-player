package com.brouken.player.widget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.TextAppearanceSpan;
import android.util.Log;
import android.util.SizeF;
import android.view.View;
import android.widget.RemoteViews;

import androidx.annotation.Nullable;

import com.brouken.player.FilesActivity;
import com.brouken.player.PlayerActivity;
import com.brouken.player.R;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Prism Player's home screen widgets, drawn and updated: Now playing (music from any app, with its album
 * cover) and Video (a video playing, or the one watched last, to continue it). Any size: the layout changes
 * as the widget is resized, from a slim strip to a big card. The root of every layout is
 * {@code @android:id/background}: One UI Home looks for that view, blurs the wallpaper behind it if its color
 * is partly see-through, and rounds its corners like those of its own widgets.
 */
public final class PrismWidgets {

    public static final int MUSIC = 0;
    public static final int VIDEO = 1;

    private static final String TAG = "PrismWidgets";
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());
    @Nullable
    private static Context appContext;
    private static final Runnable mediaRefresh = () -> {
        final Context context = appContext;
        if (context != null) {
            refresh(context, MUSIC);
            refresh(context, VIDEO);
        }
    };

    private PrismWidgets() {
    }

    /** 15:46, or 1:05:46. */
    static String time(long ms) {
        final long seconds = Math.max(0L, ms / 1000L);
        final long hours = seconds / 3600L;
        final long minutes = seconds / 60L % 60L;
        return hours > 0 ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds % 60L)
                : String.format(java.util.Locale.ROOT, "%d:%02d", minutes, seconds % 60L);
    }

    static ComponentName provider(Context context, int kind) {
        return new ComponentName(context, kind == MUSIC ? MusicWidget.class : VideoWidget.class);
    }

    /** Whether there's a widget of this kind on the home screen. */
    public static boolean present(Context context, int kind) {
        try {
            final AppWidgetManager manager = AppWidgetManager.getInstance(context);
            if (manager == null) {
                return false;
            }
            final int[] ids = manager.getAppWidgetIds(provider(context, kind));
            return ids != null && ids.length > 0;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** What's playing changed: both widgets again, shortly (a burst of changes is drawn once). */
    public static void refreshMediaSoon(Context context) {
        appContext = context.getApplicationContext();
        main.removeCallbacks(mediaRefresh);
        main.postDelayed(mediaRefresh, 250);
    }

    /** Draws every widget of this kind again. Costs nothing if there's none on the home screen. */
    public static void refresh(Context context, int kind) {
        final Context app = context.getApplicationContext();
        final AppWidgetManager manager = AppWidgetManager.getInstance(app);
        if (manager == null) {
            return;
        }
        final int[] ids;
        try {
            ids = manager.getAppWidgetIds(provider(app, kind));
        } catch (RuntimeException e) {
            return;
        }
        if (ids == null || ids.length == 0) {
            return;
        }
        update(app, kind, ids, null);
    }

    /** Draws these widgets again, off the main thread, then runs {@code done} (a receiver's pending result). */
    static void update(Context context, int kind, int[] ids, @Nullable Runnable done) {
        final Context app = context.getApplicationContext();
        worker.execute(() -> {
            try {
                final AppWidgetManager manager = AppWidgetManager.getInstance(app);
                if (manager == null) {
                    return;
                }
                final Content content = Content.load(app, kind);
                for (int id : ids) {
                    try {
                        manager.updateAppWidget(id, draw(app, kind, content, sizes(manager, id), WidgetLook.load(app, id)));
                    } catch (Exception e) {
                        Log.e(TAG, "Failed to draw widget " + id, e);
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed to draw widgets", e);
            } finally {
                if (done != null) {
                    done.run();
                }
            }
        });
    }

    /** The widget as it's drawn for one size, for the preview in its settings (off the main thread). */
    static RemoteViews preview(Context context, int kind, SizeF size, WidgetLook look) {
        final List<SizeF> sizes = new ArrayList<>();
        sizes.add(size);
        return draw(context, kind, Content.load(context, kind), sizes, look);
    }

    /** The sizes that the widget has on the home screen, in dp: one for each way the device is held. */
    static List<SizeF> sizes(AppWidgetManager manager, int widgetId) {
        final Bundle options = manager.getAppWidgetOptions(widgetId);
        final List<SizeF> sizes = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31) {
            @SuppressWarnings("deprecation") final ArrayList<SizeF> given =
                    options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES);
            if (given != null) {
                for (SizeF size : given) {
                    if (size.getWidth() > 0 && size.getHeight() > 0 && !sizes.contains(size) && sizes.size() < 4) {
                        sizes.add(size);
                    }
                }
            }
            if (!sizes.isEmpty()) {
                return sizes;
            }
        }
        final int minWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH);
        final int minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT);
        if (minWidth <= 0 || minHeight <= 0) {
            sizes.add(new SizeF(320f, 160f));
            return sizes;
        }
        final int maxWidth = Math.max(minWidth, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH));
        final int maxHeight = Math.max(minHeight, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT));
        // (sideways first, then upright)
        sizes.add(new SizeF(maxWidth, minHeight));
        final SizeF upright = new SizeF(minWidth, maxHeight);
        if (!sizes.contains(upright)) {
            sizes.add(upright);
        }
        return sizes;
    }

    // ---- What's shown

    static final class Content {
        final int kind;
        final boolean access;
        @Nullable
        final MediaSessions.Now now;
        @Nullable
        final WatchHistory.Entry entry;
        @Nullable
        final Bitmap still;

        private Content(int kind, boolean access, @Nullable MediaSessions.Now now, @Nullable WatchHistory.Entry entry,
                        @Nullable Bitmap still) {
            this.kind = kind;
            this.access = access;
            this.now = now;
            this.entry = entry;
            this.still = still;
        }

        static Content load(Context context, int kind) {
            final boolean access = MediaSessions.hasAccess(context);
            MediaSessions.Now now = null;
            if (access) {
                now = kind == MUSIC ? MediaSessions.music(context) : MediaSessions.video(context);
            }
            WatchHistory.Entry entry = null;
            Bitmap still = null;
            if (kind == VIDEO && now == null) {
                entry = WatchHistory.latest(context);
                if (entry != null) {
                    still = WatchHistory.still(context, entry);
                }
            }
            return new Content(kind, access, now, entry, still);
        }
    }

    /** How a widget of a given size is laid out. Sizes in dp; the picture is drawn at exactly its size. */
    static final class Plan {
        static final int STRIP = 0;
        static final int SMALL = 1;
        static final int WIDE = 2;
        static final int BIG = 3;
        /** The cover fills the widget, with what's playing and the buttons over it (music, square-ish). */
        static final int COVER = 4;

        final int type;
        final float artWidth;
        final float artHeight;
        /** 3: previous (or back), play and next (or forward); 1: play only; 0: none. */
        final int buttons;
        final boolean source;
        final int titleLines;

        Plan(int type, float artWidth, float artHeight, int buttons, boolean source, int titleLines) {
            this.type = type;
            this.artWidth = artWidth;
            this.artHeight = artHeight;
            this.buttons = buttons;
            this.source = source;
            this.titleLines = titleLines;
        }

        /** {@code wide}: the picture is a video's (16:9), not an album cover (square). */
        static Plan of(boolean wide, float width, float height, float fontScale) {
            final float ratio = wide ? 16f / 9f : 1f;
            final float scale = Math.max(1f, fontScale);
            if (height < 100f) {
                final float artHeight = Math.max(24f, height - 20f);
                final float artWidth = artHeight * ratio;
                final float rest = width - 20f - artWidth - 12f;
                final int buttons = rest >= 90f * scale + 142f ? 3 : rest >= 90f * scale + 50f ? 1 : 0;
                return new Plan(STRIP, artWidth, artHeight, buttons, false, 1);
            }
            // Square-ish, for music: the cover as large as the widget, the text and buttons over it
            if (!wide && width >= 170f && height >= 170f && height <= width * 1.4f && width <= height * 1.4f) {
                return new Plan(COVER, width, height, width >= 220f ? 3 : 1, height >= 260f * scale, 1);
            }
            if (width < 190f) {
                return new Plan(SMALL, width, height, 1, false, 2);
            }
            if (height < 250f || width > height * 1.25f) {
                float artHeight = height - 32f;
                float artWidth = artHeight * ratio;
                final float most = (width - 46f) * (wide ? 0.58f : 0.5f);
                if (artWidth > most) {
                    artWidth = most;
                    artHeight = artWidth / ratio;
                }
                final float text = width - 46f - artWidth;
                if (text < 130f) {
                    return new Plan(SMALL, width, height, 1, false, 2);
                }
                return new Plan(WIDE, artWidth, artHeight, text >= 140f ? 3 : 1, height >= 150f * scale,
                        height >= 170f * scale ? 2 : 1);
            }
            float artWidth = width - 32f;
            float artHeight = artWidth / ratio;
            final float most = height - 32f - 130f * scale;
            if (artHeight > most) {
                artHeight = Math.max(60f, most);
                artWidth = artHeight * ratio;
            }
            return new Plan(BIG, artWidth, artHeight, 3, true, 2);
        }
    }

    // ---- Drawing

    private static RemoteViews draw(Context context, int kind, Content content, List<SizeF> sizes, WidgetLook look) {
        final WidgetLook.Palettes palettes = look.palettes(context);
        final Map<String, Bitmap> pictures = new HashMap<>();
        final LinkedHashMap<SizeF, RemoteViews> drawn = new LinkedHashMap<>();
        for (SizeF size : sizes) {
            drawn.put(size, new Drawer(context, kind, palettes, pictures).build(content, size));
        }
        if (drawn.size() == 1) {
            return drawn.values().iterator().next();
        }
        if (Build.VERSION.SDK_INT >= 31) {
            // The launcher picks the one for the size it has, also when the device is turned
            return new RemoteViews(drawn);
        }
        final List<RemoteViews> views = new ArrayList<>(drawn.values());
        return new RemoteViews(views.get(0), views.get(1));
    }

    private static final class Drawer {
        private final Context context;
        private final int kind;
        private final WidgetLook.Palettes palettes;
        /** The pictures already made, by size: a picture is in the widget once, whatever the sizes. */
        private final Map<String, Bitmap> pictures;
        private final float density;

        Drawer(Context context, int kind, WidgetLook.Palettes palettes, Map<String, Bitmap> pictures) {
            this.context = context;
            this.kind = kind;
            this.palettes = palettes;
            this.pictures = pictures;
            this.density = context.getResources().getDisplayMetrics().density;
        }

        private WidgetLook.Palette palette() {
            final int mode = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            return mode == Configuration.UI_MODE_NIGHT_YES ? palettes.dark : palettes.light;
        }

        RemoteViews build(Content content, SizeF size) {
            final float fontScale = context.getResources().getConfiguration().fontScale;
            if (content.now == null && content.entry == null) {
                return message(content);
            }
            final boolean music = kind == MUSIC;
            final Plan plan = Plan.of(!music, size.getWidth(), size.getHeight(), fontScale);
            // (music centres its text beside or under the cover; a video's stays at the start, like a title)
            final int layout = plan.type == Plan.STRIP ? R.layout.prism_widget_strip
                    : plan.type == Plan.SMALL ? R.layout.prism_widget_small
                    : plan.type == Plan.COVER ? R.layout.prism_widget_cover
                    : plan.type == Plan.WIDE ? (music ? R.layout.prism_widget_wide_centered : R.layout.prism_widget_wide)
                    : music ? R.layout.prism_widget_big_centered : R.layout.prism_widget_big;
            final RemoteViews views = new RemoteViews(context.getPackageName(), layout);
            // (the picture fills the widget: white text and buttons over it, no background color)
            final boolean small = plan.type == Plan.SMALL || plan.type == Plan.COVER;
            final boolean hasTimeline = plan.type == Plan.WIDE || plan.type == Plan.BIG || plan.type == Plan.COVER;
            if (small) {
                if (Build.VERSION.SDK_INT >= 31) {
                    // The picture is all there is to see. Its corners are rounded here: the launcher might
                    // not do it for a widget without a background
                    views.setInt(android.R.id.background, "setBackgroundResource", R.drawable.prism_widget_round);
                }
            } else if (Build.VERSION.SDK_INT >= 31) {
                color(views, android.R.id.background, "setBackgroundColor", p -> p.background);
            }

            final MediaSessions.Now now = content.now;
            final WatchHistory.Entry entry = content.entry;
            final String title = now != null ? now.title : entry.title;
            final long position = now != null ? now.positionMs : entry.positionMs;
            final long duration = Math.max(0L, now != null ? now.durationMs : entry.durationMs);
            final boolean timeline = hasTimeline && duration > 0;
            final String line;
            if (now != null) {
                line = now.subtitle;
            } else if (timeline) {
                // (the times are on the timeline)
                line = entry.detail;
            } else {
                final String at = duration > 0 ? context.getString(R.string.prism_widget_at,
                        time(position), time(duration)) : time(position);
                line = TextUtils.isEmpty(entry.detail) ? at : entry.detail + " · " + at;
            }

            // The picture
            final Bitmap source = now != null ? now.art : content.still;
            views.setImageViewBitmap(R.id.prism_widget_art, picture(source, plan, small));

            // What it is
            if (small) {
                views.setTextViewText(R.id.prism_widget_title, title);
                views.setTextViewText(R.id.prism_widget_line, line);
            } else {
                text(views, R.id.prism_widget_title, title, p -> p.text);
                text(views, R.id.prism_widget_line, line, p -> p.secondary);
                views.setInt(R.id.prism_widget_title, "setMaxLines", plan.titleLines);
            }
            views.setViewVisibility(R.id.prism_widget_line, TextUtils.isEmpty(line) ? View.GONE : View.VISIBLE);

            // The app it's playing in, with its icon (or Continue watching), where there's room
            if (hasTimeline) {
                final String name = now != null ? now.appName : context.getString(R.string.prism_widget_continue);
                final boolean show = plan.source && !TextUtils.isEmpty(name);
                views.setViewVisibility(R.id.prism_widget_source_row, show ? View.VISIBLE : View.GONE);
                if (show) {
                    if (small) {
                        views.setTextViewText(R.id.prism_widget_source, name);
                    } else {
                        text(views, R.id.prism_widget_source, name, p -> p.secondary);
                    }
                    if (now == null) {
                        views.setImageViewResource(R.id.prism_widget_source_icon, R.mipmap.ic_launcher);
                    } else if (now.appIcon != null) {
                        views.setImageViewBitmap(R.id.prism_widget_source_icon, now.appIcon);
                    } else {
                        views.setViewVisibility(R.id.prism_widget_source_icon, View.GONE);
                    }
                }
            }

            // How far: the timeline, with the time gone and the time left counting by themselves while it plays
            if (timeline) {
                views.setViewVisibility(R.id.prism_widget_timeline, View.VISIBLE);
                views.setProgressBar(R.id.prism_widget_progress, 1000,
                        (int) Math.max(0, Math.min(1000, position * 1000 / duration)), false);
                final long clock = SystemClock.elapsedRealtime();
                final boolean running = now != null && now.playing;
                final long left = Math.max(0L, duration - position);
                views.setChronometer(R.id.prism_widget_elapsed, clock - position, null, running);
                views.setChronometer(R.id.prism_widget_remaining, clock + left, "-%s", running);
                views.setChronometerCountDown(R.id.prism_widget_remaining, true);
                if (!small) {
                    color(views, R.id.prism_widget_elapsed, "setTextColor", p -> p.secondary);
                    color(views, R.id.prism_widget_remaining, "setTextColor", p -> p.secondary);
                    tint(views, R.id.prism_widget_progress, "setProgressTintList", p -> p.accent);
                    tint(views, R.id.prism_widget_progress, "setProgressBackgroundTintList", p -> p.button);
                }
            } else if (!hasTimeline && duration > 0 && (entry != null || !music)) {
                views.setViewVisibility(R.id.prism_widget_progress, View.VISIBLE);
                views.setProgressBar(R.id.prism_widget_progress, 1000,
                        (int) Math.max(0, Math.min(1000, position * 1000 / duration)), false);
                if (!small) {
                    tint(views, R.id.prism_widget_progress, "setProgressTintList", p -> p.accent);
                    tint(views, R.id.prism_widget_progress, "setProgressBackgroundTintList", p -> p.button);
                }
            }

            // The buttons
            final boolean live = now != null;
            final boolean playing = live && now.playing;
            final String pkg = live ? now.packageName : null;
            views.setImageViewResource(R.id.prism_widget_play, playing ? R.drawable.prism_widget_pause : R.drawable.prism_widget_play);
            views.setContentDescription(R.id.prism_widget_play, context.getString(playing ? R.string.prism_widget_pause
                    : live ? R.string.prism_widget_play : R.string.prism_widget_resume));
            if (live) {
                views.setOnClickPendingIntent(R.id.prism_widget_play, action(MediaSessions.ACTION_PLAY_PAUSE, pkg));
            } else {
                views.setOnClickPendingIntent(R.id.prism_widget_play, resume(entry));
            }
            if (plan.type == Plan.COVER) {
                final boolean three = live && plan.buttons >= 3;
                views.setViewVisibility(R.id.prism_widget_prev, three ? View.VISIBLE : View.GONE);
                views.setViewVisibility(R.id.prism_widget_next, three ? View.VISIBLE : View.GONE);
                if (three) {
                    views.setOnClickPendingIntent(R.id.prism_widget_prev, action(MediaSessions.ACTION_PREVIOUS, pkg));
                    views.setOnClickPendingIntent(R.id.prism_widget_next, action(MediaSessions.ACTION_NEXT, pkg));
                }
            } else if (!small) {
                final int buttons = live ? plan.buttons : Math.min(1, plan.buttons);
                views.setViewVisibility(R.id.prism_widget_controls, buttons == 0 ? View.GONE : View.VISIBLE);
                views.setViewVisibility(R.id.prism_widget_prev, buttons >= 3 ? View.VISIBLE : View.GONE);
                views.setViewVisibility(R.id.prism_widget_next, buttons >= 3 ? View.VISIBLE : View.GONE);
                if (buttons >= 3) {
                    final boolean video = kind == VIDEO;
                    views.setImageViewResource(R.id.prism_widget_prev, video ? R.drawable.ncp_replay_10 : R.drawable.prism_widget_previous);
                    views.setImageViewResource(R.id.prism_widget_next, video ? R.drawable.ncp_forward_10 : R.drawable.prism_widget_next);
                    views.setContentDescription(R.id.prism_widget_prev, context.getString(video ? R.string.pip_back_10 : R.string.prism_widget_previous));
                    views.setContentDescription(R.id.prism_widget_next, context.getString(video ? R.string.pip_forward_10 : R.string.prism_widget_next));
                    views.setOnClickPendingIntent(R.id.prism_widget_prev, action(video ? MediaSessions.ACTION_BACK : MediaSessions.ACTION_PREVIOUS, pkg));
                    views.setOnClickPendingIntent(R.id.prism_widget_next, action(video ? MediaSessions.ACTION_FORWARD : MediaSessions.ACTION_NEXT, pkg));
                    color(views, R.id.prism_widget_prev, "setColorFilter", p -> p.text);
                    color(views, R.id.prism_widget_next, "setColorFilter", p -> p.text);
                }
                color(views, R.id.prism_widget_play, "setColorFilter", p -> p.text);
                tint(views, R.id.prism_widget_play, "setBackgroundTintList", p -> p.button);
            }

            // A tap anywhere else opens it
            views.setOnClickPendingIntent(R.id.prism_widget_item, live ? open(now) : resume(entry));
            return views;
        }

        /** Nothing to show, or no access to it yet. */
        private RemoteViews message(Content content) {
            final RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.prism_widget_message);
            if (Build.VERSION.SDK_INT >= 31) {
                color(views, android.R.id.background, "setBackgroundColor", p -> p.background);
            }
            final int text;
            if (kind == MUSIC && !content.access) {
                text = R.string.prism_widget_access;
                views.setImageViewResource(R.id.prism_widget_icon, R.drawable.prism_widget_lock);
                views.setOnClickPendingIntent(R.id.prism_widget_item, activity(MediaSessions.accessSettings(context), 20));
            } else if (kind == MUSIC) {
                text = R.string.prism_widget_nothing;
                views.setImageViewResource(R.id.prism_widget_icon, R.drawable.prism_widget_music);
            } else {
                text = R.string.prism_widget_no_video;
                views.setImageViewResource(R.id.prism_widget_icon, R.drawable.prism_widget_movie);
                views.setOnClickPendingIntent(R.id.prism_widget_item,
                        activity(new Intent(context, FilesActivity.class), 21));
            }
            color(views, R.id.prism_widget_icon, "setColorFilter", p -> p.secondary);
            text(views, R.id.prism_widget_title, context.getString(text), p -> p.secondary);
            return views;
        }

        // ---- The picture

        /**
         * The album cover or the video's frame, cut to the layout's shape and size, with rounded corners
         * (none where it fills the widget); a plain one with a note or a film where there's none.
         */
        private Bitmap picture(@Nullable Bitmap source, Plan plan, boolean fill) {
            float width = plan.artWidth * density;
            float height = plan.artHeight * density;
            // (Android refuses a widget whose pictures take too much memory: no side over 1000 pixels)
            final float shrink = Math.min(1f, 1000f / Math.max(width, height));
            final int w = Math.max(1, Math.round(width * shrink));
            final int h = Math.max(1, Math.round(height * shrink));
            final String key = w + "x" + h + (fill ? "f" : "") + (source == null ? "n" : "");
            final Bitmap made = pictures.get(key);
            if (made != null) {
                return made;
            }
            final Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            final Canvas canvas = new Canvas(out);
            final float radius = fill ? 0f : 12f * density * shrink;
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            final RectF bounds = new RectF(0, 0, w, h);
            if (source != null) {
                final BitmapShader shader = new BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                final float scale = Math.max(w / (float) source.getWidth(), h / (float) source.getHeight());
                final Matrix matrix = new Matrix();
                matrix.setScale(scale, scale);
                matrix.postTranslate((w - source.getWidth() * scale) / 2f, (h - source.getHeight() * scale) / 2f);
                shader.setLocalMatrix(matrix);
                paint.setShader(shader);
                canvas.drawRoundRect(bounds, radius, radius, paint);
            } else {
                paint.setColor(0xFF6E737C);
                canvas.drawRoundRect(bounds, radius, radius, paint);
                final Drawable icon = context.getDrawable(kind == MUSIC ? R.drawable.prism_widget_music : R.drawable.prism_widget_movie);
                if (icon != null) {
                    final int side = Math.round(Math.min(w, h) * 0.36f);
                    icon.setBounds((w - side) / 2, (h - side) / 2, (w + side) / 2, (h + side) / 2);
                    icon.setAlpha(0xCC);
                    icon.draw(canvas);
                }
            }
            pictures.put(key, out);
            return out;
        }

        // ---- Colors

        private interface Pick {
            int of(WidgetLook.Palette palette);
        }

        private void text(RemoteViews views, int id, String text, Pick color) {
            views.setTextViewText(id, palette().shadow ? shadowed(text) : text);
            color(views, id, "setTextColor", color);
        }

        /** (A launcher can't be asked to draw a shadow, but it does draw the ones that are part of the text.) */
        private CharSequence shadowed(String text) {
            if (Build.VERSION.SDK_INT < 29 || TextUtils.isEmpty(text)) {
                return text;
            }
            final SpannableString spannable = new SpannableString(text);
            spannable.setSpan(new TextAppearanceSpan(context, R.style.PrismWidget_Shadow), 0, text.length(),
                    Spanned.SPAN_INCLUSIVE_INCLUSIVE);
            return spannable;
        }

        /** From Android 12, the launcher itself picks the color for light or dark mode, also when that changes. */
        private void color(RemoteViews views, int id, String method, Pick color) {
            if (Build.VERSION.SDK_INT >= 31) {
                views.setColorInt(id, method, color.of(palettes.light), color.of(palettes.dark));
            } else {
                views.setInt(id, method, color.of(palette()));
            }
        }

        private void tint(RemoteViews views, int id, String method, Pick color) {
            if (Build.VERSION.SDK_INT >= 31) {
                views.setColorStateList(id, method, ColorStateList.valueOf(color.of(palettes.light)),
                        ColorStateList.valueOf(color.of(palettes.dark)));
            }
        }

        // ---- Taps

        private PendingIntent action(String action, @Nullable String packageName) {
            final Intent intent = new Intent(context, WidgetActionReceiver.class)
                    .setAction(WidgetActionReceiver.ACTION_PREFIX + action)
                    .putExtra(WidgetActionReceiver.EXTRA_PACKAGE, packageName);
            final int index = MediaSessions.ACTION_PREVIOUS.equals(action) ? 1 : MediaSessions.ACTION_PLAY_PAUSE.equals(action) ? 2
                    : MediaSessions.ACTION_NEXT.equals(action) ? 3 : MediaSessions.ACTION_BACK.equals(action) ? 4 : 5;
            final int code = 100 + kind * 10 + index;
            return PendingIntent.getBroadcast(context, code, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        }

        /** The app playing it, where it shows what's playing. */
        private PendingIntent open(MediaSessions.Now now) {
            if (now.open != null) {
                return now.open;
            }
            final Intent launch = context.getPackageManager().getLaunchIntentForPackage(now.packageName);
            return activity(launch != null ? launch : new Intent(context, FilesActivity.class), 30 + kind);
        }

        /** Prism Player's own video: on where it was left; one another app opened: that app, which has the link. */
        private PendingIntent resume(@Nullable WatchHistory.Entry entry) {
            if (entry == null) {
                return activity(new Intent(context, FilesActivity.class), 40);
            }
            if (entry.own) {
                return activity(new Intent(context, PlayerActivity.class), 41);
            }
            Intent launch = entry.openedBy != null
                    ? context.getPackageManager().getLaunchIntentForPackage(entry.openedBy) : null;
            if (launch == null) {
                launch = new Intent(context, FilesActivity.class);
            }
            return activity(launch, 42);
        }

        private PendingIntent activity(Intent intent, int code) {
            return PendingIntent.getActivity(context, code, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        }
    }

}
