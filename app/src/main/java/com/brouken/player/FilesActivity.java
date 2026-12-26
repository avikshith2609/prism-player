package com.brouken.player;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentUris;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.documentfile.provider.DocumentFile;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The start page (Just+ Player's Files, Network and Favorites, in Prism Player's glass): continue the
 * last video, the videos on the device, a file or a link, the network places (SMB, WebDAV, DLNA,
 * TorrServer; found on the network or typed in) and the favorites. A folder's videos play as a
 * playlist, each resuming where it was left. Opened from the launcher, phone or TV (Just+ issue 212);
 * an app that opens a video goes straight to the player as before.
 */
public class FilesActivity extends Activity {

    private static final int REQUEST_FILE = 1;
    private static final int REQUEST_VIDEOS_PERMISSION = 2;
    private static final String BUCKET_SCHEME = "prism-bucket";

    private static final String[] VIDEO_EXTENSIONS = {"mkv", "mp4", "m4v", "mov", "avi", "webm", "ts", "m2ts",
            "mts", "wmv", "flv", "mpg", "mpeg", "3gp", "ogv", "vob", "divx", "rmvb", "asf", "m2v", "f4v"};

    private Prefs prefs;
    private boolean tv;
    private ScrollView scroll;
    private LinearLayout content;
    private final ArrayDeque<Screen> stack = new ArrayDeque<>();
    private final ExecutorService io = Executors.newCachedThreadPool();
    private final Handler main = new Handler(Looper.getMainLooper());
    private int generation;
    @Nullable
    private List<Object> discoveries;
    private final List<Entry> found = new ArrayList<>();

    /** A row: a folder, a video, a place, an action. */
    private static final class Entry {
        final String title;
        @Nullable
        final String detail;
        final int icon;
        @Nullable
        final Uri uri;
        final boolean folder;
        @Nullable
        Runnable open;
        @Nullable
        Runnable menu;

        Entry(String title, @Nullable String detail, int icon, @Nullable Uri uri, boolean folder) {
            this.title = title;
            this.detail = detail;
            this.icon = icon;
            this.uri = uri;
            this.folder = folder;
        }
    }

    private interface Loader {
        List<Entry> load() throws Exception;
    }

    /** A listing: its title, how to fill it, and (for a network place) the place, to sign in to. */
    private static final class Screen {
        final String title;
        final Loader loader;
        @Nullable
        final NetworkPlaces.Place place;

        Screen(String title, Loader loader, @Nullable NetworkPlaces.Place place) {
            this.title = title;
            this.loader = loader;
            this.place = place;
        }
    }

    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(AppLanguage.wrap(base));
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        tv = Utils.isTvBox(this);
        final FrameLayout root = new FrameLayout(this);
        // Pure black, as the player around the video: the glass shows by its light
        root.setBackgroundColor(Color.BLACK);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        // Content clear of the status and navigation bars, and of a TV's overscan
        final int side = tv ? dp(48) : dp(20);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            final int top = insets.getSystemWindowInsetTop();
            final int bottom = insets.getSystemWindowInsetBottom();
            scroll.setPadding(side + insets.getSystemWindowInsetLeft(), top + dp(tv ? 27 : 16),
                    side + insets.getSystemWindowInsetRight(), bottom + dp(24));
            return insets;
        });
        setContentView(root);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override
    protected void onResume() {
        super.onResume();
        prefs = new Prefs(this);
        if (stack.isEmpty()) {
            showHome();
        }
        // A newer release, at most every 12 hours
        Updater.checkNow(this);
    }

    @Override
    protected void onDestroy() {
        stopDiscovery();
        io.shutdownNow();
        super.onDestroy();
    }

    /** Android 13 and later: Back goes up a folder while in one (the system closes the page otherwise). */
    @Nullable
    private Object backCallback;

    private void updateBack() {
        if (Build.VERSION.SDK_INT < 33) {
            return;
        }
        if (!stack.isEmpty() && backCallback == null) {
            final android.window.OnBackInvokedCallback callback = this::onBackPressed;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            backCallback = callback;
        } else if (stack.isEmpty() && backCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((android.window.OnBackInvokedCallback) backCallback);
            backCallback = null;
        }
    }

    @Override
    public void onBackPressed() {
        if (!stack.isEmpty()) {
            stack.pop();
            if (stack.isEmpty()) {
                showHome();
            } else {
                showScreen(stack.peek());
            }
            return;
        }
        super.onBackPressed();
    }

    // ---- The start page

    private void showHome() {
        updateBack();
        generation++;
        content.removeAllViews();
        // Header: the icon and the name, settings on the right
        final LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        final ImageView icon = new ImageView(this);
        // The icon's glass tile alone (the launcher icon is a full square for the launcher's shape)
        icon.setImageResource(R.drawable.ncp_home_logo);
        header.addView(icon, new LinearLayout.LayoutParams(dp(44), dp(44)));
        final TextView name = text(getString(R.string.app_name), 26, Color.WHITE, true);
        name.setPadding(dp(12), 0, 0, 0);
        header.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        final ImageView settings = new ImageView(this);
        settings.setImageResource(R.drawable.exo_ic_settings);
        settings.setColorFilter(Color.WHITE);
        settings.setPadding(dp(10), dp(10), dp(10), dp(10));
        settings.setBackground(LiquidGlassDrawable.onBlack(this, GlassDrawable.SHAPE_OVAL, 0));
        settings.setContentDescription(getString(R.string.pref_title));
        settings.setFocusable(true);
        GlassDrawable.makePressable(settings);
        settings.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        header.addView(settings, new LinearLayout.LayoutParams(dp(44), dp(44)));
        content.addView(header);
        space(20);

        // Continue watching
        if (prefs.mediaUri != null) {
            String title = Utils.getFileName(this, prefs.mediaUri);
            if (title == null) {
                title = prefs.mediaUri.getLastPathSegment();
            }
            final com.brouken.player.info.MediaTitle parsed = com.brouken.player.info.MediaTitle.parse(title);
            final long position = prefs.getPosition();
            final String detail = position > 0 ? getString(R.string.home_resume_at, Utils.formatMilis(position))
                    : getString(R.string.home_play_again);
            final View card = row(new Entry(parsed.title.isEmpty() ? title : parsed.display(), detail,
                    R.drawable.ic_play_arrow_24dp, null, false), true);
            card.setOnClickListener(v -> startActivity(new Intent(this, PlayerActivity.class)));
            section(getString(R.string.home_continue));
            content.addView(card);
            space(18);
        }

        // Open
        section(getString(R.string.home_open));
        final List<Entry> open = new ArrayList<>();
        final Entry videos = new Entry(getString(R.string.home_device_videos), null, R.drawable.ncp_home_video, null, true);
        videos.open = this::openDeviceVideos;
        open.add(videos);
        final Entry file = new Entry(getString(R.string.home_open_file), null, R.drawable.ncp_home_file, null, false);
        file.open = this::pickFile;
        open.add(file);
        final Entry link = new Entry(getString(R.string.home_open_link), null, R.drawable.ncp_home_link, null, false);
        link.open = this::askLink;
        open.add(link);
        final Entry room = new Entry(getString(R.string.home_join_room), getString(R.string.home_join_room_detail),
                R.drawable.ncp_home_link, null, false);
        room.open = this::askRoom;
        open.add(room);
        final List<Favorites.Favorite> favorites = Favorites.all(this);
        if (!favorites.isEmpty()) {
            final Entry stars = new Entry(getString(R.string.home_favorites),
                    getResources().getQuantityString(R.plurals.home_items, favorites.size(), favorites.size()),
                    R.drawable.ncp_home_star, null, true);
            stars.open = this::openFavorites;
            open.add(stars);
        }
        addRows(open);
        space(18);

        // Network
        section(getString(R.string.home_network));
        final List<Entry> network = new ArrayList<>();
        for (NetworkPlaces.Place place : NetworkPlaces.all(this)) {
            network.add(placeEntry(place));
        }
        network.addAll(found);
        final Entry search = new Entry(getString(R.string.home_find_servers), getString(R.string.home_find_servers_detail),
                R.drawable.ncp_home_search, null, false);
        search.open = this::discover;
        network.add(search);
        final Entry add = new Entry(getString(R.string.home_add_server), getString(R.string.home_add_server_detail),
                R.drawable.ncp_home_add, null, false);
        add.open = () -> askServer(null);
        network.add(add);
        addRows(network);
        if (tv && content.getChildCount() > 0) {
            content.post(() -> {
                final View first = content.findFocus() == null ? firstFocusable(content) : null;
                if (first != null) {
                    first.requestFocus();
                }
            });
        }
    }

    private Entry placeEntry(NetworkPlaces.Place place) {
        final String address = NetworkFiles.address(place.uri());
        final Entry entry = new Entry(place.name, protocolName(place.scheme) + (address != null ? "  ·  " + address : ""),
                R.drawable.ncp_home_network, place.uri(), true);
        entry.open = () -> openPlace(place);
        entry.menu = () -> {
            final ControlsPopup popup = new ControlsPopup(this);
            popup.addHeader(place.name);
            popup.addAction(getString(R.string.home_sign_in), () -> askPassword(place));
            popup.addAction(getString(R.string.home_remove_server), () -> {
                NetworkPlaces.remove(this, place);
                Favorites.removeUnder(this, place);
                showHome();
            });
            showMenu(popup);
        };
        return entry;
    }

    private String protocolName(String scheme) {
        if (DlnaFiles.SCHEME.equals(scheme)) {
            return "DLNA / UPnP";
        }
        if (TorrFiles.SCHEME.equals(scheme) || TorrFiles.SCHEME_SECURE.equals(scheme)) {
            return "TorrServer";
        }
        if (DavFiles.SCHEME.equals(scheme) || DavFiles.SCHEME_SECURE.equals(scheme)) {
            return "WebDAV";
        }
        return "SMB";
    }

    // ---- Listings

    private void push(Screen screen) {
        stack.push(screen);
        showScreen(screen);
    }

    private void showScreen(Screen screen) {
        updateBack();
        final int mine = ++generation;
        content.removeAllViews();
        final LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        final ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ncp_back);
        back.setColorFilter(Color.WHITE);
        back.setPadding(dp(10), dp(10), dp(10), dp(10));
        back.setBackground(LiquidGlassDrawable.onBlack(this, GlassDrawable.SHAPE_OVAL, 0));
        back.setFocusable(true);
        back.setContentDescription(getString(R.string.home_back));
        GlassDrawable.makePressable(back);
        back.setOnClickListener(v -> onBackPressed());
        header.addView(back, new LinearLayout.LayoutParams(dp(44), dp(44)));
        final TextView title = text(screen.title, 22, Color.WHITE, true);
        title.setPadding(dp(14), 0, 0, 0);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        content.addView(header);
        space(18);
        final TextView status = text(getString(R.string.home_loading), 15, 0x99FFFFFF, false);
        content.addView(status);
        scroll.scrollTo(0, 0);
        io.execute(() -> {
            List<Entry> entries;
            Throwable failure = null;
            try {
                entries = screen.loader.load();
                failure = NetworkFiles.failure();
            } catch (Throwable t) {
                entries = Collections.emptyList();
                failure = t;
            }
            final List<Entry> result = entries;
            final Throwable error = failure;
            main.post(() -> {
                if (mine != generation || isFinishing()) {
                    return;
                }
                content.removeView(status);
                if (result.isEmpty()) {
                    if (error != null && screen.place != null && NetworkFiles.needsPassword(error)) {
                        content.addView(text(getString(R.string.home_needs_password), 15, 0xCCFFFFFF, false));
                        space(12);
                        final Entry signIn = new Entry(getString(R.string.home_sign_in), null, R.drawable.ncp_home_network, null, false);
                        signIn.open = () -> askPassword(screen.place);
                        addRows(Collections.singletonList(signIn));
                    } else if (error != null) {
                        content.addView(text(getString(R.string.home_failed, describe(error)), 15, 0xCCFFFFFF, false));
                    } else {
                        content.addView(text(getString(R.string.home_empty), 15, 0x99FFFFFF, false));
                    }
                    return;
                }
                addRows(result);
                if (tv) {
                    final View first = firstFocusable(content);
                    if (first != null && content.getChildCount() > 2) {
                        // The first row, not the back button
                        final View row = content.getChildAt(2);
                        (row.isFocusable() ? row : first).requestFocus();
                    }
                }
            });
        });
    }

    private static String describe(Throwable error) {
        final String message = error.getMessage();
        return message != null && !message.isEmpty() ? message : error.getClass().getSimpleName();
    }

    /** A folder's rows: folders first, then videos (a video plays with the others as its playlist). */
    private List<Entry> rowsOf(DocumentFile[] files) {
        final List<DocumentFile> folders = new ArrayList<>();
        final List<DocumentFile> videos = new ArrayList<>();
        for (DocumentFile file : files) {
            if (file == null || file.getName() == null || file.getName().startsWith(".")) {
                continue;
            }
            if (file.isDirectory()) {
                folders.add(file);
            } else if (isVideo(file.getName())) {
                videos.add(file);
            }
        }
        final java.util.Comparator<DocumentFile> byName = (a, b) -> naturalCompare(a.getName(), b.getName());
        Collections.sort(folders, byName);
        Collections.sort(videos, byName);
        final List<Entry> out = new ArrayList<>();
        for (DocumentFile folder : folders) {
            final Entry entry = new Entry(folder.getName(), null, R.drawable.ncp_home_folder, folder.getUri(), true);
            entry.open = () -> push(new Screen(folder.getName(), () -> rowsOf(NetworkFiles.folder(this,
                    folder.getUri(), folder.getName()).listFiles()), NetworkPlaces.forUri(this, folder.getUri())));
            entry.menu = () -> favoriteMenu(folder.getName(), folder.getUri(), true);
            out.add(entry);
        }
        final List<Uri> uris = new ArrayList<>();
        final List<String> names = new ArrayList<>();
        for (DocumentFile video : videos) {
            uris.add(video.getUri());
            names.add(video.getName());
        }
        for (int i = 0; i < videos.size(); i++) {
            final DocumentFile video = videos.get(i);
            final int index = i;
            final long size = video.length();
            final Entry entry = new Entry(video.getName(), size > 0 ? android.text.format.Formatter.formatShortFileSize(this, size) : null,
                    R.drawable.ncp_home_video, video.getUri(), false);
            entry.open = () -> play(uris, names, index);
            entry.menu = () -> favoriteMenu(video.getName(), video.getUri(), false);
            out.add(entry);
        }
        return out;
    }

    private void openPlace(NetworkPlaces.Place place) {
        final Uri uri = place.uri();
        push(new Screen(place.name, () -> rowsOf(NetworkFiles.folder(this, uri, place.name).listFiles()), place));
    }

    // ---- Videos on this device (MediaStore, by folder)

    private void openDeviceVideos() {
        final String permission = Build.VERSION.SDK_INT >= 33 ? "android.permission.READ_MEDIA_VIDEO"
                : Manifest.permission.READ_EXTERNAL_STORAGE;
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{permission}, REQUEST_VIDEOS_PERMISSION);
            return;
        }
        push(new Screen(getString(R.string.home_device_videos), this::buckets, null));
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_VIDEOS_PERMISSION) {
            // Even refused (or partly allowed): the videos the app may see are listed
            push(new Screen(getString(R.string.home_device_videos), this::buckets, null));
        }
    }

    private List<Entry> buckets() {
        final java.util.LinkedHashMap<String, int[]> counts = new java.util.LinkedHashMap<>();
        final java.util.Map<String, String> names = new java.util.HashMap<>();
        try (Cursor cursor = getContentResolver().query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.Video.Media.BUCKET_ID, MediaStore.Video.Media.BUCKET_DISPLAY_NAME},
                null, null, MediaStore.Video.Media.BUCKET_DISPLAY_NAME + " COLLATE NOCASE")) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    final String id = cursor.getString(0);
                    if (id == null) {
                        continue;
                    }
                    names.put(id, cursor.getString(1));
                    final int[] count = counts.get(id);
                    if (count == null) {
                        counts.put(id, new int[]{1});
                    } else {
                        count[0]++;
                    }
                }
            }
        }
        final List<Entry> out = new ArrayList<>();
        for (java.util.Map.Entry<String, int[]> bucket : counts.entrySet()) {
            final String name = names.get(bucket.getKey()) != null ? names.get(bucket.getKey()) : "?";
            final Uri uri = new Uri.Builder().scheme(BUCKET_SCHEME).authority(bucket.getKey())
                    .appendQueryParameter("name", name).build();
            final Entry entry = new Entry(name, getResources().getQuantityString(R.plurals.home_videos,
                    bucket.getValue()[0], bucket.getValue()[0]), R.drawable.ncp_home_folder, uri, true);
            entry.open = () -> push(new Screen(name, () -> bucketVideos(bucket.getKey()), null));
            entry.menu = () -> favoriteMenu(name, uri, true);
            out.add(entry);
        }
        return out;
    }

    private List<Entry> bucketVideos(String bucketId) {
        final List<Uri> uris = new ArrayList<>();
        final List<String> names = new ArrayList<>();
        final List<Long> durations = new ArrayList<>();
        try (Cursor cursor = getContentResolver().query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.DURATION},
                MediaStore.Video.Media.BUCKET_ID + "=?", new String[]{bucketId}, null)) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    uris.add(ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cursor.getLong(0)));
                    names.add(cursor.getString(1) != null ? cursor.getString(1) : "?");
                    durations.add(cursor.getLong(2));
                }
            }
        }
        final Integer[] order = new Integer[uris.size()];
        for (int i = 0; i < order.length; i++) {
            order[i] = i;
        }
        java.util.Arrays.sort(order, (a, b) -> naturalCompare(names.get(a), names.get(b)));
        final List<Uri> sortedUris = new ArrayList<>();
        final List<String> sortedNames = new ArrayList<>();
        for (Integer i : order) {
            sortedUris.add(uris.get(i));
            sortedNames.add(names.get(i));
        }
        final List<Entry> out = new ArrayList<>();
        for (int i = 0; i < order.length; i++) {
            final int index = i;
            final long duration = durations.get(order[i]);
            final Entry entry = new Entry(sortedNames.get(i), duration > 0 ? Utils.formatMilis(duration) : null,
                    R.drawable.ncp_home_video, sortedUris.get(i), false);
            entry.open = () -> play(sortedUris, sortedNames, index);
            entry.menu = () -> favoriteMenu(sortedNames.get(index), sortedUris.get(index), false);
            out.add(entry);
        }
        return out;
    }

    // ---- Favorites

    private void openFavorites() {
        push(new Screen(getString(R.string.home_favorites), () -> {
            final List<Entry> out = new ArrayList<>();
            for (Favorites.Favorite favorite : Favorites.all(this)) {
                final Entry entry = new Entry(favorite.name, null,
                        favorite.folder ? R.drawable.ncp_home_folder : R.drawable.ncp_home_video, favorite.uri, favorite.folder);
                entry.open = () -> openFavorite(favorite);
                entry.menu = () -> favoriteMenu(favorite.name, favorite.uri, favorite.folder);
                out.add(entry);
            }
            return out;
        }, null));
    }

    private void openFavorite(Favorites.Favorite favorite) {
        if (!favorite.folder) {
            play(Collections.singletonList(favorite.uri), Collections.singletonList(favorite.name), 0);
            return;
        }
        if (BUCKET_SCHEME.equals(favorite.uri.getScheme())) {
            push(new Screen(favorite.name, () -> bucketVideos(favorite.uri.getAuthority()), null));
            return;
        }
        push(new Screen(favorite.name, () -> rowsOf(NetworkFiles.folder(this, favorite.uri, favorite.name).listFiles()),
                NetworkPlaces.forUri(this, favorite.uri)));
    }

    private void favoriteMenu(String name, Uri uri, boolean folder) {
        final ControlsPopup popup = new ControlsPopup(this);
        popup.addHeader(name);
        if (Favorites.has(this, uri)) {
            popup.addAction(getString(R.string.home_favorite_remove), () -> {
                Favorites.remove(this, uri);
                if (!stack.isEmpty() && getString(R.string.home_favorites).equals(stack.peek().title)) {
                    showScreen(stack.peek());
                }
            });
        } else {
            popup.addAction(getString(R.string.home_favorite_add), () -> Favorites.add(this, name, uri, folder, null, 0, 0));
        }
        showMenu(popup);
    }

    // ---- Playing

    /** The video, with the others of its folder as its playlist; each resumes where it was left. */
    private void play(List<Uri> uris, List<String> names, int index) {
        final Bundle playlist = new Bundle();
        final Bundle[] items = new Bundle[uris.size()];
        for (int i = 0; i < items.length; i++) {
            final Bundle item = new Bundle();
            item.putString("uri", uris.get(i).toString());
            item.putString("title", names.get(i));
            items[i] = item;
        }
        playlist.putParcelableArray("items", items);
        playlist.putInt("start_index", index);
        playlist.putBoolean("prism_local", true);
        final Intent intent = new Intent(Intent.ACTION_VIEW, uris.get(index), this, PlayerActivity.class);
        intent.putExtra("playlist", playlist);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(intent);
    }

    private void pickFile() {
        final Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("video/*");
        try {
            startActivityForResult(intent, REQUEST_FILE);
        } catch (android.content.ActivityNotFoundException e) {
            android.widget.Toast.makeText(this, R.string.error_files_missing, android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_FILE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            final Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (SecurityException ignored) {
            }
            final Intent intent = new Intent(Intent.ACTION_VIEW, uri, this, PlayerActivity.class);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(intent);
        }
    }

    private void askLink() {
        final EditText field = field(getString(R.string.home_link_hint), InputType.TYPE_TEXT_VARIATION_URI);
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.home_open_link)
                .setView(padded(field))
                .setPositiveButton(R.string.home_play, (dialog, which) -> {
                    final String text = field.getText().toString().trim();
                    if (!text.isEmpty()) {
                        final Uri uri = Uri.parse(text.contains("://") ? text : "https://" + text);
                        startActivity(new Intent(Intent.ACTION_VIEW, uri, this, PlayerActivity.class));
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** Watch together: a room's code (and password); the player joins and plays what the room plays. */
    private void askRoom() {
        final LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        final EditText code = field(getString(R.string.together_code),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        final EditText password = field(getString(R.string.together_password), InputType.TYPE_CLASS_TEXT);
        form.addView(code);
        form.addView(password);
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.home_join_room)
                .setView(padded(form))
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    final String entered = code.getText().toString().trim().toUpperCase(Locale.US);
                    if (!com.brouken.player.together.Room.isCode(entered)) {
                        android.widget.Toast.makeText(this, R.string.together_code_invalid, android.widget.Toast.LENGTH_SHORT).show();
                        return;
                    }
                    final String invite = new com.brouken.player.together.Room(entered, password.getText().toString()).invite();
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(invite), this, PlayerActivity.class));
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ---- Network places: typed in, or found

    private static final String[] SERVER_TYPES = {"SMB", "WebDAV", "WebDAV (HTTPS)", "TorrServer"};

    /** Adds a server (or changes how it signs in). */
    private void askServer(@Nullable NetworkPlaces.Place preset) {
        final LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        final Spinner type = new Spinner(this);
        type.setAdapter(new android.widget.ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, SERVER_TYPES));
        form.addView(type);
        final EditText address = field(getString(R.string.home_server_address), InputType.TYPE_TEXT_VARIATION_URI);
        final EditText path = field(getString(R.string.home_server_path), InputType.TYPE_CLASS_TEXT);
        final EditText user = field(getString(R.string.home_server_user), InputType.TYPE_CLASS_TEXT);
        final EditText password = field(getString(R.string.home_server_password),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        final EditText name = field(getString(R.string.home_server_name), InputType.TYPE_CLASS_TEXT);
        form.addView(address);
        form.addView(path);
        form.addView(user);
        form.addView(password);
        form.addView(name);
        if (preset != null) {
            address.setText(preset.port > 0 ? preset.host + ":" + preset.port : preset.host);
            path.setText(preset.share);
            name.setText(preset.name);
        }
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.home_add_server)
                .setView(padded(form))
                .setPositiveButton(R.string.home_save, (dialog, which) -> {
                    String host = address.getText().toString().trim().replaceFirst("^[a-zA-Z]+://", "");
                    if (host.isEmpty()) {
                        return;
                    }
                    String share = path.getText().toString().trim();
                    final int slash = host.indexOf('/');
                    if (slash > 0) {
                        if (share.isEmpty()) {
                            share = host.substring(slash + 1);
                        }
                        host = host.substring(0, slash);
                    }
                    share = share.replaceAll("^/+|/+$", "");
                    int port = 0;
                    final int colon = host.lastIndexOf(':');
                    if (colon > 0 && host.indexOf(':') == colon) {
                        try {
                            port = Integer.parseInt(host.substring(colon + 1));
                        } catch (NumberFormatException ignored) {
                        }
                        host = host.substring(0, colon);
                    }
                    final String label = name.getText().toString().trim().isEmpty() ? host : name.getText().toString().trim();
                    final String who = user.getText().toString().trim();
                    final NetworkPlaces.Place place;
                    switch (type.getSelectedItemPosition()) {
                        case 1:
                            place = new NetworkPlaces.Place(DavFiles.SCHEME, label, host, port > 0 ? port : 80, share, who);
                            break;
                        case 2:
                            place = new NetworkPlaces.Place(DavFiles.SCHEME_SECURE, label, host, port > 0 ? port : 443, share, who);
                            break;
                        case 3:
                            place = TorrFiles.place(label, host, port > 0 ? port : 8090, false, share, who);
                            break;
                        default:
                            place = new NetworkPlaces.Place(label, host, port, share, who);
                            break;
                    }
                    NetworkPlaces.add(this, place, password.getText().toString());
                    showHome();
                    openPlace(place);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** A user name and password for a place (a share that asked for one). */
    private void askPassword(NetworkPlaces.Place place) {
        final LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        final EditText user = field(getString(R.string.home_server_user), InputType.TYPE_CLASS_TEXT);
        user.setText(place.user);
        final EditText password = field(getString(R.string.home_server_password),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        form.addView(user);
        form.addView(password);
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(place.name)
                .setView(padded(form))
                .setPositiveButton(R.string.home_sign_in, (dialog, which) -> {
                    final NetworkPlaces.Place signed = new NetworkPlaces.Place(place.scheme, place.name, place.host,
                            place.port, place.share, user.getText().toString().trim(), place.udn);
                    NetworkPlaces.add(this, signed, password.getText().toString());
                    if (!stack.isEmpty()) {
                        stack.pop();
                    }
                    openPlace(signed);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** Looks for SMB hosts, DLNA media servers and TorrServers on the local network (6 s). */
    private void discover() {
        stopDiscovery();
        found.clear();
        final List<Object> running = new ArrayList<>();
        discoveries = running;
        android.widget.Toast.makeText(this, R.string.home_finding, android.widget.Toast.LENGTH_SHORT).show();
        final SmbDiscovery smb = new SmbDiscovery(this, new SmbDiscovery.Listener() {
            @Override
            public void onHost(SmbDiscovery.Host host) {
                final NetworkPlaces.Place place = new NetworkPlaces.Place(host.name, host.address, 0, "", "");
                addFound(place);
            }

            @Override
            public void onFinished() {
                finishedDiscovery(running);
            }
        });
        final DlnaDiscovery dlna = new DlnaDiscovery(new DlnaDiscovery.Listener() {
            @Override
            public void onServer(DlnaDiscovery.Server server) {
                addFound(DlnaFiles.place(server.name, server.control, server.udn));
            }

            @Override
            public void onFinished() {
                finishedDiscovery(running);
            }
        });
        final TorrDiscovery torr = new TorrDiscovery(this, new TorrDiscovery.Listener() {
            @Override
            public void onServer(TorrDiscovery.Server server) {
                addFound(TorrFiles.place(server.name, server.host, server.port, server.secure, "", ""));
            }

            @Override
            public void onFinished() {
                finishedDiscovery(running);
            }
        });
        running.add(smb);
        running.add(dlna);
        running.add(torr);
        smb.start();
        dlna.start();
        torr.start();
    }

    private void addFound(NetworkPlaces.Place place) {
        main.post(() -> {
            for (NetworkPlaces.Place saved : NetworkPlaces.all(this)) {
                if (saved.id().equals(place.id())) {
                    return;
                }
            }
            for (Entry entry : found) {
                if (entry.uri != null && entry.uri.equals(place.uri())) {
                    return;
                }
            }
            final Entry entry = new Entry(place.name, getString(R.string.home_found) + "  ·  " + protocolName(place.scheme),
                    R.drawable.ncp_home_network, place.uri(), true);
            entry.open = () -> {
                NetworkPlaces.add(this, place, "");
                found.remove(entry);
                openPlace(place);
            };
            found.add(entry);
            if (stack.isEmpty()) {
                showHome();
            }
        });
    }

    private void finishedDiscovery(List<Object> running) {
        main.post(() -> {
            if (running != discoveries) {
                return;
            }
            running.remove(0);
            if (running.isEmpty()) {
                discoveries = null;
                if (found.isEmpty()) {
                    android.widget.Toast.makeText(this, R.string.home_found_none, android.widget.Toast.LENGTH_LONG).show();
                }
            }
        });
    }

    private void stopDiscovery() {
        final List<Object> running = discoveries;
        discoveries = null;
        if (running == null) {
            return;
        }
        for (Object discovery : running) {
            if (discovery instanceof SmbDiscovery) {
                ((SmbDiscovery) discovery).stop();
            } else if (discovery instanceof DlnaDiscovery) {
                ((DlnaDiscovery) discovery).stop();
            } else if (discovery instanceof TorrDiscovery) {
                ((TorrDiscovery) discovery).stop();
            }
        }
    }

    // ---- Views

    private void addRows(List<Entry> entries) {
        for (Entry entry : entries) {
            content.addView(row(entry, false));
            space(8);
        }
    }

    /** A glass row: icon, title and detail, a chevron for a folder. Long press (or Menu on a remote): its menu. */
    private View row(Entry entry, boolean big) {
        final LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(big ? 16 : 12), dp(14), dp(big ? 16 : 12));
        row.setBackground(LiquidGlassDrawable.onBlack(this, GlassDrawable.SHAPE_ROUND_RECT, 22));
        row.setFocusable(true);
        row.setClickable(true);
        GlassDrawable.makePressable(row);
        final ImageView icon = new ImageView(this);
        icon.setImageResource(entry.icon);
        icon.setColorFilter(Color.WHITE);
        row.addView(icon, new LinearLayout.LayoutParams(dp(big ? 30 : 24), dp(big ? 30 : 24)));
        final LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(14), 0, dp(8), 0);
        final TextView title = text(entry.title, big ? 18 : 16, Color.WHITE, big);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(title);
        if (entry.detail != null) {
            final TextView detail = text(entry.detail, 13, 0x99FFFFFF, false);
            detail.setSingleLine(true);
            detail.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(detail);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (entry.folder) {
            final ImageView chevron = new ImageView(this);
            chevron.setImageResource(R.drawable.ncp_home_chevron);
            row.addView(chevron, new LinearLayout.LayoutParams(dp(20), dp(20)));
        }
        if (entry.open != null) {
            row.setOnClickListener(v -> entry.open.run());
        }
        if (entry.menu != null) {
            row.setOnLongClickListener(v -> {
                entry.menu.run();
                return true;
            });
            row.setOnKeyListener((v, keyCode, event) -> {
                if (keyCode == KeyEvent.KEYCODE_MENU && event.getAction() == KeyEvent.ACTION_UP) {
                    entry.menu.run();
                    return true;
                }
                return false;
            });
        }
        row.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private void showMenu(ControlsPopup popup) {
        popup.setOnBlack(true);
        final View anchor = getCurrentFocus() != null ? getCurrentFocus() : content;
        popup.show(anchor, content, null);
    }

    private void section(String title) {
        final TextView view = text(title.toUpperCase(Locale.getDefault()), 12, 0x99FFFFFF, true);
        view.setLetterSpacing(0.08f);
        view.setPadding(dp(6), 0, 0, dp(8));
        content.addView(view);
    }

    private void space(int heightDp) {
        content.addView(new View(this), new LinearLayout.LayoutParams(1, dp(heightDp)));
    }

    private TextView text(String text, int sp, int color, boolean bold) {
        final TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(color);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        view.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return view;
    }

    private EditText field(String hint, int inputType) {
        final EditText field = new EditText(this);
        field.setHint(hint);
        field.setSingleLine(true);
        field.setInputType(inputType == InputType.TYPE_CLASS_TEXT || (inputType & InputType.TYPE_MASK_CLASS) != 0
                ? inputType : InputType.TYPE_CLASS_TEXT | inputType);
        return field;
    }

    private View padded(View view) {
        final FrameLayout frame = new FrameLayout(this);
        frame.setPadding(dp(20), dp(8), dp(20), 0);
        frame.addView(view);
        return frame;
    }

    @Nullable
    private static View firstFocusable(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) {
            final View child = group.getChildAt(i);
            if (child.isFocusable() && child.getVisibility() == View.VISIBLE) {
                return child;
            }
            if (child instanceof ViewGroup) {
                final View inner = firstFocusable((ViewGroup) child);
                if (inner != null) {
                    return inner;
                }
            }
        }
        return null;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    static boolean isVideo(String name) {
        final int dot = name.lastIndexOf('.');
        if (dot < 0) {
            return false;
        }
        final String extension = name.substring(dot + 1).toLowerCase(Locale.ROOT);
        for (String video : VIDEO_EXTENSIONS) {
            if (video.equals(extension)) {
                return true;
            }
        }
        return false;
    }

    /** "Episode 2" before "Episode 10". */
    static int naturalCompare(String a, String b) {
        if (a == null || b == null) {
            return a == null ? (b == null ? 0 : -1) : 1;
        }
        int i = 0;
        int j = 0;
        while (i < a.length() && j < b.length()) {
            final char x = a.charAt(i);
            final char y = b.charAt(j);
            if (Character.isDigit(x) && Character.isDigit(y)) {
                int iEnd = i;
                while (iEnd < a.length() && Character.isDigit(a.charAt(iEnd))) {
                    iEnd++;
                }
                int jEnd = j;
                while (jEnd < b.length() && Character.isDigit(b.charAt(jEnd))) {
                    jEnd++;
                }
                final String n1 = a.substring(i, iEnd).replaceFirst("^0+(?=.)", "");
                final String n2 = b.substring(j, jEnd).replaceFirst("^0+(?=.)", "");
                if (n1.length() != n2.length()) {
                    return n1.length() - n2.length();
                }
                final int c = n1.compareTo(n2);
                if (c != 0) {
                    return c;
                }
                i = iEnd;
                j = jEnd;
            } else {
                final int c = Character.compare(Character.toLowerCase(x), Character.toLowerCase(y));
                if (c != 0) {
                    return c;
                }
                i++;
                j++;
            }
        }
        return (a.length() - i) - (b.length() - j);
    }
}
