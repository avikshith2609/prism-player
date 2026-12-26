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

import com.brouken.player.tracker.Episode;
import com.brouken.player.tracker.Frost;
import com.brouken.player.tracker.Look;
import com.brouken.player.tracker.NavBar;
import com.brouken.player.tracker.Posters;
import com.brouken.player.tracker.ShowSummary;
import com.brouken.player.tracker.Title;
import com.brouken.player.tracker.TitleActivity;
import com.brouken.player.tracker.TrackerActivity;
import com.brouken.player.tracker.TrackerOnline;
import com.brouken.player.tracker.TrackerStore;
import com.brouken.player.tracker.Ui;
import com.brouken.player.widget.WatchHistory;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The files page (Just+ Player's Files, Network and Favorites): a tab of the app beside the tracker's, in the
 * same look ({@link Ui}); on a TV, the front page, in the player's own glass. Continue the
 * last video, the videos on the device, a file or a link, the network places (SMB, WebDAV, DLNA,
 * TorrServer; found on the network or typed in) and the favorites. A folder's videos play as a
 * playlist, each resuming where it was left. Opened from the launcher, phone or TV (Just+ issue 212);
 * an app that opens a video goes straight to the player as before.
 */
public class FilesActivity extends Activity {

    private static final int REQUEST_FILE = 1;
    private static final int REQUEST_VIDEOS_PERMISSION = 2;
    private static final int REQUEST_RECENT_PERMISSION = 3;
    private static final String BUCKET_SCHEME = "prism-bucket";

    private static final String[] VIDEO_EXTENSIONS = {"mkv", "mp4", "m4v", "mov", "avi", "webm", "ts", "m2ts",
            "mts", "wmv", "flv", "mpg", "mpeg", "3gp", "ogv", "vob", "divx", "rmvb", "asf", "m2v", "f4v"};

    private Prefs prefs;
    private boolean tv;
    /** The app's look, as in the tracker (not on a TV: null). */
    @Nullable
    private Ui ui;
    private FrameLayout root;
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
        ui = tv ? null : new Ui(this);
        root = new FrameLayout(this);
        // (on a TV pure black, as the player around the video: the glass shows by its light)
        root.setBackgroundColor(ui != null ? ui.getPage() : Color.BLACK);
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
        final int side = tv ? dp(48) : dp(getResources().getConfiguration().smallestScreenWidthDp >= 600 ? 28 : 18);
        final View settings;
        final NavBar nav;
        if (ui != null) {
            settings = ui.glassButton(scroll, R.drawable.tracker_settings, getString(R.string.pref_title),
                    v -> startActivity(new Intent(this, SettingsActivity.class)));
            root.addView(settings, new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP | Gravity.END));
            nav = new NavBar(ui, scroll, this::openTab);
            root.addView(nav, new FrameLayout.LayoutParams(dp(480), dp(NavBar.HEIGHT), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
            nav.select(TrackerActivity.TAB_FILES);
            // (a page as wide as it is now: its columns fit it)
            root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (r - l != or - ol) {
                    root.post(() -> {
                        root.requestApplyInsets();
                        if (stack.isEmpty()) {
                            showHome();
                        }
                    });
                }
            });
        } else {
            settings = null;
            nav = null;
        }
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            final int top = insets.getSystemWindowInsetTop();
            final int bottom = insets.getSystemWindowInsetBottom();
            if (ui != null) {
                pageSides = 2 * side + insets.getSystemWindowInsetLeft() + insets.getSystemWindowInsetRight();
                scroll.setPadding(side + insets.getSystemWindowInsetLeft(), top, side + insets.getSystemWindowInsetRight(),
                        NavBar.room(ui, bottom));
                final FrameLayout.LayoutParams at = (FrameLayout.LayoutParams) settings.getLayoutParams();
                at.topMargin = top + dp(10);
                at.setMarginEnd(side - dp(4) + insets.getSystemWindowInsetRight());
                settings.setLayoutParams(at);
                nav.place(pageWidth(), insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetRight(), bottom);
                return insets;
            }
            scroll.setPadding(side + insets.getSystemWindowInsetLeft(), top + dp(27),
                    side + insets.getSystemWindowInsetRight(), bottom + dp(24));
            return insets;
        });
        setContentView(root);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        int bars = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
        if (ui != null && !ui.getNight()) {
            bars |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) {
                bars |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
        }
        getWindow().getDecorView().setSystemUiVisibility(bars);
        if (ui != null && Build.VERSION.SDK_INT >= 29) {
            getWindow().setNavigationBarContrastEnforced(false);
        }
    }

    @Override
    public void onConfigurationChanged(@androidx.annotation.NonNull android.content.res.Configuration configuration) {
        super.onConfigurationChanged(configuration);
        // (from light to dark: other colors)
        final boolean night = (configuration.uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        if (ui != null && night != ui.getNight()) {
            recreate();
        }
    }

    /** What the page's sides take (its margins, a cutout). */
    private int pageSides;

    private int pageWidth() {
        return root.getWidth() > 0 ? root.getWidth() : getResources().getDisplayMetrics().widthPixels;
    }

    /** Another tab: a page of the tracker's, with no sliding, as if it were one app page. */
    private void openTab(int index) {
        if (index == TrackerActivity.TAB_FILES) {
            if (!stack.isEmpty()) {
                stack.clear();
                showHome();
            }
            scroll.smoothScrollTo(0, 0);
            return;
        }
        startActivity(new Intent(this, TrackerActivity.class).putExtra(TrackerActivity.EXTRA_TAB, index)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }

    @Override
    public void finish() {
        super.finish();
        if (ui != null) {
            overridePendingTransition(0, 0);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        prefs = new Prefs(this);
        if (ui != null && !Look.current(this).equals(ui.getLook())) {
            recreate();
            return;
        }
        if (stack.isEmpty()) {
            showHome();
        }
        if (ui != null) {
            loadNextUp();
            loadRecent();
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
        if (ui != null) {
            showTiles();
            return;
        }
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

    // ---- The start page on a phone or a tablet: tiles, in the tracker's look

    /** The newest videos on the device (null: not looked up, or not allowed to). */
    @Nullable
    private List<Recent> recent;
    private final android.util.LruCache<Uri, android.graphics.Bitmap> thumbnails =
            new android.util.LruCache<Uri, android.graphics.Bitmap>(24 * 1024 * 1024) {
                @Override
                protected int sizeOf(Uri key, android.graphics.Bitmap value) {
                    return value.getByteCount();
                }
            };

    private static final class Recent {
        final Uri uri;
        final String name;
        final long durationMs;

        Recent(Uri uri, String name, long durationMs) {
            this.uri = uri;
            this.name = name;
            this.durationMs = durationMs;
        }
    }

    private static String videosPermission() {
        return Build.VERSION.SDK_INT >= 33 ? "android.permission.READ_MEDIA_VIDEO" : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    private boolean mayReadVideos() {
        return Build.VERSION.SDK_INT < 23 || checkSelfPermission(videosPermission()) == PackageManager.PERMISSION_GRANTED;
    }

    /** The shows being watched lately, from the tracker (null: not looked up yet). */
    @Nullable
    private List<ShowSummary> nextUp;

    private void loadNextUp() {
        TrackerStore.INSTANCE.init(this);
        com.brouken.player.info.TitleLookup.init(this);
        TrackerStore.INSTANCE.snapshot(snapshot -> {
            final List<ShowSummary> shows = snapshot.getUpNext();
            final boolean same = shows.equals(nextUp);
            nextUp = shows;
            if (!same && stack.isEmpty() && !isDestroyed()) {
                showHome();
            }
            return kotlin.Unit.INSTANCE;
        });
    }

    private void loadRecent() {
        if (!mayReadVideos()) {
            return;
        }
        io.execute(() -> {
            final List<Recent> list = new ArrayList<>();
            try (Cursor cursor = getContentResolver().query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    new String[]{MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.DURATION},
                    null, null, MediaStore.Video.Media.DATE_ADDED + " DESC")) {
                while (cursor != null && cursor.moveToNext() && list.size() < 24) {
                    list.add(new Recent(ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cursor.getLong(0)),
                            cursor.getString(1) != null ? cursor.getString(1) : "?", cursor.getLong(2)));
                }
            } catch (RuntimeException ignored) {
            }
            main.post(() -> {
                boolean same = recent != null && recent.size() == list.size();
                for (int i = 0; same && i < list.size(); i++) {
                    same = recent.get(i).uri.equals(list.get(i).uri);
                }
                recent = list;
                if (!same && stack.isEmpty() && !isDestroyed()) {
                    showHome();
                }
            });
        });
    }

    private void showTiles() {
        final TextView title = ui.text(30, ui.getText(), ui.getBold(), 1);
        title.setText(R.string.tracker_tab_files);
        final TextView under = ui.text(14, ui.getSecondary(), ui.getRegular(), 1);
        under.setText(R.string.files_summary);
        final LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setGravity(Gravity.BOTTOM);
        header.setPadding(dp(4), 0, dp(56), dp(12));
        header.addView(title);
        final LinearLayout.LayoutParams below = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        below.topMargin = dp(5);
        header.addView(under, below);
        content.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(82)));

        // What was playing last, beside what can be opened (above it on a phone)
        final List<View> open = new ArrayList<>();
        open.add(tile(R.drawable.ncp_home_video, getString(R.string.files_device), getString(R.string.files_device_detail), this::openDeviceVideos));
        open.add(tile(R.drawable.ncp_home_file, getString(R.string.home_open_file), getString(R.string.files_file_detail), this::pickFile));
        open.add(tile(R.drawable.ncp_home_link, getString(R.string.home_open_link), getString(R.string.files_link_detail), this::askLink));
        open.add(tile(R.drawable.tracker_play, getString(R.string.home_join_room), getString(R.string.home_join_room_detail), this::askRoom));
        final int usable = pageWidth() - pageSides;
        final View last = lastPlayed();
        if (last != null && usable >= dp(760)) {
            final LinearLayout both = new LinearLayout(this);
            both.setClipChildren(false);
            final int height = dp(2 * TILE + GAP);
            both.addView(last, new LinearLayout.LayoutParams(0, height, 1));
            final LinearLayout beside = new LinearLayout(this);
            beside.setOrientation(LinearLayout.VERTICAL);
            beside.setClipChildren(false);
            grid(beside, open, 2);
            final LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            right.setMarginStart(dp(GAP));
            both.addView(beside, right);
            content.addView(both);
        } else {
            if (last != null) {
                content.addView(last, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.min(usable * 9 / 16, dp(300))));
                space(GAP);
            }
            grid(content, open, usable >= dp(760) ? 4 : 2);
        }

        // The next episodes of the shows being watched
        if (nextUp != null && !nextUp.isEmpty()) {
            heading(getString(R.string.files_up_next));
            final List<View> shows = new ArrayList<>();
            final int columns = columns(200, 2);
            final int width = (usable - (columns - 1) * dp(GAP)) / columns;
            for (ShowSummary show : nextUp.subList(0, Math.min(nextUp.size(), columns * 2))) {
                shows.add(showTile(show, width, width * 9 / 16));
            }
            grid(content, shows, columns);
        }

        // The newest videos on the device
        if (!mayReadVideos()) {
            heading(getString(R.string.files_recent));
            final LinearLayout note = new LinearLayout(this);
            note.setGravity(Gravity.CENTER_VERTICAL);
            note.setBackground(ui.surface(22));
            note.setPadding(dp(18), dp(12), dp(8), dp(12));
            final TextView text = ui.text(14, ui.getSecondary(), ui.getRegular(), 0);
            text.setText(R.string.files_recent_ask);
            note.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            note.addView(ui.link(getString(R.string.files_allow), v -> {
                requestPermissions(new String[]{videosPermission()}, REQUEST_RECENT_PERMISSION);
                return kotlin.Unit.INSTANCE;
            }));
            content.addView(note);
        } else if (recent != null && !recent.isEmpty()) {
            heading(getString(R.string.files_recent));
            final List<View> videos = new ArrayList<>();
            final int columns = columns(200, 2);
            final int width = (usable - (columns - 1) * dp(GAP)) / columns;
            for (Recent video : recent.subList(0, Math.min(recent.size(), Math.max(6, columns * 3)))) {
                videos.add(videoTile(video, width, width * 9 / 16));
            }
            grid(content, videos, columns);
        }

        final List<Favorites.Favorite> favorites = Favorites.all(this);
        if (!favorites.isEmpty()) {
            heading(getString(R.string.home_favorites));
            final List<View> stars = new ArrayList<>();
            for (Favorites.Favorite favorite : favorites) {
                final Entry entry = new Entry(favorite.name, null, favorite.folder ? R.drawable.ncp_home_folder : R.drawable.ncp_home_video,
                        favorite.uri, favorite.folder);
                entry.open = () -> openFavorite(favorite);
                entry.menu = () -> favoriteMenu(favorite.name, favorite.uri, favorite.folder);
                stars.add(row(entry, false));
            }
            grid(content, stars, Math.min(columns(300, 1), stars.size()));
        }

        heading(getString(R.string.home_network));
        final List<View> network = new ArrayList<>();
        for (NetworkPlaces.Place place : NetworkPlaces.all(this)) {
            network.add(row(placeEntry(place), false));
        }
        for (Entry entry : found) {
            network.add(row(entry, false));
        }
        final Entry search = new Entry(getString(R.string.home_find_servers), getString(R.string.files_find_detail), R.drawable.ncp_home_search, null, false);
        search.open = this::discover;
        network.add(row(search, false));
        final Entry add = new Entry(getString(R.string.home_add_server), getString(R.string.files_add_detail), R.drawable.ncp_home_add, null, false);
        add.open = () -> askServer(null);
        network.add(row(add, false));
        grid(content, network, Math.min(columns(300, 1), network.size()));
    }

    private static final int GAP = 12;
    private static final int TILE = 140;

    /** How many columns at least so wide (dp) fit the page. */
    private int columns(int leastDp, int fewest) {
        final int usable = pageWidth() - pageSides;
        return Math.max(fewest, (usable + dp(GAP)) / (dp(leastDp) + dp(GAP)));
    }

    /** The views side by side, so many to a line, all as wide; those of a line as tall as the tallest. */
    private void grid(LinearLayout into, List<View> views, int columns) {
        for (int i = 0; i < views.size(); i += columns) {
            final LinearLayout line = new LinearLayout(this);
            line.setClipChildren(false);
            for (int j = 0; j < columns; j++) {
                final View view = i + j < views.size() ? views.get(i + j) : new android.widget.Space(this);
                // (all of a line match its tallest, the empty places too: one that didn't would set the line's height)
                final ViewGroup.LayoutParams own = views.get(i).getLayoutParams();
                final LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0,
                        own != null && own.height > 0 ? own.height : ViewGroup.LayoutParams.MATCH_PARENT, 1);
                params.setMarginStart(j == 0 ? 0 : dp(GAP));
                line.addView(view, params);
            }
            final LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            at.topMargin = i == 0 ? 0 : dp(GAP);
            into.addView(line, at);
        }
    }

    private void heading(String title) {
        final TextView view = ui.text(17, ui.getText(), ui.getBold(), 1);
        view.setText(title);
        view.setPadding(dp(4), dp(24), 0, dp(12));
        content.addView(view);
    }

    /** An icon in a drop of glass (the accent's color). */
    private ImageView drop(int icon, int sizeDp) {
        final ImageView view = new ImageView(this);
        view.setImageResource(icon);
        view.setColorFilter(ui.getAccent());
        final int pad = dp(sizeDp) / 4;
        view.setPadding(pad, pad, pad, pad);
        view.setBackground(ui.surface(sizeDp / 2f, ui.getAccentSoft()));
        return view;
    }

    /** Something to open: its icon at the top, what it is at the bottom. */
    private View tile(int icon, String title, String detail, Runnable open) {
        final LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setPadding(dp(16), dp(14), dp(14), dp(14));
        ui.pressable(tile, ui.surface(22), 22);
        GlassDrawable.makePressable(tile);
        tile.addView(drop(icon, 40), new LinearLayout.LayoutParams(dp(40), dp(40)));
        tile.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        final TextView name = ui.text(15.5f, ui.getText(), ui.getSemibold(), 1);
        name.setText(title);
        tile.addView(name);
        final TextView under = ui.text(12.5f, ui.getSecondary(), ui.getRegular(), 1);
        under.setText(detail);
        final LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        at.topMargin = dp(4);
        tile.addView(under, at);
        tile.setContentDescription(title);
        tile.setOnClickListener(v -> open.run());
        tile.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(TILE)));
        return tile;
    }

    /** A picture filling a tile, with what it is on frosted glass at its bottom; returns {tile, image, frost}. */
    private Object[] pictureTile(String title, String detail, float titleSp, float radius) {
        final FrameLayout tile = new FrameLayout(this);
        ui.pressable(tile, ui.surface(radius), radius);
        GlassDrawable.makePressable(tile);
        ui.clip(tile, radius);
        final ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        tile.addView(image, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        final LinearLayout caption = new LinearLayout(this);
        caption.setOrientation(LinearLayout.VERTICAL);
        caption.setPadding(dp(12), dp(8), dp(12), dp(8));
        final Frost frost = new Frost(ui, radius - 6);
        caption.setBackground(frost);
        final TextView name = ui.text(titleSp, Color.WHITE, ui.getSemibold(), 1);
        name.setText(title);
        caption.addView(name);
        if (detail != null && !detail.isEmpty()) {
            final TextView under = ui.text(titleSp - 1.5f, 0xD9FFFFFF, ui.getRegular(), 1);
            under.setText(detail);
            final LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            at.topMargin = dp(3);
            caption.addView(under, at);
        }
        caption.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            frost.at(l, t);
            v.invalidate();
        });
        final FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        at.setMargins(dp(6), 0, dp(6), dp(6));
        tile.addView(caption, at);
        tile.setContentDescription(title);
        return new Object[]{tile, image, frost, caption};
    }

    /** The video played last, on the frame it was left on; null when there's none. */
    @Nullable
    private View lastPlayed() {
        final WatchHistory.Entry last = WatchHistory.latest(this);
        if (last == null) {
            return null;
        }
        final String detail = last.positionMs > 0 ? getString(R.string.home_resume_at, Utils.formatMilis(last.positionMs)) : getString(R.string.home_play_again);
        final Object[] parts = pictureTile(last.title, last.detail.isEmpty() ? detail : last.detail + "  ·  " + detail, 16, 22);
        final FrameLayout tile = (FrameLayout) parts[0];
        final ImageView image = (ImageView) parts[1];
        final Frost frost = (Frost) parts[2];
        if (last.durationMs > 0) {
            final View bar = ui.progress(last.positionMs / (float) last.durationMs, true);
            final LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3));
            at.topMargin = dp(8);
            ((LinearLayout) parts[3]).addView(bar, at);
        }
        final TextView label = ui.badge(getString(R.string.home_continue), 0xFFF4F4F4, 0x99101012);
        final FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        corner.setMargins(dp(10), dp(10), 0, 0);
        tile.addView(label, corner);
        tile.setOnClickListener(v -> {
            // (one another app opened: that app has the link)
            Intent intent = last.own || last.openedBy == null ? null : getPackageManager().getLaunchIntentForPackage(last.openedBy);
            if (intent == null) {
                intent = new Intent(this, PlayerActivity.class);
            }
            startActivity(intent);
        });
        io.execute(() -> {
            final android.graphics.Bitmap still = WatchHistory.still(this, last);
            if (still != null) {
                main.post(() -> tile.post(() -> {
                    image.setImageBitmap(still);
                    frost.picture(still, tile.getWidth(), tile.getHeight());
                }));
            }
        });
        return tile;
    }

    /** A show from the tracker, on a picture of its next episode. */
    private View showTile(ShowSummary show, int width, int height) {
        final Title title = show.getEntry().getTitle();
        final Episode next = show.getNext();
        final String episode = next == null ? null : next.getTitle() == null ? next.getLabel() : next.getLabel() + " · " + next.getTitle();
        final Object[] parts = pictureTile(title.getTitle(), episode, 13.5f, 20);
        final View tile = (View) parts[0];
        final Frost frost = (Frost) parts[2];
        tile.setLayoutParams(new LinearLayout.LayoutParams(width, height));
        tile.setOnClickListener(v -> startActivity(new Intent(this, TitleActivity.class).putExtra(TitleActivity.EXTRA_ID, title.getId())));
        final String still = next != null && next.getStill() != null ? next.getStill() : TrackerOnline.INSTANCE.backdrop(title);
        Posters.INSTANCE.load((ImageView) parts[1], still, "w780", Math.min(780, width), Color.TRANSPARENT, picture -> {
            frost.picture(picture, width, height);
            return kotlin.Unit.INSTANCE;
        });
        return tile;
    }

    private View videoTile(Recent video, int width, int height) {
        final int dot = video.name.lastIndexOf('.');
        final Object[] parts = pictureTile(dot > 0 ? video.name.substring(0, dot) : video.name,
                video.durationMs > 0 ? Utils.formatMilis(video.durationMs) : null, 13.5f, 20);
        final View tile = (View) parts[0];
        final ImageView image = (ImageView) parts[1];
        final Frost frost = (Frost) parts[2];
        tile.setLayoutParams(new LinearLayout.LayoutParams(width, height));
        tile.setOnClickListener(v -> play(Collections.singletonList(video.uri), Collections.singletonList(video.name), 0));
        tile.setOnLongClickListener(v -> {
            favoriteMenu(video.name, video.uri, false);
            return true;
        });
        final android.graphics.Bitmap ready = thumbnails.get(video.uri);
        if (ready != null) {
            image.setImageBitmap(ready);
            frost.picture(ready, width, height);
            return tile;
        }
        io.execute(() -> {
            final android.graphics.Bitmap thumbnail = thumbnail(video.uri, width, height);
            if (thumbnail != null) {
                main.post(() -> {
                    thumbnails.put(video.uri, thumbnail);
                    image.setImageBitmap(thumbnail);
                    frost.picture(thumbnail, width, height);
                });
            }
        });
        return tile;
    }

    @Nullable
    private android.graphics.Bitmap thumbnail(Uri uri, int width, int height) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                return getContentResolver().loadThumbnail(uri, new android.util.Size(width, height), null);
            }
            return MediaStore.Video.Thumbnails.getThumbnail(getContentResolver(), ContentUris.parseId(uri),
                    MediaStore.Video.Thumbnails.MINI_KIND, null);
        } catch (java.io.IOException | RuntimeException | OutOfMemoryError e) {
            return null;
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
        if (ui != null) {
            header.setPadding(0, dp(12), dp(56), 0);
            back.setColorFilter(ui.getText());
            ui.pressable(back, ui.surface(22), 22);
        } else {
            back.setBackground(LiquidGlassDrawable.onBlack(this, GlassDrawable.SHAPE_OVAL, 0));
        }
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
        if (!mayReadVideos()) {
            requestPermissions(new String[]{videosPermission()}, REQUEST_VIDEOS_PERMISSION);
            return;
        }
        push(new Screen(getString(R.string.home_device_videos), this::buckets, null));
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_RECENT_PERMISSION) {
            if (mayReadVideos()) {
                loadRecent();
            }
            return;
        }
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
        if (ui != null) {
            // (side by side where there's room)
            final List<View> rows = new ArrayList<>();
            for (Entry entry : entries) {
                rows.add(row(entry, false));
            }
            grid(content, rows, columns(330, 1));
            return;
        }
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
        if (ui != null) {
            ui.pressable(row, ui.surface(20), 20);
            row.setMinimumHeight(dp(66));
        } else {
            row.setBackground(LiquidGlassDrawable.onBlack(this, GlassDrawable.SHAPE_ROUND_RECT, 22));
        }
        row.setFocusable(true);
        row.setClickable(true);
        GlassDrawable.makePressable(row);
        if (ui != null) {
            row.addView(drop(entry.icon, 40), new LinearLayout.LayoutParams(dp(40), dp(40)));
        } else {
            final ImageView icon = new ImageView(this);
            icon.setImageResource(entry.icon);
            icon.setColorFilter(Color.WHITE);
            row.addView(icon, new LinearLayout.LayoutParams(dp(big ? 30 : 24), dp(big ? 30 : 24)));
        }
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
            if (ui != null) {
                chevron.setColorFilter(ui.getSecondary());
            }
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
        // (the page's own colors, light or dark, for the TV's white ones)
        view.setTextColor(ui == null ? color : color == 0x99FFFFFF ? ui.getSecondary() : ui.getText());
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
