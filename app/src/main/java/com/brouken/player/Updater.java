package com.brouken.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;
import androidx.preference.PreferenceManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Updates from the GitHub releases (Just+ Player updates itself the same way): the latest release is
 * asked for (by hand in the settings, or by itself at most every 12 hours from the start page), and a
 * newer one is offered with its notes, downloaded and handed to Android's installer.
 */
public final class Updater {

    private static final String LATEST = "https://api.github.com/repos/avikshith2609/prism-player/releases/latest";
    /** The repository's name before it was renamed (GitHub redirects it; it's asked if the new one isn't found). */
    private static final String LATEST_OLD = "https://api.github.com/repos/avikshith2609/NCP-Nuvio-Companion-Player-/releases/latest";
    private static final String ASSET = "PrismPlayer.apk";
    static final String KEY_AUTO = "updateAuto";
    private static final String KEY_CHECKED = "updateChecked";
    private static final String KEY_DISMISSED = "updateDismissed";
    private static final long EVERY_MS = TimeUnit.HOURS.toMillis(12);
    private static final Pattern VERSION = Pattern.compile("1\\.0\\.(\\d+)");

    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build();

    private static final class Release {
        final int number;
        final String name;
        final String notes;
        final String apk;

        Release(int number, String name, String notes, String apk) {
            this.number = number;
            this.name = name;
            this.notes = notes;
            this.apk = apk;
        }
    }

    private Updater() {
    }

    /** This build's number (1.0.N); -1 for a build that is not from the releases (the legacy one). */
    private static int installed() {
        final String name = BuildConfig.VERSION_NAME;
        if (name.contains("-")) {
            return -1;
        }
        final Matcher matcher = VERSION.matcher(name);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : -1;
    }

    /** From the start page: quietly, at most every 12 hours, and once per version said no to. */
    public static void checkNow(Activity activity) {
        final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(activity);
        if (!prefs.getBoolean(KEY_AUTO, true) || installed() < 0
                || System.currentTimeMillis() - prefs.getLong(KEY_CHECKED, 0) < EVERY_MS) {
            return;
        }
        prefs.edit().putLong(KEY_CHECKED, System.currentTimeMillis()).apply();
        check(activity, false);
    }

    static void check(Activity activity, boolean asked) {
        final Handler main = new Handler(Looper.getMainLooper());
        if (asked) {
            Toast.makeText(activity, R.string.update_checking, Toast.LENGTH_SHORT).show();
        }
        new Thread(() -> {
            final Release release = latest();
            main.post(() -> {
                if (activity.isFinishing()) {
                    return;
                }
                final int current = installed();
                if (release == null) {
                    if (asked) {
                        Toast.makeText(activity, R.string.update_failed, Toast.LENGTH_LONG).show();
                    }
                    return;
                }
                if (current < 0 || release.number <= current) {
                    if (asked) {
                        Toast.makeText(activity, activity.getString(R.string.update_none, BuildConfig.VERSION_NAME),
                                Toast.LENGTH_LONG).show();
                    }
                    return;
                }
                final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(activity);
                if (!asked && prefs.getInt(KEY_DISMISSED, 0) == release.number) {
                    return;
                }
                offer(activity, release);
            });
        }, "Updater").start();
    }

    @Nullable
    private static Release latest() {
        final Release release = latest(LATEST);
        return release != null ? release : latest(LATEST_OLD);
    }

    @Nullable
    private static Release latest(String url) {
        final Request request = new Request.Builder().url(url)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "PrismPlayer/" + BuildConfig.VERSION_NAME)
                .build();
        try (Response response = CLIENT.newCall(request).execute()) {
            final ResponseBody body = response.body();
            if (!response.isSuccessful() || body == null) {
                return null;
            }
            final JSONObject json = new JSONObject(body.string());
            final Matcher matcher = VERSION.matcher(json.optString("tag_name"));
            if (!matcher.find()) {
                return null;
            }
            String apk = null;
            final JSONArray assets = json.optJSONArray("assets");
            for (int i = 0; assets != null && i < assets.length(); i++) {
                final JSONObject asset = assets.optJSONObject(i);
                if (asset != null && ASSET.equals(asset.optString("name"))) {
                    apk = asset.optString("browser_download_url");
                }
            }
            if (apk == null || apk.isEmpty()) {
                return null;
            }
            return new Release(Integer.parseInt(matcher.group(1)), json.optString("name"),
                    shortNotes(json.optString("body")), apk);
        } catch (Exception e) {
            return null;
        }
    }

    /** The release text's first points, without the markdown. */
    private static String shortNotes(String body) {
        final StringBuilder out = new StringBuilder();
        int lines = 0;
        for (String line : body.split("\n")) {
            final String text = line.replaceAll("\\*\\*|__|`|^#+\\s*", "").replaceAll("\\[([^]]*)]\\([^)]*\\)", "$1").trim();
            if (text.isEmpty()) {
                continue;
            }
            out.append(text.startsWith("- ") ? "• " + text.substring(2) : text).append('\n');
            if (++lines >= 8) {
                break;
            }
        }
        return out.toString().trim();
    }

    private static void offer(Activity activity, Release release) {
        new AlertDialog.Builder(activity, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(activity.getString(R.string.update_available, "1.0." + release.number))
                .setMessage(release.notes)
                .setPositiveButton(R.string.update_install, (dialog, which) -> download(activity, release))
                .setNegativeButton(R.string.update_later, (dialog, which) ->
                        PreferenceManager.getDefaultSharedPreferences(activity).edit()
                                .putInt(KEY_DISMISSED, release.number).apply())
                .show();
    }

    private static void download(Activity activity, Release release) {
        final TextView progress = new TextView(activity);
        final int pad = Utils.dpToPx(24);
        progress.setPadding(pad, pad / 2, pad, 0);
        progress.setTextSize(15);
        progress.setText(activity.getString(R.string.update_downloading, 0));
        final AlertDialog dialog = new AlertDialog.Builder(activity, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Prism Player 1.0." + release.number)
                .setView(progress)
                .setCancelable(false)
                .show();
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            final File folder = new File(activity.getCacheDir(), "updates");
            final File file = new File(folder, "PrismPlayer-1.0." + release.number + ".apk");
            boolean done = false;
            try {
                folder.mkdirs();
                final File[] old = folder.listFiles();
                for (int i = 0; old != null && i < old.length; i++) {
                    old[i].delete();
                }
                try (Response response = CLIENT.newCall(new Request.Builder().url(release.apk).build()).execute()) {
                    final ResponseBody body = response.body();
                    if (response.isSuccessful() && body != null) {
                        final long total = body.contentLength();
                        try (InputStream input = body.byteStream(); FileOutputStream output = new FileOutputStream(file)) {
                            final byte[] buffer = new byte[64 * 1024];
                            long read = 0;
                            int last = -1;
                            int n;
                            while ((n = input.read(buffer)) > 0) {
                                output.write(buffer, 0, n);
                                read += n;
                                final int percent = total > 0 ? (int) (read * 100 / total) : 0;
                                if (percent != last) {
                                    last = percent;
                                    main.post(() -> progress.setText(activity.getString(R.string.update_downloading, percent)));
                                }
                            }
                        }
                        done = total <= 0 || file.length() == total;
                    }
                }
            } catch (Exception e) {
                done = false;
            }
            final boolean ok = done;
            main.post(() -> {
                dialog.dismiss();
                if (!ok) {
                    Toast.makeText(activity, R.string.update_failed, Toast.LENGTH_LONG).show();
                    return;
                }
                install(activity, file);
            });
        }, "UpdateDownload").start();
    }

    /** Android's installer asks (and, the first time, asks to allow installs from Prism Player). */
    private static void install(Activity activity, File file) {
        final Uri uri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".updates", file);
        final Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            activity.startActivity(intent);
        } catch (android.content.ActivityNotFoundException e) {
            Toast.makeText(activity, R.string.update_failed, Toast.LENGTH_LONG).show();
        }
    }
}
