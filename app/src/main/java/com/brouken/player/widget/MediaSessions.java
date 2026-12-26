package com.brouken.player.widget;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;

import androidx.annotation.Nullable;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * What's playing in other apps (and in Prism Player), for the widgets: the media sessions Android lets a
 * notification listener see ({@link MediaListener}). Nothing else of the notifications is read.
 */
public final class MediaSessions {

    public static final String ACTION_PREVIOUS = "previous";
    public static final String ACTION_PLAY_PAUSE = "play_pause";
    public static final String ACTION_NEXT = "next";
    public static final String ACTION_BACK = "back";
    public static final String ACTION_FORWARD = "forward";

    private static final long SEEK_MS = 10_000L;

    private MediaSessions() {
    }

    /** What one app is playing, as the widgets show it. */
    public static final class Now {
        public final String packageName;
        /** The app's name, or null where Android doesn't say it. */
        @Nullable
        public final String appName;
        @Nullable
        public final Bitmap appIcon;
        public final String title;
        public final String subtitle;
        @Nullable
        public final Bitmap art;
        public final boolean playing;
        /** A video (Prism Player's own, or a wide picture): the video widget's, not the music one's. */
        public final boolean video;
        public final long positionMs;
        public final long durationMs;
        @Nullable
        public final PendingIntent open;

        Now(String packageName, @Nullable String appName, @Nullable Bitmap appIcon, String title, String subtitle,
            @Nullable Bitmap art, boolean playing, boolean video, long positionMs, long durationMs,
            @Nullable PendingIntent open) {
            this.packageName = packageName;
            this.appName = appName;
            this.appIcon = appIcon;
            this.title = title;
            this.subtitle = subtitle;
            this.art = art;
            this.playing = playing;
            this.video = video;
            this.positionMs = positionMs;
            this.durationMs = durationMs;
            this.open = open;
        }
    }

    public static ComponentName listener(Context context) {
        return new ComponentName(context, MediaListener.class);
    }

    /** Whether the person has let Prism Player see what's playing (Notification access). */
    public static boolean hasAccess(Context context) {
        if (android.os.Build.VERSION.SDK_INT >= 27) {
            final android.app.NotificationManager notifications = context.getSystemService(android.app.NotificationManager.class);
            try {
                return notifications != null && notifications.isNotificationListenerAccessGranted(listener(context));
            } catch (RuntimeException e) {
                return false;
            }
        }
        final String enabled = Settings.Secure.getString(context.getContentResolver(), "enabled_notification_listeners");
        if (TextUtils.isEmpty(enabled)) {
            return false;
        }
        final ComponentName mine = listener(context);
        for (String name : enabled.split(":")) {
            final ComponentName component = ComponentName.unflattenFromString(name);
            if (mine.equals(component)) {
                return true;
            }
        }
        return false;
    }

    /** Where Android lets the person give that access: this listener's own page where there is one. */
    public static Intent accessSettings(Context context) {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            return new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listener(context).flattenToString())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        return new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /** The sessions playing or paused, most recent first (empty without access). */
    static List<MediaController> controllers(Context context) {
        try {
            final MediaSessionManager manager = context.getSystemService(MediaSessionManager.class);
            if (manager != null) {
                return manager.getActiveSessions(listener(context));
            }
        } catch (SecurityException | IllegalStateException ignored) {
        }
        return new ArrayList<>();
    }

    /** For the music widget: what's playing that isn't a video, or else the last one paused. */
    @Nullable
    public static Now music(Context context) {
        return pick(context, false);
    }

    /** For the video widget: a video playing, or else one paused. */
    @Nullable
    public static Now video(Context context) {
        return pick(context, true);
    }

    @Nullable
    private static Now pick(Context context, boolean video) {
        Now paused = null;
        for (MediaController controller : controllers(context)) {
            final Now now = describe(context, controller);
            if (now == null || now.video != video) {
                continue;
            }
            if (now.playing) {
                return now;
            }
            if (paused == null) {
                paused = now;
            }
        }
        return paused;
    }

    @Nullable
    private static Now describe(Context context, MediaController controller) {
        final MediaMetadata metadata = controller.getMetadata();
        final PlaybackState state = controller.getPlaybackState();
        if (metadata == null) {
            return null;
        }
        String title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE);
        if (TextUtils.isEmpty(title)) {
            title = metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        }
        if (TextUtils.isEmpty(title)) {
            return null;
        }
        String artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST);
        if (TextUtils.isEmpty(artist)) {
            artist = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
        }
        if (TextUtils.isEmpty(artist)) {
            artist = metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        }
        final String album = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM);
        final String subtitle = TextUtils.isEmpty(artist) ? (album != null ? album : "")
                : TextUtils.isEmpty(album) || album.equals(title) ? artist : artist + " · " + album;

        final String packageName = controller.getPackageName();
        final boolean ours = context.getPackageName().equals(packageName);
        Bitmap art = art(context, metadata);
        if (art == null && ours) {
            // (Prism Player's session has no picture: a recent frame of the video)
            art = LiveFrame.get();
        }
        final boolean video = ours || (art != null && art.getWidth() >= art.getHeight() * 1.3f);
        final boolean playing = state != null && (state.getState() == PlaybackState.STATE_PLAYING
                || state.getState() == PlaybackState.STATE_BUFFERING
                || state.getState() == PlaybackState.STATE_FAST_FORWARDING
                || state.getState() == PlaybackState.STATE_REWINDING);

        final PackageManager pm = context.getPackageManager();
        String appName = null;
        Bitmap appIcon = null;
        try {
            final ApplicationInfo info = pm.getApplicationInfo(packageName, 0);
            appName = String.valueOf(pm.getApplicationLabel(info));
            appIcon = drawableBitmap(pm.getApplicationIcon(info), Math.round(32 * context.getResources().getDisplayMetrics().density));
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
        }
        PendingIntent open = controller.getSessionActivity();
        return new Now(packageName, appName, appIcon, title, subtitle, art, playing, video,
                position(state), metadata.getLong(MediaMetadata.METADATA_KEY_DURATION), open);
    }

    /** Where it is now: the last position told, moved on by the time since, at its speed. */
    private static long position(@Nullable PlaybackState state) {
        if (state == null || state.getPosition() < 0) {
            return 0L;
        }
        long position = state.getPosition();
        if (state.getState() == PlaybackState.STATE_PLAYING && state.getLastPositionUpdateTime() > 0) {
            position += (long) ((SystemClock.elapsedRealtime() - state.getLastPositionUpdateTime()) * state.getPlaybackSpeed());
        }
        return Math.max(0L, position);
    }

    /** The album cover (or the picture of what's playing), as the app gives it. */
    @Nullable
    private static Bitmap art(Context context, MediaMetadata metadata) {
        for (String key : new String[]{MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART,
                MediaMetadata.METADATA_KEY_DISPLAY_ICON}) {
            final Bitmap bitmap = metadata.getBitmap(key);
            if (bitmap != null && !bitmap.isRecycled() && bitmap.getWidth() > 1 && bitmap.getHeight() > 1) {
                return bitmap;
            }
        }
        // (a picture the app shares by its address; not one on the internet)
        for (String key : new String[]{MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI,
                MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI}) {
            final String address = metadata.getString(key);
            if (TextUtils.isEmpty(address)) {
                continue;
            }
            final Uri uri = Uri.parse(address);
            final String scheme = uri.getScheme();
            if (!"content".equals(scheme) && !"android.resource".equals(scheme) && !"file".equals(scheme)) {
                continue;
            }
            final Bitmap bitmap = decode(context, uri);
            if (bitmap != null) {
                return bitmap;
            }
        }
        return null;
    }

    @Nullable
    private static Bitmap decode(Context context, Uri uri) {
        try {
            final BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = context.getContentResolver().openInputStream(uri)) {
                if (in == null) {
                    return null;
                }
                BitmapFactory.decodeStream(in, null, bounds);
            }
            final BitmapFactory.Options options = new BitmapFactory.Options();
            int sample = 1;
            while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 768) {
                sample *= 2;
            }
            options.inSampleSize = sample;
            try (InputStream in = context.getContentResolver().openInputStream(uri)) {
                return in == null ? null : BitmapFactory.decodeStream(in, null, options);
            }
        } catch (Exception | OutOfMemoryError e) {
            return null;
        }
    }

    @Nullable
    static Bitmap drawableBitmap(@Nullable Drawable drawable, int size) {
        if (drawable == null || size <= 0) {
            return null;
        }
        final Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(bitmap);
        drawable.setBounds(0, 0, size, size);
        drawable.draw(canvas);
        return bitmap;
    }

    // ---- The buttons

    /** Does what a widget's button asks, to the app playing (or the one named). */
    public static void control(Context context, @Nullable String packageName, String action) {
        MediaController target = null;
        for (MediaController controller : controllers(context)) {
            if (packageName == null || packageName.equals(controller.getPackageName())) {
                target = controller;
                break;
            }
        }
        if (target == null) {
            return;
        }
        final MediaController.TransportControls controls = target.getTransportControls();
        final PlaybackState state = target.getPlaybackState();
        final boolean playing = state != null && (state.getState() == PlaybackState.STATE_PLAYING
                || state.getState() == PlaybackState.STATE_BUFFERING);
        switch (action) {
            case ACTION_PREVIOUS:
                controls.skipToPrevious();
                break;
            case ACTION_NEXT:
                controls.skipToNext();
                break;
            case ACTION_PLAY_PAUSE:
                if (playing) {
                    controls.pause();
                } else {
                    controls.play();
                }
                break;
            case ACTION_BACK:
                controls.seekTo(Math.max(0L, position(state) - SEEK_MS));
                break;
            case ACTION_FORWARD: {
                final MediaMetadata metadata = target.getMetadata();
                final long duration = metadata != null ? metadata.getLong(MediaMetadata.METADATA_KEY_DURATION) : 0L;
                final long to = position(state) + SEEK_MS;
                controls.seekTo(duration > 0 ? Math.min(duration, to) : to);
                break;
            }
            default:
                break;
        }
    }

    // ---- Following the sessions while the listener is connected

    private static final Handler handler = new Handler(Looper.getMainLooper());
    @Nullable
    private static MediaSessionManager.OnActiveSessionsChangedListener sessionsListener;
    private static final Map<MediaSession.Token, Watched> watched = new HashMap<>();

    /** A session followed, and what the widgets last showed of it (redrawn only when that changes). */
    private static final class Watched extends MediaController.Callback {
        final Context context;
        final MediaController controller;
        String shown = "";

        Watched(Context context, MediaController controller) {
            this.context = context;
            this.controller = controller;
            shown = signature(controller);
        }

        private void check() {
            final String now = signature(controller);
            if (!now.equals(shown)) {
                shown = now;
                PrismWidgets.refreshMediaSoon(context);
                checkTicking(context);
            }
        }

        @Override
        public void onPlaybackStateChanged(@Nullable PlaybackState state) {
            check();
        }

        @Override
        public void onMetadataChanged(@Nullable MediaMetadata metadata) {
            check();
        }

        @Override
        public void onSessionDestroyed() {
            PrismWidgets.refreshMediaSoon(context);
        }
    }

    /** What the widgets show of a session: title, artist, picture and whether it plays (not the position). */
    private static String signature(MediaController controller) {
        final MediaMetadata metadata = controller.getMetadata();
        final PlaybackState state = controller.getPlaybackState();
        final int playing = state == null ? -1 : state.getState() == PlaybackState.STATE_PLAYING
                || state.getState() == PlaybackState.STATE_BUFFERING ? 1 : 0;
        if (metadata == null) {
            return "none" + playing;
        }
        final Bitmap art = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) != null
                ? metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) : metadata.getBitmap(MediaMetadata.METADATA_KEY_ART);
        return Objects.toString(metadata.getString(MediaMetadata.METADATA_KEY_TITLE)) + "\u0001"
                + Objects.toString(metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)) + "\u0001"
                + Objects.toString(metadata.getString(MediaMetadata.METADATA_KEY_ALBUM)) + "\u0001"
                + (art == null ? 0 : art.getWidth() * 31 + art.getHeight() + art.getGenerationId()) + "\u0001" + playing;
    }

    // While something plays, the widgets' timeline moves on every 20 s (the times next to it count by
    // themselves); not with the screen off
    @Nullable
    private static Context tickContext;
    private static final Runnable tick = new Runnable() {
        @Override
        public void run() {
            final Context context = tickContext;
            if (context == null || !anyPlaying()) {
                return;
            }
            final android.os.PowerManager power = context.getSystemService(android.os.PowerManager.class);
            if (power == null || power.isInteractive()) {
                PrismWidgets.refreshMediaSoon(context);
            }
            handler.postDelayed(this, 20_000L);
        }
    };

    private static boolean anyPlaying() {
        for (Watched one : watched.values()) {
            final PlaybackState state = one.controller.getPlaybackState();
            if (state != null && state.getState() == PlaybackState.STATE_PLAYING) {
                return true;
            }
        }
        return false;
    }

    private static void checkTicking(Context context) {
        tickContext = context.getApplicationContext();
        handler.removeCallbacks(tick);
        if (anyPlaying()) {
            handler.postDelayed(tick, 20_000L);
        }
    }

    static void start(Context context) {
        final Context app = context.getApplicationContext();
        final MediaSessionManager manager = app.getSystemService(MediaSessionManager.class);
        if (manager == null || sessionsListener != null) {
            return;
        }
        sessionsListener = controllers -> {
            follow(app, controllers);
            PrismWidgets.refreshMediaSoon(app);
        };
        try {
            manager.addOnActiveSessionsChangedListener(sessionsListener, listener(app), handler);
            follow(app, manager.getActiveSessions(listener(app)));
        } catch (SecurityException e) {
            sessionsListener = null;
        }
    }

    static void stop(Context context) {
        final MediaSessionManager manager = context.getApplicationContext().getSystemService(MediaSessionManager.class);
        if (manager != null && sessionsListener != null) {
            try {
                manager.removeOnActiveSessionsChangedListener(sessionsListener);
            } catch (RuntimeException ignored) {
            }
        }
        sessionsListener = null;
        follow(context, null);
    }

    private static void follow(Context context, @Nullable List<MediaController> controllers) {
        final Map<MediaSession.Token, Watched> keep = new HashMap<>();
        if (controllers != null) {
            for (MediaController controller : controllers) {
                Watched existing = watched.remove(controller.getSessionToken());
                if (existing == null) {
                    existing = new Watched(context, controller);
                    controller.registerCallback(existing, handler);
                }
                keep.put(controller.getSessionToken(), existing);
            }
        }
        for (Watched gone : watched.values()) {
            try {
                gone.controller.unregisterCallback(gone);
            } catch (RuntimeException ignored) {
            }
        }
        watched.clear();
        watched.putAll(keep);
        checkTicking(context);
    }
}
