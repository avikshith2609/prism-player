package com.brouken.player.widget;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The video watched last in Prism Player, for the video widget's Continue watching: what it is, where it
 * was left, and a still of the frame it was left on.
 */
public final class WatchHistory {

    private static final String STORE = "prism_watch_history";
    private static final ExecutorService disk = Executors.newSingleThreadExecutor();

    private WatchHistory() {
    }

    public static final class Entry {
        /** What it is (the link, or the title's id and episode for a video another app opened). */
        public final String key;
        public final String title;
        /** "S1 E4", the year, or empty. */
        public final String detail;
        public final long positionMs;
        public final long durationMs;
        /** Prism Player's own video (opened again from it), not one another app opened (that app opens it). */
        public final boolean own;
        /** The app that opened it, or null. */
        @Nullable
        public final String openedBy;

        public Entry(String key, String title, String detail, long positionMs, long durationMs, boolean own,
                     @Nullable String openedBy) {
            this.key = key;
            this.title = title;
            this.detail = detail == null ? "" : detail;
            this.positionMs = positionMs;
            this.durationMs = durationMs;
            this.own = own;
            this.openedBy = openedBy;
        }
    }

    private static SharedPreferences store(Context context) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    public static void record(Context context, Entry entry) {
        store(context).edit()
                .putString("key", entry.key)
                .putString("title", entry.title)
                .putString("detail", entry.detail)
                .putLong("position", entry.positionMs)
                .putLong("duration", entry.durationMs)
                .putBoolean("own", entry.own)
                .putString("openedBy", entry.openedBy)
                .apply();
        PrismWidgets.refresh(context, PrismWidgets.VIDEO);
    }

    @Nullable
    public static Entry latest(Context context) {
        final SharedPreferences store = store(context);
        final String key = store.getString("key", null);
        final String title = store.getString("title", null);
        if (key == null || title == null) {
            return null;
        }
        return new Entry(key, title, store.getString("detail", ""), store.getLong("position", 0L),
                store.getLong("duration", 0L), store.getBoolean("own", true), store.getString("openedBy", null));
    }

    private static File stillFile(Context context) {
        return new File(context.getFilesDir(), "widget_still.jpg");
    }

    /** Keeps the frame (smaller, as a JPEG) for the entry with this key; off the main thread. */
    public static void saveStill(Context context, String key, Bitmap frame) {
        final Context app = context.getApplicationContext();
        disk.execute(() -> {
            try {
                final int width = Math.min(800, frame.getWidth());
                final int height = Math.max(1, Math.round(frame.getHeight() * (width / (float) frame.getWidth())));
                final Bitmap small = width == frame.getWidth() ? frame : Bitmap.createScaledBitmap(frame, width, height, true);
                final File file = stillFile(app);
                final File temp = new File(file.getPath() + ".tmp");
                try (FileOutputStream out = new FileOutputStream(temp)) {
                    small.compress(Bitmap.CompressFormat.JPEG, 88, out);
                }
                if (temp.renameTo(file)) {
                    store(app).edit().putString("stillKey", key).apply();
                }
                PrismWidgets.refresh(app, PrismWidgets.VIDEO);
            } catch (Exception | OutOfMemoryError ignored) {
            }
        });
    }

    /** The still of this entry's frame, or null (none, or one of another video). */
    @Nullable
    public static Bitmap still(Context context, Entry entry) {
        if (!entry.key.equals(store(context).getString("stillKey", null))) {
            return null;
        }
        final File file = stillFile(context);
        if (!file.isFile()) {
            return null;
        }
        try {
            return BitmapFactory.decodeFile(file.getPath());
        } catch (OutOfMemoryError e) {
            return null;
        }
    }
}
