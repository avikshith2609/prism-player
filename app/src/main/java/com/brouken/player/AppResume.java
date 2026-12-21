package com.brouken.player;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Map;

/**
 * Where videos opened by another app (Nuvio and the like) were left, kept by what they are (the title's
 * id and the episode) rather than by their link: a stream's link changes from one launch to the next.
 * The last 300 are kept.
 */
final class AppResume {

    private static final String FILE = "app_resume";
    private static final int MAX = 300;

    private AppResume() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** The position (ms) it was left at, or 0. */
    static long get(Context context, String key) {
        final String value = prefs(context).getString(key, null);
        if (value == null) {
            return 0L;
        }
        try {
            return Long.parseLong(value.substring(0, value.indexOf('|')));
        } catch (RuntimeException e) {
            return 0L;
        }
    }

    static void put(Context context, String key, long positionMs) {
        final SharedPreferences prefs = prefs(context);
        final SharedPreferences.Editor editor = prefs.edit().putString(key, positionMs + "|" + System.currentTimeMillis());
        final Map<String, ?> all = prefs.getAll();
        if (all.size() >= MAX) {
            // (the one left longest ago goes)
            String oldest = null;
            long oldestAt = Long.MAX_VALUE;
            for (Map.Entry<String, ?> entry : all.entrySet()) {
                if (entry.getKey().equals(key) || !(entry.getValue() instanceof String)) {
                    continue;
                }
                final String value = (String) entry.getValue();
                long at;
                try {
                    at = Long.parseLong(value.substring(value.indexOf('|') + 1));
                } catch (RuntimeException e) {
                    at = 0L;
                }
                if (at < oldestAt) {
                    oldestAt = at;
                    oldest = entry.getKey();
                }
            }
            if (oldest != null) {
                editor.remove(oldest);
            }
        }
        editor.apply();
    }

    static void remove(Context context, String key) {
        prefs(context).edit().remove(key).apply();
    }
}
