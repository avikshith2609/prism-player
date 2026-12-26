package com.brouken.player.widget;

import android.app.WallpaperColors;
import android.app.WallpaperManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Build;

/**
 * What a widget's settings hold, as in the settings of Samsung's own widgets (and Garasu's): its color,
 * whether it has a background, and how see-through that is.
 */
public final class WidgetLook {

    public static final int MATCH_DARK_MODE = 0;
    public static final int WHITE = 1;
    public static final int BLACK = 2;

    /**
     * One UI Home blurs the wallpaper behind a widget whose background is partly see-through (1 to 254), and
     * tints the blur with it. Its own widgets have three steps too.
     */
    private static final int[] ALPHAS = {38, 153, 255};
    public static final int SOLID = 2;
    public static final int DEFAULT_LEVEL = 1;

    private static final String STORE = "prism_widgets";

    public final int background;
    /** Off leaves only the picture and the text, right on the wallpaper. */
    public final boolean visible;
    /** 0 is the most see-through, {@link #SOLID} isn't see-through at all. */
    public final int level;

    public WidgetLook(int background, boolean visible, int level) {
        this.background = background;
        this.visible = visible;
        this.level = Math.max(0, Math.min(SOLID, level));
    }

    public static WidgetLook standard() {
        return new WidgetLook(MATCH_DARK_MODE, true, DEFAULT_LEVEL);
    }

    public int alpha() {
        return visible ? ALPHAS[level] : 0;
    }

    public WidgetLook withBackground(int value) {
        return new WidgetLook(value, visible, level);
    }

    public WidgetLook withVisible(boolean value) {
        return new WidgetLook(background, value, level);
    }

    public WidgetLook withLevel(int value) {
        return new WidgetLook(background, visible, value);
    }

    /** The colors in light mode and in dark mode. */
    public Palettes palettes(Context context) {
        final WallpaperColors colors = wallpaperColors(context);
        if (!visible) {
            final Palette palette = Palette.onWallpaper(context, wantsDarkText(colors), colors);
            return new Palettes(palette, palette);
        }
        final Float wallpaper = colors != null && Build.VERSION.SDK_INT >= 27
                ? brightness(colors.getPrimaryColor().toArgb()) : null;
        switch (background) {
            case WHITE: {
                final Palette palette = Palette.of(context, false, alpha(), wallpaper, colors);
                return new Palettes(palette, palette);
            }
            case BLACK: {
                final Palette palette = Palette.of(context, true, alpha(), wallpaper, colors);
                return new Palettes(palette, palette);
            }
            default:
                return new Palettes(Palette.of(context, false, alpha(), wallpaper, colors), Palette.of(context, true, alpha(), wallpaper, colors));
        }
    }

    private static SharedPreferences store(Context context) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    public static WidgetLook load(Context context, int widgetId) {
        final SharedPreferences store = store(context);
        return new WidgetLook(store.getInt("background_" + widgetId, MATCH_DARK_MODE),
                store.getBoolean("visible_" + widgetId, true),
                store.getInt("opacity_" + widgetId, DEFAULT_LEVEL));
    }

    public static void save(Context context, int widgetId, WidgetLook look) {
        store(context).edit()
                .putInt("background_" + widgetId, look.background)
                .putBoolean("visible_" + widgetId, look.visible)
                .putInt("opacity_" + widgetId, look.level)
                .apply();
    }

    public static void forget(Context context, int[] widgetIds) {
        final SharedPreferences.Editor editor = store(context).edit();
        for (int id : widgetIds) {
            editor.remove("background_" + id).remove("visible_" + id).remove("opacity_" + id);
        }
        editor.apply();
    }

    /** What Android knows about the wallpaper, or null if it doesn't say. */
    private static WallpaperColors wallpaperColors(Context context) {
        if (Build.VERSION.SDK_INT < 27) {
            return null;
        }
        try {
            return WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Whether the names of the apps on the home screen are dark, for a bright wallpaper. */
    private static boolean wantsDarkText(WallpaperColors colors) {
        if (colors == null || Build.VERSION.SDK_INT < 27) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= 31) {
            return (colors.getColorHints() & WallpaperColors.HINT_SUPPORTS_DARK_TEXT) != 0;
        }
        return brightness(colors.getPrimaryColor().toArgb()) > 0.7f;
    }

    static float brightness(int color) {
        return (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f;
    }

    /** The colors while the device is in light mode, and in dark mode. */
    public static final class Palettes {
        public final Palette light;
        public final Palette dark;

        Palettes(Palette light, Palette dark) {
            this.light = light;
            this.dark = dark;
        }
    }

    public static final class Palette {
        public final int background;
        public final int text;
        public final int secondary;
        /** Behind the play button, and the part of the progress bar that's still to go. */
        public final int button;
        public final int accent;
        /** Text right on the wallpaper gets a soft shadow, to stand out from whatever is behind it. */
        public final boolean shadow;

        Palette(int background, int text, int secondary, int button, int accent, boolean shadow) {
            this.background = background;
            this.text = text;
            this.secondary = secondary;
            this.button = button;
            this.accent = accent;
            this.shadow = shadow;
        }

        /** Without a background. */
        static Palette onWallpaper(Context context, boolean darkText, WallpaperColors colors) {
            final int text = darkText ? Color.rgb(1, 1, 2) : Color.WHITE;
            return new Palette(Color.TRANSPARENT, text, withAlpha(text, darkText ? 0xC0 : 0xE0),
                    withAlpha(text, darkText ? 0x26 : 0x4D), accent(context, !darkText, colors), !darkText);
        }

        static Palette of(Context context, boolean dark, int alpha, Float wallpaper, WallpaperColors colors) {
            final int tint = dark ? Color.BLACK : Color.WHITE;
            final int background = alpha < 255 ? withAlpha(tint, alpha) : dark ? Color.BLACK : Color.rgb(0xFC, 0xFC, 0xFF);
            // The text goes by what's behind it: with a very see-through background that's mostly the wallpaper
            final float part = alpha / 255f;
            final float behind = brightness(tint);
            final boolean lightText = behind * part + (wallpaper != null ? wallpaper : behind) * (1 - part) < 0.5f;
            final int text = lightText ? Color.WHITE : Color.rgb(1, 1, 2);
            return new Palette(background, text, withAlpha(text, lightText ? 0xB8 : 0x9E),
                    withAlpha(text, lightText ? 0x33 : 0x1A), accent(context, lightText, colors), false);
        }

        /**
         * The timeline's color, from the wallpaper: its main color, muted to a soft tone (sand, slate...)
         * that sits with it, light over a dark widget and deeper over a light one. Without the wallpaper's
         * colors, the device's own palette, or Samsung's blue.
         */
        private static int accent(Context context, boolean onDark, WallpaperColors colors) {
            if (colors != null && Build.VERSION.SDK_INT >= 27) {
                final float[] hsv = new float[3];
                Color.colorToHSV(colors.getPrimaryColor().toArgb(), hsv);
                hsv[1] = Math.max(0.12f, Math.min(0.26f, hsv[1]));
                hsv[2] = onDark ? 0.80f : 0.46f;
                return Color.HSVToColor(hsv);
            }
            if (Build.VERSION.SDK_INT >= 31) {
                return context.getColor(onDark ? android.R.color.system_accent1_200 : android.R.color.system_accent1_600);
            }
            return onDark ? Color.rgb(0x4D, 0xA2, 0xFF) : Color.rgb(0x03, 0x81, 0xFE);
        }

        private static int withAlpha(int color, int alpha) {
            return (color & 0x00FFFFFF) | (alpha << 24);
        }
    }
}
