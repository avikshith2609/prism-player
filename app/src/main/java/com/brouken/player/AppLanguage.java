package com.brouken.player;

import android.app.LocaleManager;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;
import android.os.LocaleList;

import androidx.preference.PreferenceManager;

import java.util.Locale;

/**
 * The app's language picked in the app (Just+ Player has the same), on every Android version: the
 * screens are built in it (attachBaseContext), and Android 13+ is told too, so its own per-app
 * language setting shows the same choice.
 */
public final class AppLanguage {

    static final String KEY = "appLanguage";
    /** The translations the app has (res/xml/locales_config.xml), as language tags. */
    static final String[] TAGS = {"en", "ar", "cs", "de", "el", "es", "fr", "hu", "in", "it", "ja", "ms", "nb-NO",
            "pl", "pt", "pt-BR", "ru", "sr", "ta", "th", "tr", "uk", "vi", "zh-CN"};

    private AppLanguage() {
    }

    static String tag(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context).getString(KEY, "");
    }

    /** The context in the picked language (the device's when none is picked). */
    public static Context wrap(Context base) {
        final String tag = tag(base);
        if (tag.isEmpty()) {
            return base;
        }
        final Locale locale = Locale.forLanguageTag(tag);
        Locale.setDefault(locale);
        final Configuration configuration = new Configuration(base.getResources().getConfiguration());
        configuration.setLocale(locale);
        configuration.setLayoutDirection(locale);
        return base.createConfigurationContext(configuration);
    }

    /** Saves the choice ("" for the device's language) and tells Android 13+. */
    static void set(Context context, String tag) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putString(KEY, tag).apply();
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                final LocaleManager manager = context.getSystemService(LocaleManager.class);
                if (manager != null) {
                    manager.setApplicationLocales(tag.isEmpty() ? LocaleList.getEmptyLocaleList()
                            : LocaleList.forLanguageTags(tag));
                }
            } catch (RuntimeException ignored) {
            }
        }
    }

    /** A language's own name for itself: "Español", "Deutsch". */
    static String name(String tag) {
        final Locale locale = Locale.forLanguageTag(tag);
        final String name = locale.getDisplayName(locale);
        return name.isEmpty() ? tag : Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }
}
