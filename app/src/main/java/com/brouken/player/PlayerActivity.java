package com.brouken.player;

import static android.content.pm.PackageManager.FEATURE_EXPANDED_PICTURE_IN_PICTURE;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.AppOpsManager;
import android.app.PendingIntent;
import android.app.PictureInPictureParams;
import android.app.RemoteAction;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.UriPermission;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Icon;
import android.hardware.display.DisplayManager;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.LoudnessEnhancer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.provider.DocumentsContract;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Base64;
import android.util.DisplayMetrics;
import android.util.Rational;
import android.util.TypedValue;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.accessibility.CaptioningManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.content.ContextCompat;
import androidx.documentfile.provider.DocumentFile;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlaybackException;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.RenderersFactory;
import androidx.media3.exoplayer.SeekParameters;
import androidx.media3.exoplayer.DecoderReuseEvaluation;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException;
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.extractor.ExtractorsFactory;
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory;
import androidx.media3.extractor.ts.TsExtractor;
import androidx.media3.session.MediaSession;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.CaptionStyleCompat;
import androidx.media3.ui.DefaultTimeBar;
import androidx.media3.ui.PlayerControlView;
import androidx.media3.ui.PlayerView;
import androidx.media3.ui.SubtitleView;
import androidx.media3.ui.TimeBar;

import com.brouken.player.audio.AudioRoutes;
import com.brouken.player.audio.RoomModel;
import com.brouken.player.audio.VirtualSurroundAudioProcessor;
import com.brouken.player.dovi.DoviConvertingExtractorsFactory;
import com.brouken.player.dovi.DoviDeviceSupport;
import com.brouken.player.dovi.DoviRenderersFactory;
import com.brouken.player.dovi.DoviRpu;
import com.brouken.player.dovi.Hdr10PlusMetadata;
import com.brouken.player.dovi.DoviSampleConverter;
import com.brouken.player.dtpv.DoubleTapPlayerView;
import com.brouken.player.dtpv.youtube.YouTubeOverlay;
import com.getkeepsafe.taptargetview.TapTarget;
import com.getkeepsafe.taptargetview.TapTargetView;
import com.google.android.material.snackbar.Snackbar;

import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

public class PlayerActivity extends Activity {

    @Override
    protected void attachBaseContext(Context base) {
        // The language picked in the app's settings
        super.attachBaseContext(AppLanguage.wrap(base));
    }

    private PlayerListener playerListener;
    private BroadcastReceiver mReceiver;
    private AudioManager mAudioManager;
    private MediaSession mediaSession;
    private DefaultTrackSelector trackSelector;
    public static LoudnessEnhancer loudnessEnhancer;

    public CustomPlayerView playerView;
    public static ExoPlayer player;
    private YouTubeOverlay youTubeOverlay;

    private Object mPictureInPictureParamsBuilder;

    public Prefs mPrefs;
    public BrightnessControl mBrightnessControl;
    public static boolean haveMedia;
    private boolean videoLoading;
    public static boolean controllerVisible;
    public static boolean controllerVisibleFully;
    public static Snackbar snackbar;
    private ExoPlaybackException errorToShow;
    // File on which a device audio decoder failed: played again with the app's audio decoders
    private Uri audioDecoderFallbackUri;
    public static int boostLevel = 0;
    private boolean isScaling = false;
    private boolean isScaleStarting = false;
    private float scaleFactor = 1.0f;

    // Network streams: more patient than Media3's 8 s, for servers that need time to deliver a
    // part of a large file (e.g. the end of an MKV, where its index often is)
    private static final int HTTP_CONNECT_TIMEOUT_MS = 15_000;
    private static final int HTTP_READ_TIMEOUT_MS = 30_000;

    private static final int REQUEST_CHOOSER_VIDEO = 1;
    private static final int REQUEST_CHOOSER_SUBTITLE = 2;
    private static final int REQUEST_CHOOSER_SCOPE_DIR = 10;
    private static final int REQUEST_CHOOSER_VIDEO_MEDIASTORE = 20;
    private static final int REQUEST_CHOOSER_SUBTITLE_MEDIASTORE = 21;
    private static final int REQUEST_SETTINGS = 100;
    private static final int REQUEST_SYSTEM_CAPTIONS = 200;
    public static final int CONTROLLER_TIMEOUT = 3500;
    private static final String ACTION_MEDIA_CONTROL = "media_control";
    private static final String EXTRA_CONTROL_TYPE = "control_type";
    private static final int REQUEST_PLAY = 1;
    private static final int REQUEST_PAUSE = 2;
    private static final int CONTROL_TYPE_PLAY = 1;
    private static final int CONTROL_TYPE_PAUSE = 2;
    private static final int CONTROL_TYPE_BACK = 3;
    private static final int CONTROL_TYPE_FORWARD = 4;
    private static final int REQUEST_BACK = 3;
    private static final int REQUEST_FORWARD = 4;

    private CoordinatorLayout coordinatorLayout;
    private TextView titleView;
    private ImageButton backButton;
    private ImageButton buttonOpen;
    private ImageButton buttonAudio;
    @Nullable
    private ImageButton exoSubtitleButton;
    private ImageButton buttonPiP;
    private ImageButton buttonAspectRatio;
    private ImageButton buttonRotation;
    /** The sun in the dock: picture adjustments and ambient light. */
    private ImageButton buttonLook;
    private ImageButton exoSettings;
    private ImageButton exoPlayPause;
    private ImageButton buttonVirtualSurround;
    /** Headphone virtual surround of the current player, null when switched off in the settings. */
    @Nullable
    private VirtualSurroundAudioProcessor virtualSurround;
    /** Virtual surround switched off from the player (kept while the app runs). */
    private boolean virtualSurroundBypassed;
    @Nullable
    private AudioDeviceCallback audioDeviceCallback;
    private ProgressBar loadingProgressBar;
    private PlayerControlView controlView;
    private CustomDefaultTimeBar timeBar;

    private boolean restoreOrientationLock;
    private boolean restorePlayState;
    private boolean restorePlayStateAllowed;
    private boolean play;
    private float subtitlesScale;
    private boolean isScrubbing;
    private boolean scrubbingNoticeable;
    private long scrubbingStart;
    public boolean frameRendered;
    /** The video frameRendered is about: a new one starts with nothing of it on screen. */
    @Nullable
    private Uri frameRenderedUri;
    private boolean alive;
    public static boolean focusPlay = false;
    private Uri nextUri;
    private static boolean isTvBox;
    public static boolean locked = false;
    private Thread nextUriThread;
    public Thread frameRateSwitchThread;

    public static boolean restoreControllerTimeout = false;
    public static boolean shortControllerTimeout = false;

    final Rational rationalLimitWide = new Rational(239, 100);
    final Rational rationalLimitTall = new Rational(100, 239);

    static final String API_POSITION = "position";
    static final String API_DURATION = "duration";
    static final String API_RETURN_RESULT = "return_result";
    static final String API_SUBS = "subs";
    static final String API_SUBS_ENABLE = "subs.enable";
    /** Intro, recap and credits times from Nuvio, see skip/IntentSegmentsSource. */
    static final String API_SKIP_SEGMENTS = "skip_segments";
    /** Format id of the n-th subtitle sent by the app: "sub:3". */
    static final String API_SUB_ID_PREFIX = "sub:";
    static final String API_SUBS_NAME = "subs.name";
    static final String API_TITLE = "title";
    static final String API_END_BY = "end_by";
    boolean apiAccess;
    boolean apiAccessPartial;
    String apiTitle;
    List<MediaItem.SubtitleConfiguration> apiSubs = new ArrayList<>();
    boolean intentReturnResult;
    boolean playbackFinished;

    DisplayManager displayManager;
    DisplayManager.DisplayListener displayListener;
    SubtitleFinder subtitleFinder;

    Runnable barsHider = () -> {
        if (playerView != null && !controllerVisible) {
            Utils.toggleSystemUi(PlayerActivity.this, playerView, false);
        }
    };

    @RequiresApi(api = Build.VERSION_CODES.O)
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Rotate ASAP, before super/inflating to avoid glitches with activity launch animation
        mPrefs = new Prefs(this);
        Utils.setOrientation(this, mPrefs.orientation);

        super.onCreate(savedInstanceState);
        com.brouken.player.info.TitleLookup.init(this);
        if (Build.VERSION.SDK_INT == 28 && Build.MANUFACTURER.equalsIgnoreCase("xiaomi") &&
                (Build.DEVICE.equalsIgnoreCase("oneday") || Build.DEVICE.equalsIgnoreCase("once"))) {
            setContentView(R.layout.activity_player_textureview);
        } else {
            setContentView(R.layout.activity_player);
        }

        if (Build.VERSION.SDK_INT >= 31) {
            Window window = getWindow();
            if (window != null) {
                window.setDecorFitsSystemWindows(false);
                WindowInsetsController windowInsetsController = window.getInsetsController();
                if (windowInsetsController != null) {
                    // On Android 12 BEHAVIOR_DEFAULT allows system gestures without visible system bars
                    windowInsetsController.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_DEFAULT);
                }
            }
        }

        isTvBox = Utils.isTvBox(this);

        if (isTvBox) {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
        }

        final Intent launchIntent = getIntent();
        final String action = launchIntent.getAction();
        final String type = launchIntent.getType();

        if ("com.brouken.player.action.SHORTCUT_VIDEOS".equals(action)) {
            openFile(Utils.getMoviesFolderUri());
        } else if (Intent.ACTION_SEND.equals(action) && "text/plain".equals(type)) {
            String text = launchIntent.getStringExtra(Intent.EXTRA_TEXT);
            if (text != null) {
                final Uri parsedUri = Uri.parse(text);
                if (parsedUri.isAbsolute()) {
                    mPrefs.updateMedia(this, parsedUri, null);
                    focusPlay = true;
                }
            }
        } else if (launchIntent.getData() == null && launchIntent.getExtras() != null
                && launchIntent.getExtras().get("playlist") instanceof Bundle) {
            // Just+ Player's Playlist API, without a data uri (it is optional)
            resetApiAccess();
            sessionIntent = launchIntent;
            final com.brouken.player.playlist.Playlist launched =
                    com.brouken.player.playlist.Playlist.from(launchIntent.getExtras(), null);
            if (launched != null) {
                startPlaylist(launched, 0);
                focusPlay = true;
            }
        } else if (launchIntent.getData() != null
                && com.brouken.player.together.Room.inviteFrom(launchIntent.getData()) != null) {
            // A watch-together invite: what to play comes from the room
            pendingInvite = com.brouken.player.together.Room.inviteFrom(launchIntent.getData());
            mPrefs.mediaUri = null;
        } else if (launchIntent.getData() != null) {
            handleViewIntent(launchIntent);
            focusPlay = true;
        }

        coordinatorLayout = findViewById(R.id.coordinatorLayout);
        mAudioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        playerView = findViewById(R.id.video_view);
        // The glass controls see the video through a copy of its surface (see GlassBackdrop)
        GlassBackdrop.attach(playerView.getVideoSurfaceView());
        playerView.getViewTreeObserver().addOnPreDrawListener(subtitlesFollowDock);
        setupAmbientLight();
        GlassBackdrop.setLowPower(isTvBox);
        LiquidGlassDrawable.setEnabled(mPrefs.glassEffects);
        // While the video reloads (subtitles added or re-timed), keep its picture instead of a black flash
        playerView.setKeepContentOnPlayerReset(true);
        exoPlayPause = findViewById(R.id.exo_play_pause);
        loadingProgressBar = findViewById(R.id.loading);

        playerView.setShowNextButton(false);
        playerView.setShowPreviousButton(false);
        // Round back / forward 10 s buttons next to play/pause (see styleCenterControls)
        playerView.setShowFastForwardButton(true);
        playerView.setShowRewindButton(true);

        playerView.setRepeatToggleModes(Player.REPEAT_MODE_ONE);

        playerView.setControllerHideOnTouch(false);
        playerView.setControllerAutoShow(true);

        ((DoubleTapPlayerView)playerView).setDoubleTapEnabled(false);

        timeBar = playerView.findViewById(R.id.exo_progress);
        // Remote: left / right on the focused time bar moves 10 s
        timeBar.setKeyTimeIncrement(10_000);
        timeBar.addListener(new TimeBar.OnScrubListener() {
            @Override
            public void onScrubStart(TimeBar timeBar, long position) {
                if (player == null) {
                    return;
                }
                restorePlayState = player.isPlaying();
                if (restorePlayState) {
                    player.pause();
                }
                scrubbingNoticeable = false;
                isScrubbing = true;
                frameRendered = true;
                playerView.setControllerShowTimeoutMs(-1);
                scrubbingStart = player.getCurrentPosition();
                player.setSeekParameters(SeekParameters.CLOSEST_SYNC);
                reportScrubbing(position);
            }

            @Override
            public void onScrubMove(TimeBar timeBar, long position) {
                reportScrubbing(position);
            }

            @Override
            public void onScrubStop(TimeBar timeBar, long position, boolean canceled) {
                playerView.setCustomErrorMessage(null);
                isScrubbing = false;
                if (restorePlayState) {
                    restorePlayState = false;
                    playerView.setControllerShowTimeoutMs(PlayerActivity.CONTROLLER_TIMEOUT);
                    if (player != null) {
                        player.setPlayWhenReady(true);
                    }
                }
            }
        });

        buttonAudio = new ImageButton(this, null, 0, R.style.ExoStyledControls_Button_Bottom);
        buttonAudio.setImageResource(R.drawable.ncp_audio_tracks);
        buttonAudio.setContentDescription(getString(R.string.button_audio));
        buttonAudio.setOnClickListener(this::showAudioPopup);

        buttonOpen = new ImageButton(this, null, 0, R.style.ExoStyledControls_Button_Bottom);
        buttonOpen.setImageResource(R.drawable.ic_folder_open_24dp);
        buttonOpen.setId(View.generateViewId());
        buttonOpen.setContentDescription(getString(R.string.button_open));

        buttonOpen.setOnClickListener(view -> openFile(mPrefs.mediaUri));

        buttonOpen.setOnLongClickListener(view -> {
            if (!isTvBox && mPrefs.askScope) {
                askForScope(true, false);
            } else {
                loadSubtitleFile(mPrefs.mediaUri);
            }
            return true;
        });

        if (Utils.isPiPSupported(this)) {
            // TODO: Android 12 improvements:
            // https://developer.android.com/about/versions/12/features/pip-improvements
            mPictureInPictureParamsBuilder = new PictureInPictureParams.Builder();
            boolean success = updatePictureInPictureActions(R.drawable.ic_play_arrow_24dp, R.string.exo_controls_play_description, CONTROL_TYPE_PLAY, REQUEST_PLAY);

            if (success) {
                buttonPiP = new ImageButton(this, null, 0, R.style.ExoStyledControls_Button_Bottom);
                buttonPiP.setContentDescription(getString(R.string.button_pip));
                buttonPiP.setImageResource(R.drawable.ic_picture_in_picture_alt_24dp);

                buttonPiP.setOnClickListener(view -> enterPiP());
            }
        }

        buttonAspectRatio = new ImageButton(this, null, 0, R.style.ExoStyledControls_Button_Bottom);
        buttonAspectRatio.setId(Integer.MAX_VALUE - 100);
        buttonAspectRatio.setContentDescription(getString(R.string.button_crop));
        updatebuttonAspectRatioIcon();
        // The picture panel: fit, fill, stretch or a given shape (16:9, 21:9…), and zoom
        buttonAspectRatio.setOnClickListener(view -> showPicturePopup(view));
        if (isTvBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            buttonAspectRatio.setOnLongClickListener(v -> {
                scaleStart();
                updatebuttonAspectRatioIcon();
                return true;
            });
        }
        buttonLook = new ImageButton(this, null, 0, R.style.ExoStyledControls_Button_Bottom);
        buttonLook.setImageResource(R.drawable.ic_look_24dp);
        buttonLook.setContentDescription(getString(R.string.button_look));
        buttonLook.setOnClickListener(this::showLookPopup);
        buttonRotation = new ImageButton(this, null, 0, R.style.ExoStyledControls_Button_Bottom);
        buttonRotation.setContentDescription(getString(R.string.button_rotate));
        updateButtonRotation();
        buttonRotation.setOnClickListener(view -> {
            mPrefs.orientation = Utils.getNextOrientation(mPrefs.orientation);
            Utils.setOrientation(PlayerActivity.this, mPrefs.orientation);
            updateButtonRotation();
            Utils.showText(playerView, getString(mPrefs.orientation.description), 2500);
            resetHideCallbacks();
        });

        buttonVirtualSurround = new ImageButton(this, null, 0, R.style.ExoStyledControls_Button_Bottom);
        buttonVirtualSurround.setImageResource(R.drawable.ic_surround_sound_24dp);
        buttonVirtualSurround.setContentDescription(getString(R.string.button_virtual_surround));
        buttonVirtualSurround.setVisibility(View.GONE);
        buttonVirtualSurround.setOnClickListener(view -> {
            if (virtualSurround == null) {
                return;
            }
            virtualSurroundBypassed = !virtualSurroundBypassed;
            virtualSurround.setUserBypassed(virtualSurroundBypassed);
            showVirtualSurroundState();
            updateButtonVirtualSurround();
            resetHideCallbacks();
        });
        buttonVirtualSurround.setOnLongClickListener(view -> {
            if (virtualSurround == null) {
                return true;
            }
            if (Prefs.getBundledProfile(this) != null) {
                // The built-in profile is played as measured: nothing to tune
                showVirtualSurroundState();
            } else {
                showVirtualSurroundTuning();
            }
            return true;
        });

        // (room for the back button on the left, and the same on the right: the title is centred)
        final int titleViewPaddingHorizontal = Utils.dpToPx(72);
        final int titleViewPaddingVertical = getResources().getDimensionPixelOffset(R.dimen.exo_styled_bottom_bar_time_padding);
        FrameLayout centerView = playerView.findViewById(R.id.exo_controls_background);
        titleView = new TextView(this);
        titleView.setShadowLayer(8f, 0f, 1f, 0x99000000);
        titleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        titleView.setTextColor(Color.WHITE);
        titleView.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        titleView.setPadding(titleViewPaddingHorizontal, titleViewPaddingVertical, titleViewPaddingHorizontal, titleViewPaddingVertical);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        titleView.setVisibility(View.GONE);
        titleView.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        titleView.setMaxLines(2);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleView.setTextDirection(View.TEXT_DIRECTION_LOCALE);
        centerView.addView(titleView);

        // Back, top left, as in streaming apps (same as the system back: returns to Nuvio)
        backButton = new ImageButton(this);
        backButton.setImageResource(R.drawable.ncp_back);
        backButton.setContentDescription(getString(R.string.button_back));
        backButton.setBackground(LiquidGlassDrawable.clear(this, GlassDrawable.SHAPE_OVAL, 0));
        GlassDrawable.makePressable(backButton);
        backButton.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        backButton.setOnClickListener(view -> onBackPressed());
        centerView.addView(backButton, new FrameLayout.LayoutParams(Utils.dpToPx(46), Utils.dpToPx(46),
                android.view.Gravity.TOP | android.view.Gravity.START));
        backButton.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                positionMediaInfo());

        // TV (no status bar): the clock, top right, with the controls
        if (isTvBox && mPrefs.clock) {
            clockView = new TextView(this);
            clockView.setShadowLayer(8f, 0f, 1f, 0x99000000);
            clockView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            clockView.setTextColor(Color.WHITE);
            clockView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            clockView.setFontFeatureSettings("tnum");
            final FrameLayout.LayoutParams clockParams = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT, android.view.Gravity.TOP | android.view.Gravity.END);
            clockParams.topMargin = Utils.dpToPx(16);
            clockParams.rightMargin = Utils.dpToPx(28);
            centerView.addView(clockView, clockParams);
        }

        // Media info panel: below the title, part of the controls, so it shows and hides with them
        mediaInfoView = new TextView(this);
        mediaInfoView.setBackground(LiquidGlassDrawable.regular(this, GlassDrawable.SHAPE_ROUND_RECT, 16));
        mediaInfoView.setTextColor(Color.WHITE);
        mediaInfoView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        mediaInfoView.setLineSpacing(Utils.dpToPx(3), 1f);
        mediaInfoView.setPadding(Utils.dpToPx(14), Utils.dpToPx(10), Utils.dpToPx(16), Utils.dpToPx(10));
        mediaInfoView.setVisibility(View.GONE);
        // Keeps the content warnings below the stats panel as it appears or changes size
        mediaInfoView.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (parentalGuideView != null && (top != oldTop || bottom != oldBottom)) {
                placeParentalGuide();
            }
        });
        centerView.addView(mediaInfoView, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, android.view.Gravity.TOP | android.view.Gravity.START));
        titleView.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                positionMediaInfo());

        titleView.setOnLongClickListener(view -> {
            // Prevent FileUriExposedException
            if (mPrefs.mediaUri != null && ContentResolver.SCHEME_FILE.equals(mPrefs.mediaUri.getScheme())) {
                return false;
            }

            final Intent shareIntent = new Intent(Intent.ACTION_SEND);
            shareIntent.putExtra(Intent.EXTRA_STREAM, mPrefs.mediaUri);
            if (mPrefs.mediaType == null)
                shareIntent.setType("video/*");
            else
                shareIntent.setType(mPrefs.mediaType);
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            // Start without intent chooser to allow any target to be set as default
            startActivity(shareIntent);

            return true;
        });

        if (Build.VERSION.SDK_INT >= 35) {
            getWindow().setNavigationBarContrastEnforced(false);
        }

        controlView = playerView.findViewById(R.id.exo_controller);
        // Tablets: "ends 5:42 PM" next to the time, in the middle of the dock's button row
        controlView.setProgressUpdateListener((position, bufferedPosition) -> updateEndsAt(position));
        controlView.setOnApplyWindowInsetsListener((view, windowInsets) -> {
            if (windowInsets != null) {
                if (Build.VERSION.SDK_INT >= 31) {
                    boolean visibleBars = windowInsets.isVisible(WindowInsets.Type.statusBars());
                    if (visibleBars && !controllerVisible) {
                        playerView.postDelayed(barsHider, 2500);
                    } else {
                        playerView.removeCallbacks(barsHider);
                    }
                }

                int insetLeft = windowInsets.getSystemWindowInsetLeft();
                int insetRight = windowInsets.getSystemWindowInsetRight();

                int paddingLeft = 0;
                int marginLeft = insetLeft;

                int paddingRight = 0;
                int marginRight = insetRight;

                if (Build.VERSION.SDK_INT >= 28 && windowInsets.getDisplayCutout() != null) {
                    if (windowInsets.getDisplayCutout().getSafeInsetLeft() == insetLeft) {
                        paddingLeft = insetLeft;
                        marginLeft = 0;
                    }
                    if (windowInsets.getDisplayCutout().getSafeInsetRight() == insetRight) {
                        paddingRight = insetRight;
                        marginRight = 0;
                    }
                }

                int navigationInsetBottom = 0;

                if (Build.VERSION.SDK_INT >= 35) {
                    final int left = windowInsets.getInsets(WindowInsets.Type.navigationBars()).left;
                    final int right = windowInsets.getInsets(WindowInsets.Type.navigationBars()).right;

                    final View exoTop = findViewById(R.id.exo_top);
                    exoTop.getLayoutParams().height = windowInsets.getSystemWindowInsetTop();
                    Utils.setViewMargins(exoTop, left, 0, right, 0);

                    findViewById(R.id.exo_left).getLayoutParams().width = left;
                    findViewById(R.id.exo_right).getLayoutParams().width = right;

                    navigationInsetBottom = windowInsets.getSystemWindowInsetBottom();
                } else {
                    view.setPadding(0, windowInsets.getSystemWindowInsetTop(),0, windowInsets.getSystemWindowInsetBottom());
                }

                // (the same padding on both sides, so the title is centred on the screen)
                final int titleSide = Math.max(paddingLeft, paddingRight) + titleViewPaddingHorizontal;
                Utils.setViewParams(titleView, titleSide, titleViewPaddingVertical, titleSide, titleViewPaddingVertical,
                        marginLeft, windowInsets.getSystemWindowInsetTop(), marginRight, 0);
                windowInsetTop = windowInsets.getSystemWindowInsetTop();
                Utils.setViewMargins(backButton, marginLeft + paddingLeft + Utils.dpToPx(8),
                        windowInsets.getSystemWindowInsetTop() + Utils.dpToPx(4), 0, 0);

                // Floating dock: clear of system bars and cutouts, on tablets also of the grip zones
                dockInsetLeft = insetLeft;
                dockInsetRight = insetRight;
                dockInsetBottom = navigationInsetBottom;
                layoutDock();

                Utils.setViewMargins(findViewById(R.id.exo_error_message), 0, windowInsets.getSystemWindowInsetTop() / 2, 0, getResources().getDimensionPixelSize(R.dimen.exo_error_message_margin_bottom) + windowInsets.getSystemWindowInsetBottom() / 2);

                windowInsets.consumeSystemWindowInsets();
            }
            return windowInsets;
        });
        timeBar.addListener(new TimeBar.OnScrubListener() {
            @Override
            public void onScrubStart(@NonNull TimeBar bar, long position) {
                showScrubBubble(position);
            }

            @Override
            public void onScrubMove(@NonNull TimeBar bar, long position) {
                showScrubBubble(position);
            }

            @Override
            public void onScrubStop(@NonNull TimeBar bar, long position, boolean canceled) {
                if (scrubBubble != null) {
                    scrubBubble.animate().alpha(0f).setDuration(150).start();
                }
            }
        });
        timeBar.setAdMarkerColor(Color.argb(0x00, 0xFF, 0xFF, 0xFF));
        timeBar.setPlayedAdMarkerColor(Color.argb(0x98, 0xFF, 0xFF, 0xFF));

        try {
            CustomDefaultTrackNameProvider customDefaultTrackNameProvider = new CustomDefaultTrackNameProvider(getResources());
            final Field field = PlayerControlView.class.getDeclaredField("trackNameProvider");
            field.setAccessible(true);
            field.set(controlView, customDefaultTrackNameProvider);
        } catch (NoSuchFieldException | IllegalAccessException e) {
            e.printStackTrace();
        }

        findViewById(R.id.delete).setOnClickListener(view -> askDeleteMedia());

        findViewById(R.id.next).setOnClickListener(view -> {
            if (!isTvBox && mPrefs.askScope) {
                askForScope(false, true);
            } else {
                skipToNext();
            }
        });

        exoPlayPause.setOnClickListener(view -> dispatchPlayPause());
        styleCenterControls();
        // The dock's side margins depend on the width (rotation, split screen)
        controlView.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right - left != oldRight - oldLeft) {
                v.post(this::layoutDock);
            }
        });

        // Prevent double tap actions in controller
        findViewById(R.id.exo_bottom_bar).setOnTouchListener((v, event) -> true);
        //titleView.setOnTouchListener((v, event) -> true);

        playerListener = new PlayerListener();

        mBrightnessControl = new BrightnessControl(this);
        // (the brightness set by swiping, only when swiping for brightness is on)
        if (mPrefs.swipeBrightnessVolume && mPrefs.brightness >= 0) {
            mBrightnessControl.currentBrightnessLevel = mPrefs.brightness;
            mBrightnessControl.setScreenBrightness(mBrightnessControl.levelToBrightness(mBrightnessControl.currentBrightnessLevel));
        }
        playerView.setBrightnessControl(mBrightnessControl);

        final LinearLayout exoBasicControls = playerView.findViewById(R.id.exo_basic_controls);
        final ImageButton exoSubtitle = exoBasicControls.findViewById(R.id.exo_subtitle);
        exoBasicControls.removeView(exoSubtitle);

        exoSettings = exoBasicControls.findViewById(R.id.exo_settings);
        exoBasicControls.removeView(exoSettings);
        final ImageButton exoRepeat = exoBasicControls.findViewById(R.id.exo_repeat_toggle);
        exoBasicControls.removeView(exoRepeat);
        //exoBasicControls.setVisibility(View.GONE);

        exoSubtitle.setOnClickListener(this::showSubtitlePopup);
        exoSubtitleButton = exoSubtitle;
        exoSettings.setOnClickListener(this::showSpeedPopup);
        exoSettings.setOnLongClickListener(view -> {
            //askForScope(false, false);
            Intent intent = new Intent(this, SettingsActivity.class);
            startActivityForResult(intent, REQUEST_SETTINGS);
            return true;
        });

        // Long press: the subtitle style panel (size, colour, background, edge, bold; seen live)
        exoSubtitle.setOnLongClickListener(v -> {
            showSubtitleStylePopup(v);
            return true;
        });

        updateButtons(false);

        final HorizontalScrollView horizontalScrollView = (HorizontalScrollView) getLayoutInflater().inflate(R.layout.controls, null);
        final LinearLayout controls = horizontalScrollView.findViewById(R.id.controls);

        final LinearLayout dockStart = playerView.findViewById(R.id.ncp_dock_start);
        if (dockStart != null && Utils.isLargeUi(this)) {
            // Tablets and TVs: subtitles and open on the left of the dock, the rest on the right
            dockStart.addView(exoSubtitle);
            dockStart.addView(buttonAudio);
            dockStart.addView(buttonOpen);
        } else {
            controls.addView(buttonOpen);
            controls.addView(exoSubtitle);
            controls.addView(buttonAudio);
        }
        controls.addView(buttonVirtualSurround);
        controls.addView(buttonLook);
        controls.addView(buttonAspectRatio);
        if (Utils.isPiPSupported(this) && buttonPiP != null && !isTvBox) {
            controls.addView(buttonPiP);
        }
        if (mPrefs.repeatToggle) {
            controls.addView(exoRepeat);
        }
        if (!isTvBox) {
            controls.addView(buttonRotation);
        }
        controls.addView(exoSettings);

        exoBasicControls.addView(horizontalScrollView);
        // Remote and keyboard: a glass ring behind the focused button, which lifts
        for (ViewGroup group : new ViewGroup[]{dockStart, controls}) {
            if (group == null) {
                continue;
            }
            for (int i = 0; i < group.getChildCount(); i++) {
                addFocusRing(group.getChildAt(i));
            }
        }

        if (Build.VERSION.SDK_INT > 23) {
            horizontalScrollView.setOnScrollChangeListener((view, i, i1, i2, i3) -> resetHideCallbacks());
        }

        playerView.setControllerVisibilityListener(new PlayerView.ControllerVisibilityListener() {
            @Override
            public void onVisibilityChanged(int visibility) {
                if (visibility == View.VISIBLE && pauseScreenShown) {
                    // (shown by the player, not by a touch or a key: those take the pause screen away first)
                    playerView.hideController();
                    return;
                }
                controllerVisible = visibility == View.VISIBLE;
                controllerVisibleFully = playerView.isControllerFullyVisible();
                updateMediaInfoVisibility();
                layoutSkipButton();
                applySubtitlePosition();
                // (any touch shows the controls: the pause screen waits again)
                if (visibility == View.VISIBLE) {
                    schedulePauseScreen();
                }
                // (the warnings stay: below the stats panel while the controls show, top left otherwise)
                playerView.post(PlayerActivity.this::placeParentalGuide);
                // (again once the dock is laid out, the first time the controls show)
                playerView.post(PlayerActivity.this::applySubtitlePosition);

                if (PlayerActivity.restoreControllerTimeout) {
                    restoreControllerTimeout = false;
                    if (player == null || !player.isPlaying()) {
                        playerView.setControllerShowTimeoutMs(-1);
                    } else {
                        playerView.setControllerShowTimeoutMs(PlayerActivity.CONTROLLER_TIMEOUT);
                    }
                }

                // https://developer.android.com/training/system-ui/immersive
                Utils.toggleSystemUi(PlayerActivity.this, playerView, visibility == View.VISIBLE);
                if (visibility == View.VISIBLE) {
                    // Because when using dpad controls, focus resets to first item in bottom controls bar
                    findViewById(R.id.exo_play_pause).requestFocus();
                }

                if (controllerVisible && playerView.isControllerFullyVisible()) {
                    if (mPrefs.firstRun) {
                        TapTargetView.showFor(PlayerActivity.this,
                                TapTarget.forView(buttonOpen, getString(R.string.onboarding_open_title), getString(R.string.onboarding_open_description))
                                        .outerCircleColor(R.color.green)
                                        .targetCircleColor(R.color.white)
                                        .titleTextSize(22)
                                        .titleTextColor(R.color.white)
                                        .descriptionTextSize(14)
                                        .cancelable(true),
                                new TapTargetView.Listener() {
                                    @Override
                                    public void onTargetClick(TapTargetView view) {
                                        super.onTargetClick(view);
                                        buttonOpen.performClick();
                                    }
                                });
                        // TODO: Explain gestures?
                        //  "Use vertical and horizontal gestures to change brightness, volume and seek in video"
                        mPrefs.markFirstRun();
                    }
                    if (errorToShow != null) {
                        showError(errorToShow);
                        errorToShow = null;
                    }
                }
            }
        });

        youTubeOverlay = findViewById(R.id.youtube_overlay);
        // Double tap to seek: a clear glass disc (like the play button) and the amount in a glass pill
        final View seekDisc = youTubeOverlay.findViewById(R.id.ncp_seek_disc);
        if (seekDisc != null) {
            seekDisc.setBackground(LiquidGlassDrawable.clear(this, GlassDrawable.SHAPE_OVAL, 0));
        }
        final View seekSeconds = youTubeOverlay.findViewById(R.id.tv_seconds);
        if (seekSeconds != null) {
            seekSeconds.setBackground(LiquidGlassDrawable.regular(this, GlassDrawable.SHAPE_CAPSULE, 0));
        }
        youTubeOverlay.performListener(new YouTubeOverlay.PerformListener() {
            @Override
            public void onAnimationStart() {
                youTubeOverlay.setAlpha(1.0f);
                youTubeOverlay.setVisibility(View.VISIBLE);
            }

            @Override
            public void onAnimationEnd() {
                youTubeOverlay.animate()
                        .alpha(0.0f)
                        .setDuration(300)
                        .setListener(new AnimatorListenerAdapter() {
                            @Override
                            public void onAnimationEnd(Animator animation) {
                                youTubeOverlay.setVisibility(View.GONE);
                                youTubeOverlay.setAlpha(1.0f);
                            }
                        });
            }
        });

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (useMediaStore()) {
                Utils.scanMediaStorage(this);
            }
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        alive = true;
        if (!(isTvBox && Build.VERSION.SDK_INT >= 31)) {
            updateSubtitleStyle(this);
        }
        if (Build.VERSION.SDK_INT >= 31) {
            playerView.removeCallbacks(barsHider);
            Utils.toggleSystemUi(this, playerView, true);
        }
        initializePlayer();
        showResumeStill();
        updateButtonRotation();
        if (together != null) {
            together.resume();
        }
        if (pendingInvite != null) {
            final com.brouken.player.together.Room.Invite invite = pendingInvite;
            pendingInvite = null;
            joinRoom(invite.code, invite.password);
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        restorePlayStateAllowed = true;
        if (isTvBox && Build.VERSION.SDK_INT >= 31) {
            updateSubtitleStyle(this);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        captureResumeStill();
        savePlayer();
        // Where the frame of the still is (not where the sound is, a few frames on): coming back, the
        // video then starts on the very frame the still shows, and taking it away changes nothing
        if (stillPositionMs != C.TIME_UNSET && haveMedia && player != null && player.isCurrentMediaItemSeekable()) {
            mPrefs.updatePosition(stillPositionMs);
            rememberForApp(stillPositionMs);
        }
        if (player != null && haveMedia && player.isCurrentMediaItemSeekable()) {
            recordForWidget(stillPositionMs != C.TIME_UNSET ? stillPositionMs : player.getCurrentPosition());
        }
        stillPositionMs = C.TIME_UNSET;
    }

    /**
     * A small frame of the video for the video widget (Prism Player's own media session has no picture):
     * while it plays, now and then, and as it pauses; only with a video widget on the home screen. It's
     * also the widget's Continue watching picture (an HDR video has no other: its still isn't kept).
     */
    private final Runnable widgetFrame = this::captureWidgetFrame;

    private void captureWidgetFrame() {
        playerView.removeCallbacks(widgetFrame);
        if (player == null || player.getVideoFormat() == null || !frameRendered
                || !com.brouken.player.widget.PrismWidgets.present(this, com.brouken.player.widget.PrismWidgets.VIDEO)) {
            return;
        }
        if (player.isPlaying()) {
            playerView.postDelayed(widgetFrame, 60_000);
        }
        final View view = playerView.getVideoSurfaceView();
        if (!(view instanceof android.view.SurfaceView) || view.getWidth() <= 0 || view.getHeight() <= 0) {
            return;
        }
        final android.view.SurfaceView surface = (android.view.SurfaceView) view;
        if (surface.getHolder().getSurface() == null || !surface.getHolder().getSurface().isValid()) {
            return;
        }
        final int width = Math.min(640, view.getWidth());
        final int height = Math.max(16, Math.round(view.getHeight() * (width / (float) view.getWidth())));
        final android.graphics.Bitmap bitmap;
        try {
            bitmap = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888);
        } catch (OutOfMemoryError e) {
            return;
        }
        final String key = widgetKey();
        try {
            android.view.PixelCopy.request(surface, bitmap, result -> {
                if (result != android.view.PixelCopy.SUCCESS) {
                    return;
                }
                com.brouken.player.widget.LiveFrame.set(bitmap);
                if (key != null) {
                    com.brouken.player.widget.WatchHistory.saveStill(getApplicationContext(), key, bitmap);
                }
                com.brouken.player.widget.PrismWidgets.refresh(this, com.brouken.player.widget.PrismWidgets.VIDEO);
            }, new android.os.Handler(android.os.Looper.getMainLooper()));
        } catch (IllegalArgumentException ignored) {
        }
    }

    /** The app that opened the video playing (Nuvio...), or null: the video widget opens it again. */
    @Nullable
    private String launchedBy;

    @Nullable
    private String referrerPackage(Intent intent) {
        Uri referrer = null;
        try {
            final Object extra = intent.getParcelableExtra(Intent.EXTRA_REFERRER);
            if (extra instanceof Uri) {
                referrer = (Uri) extra;
            }
            if (referrer == null && intent == getIntent()) {
                referrer = getReferrer();
            }
        } catch (RuntimeException ignored) {
        }
        if (referrer == null || !"android-app".equals(referrer.getScheme()) || getPackageName().equals(referrer.getHost())) {
            return null;
        }
        return referrer.getHost();
    }

    /** What the video widget knows this video by (see widget/WatchHistory). */
    @Nullable
    private String widgetKey() {
        if (apiAccess || apiAccessPartial) {
            return appResumeKey();
        }
        return mPrefs.mediaUri != null ? mPrefs.mediaUri.toString() : null;
    }

    /** The video widget's Continue watching: this video and where it's left. */
    private void recordForWidget(long positionMs) {
        final String key = widgetKey();
        if (key == null || mPrefs.mediaUri == null) {
            return;
        }
        final boolean app = apiAccess || apiAccessPartial;
        String title = null;
        String detail = null;
        if (mediaTitle != null && !mediaTitle.title.isEmpty()) {
            title = mediaTitle.title;
            if (apiSeason > 0 && apiEpisode > 0) {
                detail = "S" + apiSeason + " E" + apiEpisode;
            } else if (mediaTitle.episode != null) {
                detail = mediaTitle.episode.replaceAll("(?i)^s0*(\\d+)e0*(\\d+).*$", "S$1 E$2");
            } else {
                detail = mediaTitle.year;
            }
        } else if (apiTitle != null) {
            title = apiTitle;
        } else {
            title = mPrefs.mediaUri.getLastPathSegment();
        }
        if (title == null || title.isEmpty()) {
            return;
        }
        final long duration = player.getDuration() == C.TIME_UNSET ? 0L : player.getDuration();
        com.brouken.player.widget.WatchHistory.record(this, new com.brouken.player.widget.WatchHistory.Entry(
                key, title, detail, positionMs, duration, !app, app ? launchedBy : null));
    }

    // ---- Coming back to the app: the frame it left on, until the video shows again (instead of black)

    @Nullable
    private android.graphics.Bitmap resumeBitmap;
    @Nullable
    private Uri resumeBitmapUri;
    @Nullable
    private ImageView resumeStill;
    @Nullable
    private android.graphics.Bitmap resumeStillBitmap;
    private final Runnable resumeStillTimeout = this::hideResumeStill;

    /** The position of the frame in the still being taken, or {@link C#TIME_UNSET}. */
    private long stillPositionMs = C.TIME_UNSET;

    // The last frames of the video and when each went on screen (System.nanoTime), written as they're
    // released: which frame is on screen now
    private final Object shownFrameLock = new Object();
    private final long[] shownFramePts = new long[8];
    private final long[] shownFrameAt = new long[8];
    private int shownFrameNext;
    /** Coming back with a still: the still stays until the video shows its frame (or plays). */
    private volatile long stillTargetUs = C.TIME_UNSET;
    private volatile boolean videoPlaying;
    private final Runnable stillReached = this::hideResumeStill;

    /** {@link #glassVideoShown} is waiting to run (posted once, never pushed back). */
    private final java.util.concurrent.atomic.AtomicBoolean glassSignalPosted = new java.util.concurrent.atomic.AtomicBoolean();

    private final Runnable glassVideoShown = () -> {
        glassSignalPosted.set(false);
        final GlassBackdrop backdrop = GlassBackdrop.current();
        if (backdrop != null) {
            backdrop.videoFrameShown();
        }
    };

    /** (playback thread) */
    private void onVideoFrameShown(long presentationTimeUs, long releaseTimeNs) {
        // The glass copies the video from when its frame is on screen (a frame later, to be sure)
        final GlassBackdrop backdrop = GlassBackdrop.current();
        if (backdrop != null && !backdrop.isVideoShown()) {
            final long waitMs = Math.max(0L, Math.min(500L, (releaseTimeNs - System.nanoTime()) / 1_000_000L));
            // (once: reposting it on every frame, as before, pushed it back for as long as the video
            // played, so the glass and the ambient light got no copies at all while it played)
            if (glassSignalPosted.compareAndSet(false, true)) {
                playerView.postDelayed(glassVideoShown, waitMs + 40);
            }
        }
        synchronized (shownFrameLock) {
            shownFramePts[shownFrameNext] = presentationTimeUs;
            shownFrameAt[shownFrameNext] = releaseTimeNs;
            shownFrameNext = (shownFrameNext + 1) % shownFramePts.length;
        }
        final long target = stillTargetUs;
        // Not on a frame before it (the key frame a seek decodes from can be shown first): the
        // picture would step back and then forward
        if (target != C.TIME_UNSET && (presentationTimeUs >= target || videoPlaying)) {
            stillTargetUs = C.TIME_UNSET;
            final long waitMs = Math.max(0L, Math.min(500L, (releaseTimeNs - System.nanoTime()) / 1_000_000L));
            playerView.postDelayed(stillReached, waitMs);
        }
    }

    /** The position of the frame on screen now, or {@link C#TIME_UNSET} if it isn't known. */
    private long shownFramePositionMs() {
        if (player == null) {
            return C.TIME_UNSET;
        }
        final long now = System.nanoTime();
        long pts = C.TIME_UNSET;
        long at = 0;
        synchronized (shownFrameLock) {
            for (int i = 0; i < shownFrameAt.length; i++) {
                if (shownFrameAt[i] != 0 && shownFrameAt[i] - now <= 0 && (pts == C.TIME_UNSET || shownFrameAt[i] - at > 0)) {
                    pts = shownFramePts[i];
                    at = shownFrameAt[i];
                }
            }
        }
        if (pts == C.TIME_UNSET || pts < 0) {
            return C.TIME_UNSET;
        }
        final long ms = pts / 1000;
        // (a frame from another timeline, or long ago: no)
        return Math.abs(ms - player.getCurrentPosition()) < 1500 ? ms : C.TIME_UNSET;
    }

    /** A copy of the frame on screen (half size), taken as the app leaves the screen. */
    private void captureResumeStill() {
        resumeBitmap = null;
        stillPositionMs = C.TIME_UNSET;
        if (resumeStill != null && resumeStillBitmap != null) {
            // left again before the video came back: the same frame
            resumeBitmap = resumeStillBitmap;
            return;
        }
        if (player == null || player.getVideoFormat() == null || !frameRendered || mPrefs.mediaUri == null
                || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode())) {
            return;
        }
        // Not of HDR video: the copy is in SDR (tone mapped), so coming back the picture would change
        // colour twice (the copy, then the video in HDR again); black until the video is back instead
        if (hdr(player.getVideoFormat())) {
            return;
        }
        final View view = playerView.getVideoSurfaceView();
        if (!(view instanceof android.view.SurfaceView) || view.getWidth() <= 0 || view.getHeight() <= 0) {
            return;
        }
        final android.view.SurfaceView surface = (android.view.SurfaceView) view;
        if (surface.getHolder().getSurface() == null || !surface.getHolder().getSurface().isValid()) {
            return;
        }
        final android.graphics.Bitmap bitmap;
        try {
            bitmap = android.graphics.Bitmap.createBitmap(Math.max(16, view.getWidth() / 2),
                    Math.max(16, view.getHeight() / 2), android.graphics.Bitmap.Config.ARGB_8888);
        } catch (OutOfMemoryError e) {
            return;
        }
        final Uri video = mPrefs.mediaUri;
        stillPositionMs = shownFramePositionMs();
        final String key = widgetKey();
        try {
            android.view.PixelCopy.request(surface, bitmap, result -> {
                if (result == android.view.PixelCopy.SUCCESS) {
                    resumeBitmap = bitmap;
                    resumeBitmapUri = video;
                    // (and for the video widget, the frame it was left on)
                    if (key != null) {
                        com.brouken.player.widget.WatchHistory.saveStill(getApplicationContext(), key, bitmap);
                    }
                }
            }, new android.os.Handler(android.os.Looper.getMainLooper()));
        } catch (IllegalArgumentException ignored) {
        }
    }

    /** Over the (still black) video as it starts again: the frame it was left on. */
    private void showResumeStill() {
        final android.graphics.Bitmap bitmap = resumeBitmap;
        resumeBitmap = null;
        if (bitmap == null || mPrefs.mediaUri == null || !mPrefs.mediaUri.equals(resumeBitmapUri)) {
            return;
        }
        final ViewGroup frame = playerView.findViewById(androidx.media3.ui.R.id.exo_content_frame);
        if (frame == null) {
            return;
        }
        hideResumeStill();
        final ImageView still = new ImageView(this);
        still.setScaleType(ImageView.ScaleType.FIT_XY);
        still.setImageBitmap(bitmap);
        final View surface = playerView.getVideoSurfaceView();
        if (surface != null) {
            // same zoom as the video
            still.setScaleX(surface.getScaleX());
            still.setScaleY(surface.getScaleY());
        }
        // just above the video and its black shutter, under the subtitles and the loading indicator
        final View shutter = frame.findViewById(androidx.media3.ui.R.id.exo_shutter);
        final int index = shutter != null && shutter.getParent() == frame ? frame.indexOfChild(shutter) + 1
                : (surface != null && surface.getParent() == frame ? frame.indexOfChild(surface) + 1 : 0);
        frame.addView(still, index, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        resumeStill = still;
        resumeStillBitmap = bitmap;
        stillTargetUs = Math.max(0L, mPrefs.getPosition()) * 1000L - 500L;
        // the glass sees the same picture meanwhile
        final GlassBackdrop backdrop = GlassBackdrop.current();
        if (backdrop != null) {
            backdrop.hold(resumeStillTimeout, bitmap);
        }
        // in case the video doesn't come back (an error), not for ever
        playerView.postDelayed(resumeStillTimeout, 8000);
    }

    private void hideResumeStill() {
        playerView.removeCallbacks(resumeStillTimeout);
        playerView.removeCallbacks(stillReached);
        stillTargetUs = C.TIME_UNSET;
        final ImageView still = resumeStill;
        resumeStill = null;
        resumeStillBitmap = null;
        if (still == null) {
            return;
        }
        final GlassBackdrop backdrop = GlassBackdrop.current();
        if (backdrop != null) {
            backdrop.release(resumeStillTimeout);
        }
        still.animate().alpha(0f).setDuration(180).withEndAction(() -> {
            if (still.getParent() instanceof ViewGroup) {
                ((ViewGroup) still.getParent()).removeView(still);
            }
            still.setImageDrawable(null);
        }).start();
    }

    @Override
    public void onStop() {
        super.onStop();
        alive = false;
        // The app that opened a playlist hears where things are (Home, screen off), when it asked to
        if (playlist != null && !isChangingConfigurations()) {
            sendPlaylistReport(playlistEndBy());
        }
        if (together != null) {
            together.suspend();
        }
        if (Build.VERSION.SDK_INT >= 31) {
            playerView.removeCallbacks(barsHider);
        }
        playerView.setCustomErrorMessage(null);
        releasePlayer(false);
        // (copies being made are dropped; the last one stays for the glass, the frame it comes back on)
        final GlassBackdrop backdrop = GlassBackdrop.current();
        if (backdrop != null) {
            backdrop.retire();
        }
    }

    @SuppressLint("GestureBackNavigation")
    @Override
    public void onBackPressed() {
        restorePlayStateAllowed = false;
        super.onBackPressed();
    }

    @Override
    public void finish() {
        if (playlist != null && !playlist.mx && !playlist.local) {
            notePlaylistPosition();
            final String endBy = playlistEndBy();
            setResult(Activity.RESULT_OK, playlistResult(endBy));
            sendPlaylistReport(endBy);
            playerView.removeCallbacks(playlistReportTick);
            super.finish();
            return;
        }
        if (intentReturnResult) {
            Intent intent = new Intent("com.mxtech.intent.result.VIEW");
            intent.putExtra(API_END_BY, playbackFinished ? "playback_completion" : "user");
            if (!playbackFinished) {
                if (player != null) {
                    long duration = player.getDuration();
                    if (duration != C.TIME_UNSET) {
                        intent.putExtra(API_DURATION, (int) player.getDuration());
                    }
                    if (player.isCurrentMediaItemSeekable()) {
                        if (mPrefs.persistentMode) {
                            intent.putExtra(API_POSITION, (int) mPrefs.nonPersitentPosition);
                        } else {
                            intent.putExtra(API_POSITION, (int) player.getCurrentPosition());
                        }
                    }
                }
            }
            setResult(Activity.RESULT_OK, intent);
        }

        super.finish();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);

        if (intent != null) {
            final String action = intent.getAction();
            final String type = intent.getType();
            final Uri uri = intent.getData();

            // A watch-together invite: join, and the room says what to play
            final com.brouken.player.together.Room.Invite invite = Intent.ACTION_VIEW.equals(action)
                    ? com.brouken.player.together.Room.inviteFrom(uri) : null;
            final boolean playlistOnly = uri == null && intent.getExtras() != null
                    && intent.getExtras().get("playlist") instanceof Bundle;
            if (invite != null) {
                joinRoom(invite.code, invite.password);
            } else if (Intent.ACTION_VIEW.equals(action) && uri != null && SubtitleUtils.isSubtitle(uri, type)) {
                handleSubtitles(uri);
                focusPlay = true;
                initializePlayer();
            } else if (Intent.ACTION_VIEW.equals(action) && (uri != null || playlistOnly)) {
                // A new video (or list) replaces this one: the old session's report goes to the old
                // callback, and a room this device was in is left unless the room itself sent it
                if (playlist != null) {
                    sendPlaylistReport(playlistEndBy());
                }
                if (!applyingRoomMedia && together != null && together.isActive()) {
                    together.leave();
                }
                releasePlayer();
                if (uri != null) {
                    handleViewIntent(intent);
                } else {
                    resetApiAccess();
                    sessionIntent = intent;
                    final com.brouken.player.playlist.Playlist launched =
                            com.brouken.player.playlist.Playlist.from(intent.getExtras(), null);
                    if (launched != null) {
                        startPlaylist(launched, 0);
                    }
                }
                focusPlay = true;
                initializePlayer();
            } else if (Intent.ACTION_SEND.equals(action) && "text/plain".equals(type)) {
                String text = intent.getStringExtra(Intent.EXTRA_TEXT);
                if (text != null) {
                    final Uri parsedUri = Uri.parse(text);
                    if (parsedUri.isAbsolute()) {
                        mPrefs.updateMedia(this, parsedUri, null);
                        focusPlay = true;
                        initializePlayer();
                    }
                }
            }
        }
    }

    private static boolean isOkKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER || keyCode == KeyEvent.KEYCODE_BUTTON_A;
    }

    @SuppressLint("GestureBackNavigation")
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        // Remote: the Info (or Guide) button shows the details screen right away, playing or paused,
        // and closes it again
        if (isInfoKey(keyCode)) {
            if (event.getRepeatCount() == 0) {
                if (pauseScreen != null && pauseScreen.getVisibility() == View.VISIBLE && pauseScreenShown) {
                    hidePauseScreen();
                } else {
                    showPauseScreen(true);
                }
            }
            return true;
        }
        // Remote: OK while the skip pill shows (controls hidden) does what it says: skip, undo, cancel
        if (isOkKey(keyCode) && skipButton != null && skipButton.getVisibility() == View.VISIBLE
                && pillState != PILL_NONE && !controllerVisibleFully) {
            onSkipPillClick();
            return true;
        }
        // Remote on the pause screen: OK plays (below), Back or the arrows bring the controls back
        if (pauseScreen != null && pauseScreen.getVisibility() == View.VISIBLE && !isOkKey(keyCode)
                && keyCode != KeyEvent.KEYCODE_MEDIA_PLAY && keyCode != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                && keyCode != KeyEvent.KEYCODE_MEDIA_PAUSE && keyCode != KeyEvent.KEYCODE_VOLUME_UP
                && keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) {
            hidePauseScreen();
            playerView.showController();
            return true;
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_BUTTON_SELECT:
                if (player == null)
                    break;
                if (keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE) {
                    player.pause();
                } else if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY) {
                    player.play();
                } else if (player.isPlaying()) {
                    player.pause();
                } else {
                    player.play();
                }
                return true;
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
                Utils.adjustVolume(this, mAudioManager, playerView, keyCode == KeyEvent.KEYCODE_VOLUME_UP, event.getRepeatCount() == 0, true);
                return true;
            case KeyEvent.KEYCODE_BUTTON_START:
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_SPACE:
                if (player == null)
                    break;
                if (!controllerVisibleFully) {
                    if (player.isPlaying()) {
                        player.pause();
                    } else {
                        player.play();
                    }
                    return true;
                }
                break;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_BUTTON_L2:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                if (!controllerVisibleFully || keyCode == KeyEvent.KEYCODE_MEDIA_REWIND) {
                    if (player == null)
                        break;
                    playerView.removeCallbacks(playerView.textClearRunnable);
                    long pos = player.getCurrentPosition();
                    if (playerView.keySeekStart == -1) {
                        playerView.keySeekStart = pos;
                    }
                    long seekTo = keySeekTarget(event, pos) - keySeekStep(event);
                    if (seekTo < 0)
                        seekTo = 0;
                    keySeek(event, seekTo, SeekParameters.PREVIOUS_SYNC);
                    final String message = Utils.formatMilisSign(seekTo - playerView.keySeekStart) + "\n" + Utils.formatMilis(seekTo);
                    playerView.setCustomErrorMessage(message);
                    return true;
                }
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_BUTTON_R2:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                if (!controllerVisibleFully || keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) {
                    if (player == null)
                        break;
                    playerView.removeCallbacks(playerView.textClearRunnable);
                    long pos = player.getCurrentPosition();
                    if (playerView.keySeekStart == -1) {
                        playerView.keySeekStart = pos;
                    }
                    long seekTo = keySeekTarget(event, pos) + keySeekStep(event);
                    long seekMax = player.getDuration();
                    if (seekMax != C.TIME_UNSET && seekTo > seekMax)
                        seekTo = seekMax;
                    keySeek(event, seekTo, SeekParameters.NEXT_SYNC);
                    final String message = Utils.formatMilisSign(seekTo - playerView.keySeekStart) + "\n" + Utils.formatMilis(seekTo);
                    playerView.setCustomErrorMessage(message);
                    return true;
                }
                break;
            case KeyEvent.KEYCODE_BACK:
                if (isTvBox) {
                    // Back closes the controls first (playing or paused), then leaves
                    if (controllerVisible && player != null) {
                        playerView.hideController();
                        return true;
                    } else if (mPrefs.backTwice && player != null
                            && android.os.SystemClock.uptimeMillis() - lastBackPress > 2500) {
                        // A second press leaves (a single one is easily pressed by mistake)
                        lastBackPress = android.os.SystemClock.uptimeMillis();
                        showNotice(getString(R.string.back_again));
                        return true;
                    } else {
                        onBackPressed();
                    }
                }
                break;
            case KeyEvent.KEYCODE_UNKNOWN:
                return super.onKeyDown(keyCode, event);
            default:
                if (!controllerVisibleFully) {
                    playerView.showController();
                    return true;
                }
                break;
        }
        return super.onKeyDown(keyCode, event);
    }

    // ---- Remote: Left/Right seek 10 s a press; held, faster and faster (2, then 5, then 15 s a repeat),
    // seeking at most 4 times a second (the position shown moves on in between)

    private long lastBackPress;
    private long keySeekHeldTarget = Long.MIN_VALUE;
    private long keySeekPending = Long.MIN_VALUE;
    private long lastKeySeek;

    private long keySeekTarget(KeyEvent event, long position) {
        return event.getRepeatCount() > 0 && keySeekHeldTarget != Long.MIN_VALUE ? keySeekHeldTarget : position;
    }

    private static long keySeekStep(KeyEvent event) {
        if (event.getRepeatCount() == 0) {
            return 10_000;
        }
        final long held = event.getEventTime() - event.getDownTime();
        final long step = held < 2000 ? 2_000 : held < 5000 ? 5_000 : 15_000;
        // (a short video isn't crossed in a blink: at most 1/120 of it a repeat)
        final long duration = player != null ? player.getDuration() : C.TIME_UNSET;
        return duration == C.TIME_UNSET || duration <= 0 ? step : Math.min(step, Math.max(1_000, duration / 120));
    }

    private void keySeek(KeyEvent event, long seekTo, SeekParameters parameters) {
        keySeekHeldTarget = seekTo;
        final long now = android.os.SystemClock.uptimeMillis();
        if (event.getRepeatCount() == 0 || now - lastKeySeek >= 250) {
            // (on a key frame: quick)
            player.setSeekParameters(parameters);
            player.seekTo(seekTo);
            lastKeySeek = now;
            keySeekPending = Long.MIN_VALUE;
        } else {
            keySeekPending = seekTo;
        }
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
                playerView.postDelayed(playerView.textClearRunnable, CustomPlayerView.MESSAGE_TIMEOUT_KEY);
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_BUTTON_L2:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_BUTTON_R2:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                // (held: the last position, which was only shown)
                if (keySeekPending != Long.MIN_VALUE && player != null) {
                    player.seekTo(keySeekPending);
                }
                keySeekPending = Long.MIN_VALUE;
                keySeekHeldTarget = Long.MIN_VALUE;
                if (!isScrubbing) {
                    playerView.postDelayed(playerView.textClearRunnable, 1000);
                }
                break;
        }
        return super.onKeyUp(keyCode, event);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (pauseScreenShown && event.getAction() == KeyEvent.ACTION_DOWN && !isInfoKey(event.getKeyCode())
                && event.getKeyCode() != KeyEvent.KEYCODE_VOLUME_UP && event.getKeyCode() != KeyEvent.KEYCODE_VOLUME_DOWN) {
            // a key on the pause screen may bring the controls back (see onKeyDown)
            pauseScreenShown = false;
        }
        if (isScaling) {
            final int keyCode = event.getKeyCode();
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                switch (keyCode) {
                    case KeyEvent.KEYCODE_DPAD_UP:
                        scale(true);
                        break;
                    case KeyEvent.KEYCODE_DPAD_DOWN:
                        scale(false);
                        break;
                }
            } else if (event.getAction() == KeyEvent.ACTION_UP) {
                switch (keyCode) {
                    case KeyEvent.KEYCODE_DPAD_UP:
                    case KeyEvent.KEYCODE_DPAD_DOWN:
                        break;
                    default:
                        if (isScaleStarting) {
                            isScaleStarting = false;
                        } else {
                            scaleEnd();
                        }
                }
            }
            return true;
        }

        if (isTvBox && !controllerVisibleFully) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                onKeyDown(event.getKeyCode(), event);
            } else if (event.getAction() == KeyEvent.ACTION_UP) {
                onKeyUp(event.getKeyCode(), event);
            }
            return true;
        } else {
            return super.dispatchKeyEvent(event);
        }
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        if (0 != (event.getSource() & InputDevice.SOURCE_CLASS_POINTER)) {
            switch (event.getAction()) {
                case MotionEvent.ACTION_SCROLL:
                    final float value = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
                    Utils.adjustVolume(this, mAudioManager, playerView, value > 0.0f, Math.abs(value) > 1.0f, true);
                    return true;
            }
        } else if ((event.getSource() & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK &&
                event.getAction() == MotionEvent.ACTION_MOVE) {
            // TODO: This somehow works, but it would use better filtering
            float value = event.getAxisValue(MotionEvent.AXIS_RZ);
            for (int i = 0; i < event.getHistorySize(); i++) {
                float historical = event.getHistoricalAxisValue(MotionEvent.AXIS_RZ, i);
                if (Math.abs(historical) > value) {
                    value = historical;
                }
            }
            if (Math.abs(value) == 1.0f) {
                Utils.adjustVolume(this, mAudioManager, playerView, value < 0, true, true);
            }
        }
        return super.onGenericMotionEvent(event);
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, Configuration newConfig) {
        if (isInPictureInPictureMode) {
            playerView.removeCallbacks(widgetFrame);
            playerView.postDelayed(widgetFrame, 600);
        }
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);

        if (isInPictureInPictureMode) {
            // On Android TV it is required to hide controller in this PIP change callback
            playerView.hideController();
            setSubtitleTextSizePiP();
            playerView.setScale(1.f);
            mReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (intent == null || !ACTION_MEDIA_CONTROL.equals(intent.getAction()) || player == null) {
                        return;
                    }

                    switch (intent.getIntExtra(EXTRA_CONTROL_TYPE, 0)) {
                        case CONTROL_TYPE_PLAY:
                            player.play();
                            break;
                        case CONTROL_TYPE_PAUSE:
                            player.pause();
                            break;
                        case CONTROL_TYPE_BACK:
                            player.seekBack();
                            break;
                        case CONTROL_TYPE_FORWARD:
                            player.seekForward();
                            break;
                    }
                }
            };
            ContextCompat.registerReceiver(this, mReceiver, new IntentFilter(ACTION_MEDIA_CONTROL), ContextCompat.RECEIVER_EXPORTED);
        } else {
            setSubtitleTextSize();
            if (mPrefs.resizeMode == AspectRatioFrameLayout.RESIZE_MODE_ZOOM) {
                playerView.setScale(mPrefs.scale);
            }
            if (mReceiver != null) {
                unregisterReceiver(mReceiver);
                mReceiver = null;
            }
            playerView.setControllerAutoShow(true);
            if (player != null) {
                if (player.isPlaying())
                    Utils.toggleSystemUi(this, playerView, false);
                else
                    playerView.showController();
            }
        }
    }

    void resetApiAccess() {
        apiAccess = false;
        apiAccessPartial = false;
        apiTitle = null;
        apiSubs.clear();
        apiImdbId = null;
        apiTmdbId = null;
        apiSeason = -1;
        apiEpisode = -1;
        skipIntentSource = null;
        playlist = null;
        if (playerView != null) {
            playerView.removeCallbacks(playlistReportTick);
        }
        apiHeaders = new HashMap<>();
        apiLogoUrl = null;
        apiBackgroundUrl = null;
        apiClipStartMs = 0;
        apiClipEndMs = -1;
        mPrefs.setPersistent(true);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        try {
            if (restoreOrientationLock) {
                Settings.System.putInt(getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, 0);
                restoreOrientationLock = false;
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        if (resultCode == RESULT_OK && alive) {
            releasePlayer();
        }

        if (requestCode == REQUEST_CHOOSER_VIDEO || requestCode == REQUEST_CHOOSER_VIDEO_MEDIASTORE) {
            if (resultCode == RESULT_OK) {
                resetApiAccess();
                restorePlayState = false;

                final Uri uri = data.getData();

                if (requestCode == REQUEST_CHOOSER_VIDEO) {
                    boolean uriAlreadyTaken = false;

                    // https://commonsware.com/blog/2020/06/13/count-your-saf-uri-permission-grants.html
                    final ContentResolver contentResolver = getContentResolver();
                    for (UriPermission persistedUri : contentResolver.getPersistedUriPermissions()) {
                        if (persistedUri.getUri().equals(mPrefs.scopeUri)) {
                            continue;
                        } else if (persistedUri.getUri().equals(uri)) {
                            uriAlreadyTaken = true;
                        } else {
                            try {
                                contentResolver.releasePersistableUriPermission(persistedUri.getUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            } catch (SecurityException e) {
                                e.printStackTrace();
                            }
                        }
                    }

                    if (!uriAlreadyTaken && uri != null) {
                        try {
                            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        } catch (SecurityException e) {
                            e.printStackTrace();
                        }
                    }
                }

                mPrefs.setPersistent(true);
                mPrefs.updateMedia(this, uri, data.getType());

                if (requestCode == REQUEST_CHOOSER_VIDEO) {
                    searchSubtitles();
                }
            }
        } else if (requestCode == REQUEST_CHOOSER_SUBTITLE || requestCode == REQUEST_CHOOSER_SUBTITLE_MEDIASTORE) {
            if (resultCode == RESULT_OK) {
                Uri uri = data.getData();

                if (requestCode == REQUEST_CHOOSER_SUBTITLE) {
                    try {
                        getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    } catch (SecurityException e) {
                        e.printStackTrace();
                    }
                }

                handleSubtitles(uri);
            }
        } else if (requestCode == REQUEST_CHOOSER_SCOPE_DIR) {
            if (resultCode == RESULT_OK) {
                final Uri uri = data.getData();
                try {
                    getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                    mPrefs.updateScope(uri);
                    mPrefs.markScopeAsked();
                    searchSubtitles();
                } catch (SecurityException e) {
                    e.printStackTrace();
                }
            }
        } else if (requestCode == REQUEST_SETTINGS) {
            final String oldMdbListKey = mPrefs.mdblistKey;
            final String oldTmdbKey = mPrefs.tmdbKey;
            final boolean oldGlass = mPrefs.glassEffects;
            final boolean oldRatings = mPrefs.pauseRatings;
            final boolean oldLogo = mPrefs.loadingLogo;
            mPrefs.loadUserPreferences();
            updateSubtitleStyle(this);
            if (ambientView != null) {
                setupAmbientLight();
            }
            // (upscaling may have been turned on or off, or another network or quality picked)
            if ("auto".equals(mPrefs.upscale)) {
                upscaleTooSlow = false;
            }
            applyVideoEffects();
            // (night mode and dialogue boost can also be set in the settings)
            AudioEffects.set(mPrefs.nightMode, mPrefs.dialogueBoost);
            // Skipping: marks on or off, the online lookup now allowed
            updateSkipMarks();
            if (mPrefs.skipOnline && titleImdbId == null && mediaTitle != null) {
                titleLookupUri = null;
                startTitleLookup();
            }
            maybeFetchSegmentsOnline();
            if (mPrefs.glassEffects != oldGlass) {
                LiquidGlassDrawable.setEnabled(mPrefs.glassEffects);
                playerView.invalidate();
            }
            if (!mPrefs.mdblistKey.equals(oldMdbListKey) || !mPrefs.tmdbKey.equals(oldTmdbKey) || mPrefs.pauseRatings != oldRatings
                    || mPrefs.loadingLogo != oldLogo) {
                // Logo and ratings again with the new settings
                titleLookupUri = null;
                if (mediaTitle != null) {
                    startTitleLookup();
                }
            }
        } else {
            super.onActivityResult(requestCode, resultCode, data);
        }

        // Init here because onStart won't follow when app was only paused when file chooser was shown
        // (for example pop-up file chooser on tablets)
        if (resultCode == RESULT_OK && alive) {
            initializePlayer();
        }
    }

    private void handleSubtitles(Uri uri) {
        // Convert subtitles to UTF-8 if necessary
        SubtitleUtils.clearCache(this);
        uri = Utils.convertToUTF(this, uri);
        mPrefs.updateSubtitle(uri);
    }

    public void initializePlayer() {
        boolean isNetworkUri = Utils.isSupportedNetworkUri(mPrefs.mediaUri);
        haveMedia = mPrefs.mediaUri != null;

        if (player != null) {
            player.removeListener(playerListener);
            player.clearMediaItems();
            player.release();
            player = null;
        }

        trackSelector = new DefaultTrackSelector(this);
        trackSelector.setParameters(trackSelector.buildUponParameters()
                .setAllowInvalidateSelectionsOnRendererCapabilitiesChange(true));
        if (mPrefs.tunneling) {
            trackSelector.setParameters(trackSelector.buildUponParameters()
                    .setTunnelingEnabled(true)
            );
        }
        switch (mPrefs.languageAudio) {
            case Prefs.TRACK_DEFAULT:
                break;
            case Prefs.TRACK_DEVICE:
                trackSelector.setParameters(trackSelector.buildUponParameters()
                        .setPreferredAudioLanguages(Utils.getDeviceLanguages())
                );
                break;
            default:
                trackSelector.setParameters(trackSelector.buildUponParameters()
                        .setPreferredAudioLanguages(mPrefs.languageAudio2.isEmpty()
                                ? new String[]{mPrefs.languageAudio}
                                : new String[]{mPrefs.languageAudio, mPrefs.languageAudio2})
                );
        }
        final CaptioningManager captioningManager = (CaptioningManager) getSystemService(Context.CAPTIONING_SERVICE);
        if (!captioningManager.isEnabled()) {
            trackSelector.setParameters(trackSelector.buildUponParameters()
                    .setIgnoredTextSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            );
        }
        Locale locale = captioningManager.getLocale();
        if (locale != null) {
            trackSelector.setParameters(trackSelector.buildUponParameters()
                    .setPreferredTextLanguage(locale.getISO3Language())
            );
        }
        // https://github.com/google/ExoPlayer/issues/8571
        DefaultExtractorsFactory defaultExtractorsFactory = new DefaultExtractorsFactory()
                .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ENABLE_HDMV_DTS_AUDIO_STREAMS)
                .setTsExtractorTimestampSearchBytes(1500 * TsExtractor.TS_PACKET_SIZE);
        // Dolby Vision profile 7 -> 8.1 conversion wraps the extractors, see DoviConvertingExtractorsFactory
        // (HDR10+ for devices without Dolby Vision takes precedence over profile 7 -> 8.1)
        final DoviSampleConverter.Mode doviMode = mPrefs.convertDVToHdr10Plus
                ? DoviSampleConverter.Mode.HDR10_PLUS
                : mPrefs.convertDV7ToP81 ? DoviSampleConverter.Mode.PROFILE_8_1 : null;
        // (with no conversion the wrapper only looks for HDR10+ metadata, for the media info panel)
        // (it also measures the bitrates shown in the media info panel)
        // (always: it also reads which audio tracks carry Dolby Atmos, for the Audio panel)
        final ExtractorsFactory baseExtractorsFactory = new DoviConvertingExtractorsFactory(defaultExtractorsFactory, doviMode);
        // Subtitle AutoSync (from Nuvio) also uses the video's built-in subtitles seen while playing
        final ExtractorsFactory extractorsFactory = autoSyncMediaPossible()
                ? com.brouken.player.autosync.SubtitleAutoSync.observeEmbeddedSubtitles(baseExtractorsFactory,
                        mPrefs.mediaUri.toString())
                : baseExtractorsFactory;
        MediaCodecUtil.setMapDV7ToHevc(mPrefs.mapDV7ToHevc);
        // Headphone virtual surround: an audio processor in the audio sink
        unregisterAudioDeviceCallback();
        virtualSurround = mPrefs.virtualSurround
                ? new VirtualSurroundAudioProcessor(this, mPrefs.getVirtualSurroundRoomModel())
                : null;
        if (virtualSurround != null) {
            virtualSurround.setUserBypassed(virtualSurroundBypassed);
            virtualSurround.setDialogueBoost(mPrefs.getVirtualSurroundDialogue());
            // Prefer the multichannel tracks even without a spatializer: they are rendered here
            trackSelector.setParameters(trackSelector.buildUponParameters()
                    .setConstrainAudioChannelCountToDeviceCapabilities(false));
            registerAudioDeviceCallback();
        }
        buttonVirtualSurround.setVisibility(virtualSurround != null ? View.VISIBLE : View.GONE);
        updateButtonVirtualSurround();
        // DoviRenderersFactory: use the Dolby Vision decoder for Dolby Vision content even when it
        // under-reports its capabilities (Media3 1.12 would fall back to plain HEVC)
        final boolean preferAppAudioDecoders = mPrefs.mediaUri != null && mPrefs.mediaUri.equals(audioDecoderFallbackUri);
        @SuppressLint("WrongConstant") RenderersFactory renderersFactory = new DoviRenderersFactory(this, mPrefs.tunneling,
                virtualSurround, preferAppAudioDecoders)
                .setExtensionRendererMode(mPrefs.decoderPriority);

        ExoPlayer.Builder playerBuilder = new ExoPlayer.Builder(this, renderersFactory)
                .setSeekBackIncrementMs(10_000)
                .setSeekForwardIncrementMs(10_000)
                .setTrackSelector(trackSelector);

        // HTTP(S): longer timeouts, redirects between http and https followed (e.g. links that
        // redirect to a download server), user:password@ in the address sent as Basic auth
        final DefaultHttpDataSource.Factory httpDataSourceFactory = new DefaultHttpDataSource.Factory()
                .setConnectTimeoutMs(HTTP_CONNECT_TIMEOUT_MS)
                .setReadTimeoutMs(HTTP_READ_TIMEOUT_MS)
                .setAllowCrossProtocolRedirects(true);
        if (haveMedia && isNetworkUri) {
            if (mPrefs.mediaUri.getScheme().toLowerCase().startsWith("http")) {
                // The headers the app sent (Referer, cookies, a User-Agent of its own…)
                HashMap<String, String> headers = new HashMap<>(apiHeaders);
                String userInfo = mPrefs.mediaUri.getUserInfo();
                if (userInfo != null && userInfo.length() > 0 && userInfo.contains(":")) {
                    headers.put("Authorization", "Basic " + Base64.encodeToString(userInfo.getBytes(), Base64.NO_WRAP));
                }
                for (Map.Entry<String, String> header : new ArrayList<>(headers.entrySet())) {
                    if (header.getKey().equalsIgnoreCase("User-Agent")) {
                        httpDataSourceFactory.setUserAgent(header.getValue());
                        headers.remove(header.getKey());
                    }
                }
                if (!headers.isEmpty()) {
                    httpDataSourceFactory.setDefaultRequestProperties(headers);
                }
            }
        }
        // The stream's real file name, for the Source row: Nuvio sends a clean title and the address
        // often says nothing, but the server names the file (Content-Disposition, or the address it
        // redirects to)
        httpDataSourceFactory.setTransferListener(new androidx.media3.datasource.TransferListener() {
            @Override
            public void onTransferInitializing(androidx.media3.datasource.DataSource source,
                    androidx.media3.datasource.DataSpec dataSpec, boolean isNetwork) {
            }

            @Override
            public void onTransferStart(androidx.media3.datasource.DataSource source,
                    androidx.media3.datasource.DataSpec dataSpec, boolean isNetwork) {
                final Uri media = listenedMediaUri;
                if (media == null || !media.equals(dataSpec.uri)) {
                    return;
                }
                listenedMediaUri = null;
                final Uri finalUri = source.getUri();
                final String name = com.brouken.player.info.StreamName.find(source.getResponseHeaders(),
                        finalUri != null ? finalUri.getLastPathSegment() : null);
                if (name == null) {
                    return;
                }
                runOnUiThread(() -> {
                    if (mPrefs == null || !media.equals(mPrefs.mediaUri)) {
                        return;
                    }
                    streamFileName = name;
                    mediaReleaseName = (mediaReleaseName != null ? mediaReleaseName : "") + " " + name;
                    updateMediaSource();
                    refineTitleFromStream(name);
                });
            }

            @Override
            public void onBytesTransferred(androidx.media3.datasource.DataSource source,
                    androidx.media3.datasource.DataSpec dataSpec, boolean isNetwork, int bytesTransferred) {
            }

            @Override
            public void onTransferEnd(androidx.media3.datasource.DataSource source,
                    androidx.media3.datasource.DataSpec dataSpec, boolean isNetwork) {
            }
        });
        // (external subtitles can be sped up or slowed down, see SubtitleSpeed)
        // Network folders (Just+ Player): dlna://, dav(s):// and torr(s):// are http underneath,
        // rewritten on the way out with the saved place's password; smb:// is read by SmbDataSource
        final androidx.media3.datasource.DataSource.Factory resolvedUpstream =
                new androidx.media3.datasource.ResolvingDataSource.Factory(
                        new DefaultDataSource.Factory(this, httpDataSourceFactory), dataSpec -> {
                            if (DlnaFiles.speaks(dataSpec.uri)) {
                                return dataSpec.buildUpon().setUri(DlnaFiles.media(dataSpec.uri)).build();
                            }
                            final Uri http = TorrFiles.speaks(dataSpec.uri) ? TorrFiles.stream(dataSpec.uri)
                                    : DavFiles.speaks(dataSpec.uri) ? DavFiles.http(dataSpec.uri) : null;
                            if (http == null) {
                                return dataSpec;
                            }
                            final String authorization = NetworkFiles.authorization(this, dataSpec.uri);
                            final androidx.media3.datasource.DataSpec asHttp = dataSpec.buildUpon().setUri(http).build();
                            return authorization == null ? asHttp : asHttp.withAdditionalHeaders(
                                    Collections.singletonMap("Authorization", authorization));
                        });
        final com.brouken.player.subtitle.SubtitleMediaSourceFactory mediaSourceFactory =
                new com.brouken.player.subtitle.SubtitleMediaSourceFactory(
                        new SmbDataSource.Factory(this, resolvedUpstream), extractorsFactory);
        // A dropped piece of a stream is fetched again more times before giving up (3 by default)
        mediaSourceFactory.setLoadErrorHandlingPolicy(
                new androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy(8));
        playerBuilder.setMediaSourceFactory(mediaSourceFactory);

        player = playerBuilder.build();
        // Each video frame as it's about to be shown: the ambient light copies that very frame once
        // it's on screen (not on a timer), so the light changes with the picture
        synchronized (shownFrameLock) {
            java.util.Arrays.fill(shownFrameAt, 0L);
        }
        videoPlaying = false;
        player.setVideoFrameMetadataListener((presentationTimeUs, releaseTimeNs, format, mediaFormat) -> {
            final com.brouken.player.picture.AmbientLightView view = ambientView;
            if (view != null) {
                view.onVideoFrame(releaseTimeNs);
            }
            onVideoFrameShown(presentationTimeUs, releaseTimeNs);
        });

        AudioAttributes audioAttributes = new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build();
        player.setAudioAttributes(audioAttributes, true);

        if (mPrefs.skipSilence) {
            player.setSkipSilenceEnabled(true);
        }

        if (mPrefs.dvDiagnostics) {
            player.addAnalyticsListener(new DoviDiagnostics());
        }

        youTubeOverlay.player(player);
        playerView.setPlayer(player);

        if (mediaSession != null) {
            mediaSession.release();
        }

        if (player.canAdvertiseSession()) {
            try {
                mediaSession = new MediaSession.Builder(this, player).build();
            } catch (IllegalStateException e) {
                e.printStackTrace();
            }
        }

        playerView.setControllerShowTimeoutMs(-1);

        locked = false;

        if (haveMedia) {
            if (isNetworkUri) {
                timeBar.setBufferedColor(DefaultTimeBar.DEFAULT_BUFFERED_COLOR);
            } else {
                // https://github.com/google/ExoPlayer/issues/5765
                timeBar.setBufferedColor(0x33FFFFFF);
            }

            playerView.setResizeMode(mPrefs.resizeMode);

            if (mPrefs.resizeMode == AspectRatioFrameLayout.RESIZE_MODE_ZOOM) {
                playerView.setScale(mPrefs.scale);
            } else {
                playerView.setScale(1.f);
            }
            if (mPrefs.mediaUri != null && mPrefs.mediaUri.equals(pictureUri)) {
                // (coming back to the app: the format picked in the panel for this video)
                applyPicture();
            } else {
                pictureUri = null;
                pictureMode = PICTURE_FIT;
                pictureAspect = 0f;
                pictureZoom = 100;
                playerView.setForcedAspectRatio(0f);
            }
            updatebuttonAspectRatioIcon();

            MediaItem.Builder mediaItemBuilder = new MediaItem.Builder()
                    .setUri(mPrefs.mediaUri)
                    .setMimeType(mPrefs.mediaType);
            if (apiClipStartMs > 0 || apiClipEndMs > 0) {
                // Part of the file as this item (two episodes in one file, say)
                mediaItemBuilder.setClippingConfiguration(new MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(apiClipStartMs)
                        .setEndPositionMs(apiClipEndMs > 0 ? apiClipEndMs : C.TIME_END_OF_SOURCE)
                        .build());
            }
            // Clean title from the release name ("Dune.Part.One.2021.2160p...mkv": "Dune Part One (2021)"),
            // and the source ("UHD Blu-ray Remux · MKV") for the media info panel
            final String fileName = Utils.getFileName(PlayerActivity.this, mPrefs.mediaUri);
            mediaReleaseName = (fileName != null ? fileName : "") + " " + (apiTitle != null ? apiTitle : "");
            mediaFileName = fileName;
            streamFileName = null;
            listenedMediaUri = mPrefs.mediaUri;
            final String rawTitle = apiTitle != null ? apiTitle : fileName;
            mediaTitle = com.brouken.player.info.MediaTitle.parse(rawTitle);
            applyAudioLanguagePreference();
            updateMediaSource();
            startTitleLookup();
            String title = mediaTitle.title.isEmpty() ? rawTitle : mediaTitle.display();
            displayTitle = title;
            if (!mPrefs.mediaUri.equals(subtitleDelayUri)) {
                SubtitleDelayRenderer.setDelayUs(0);
                com.brouken.player.subtitle.SubtitleSpeed.reset();
                subtitleDelayUri = mPrefs.mediaUri;
            }
            if (title != null) {
                final MediaMetadata mediaMetadata = new MediaMetadata.Builder()
                        .setTitle(title)
                        .setDisplayTitle(title)
                        .build();
                mediaItemBuilder.setMediaMetadata(mediaMetadata);
            }
            if (apiAccess && apiSubs.size() > 0) {
                mediaItemBuilder.setSubtitleConfigurations(apiSubs);
            } else if (mPrefs.subtitleUri != null && Utils.fileExists(this, mPrefs.subtitleUri)) {
                MediaItem.SubtitleConfiguration subtitle = SubtitleUtils.buildSubtitle(this, mPrefs.subtitleUri, null, true);
                mediaItemBuilder.setSubtitleConfigurations(Collections.singletonList(subtitle));
            }
            lastMediaItem = mediaItemBuilder.build();
            if (reloadSelectId != null) {
                // A reload was waiting for play: the subtitles are part of the new item already
                pendingSubtitleId = reloadSelectId;
                reloadSelectId = null;
                reloadNotice = null;
            }
            // Started before: resume, start over, or ask once it shows
            decideResume();
            player.setMediaItem(lastMediaItem, mPrefs.getPosition());
            setupVideoEffects();

            try {
                if (loudnessEnhancer != null) {
                    loudnessEnhancer.release();
                }
                loudnessEnhancer = new LoudnessEnhancer(player.getAudioSessionId());
            } catch (Exception e) {
                e.printStackTrace();
            }
            applyVolumeBoost();
            applyAudioDelay();
            AudioEffects.set(mPrefs.nightMode, mPrefs.dialogueBoost);
            AudioEffects.setEq(mPrefs.activeEq());
            AudioEffects.attach(player.getAudioSessionId());
            // (back after leaving the app: the sleep timer goes on)
            if (sleepAt != 0 || sleepAtEnd) {
                playerView.post(sleepTick);
            }
            watchdogReset();
            playerView.removeCallbacks(watchdog);
            playerView.postDelayed(watchdog, 2000);
            playerView.removeCallbacks(playlistReportTick);
            if (playlist != null && playlist.reportIntervalMs > 0) {
                playerView.postDelayed(playlistReportTick, playlist.reportIntervalMs);
            }

            notifyAudioSessionUpdate(true);

            // Another video (the next episode, another one from Nuvio): nothing of it is on screen yet,
            // so its loading shows the title and artwork soon, not a spinner over the last video's picture
            final boolean sameVideo = mPrefs.mediaUri != null && mPrefs.mediaUri.equals(frameRenderedUri);
            if (!sameVideo) {
                frameRendered = false;
                // (and the ambient light doesn't keep the last video's black bars)
                if (ambientView != null) {
                    ambientView.resetBars();
                }
            } else if (resumeBitmap == null || !mPrefs.mediaUri.equals(resumeBitmapUri)) {
                // Coming back to the app (or reloading) with no still of the last frame to show (HDR
                // video has none: it would be in SDR colours): nothing is on screen, so the loading
                // screen shows the title and artwork at once, not black for a while and then a dimmed stall
                frameRendered = false;
            }

            videoLoading = true;

            updateLoading(true);

            if ((mPrefs.getPosition() == 0L || apiAccess || apiAccessPartial) && askResumeAt == C.TIME_UNSET) {
                play = true;
            }

            titleView.setText(titleText());
            titleView.setVisibility(View.VISIBLE);

            updateButtons(true);

            ((DoubleTapPlayerView)playerView).setDoubleTapEnabled(true);

            if (!apiAccess) {
                if (nextUriThread != null) {
                    nextUriThread.interrupt();
                }
                nextUri = null;
                nextUriThread = new Thread(() -> {
                    Uri uri = findNext();
                    if (!Thread.currentThread().isInterrupted()) {
                        nextUri = uri;
                    }
                });
                nextUriThread.start();
            }

            player.setHandleAudioBecomingNoisy(!isTvBox);
//            mediaSession.setActive(true);
        } else {
            playerView.showController();
        }

        player.addListener(playerListener);
        player.prepare();

        if (restorePlayState) {
            restorePlayState = false;
            playerView.showController();
            playerView.setControllerShowTimeoutMs(PlayerActivity.CONTROLLER_TIMEOUT);
            player.setPlayWhenReady(true);
        }
    }

    private void savePlayer() {
        if (player != null) {
            mPrefs.updateBrightness(mBrightnessControl.currentBrightnessLevel);
            mPrefs.updateOrientation();

            if (haveMedia) {
                // Prevent overwriting temporarily inaccessible media position
                if (player.isCurrentMediaItemSeekable()) {
                    mPrefs.updatePosition(player.getCurrentPosition());
                    rememberForApp(player.getCurrentPosition());
                }
                mPrefs.updateMeta(getSelectedTrack(C.TRACK_TYPE_AUDIO),
                        getSelectedTrack(C.TRACK_TYPE_TEXT),
                        playerView.getResizeMode(),
                        playerView.getVideoSurfaceView().getScaleX(),
                        player.getPlaybackParameters().speed);
            }
        }
    }

    public void releasePlayer() {
        releasePlayer(true);
    }

    public void releasePlayer(boolean save) {
        if (save) {
            savePlayer();
        }
        playerView.removeCallbacks(watchdog);
        playerView.removeCallbacks(sleepTick);
        AudioEffects.release();
        rememberSubtitle();

        if (player != null) {
            notifyAudioSessionUpdate(false);

//            mediaSession.setActive(false);
            if (mediaSession != null) {
                mediaSession.release();
            }

            if (player.isPlaying() && restorePlayStateAllowed) {
                restorePlayState = true;
            }
            player.removeListener(playerListener);
            player.clearMediaItems();
            player.release();
            player = null;
        }
        unregisterAudioDeviceCallback();
        titleView.setVisibility(View.GONE);
        if (mediaInfoView != null) {
            playerView.removeCallbacks(mediaInfoRefresh);
            mediaInfoView.setVisibility(View.GONE);
        }
        if (controlsPopup != null) {
            controlsPopup.dismiss();
        }
        playerView.removeCallbacks(skipTick);
        hideSkipButton();
        // (asked again when it plays again; what was found is kept for the same video)
        cancelSegmentFinder();
        segmentLookupKey = null;
        hidePauseScreen();
        hideParentalGuide();
        playerView.removeCallbacks(loadingScreenShow);
        hideLoadingScreen();
        if (parentalGuideHandle != null) {
            parentalGuideHandle.cancel();
        }
        if (subtitleAutoSync != null) {
            subtitleAutoSync.cancel();
        }
        updateButtons(false);
    }

    // ---- Clean title and source of the media

    @Nullable
    private com.brouken.player.info.MediaTitle mediaTitle;
    @Nullable
    private String displayTitle;
    /** Source from the names ("Blu-ray Remux") and container from the file name; see mediaSourceText(). */
    @Nullable
    private String mediaSourceTag;
    @Nullable
    private String mediaNameContainer;
    @Nullable
    private String mediaFileName;
    /** The file name the server gave the stream (Content-Disposition or the address after redirects). */
    @Nullable
    private String streamFileName;
    /** The address being opened, until its file name is read from the response (loader thread). */
    @Nullable
    private volatile Uri listenedMediaUri;
    /** File name and the title sent by the app, for hints like "Atmos". */
    @Nullable
    private String mediaReleaseName;

    /** "Community" over "Season 3 · Episode 16" (or the year for a film), smaller and grey. */
    private CharSequence titleText() {
        if (mediaTitle == null || mediaTitle.title.isEmpty()) {
            return displayTitle;
        }
        final String second = mediaTitle.episode != null ? episodeText(mediaTitle.episode) : mediaTitle.year;
        final android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder(mediaTitle.title);
        if (second != null) {
            final int start = text.length() + 1;
            text.append('\n').append(second);
            text.setSpan(new android.text.style.RelativeSizeSpan(0.76f), start, text.length(), 0);
            text.setSpan(new android.text.style.ForegroundColorSpan(0xBFFFFFFF), start, text.length(), 0);
        }
        return text;
    }

    /** "S03E16" as "Season 3 · Episode 16". */
    private String episodeText(String episode) {
        final java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("(?i)S(\\d+)\\s*E(\\d+)").matcher(episode);
        if (matcher.find()) {
            return getString(R.string.title_episode, Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)));
        }
        return episode;
    }

    // ---- Popups of the dock: audio, subtitles, speed

    @Nullable
    private ControlsPopup controlsPopup;
    @Nullable
    private Uri subtitleDelayUri;

    /** Opens a popup above the dock; the controls stay visible while it is open. */
    /** The panel a sub-panel goes back to: set while it opens (see {@link #sub}). */
    @Nullable
    private Runnable panelBack;
    @Nullable
    private String panelBackLabel;
    private long panelBackAt;

    /**
     * Opens a sub-panel ({@code openChild}) that can go back to {@code parent}: its "‹ Speed" row and the
     * Back key reopen the panel it came from, instead of closing everything (also when the sub-panel
     * shows a little later, after a search).
     */
    /** For a sub-panel that shows after a search: its way back, taken now and given back when it shows. */
    @Nullable
    private Runnable[] takePanelBack() {
        final Runnable back = panelBack;
        final String label = panelBackLabel;
        panelBack = null;
        if (back == null) {
            return null;
        }
        return new Runnable[]{() -> {
            panelBack = back;
            panelBackLabel = label;
            panelBackAt = android.os.SystemClock.uptimeMillis();
        }};
    }

    private Runnable sub(String parentLabel, Runnable parent, Runnable openChild) {
        return () -> {
            panelBack = parent;
            panelBackLabel = parentLabel;
            panelBackAt = android.os.SystemClock.uptimeMillis();
            openChild.run();
        };
    }

    private void showControlsPopup(ControlsPopup popup, View anchor) {
        if (controlsPopup != null) {
            controlsPopup.dismiss();
        }
        // (a sub-panel shows at once; one that shows after a search carries its way back itself)
        if (panelBack != null && android.os.SystemClock.uptimeMillis() - panelBackAt < 2_000) {
            popup.setBack(panelBackLabel, panelBack);
        }
        panelBack = null;
        controlsPopup = popup;
        playerView.setControllerShowTimeoutMs(-1);
        popup.show(anchor, findViewById(R.id.exo_bottom_bar), () -> {
            if (controlsPopup == popup) {
                controlsPopup = null;
            }
            if (player != null && player.isPlaying()) {
                playerView.setControllerShowTimeoutMs(PlayerActivity.CONTROLLER_TIMEOUT);
            }
            schedulePauseScreen();
        });
    }

    /** "English", else the track's label, else "Track 2". */
    private String trackTitle(Format format, int number) {
        final String language = com.brouken.player.info.MediaInfoText.language(format.language);
        if (language != null) {
            return language;
        }
        if (format.label != null && !format.label.isEmpty()) {
            return format.label;
        }
        return getString(R.string.popup_track, number);
    }

    /** The track's label when the title is its language. */
    @Nullable
    private static String trackLabel(Format format) {
        return com.brouken.player.info.MediaInfoText.language(format.language) != null ? format.label : null;
    }

    private void showAudioPopup(View anchor) {
        if (player == null) {
            return;
        }
        final ControlsPopup popup = new ControlsPopup(this);
        popup.addHeader(getString(R.string.popup_audio));
        int number = 0;
        for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
            if (group.getType() != C.TRACK_TYPE_AUDIO) {
                continue;
            }
            for (int i = 0; i < group.length; i++) {
                if (!group.isTrackSupported(i)) {
                    continue;
                }
                number++;
                final Format format = group.getTrackFormat(i);
                final String detail = com.brouken.player.info.MediaInfoText.join(trackLabel(format),
                        com.brouken.player.info.MediaInfoText.audioCodec(format.sampleMimeType,
                                com.brouken.player.info.AudioFeatures.isAtmos(format.id, format.sampleMimeType, format.label, mediaReleaseName)),
                        com.brouken.player.info.MediaInfoText.channels(format.channelCount));
                final TrackSelectionOverride override = new TrackSelectionOverride(group.getMediaTrackGroup(), i);
                popup.addOption(trackTitle(format, number), detail, group.isTrackSelected(i), () -> {
                    if (player != null) {
                        chooseAudio(format);
                        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                                .setOverrideForType(override)
                                .build());
                    }
                });
            }
        }
        if (number == 0) {
            popup.addHint(getString(R.string.popup_no_tracks));
        }
        // Set once: the language playing now becomes the one every video starts in
        final Format playing = player.getAudioFormat();
        final String playingLanguage = playing != null ? playing.language : null;
        final String playingName = com.brouken.player.info.MediaInfoText.language(playingLanguage);
        if (playingName != null && playingLanguage != null && !"und".equals(playingLanguage)
                && !playingLanguage.equalsIgnoreCase(mPrefs.languageAudio)) {
            popup.addAction(getString(R.string.audio_always_prefer, playingName), () -> {
                mPrefs.setLanguageAudio(playingLanguage);
                showNotice(getString(R.string.audio_always_preferred, playingName));
            });
        }
        addSoundControls(popup, anchor);
        showControlsPopup(popup, anchor);
    }

    // ---- Sound: night mode, dialogue boost, audio delay (decoded and pass-through apart)

    private String eqName(String preset) {
        switch (preset) {
            case "film":
                return getString(R.string.eq_film);
            case "voice":
                return getString(R.string.eq_voice);
            case "bass":
                return getString(R.string.eq_bass);
            case "treble":
                return getString(R.string.eq_treble);
            case "tv":
                return getString(R.string.eq_tv);
            case "custom":
                return getString(R.string.eq_custom);
            default:
                return getString(R.string.eq_off);
        }
    }

    /** Just+ Player's 10-band equalizer, with its presets; any band moved makes it Custom. */
    private void showEqualizerPopup(View anchor) {
        final ControlsPopup popup = new ControlsPopup(this);
        popup.addHeader(getString(R.string.eq_panel));
        final ControlsPopup.Group group = popup.newGroup();
        final String[] presets = {"off", "film", "voice", "bass", "treble", "tv"};
        for (String preset : presets) {
            popup.addLiveOption(group, eqName(preset), null, preset.equals(mPrefs.eqPreset), () -> {
                final float[] gains = "off".equals(preset) ? mPrefs.eqGains : AudioEffects.presetGains(preset);
                mPrefs.setEq(preset, gains != null ? gains : new float[10]);
                AudioEffects.setEq(mPrefs.activeEq());
                // (the bands below show the preset's values when the panel is opened again)
            });
        }
        popup.addDivider();
        for (int i = 0; i < 10; i++) {
            final int band = i;
            final float frequency = AudioEffects.EQ_FREQUENCIES[i];
            final String label = frequency >= 1000 ? Math.round(frequency / 1000) + " kHz" : Math.round(frequency) + " Hz";
            popup.addStepper(label, gainText(mPrefs.eqGains[i]), direction -> {
                final float[] gains = mPrefs.eqGains.clone();
                gains[band] = direction == 0 ? 0 : Math.max(-12, Math.min(12, gains[band] + (Math.abs(direction) >= 10 ? 3 : 1) * Integer.signum(direction)));
                mPrefs.setEq("custom", gains);
                AudioEffects.setEq(mPrefs.activeEq());
                return gainText(gains[band]);
            });
        }
        popup.addHint(getString(R.string.eq_hint));
        showControlsPopup(popup, anchor);
    }

    private static String gainText(float gain) {
        final int value = Math.round(gain);
        return (value > 0 ? "+" : "") + value + " dB";
    }

    // ---- Watchdogs: a load that stalls, playback that stalls, a picture that freezes

    private long watchStallSince;
    private long watchLastBuffered = -1;
    private int watchStallRetries;
    private long watchFrozenSince;
    private long watchLastFrames = -1;
    @Nullable
    private Uri unplayableReportedUri;

    private void watchdogReset() {
        watchStallSince = 0;
        watchLastBuffered = -1;
        watchStallRetries = 0;
        watchFrozenSince = 0;
        watchLastFrames = -1;
    }

    private final Runnable watchdog = new Runnable() {
        @Override
        public void run() {
            if (player == null) {
                return;
            }
            final long now = android.os.SystemClock.elapsedRealtime();
            // Waiting for data that doesn't come (the buffer doesn't grow for 20 s)
            if (player.getPlaybackState() == Player.STATE_BUFFERING && player.getPlayWhenReady()) {
                final long buffered = player.getBufferedPosition();
                if (buffered != watchLastBuffered || watchStallSince == 0) {
                    watchLastBuffered = buffered;
                    watchStallSince = now;
                } else if (now - watchStallSince > 20_000) {
                    watchStallSince = now;
                    watchStallRetries++;
                    showNotice(getString(R.string.watchdog_reconnecting));
                    if (watchStallRetries == 1) {
                        // (a new request from the same position)
                        player.seekTo(player.getCurrentPosition());
                    } else {
                        // (the stream opened again, from the same position)
                        player.stop();
                        player.prepare();
                    }
                }
            } else {
                watchStallSince = 0;
                watchLastBuffered = -1;
                if (player.getPlaybackState() == Player.STATE_READY) {
                    watchStallRetries = 0;
                }
            }
            // Playing, the sound goes on but no new pictures for 6 s: the picture is unstuck
            final androidx.media3.exoplayer.DecoderCounters counters = player.getVideoDecoderCounters();
            // (not with tunneling, where the decoder doesn't count the pictures it shows)
            if (player.isPlaying() && counters != null && player.getVideoFormat() != null && !mPrefs.tunneling) {
                counters.ensureUpdated();
                final long frames = counters.renderedOutputBufferCount + counters.skippedOutputBufferCount
                        + counters.droppedBufferCount;
                if (frames != watchLastFrames || watchFrozenSince == 0) {
                    watchLastFrames = frames;
                    watchFrozenSince = now;
                } else if (now - watchFrozenSince > 6_000) {
                    watchFrozenSince = now;
                    showNotice(getString(R.string.watchdog_picture));
                    player.seekTo(player.getCurrentPosition());
                }
            } else {
                watchFrozenSince = 0;
                watchLastFrames = -1;
            }
            checkUpscalePace(now);
            playerView.postDelayed(this, 2000);
        }
    };

    /** A video track the device can't decode: said, rather than sound over a black picture. */
    private void reportUnplayableVideo(Tracks tracks) {
        if (mPrefs.mediaUri == null || mPrefs.mediaUri.equals(unplayableReportedUri)
                || !tracks.containsType(C.TRACK_TYPE_VIDEO) || tracks.isTypeSupported(C.TRACK_TYPE_VIDEO, true)) {
            return;
        }
        unplayableReportedUri = mPrefs.mediaUri;
        String codec = null;
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() == C.TRACK_TYPE_VIDEO && group.length > 0) {
                final Format format = group.getTrackFormat(0);
                codec = format.codecs != null ? format.codecs : format.sampleMimeType;
                break;
            }
        }
        showNotice(getString(R.string.video_unsupported, codec != null ? codec : "?"));
    }

    private void addSoundControls(ControlsPopup popup, View anchor) {
        popup.addDivider();
        // Volume up to 200 %: above the device's maximum, for quiet films and small speakers
        popup.addStepper(getString(R.string.sound_volume), volumePercent + "%", direction -> {
            volumePercent = direction == 0 ? 100 : Math.max(100, Math.min(200, volumePercent + (Math.abs(direction) >= 10 ? 50 : 10) * Integer.signum(direction)));
            applyVolumeBoost();
            return volumePercent + "%";
        });
        final boolean passthrough = AudioDelaySink.passthrough;
        if (AudioEffects.supported() && !passthrough) {
            popup.addAction(getString(R.string.eq_panel) + "  \u00b7  " + eqName(mPrefs.eqPreset),
                    sub(getString(R.string.popup_audio), () -> showAudioPopup(anchor), () -> showEqualizerPopup(anchor)));
            popup.addToggle(getString(R.string.sound_night_mode), getString(R.string.sound_night_mode_detail),
                    mPrefs.nightMode, on -> {
                        mPrefs.nightMode = on;
                        mPrefs.putBoolean(Prefs.PREF_KEY_NIGHT_MODE, on);
                        AudioEffects.set(mPrefs.nightMode, mPrefs.dialogueBoost);
                    });
            popup.addToggle(getString(R.string.sound_dialogue_boost), getString(R.string.sound_dialogue_boost_detail),
                    mPrefs.dialogueBoost, on -> {
                        mPrefs.dialogueBoost = on;
                        mPrefs.putBoolean(Prefs.PREF_KEY_DIALOGUE_BOOST, on);
                        AudioEffects.set(mPrefs.nightMode, mPrefs.dialogueBoost);
                    });
        }
        // The delay of the sound playing: pass-through (sent to a receiver as is) has its own
        final String label = getString(passthrough ? R.string.sound_delay_passthrough : R.string.sound_delay);
        popup.addStepper(label, delayText(passthrough ? mPrefs.passthroughDelayMs : mPrefs.audioDelayMs), direction -> {
            int delay = passthrough ? mPrefs.passthroughDelayMs : mPrefs.audioDelayMs;
            delay = direction == 0 ? 0
                    : Math.max(-5000, Math.min(5000, delay + (Math.abs(direction) >= 10 ? 250 : 50) * Integer.signum(direction)));
            if (passthrough) {
                mPrefs.passthroughDelayMs = delay;
                mPrefs.putInt(Prefs.PREF_KEY_PASSTHROUGH_DELAY, delay);
            } else {
                mPrefs.audioDelayMs = delay;
                mPrefs.putInt(Prefs.PREF_KEY_AUDIO_DELAY, delay);
            }
            applyAudioDelay();
            return delayText(delay);
        });
        if (passthrough) {
            popup.addHint(getString(R.string.sound_passthrough_hint));
        }
    }

    private static String delayText(int ms) {
        return ms == 0 ? "0 ms" : (ms > 0 ? "+" : "\u2212") + Math.abs(ms) + " ms";
    }

    private void applyAudioDelay() {
        AudioDelaySink.decodedDelayUs = mPrefs.audioDelayMs * 1000L;
        AudioDelaySink.passthroughDelayUs = mPrefs.passthroughDelayMs * 1000L;
    }

    // ---- The audio track picked in the Audio panel: kept when the video is reloaded (a subtitle found
    // online, Auto sync) or comes back after leaving the app, and its language used for the next
    // episodes of the same show (or the same film)

    private static final String AUDIO_LANGUAGES = "audio_languages";
    @Nullable
    private Format chosenAudio;
    @Nullable
    private Uri chosenAudioUri;
    /** The video for which the remembered language was looked at (once per video). */
    @Nullable
    private Uri audioLanguageUri;

    private void chooseAudio(Format format) {
        chosenAudio = format;
        chosenAudioUri = mPrefs.mediaUri;
        final String key = audioLanguageKey();
        if (key != null && format.language != null && !format.language.isEmpty()
                && !C.LANGUAGE_UNDETERMINED.equals(format.language)) {
            getSharedPreferences(AUDIO_LANGUAGES, MODE_PRIVATE).edit().putString(key, format.language).apply();
        }
    }

    /** The show or film playing, for its remembered audio language. */
    @Nullable
    private String audioLanguageKey() {
        if (mediaTitle == null || mediaTitle.title.isEmpty()) {
            return null;
        }
        return mediaTitle.title.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    /** The same track, whose id gains or loses a "0:" prefix when subtitles are added to the video. */
    private static boolean sameAudio(Format a, Format b) {
        if (a.id != null && b.id != null) {
            return a.id.replaceFirst("^(\\d+:)+", "").equals(b.id.replaceFirst("^(\\d+:)+", ""));
        }
        return Objects.equals(a.language, b.language) && Objects.equals(a.label, b.label)
                && a.channelCount == b.channelCount && Objects.equals(a.sampleMimeType, b.sampleMimeType);
    }

    /**
     * The language of the audio picked for this video, or last time for this show or film, first in
     * the player's preferred languages: the video starts in it (no switch once it has started).
     */
    private void applyAudioLanguagePreference() {
        if (trackSelector == null) {
            return;
        }
        String kept = null;
        if (chosenAudio != null && mPrefs.mediaUri != null && mPrefs.mediaUri.equals(chosenAudioUri)) {
            kept = chosenAudio.language;
        } else {
            final String key = audioLanguageKey();
            if (key != null) {
                kept = getSharedPreferences(AUDIO_LANGUAGES, MODE_PRIVATE).getString(key, null);
            }
        }
        final ArrayList<String> languages = new ArrayList<>();
        if (kept != null && !kept.isEmpty()) {
            languages.add(kept);
        }
        switch (mPrefs.languageAudio) {
            case Prefs.TRACK_DEFAULT:
                break;
            case Prefs.TRACK_DEVICE:
                Collections.addAll(languages, Utils.getDeviceLanguages());
                break;
            default:
                languages.add(mPrefs.languageAudio);
        }
        // The second choice, when the first isn't there
        if (!mPrefs.languageAudio2.isEmpty()) {
            languages.add(mPrefs.languageAudio2);
        }
        trackSelector.setParameters(trackSelector.buildUponParameters()
                .setPreferredAudioLanguages(languages.toArray(new String[0])));
    }

    private void restoreAudio(Tracks tracks) {
        if (player == null || mPrefs.mediaUri == null || !tracks.containsType(C.TRACK_TYPE_AUDIO)) {
            return;
        }
        Tracks.Group wantedGroup = null;
        int wantedIndex = -1;
        if (chosenAudio != null && mPrefs.mediaUri.equals(chosenAudioUri)) {
            // The track picked for this video
            for (Tracks.Group group : tracks.getGroups()) {
                if (group.getType() != C.TRACK_TYPE_AUDIO) {
                    continue;
                }
                for (int i = 0; i < group.length && wantedGroup == null; i++) {
                    if (group.isTrackSupported(i) && sameAudio(group.getTrackFormat(i), chosenAudio)) {
                        wantedGroup = group;
                        wantedIndex = i;
                    }
                }
            }
        } else if (!mPrefs.mediaUri.equals(audioLanguageUri)) {
            // A new video: the language picked last time for this show or film
            audioLanguageUri = mPrefs.mediaUri;
            final String key = audioLanguageKey();
            final String language = key != null ? getSharedPreferences(AUDIO_LANGUAGES, MODE_PRIVATE).getString(key, null) : null;
            if (language == null) {
                return;
            }
            for (Tracks.Group group : tracks.getGroups()) {
                if (group.getType() != C.TRACK_TYPE_AUDIO) {
                    continue;
                }
                for (int i = 0; i < group.length; i++) {
                    final Format format = group.getTrackFormat(i);
                    if (!group.isTrackSupported(i) || !sameLanguage(format.language, language)) {
                        continue;
                    }
                    if (group.isTrackSelected(i)) {
                        // already in that language
                        return;
                    }
                    if (wantedGroup == null) {
                        wantedGroup = group;
                        wantedIndex = i;
                    }
                }
            }
            if (wantedGroup != null) {
                chosenAudio = wantedGroup.getTrackFormat(wantedIndex);
                chosenAudioUri = mPrefs.mediaUri;
            }
        }
        if (wantedGroup == null || wantedGroup.isTrackSelected(wantedIndex)) {
            return;
        }
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                .setOverrideForType(new TrackSelectionOverride(wantedGroup.getMediaTrackGroup(), wantedIndex))
                .build());
    }

    /** "ja" and "jpn", "en" and "en-US". */
    private static boolean sameLanguage(@Nullable String a, @Nullable String b) {
        if (a == null || b == null) {
            return false;
        }
        final String first = androidx.media3.common.util.Util.normalizeLanguageCode(a);
        final String second = androidx.media3.common.util.Util.normalizeLanguageCode(b);
        if (first == null || second == null) {
            return false;
        }
        return first.split("-")[0].equalsIgnoreCase(second.split("-")[0]);
    }

    private void showSubtitlePopup(View anchor) {
        if (player == null) {
            return;
        }
        final ControlsPopup popup = new ControlsPopup(this);

        // Size, position and sync first: with many tracks they would be far down the list
        popup.addHeader(getString(R.string.popup_subtitle_style));
        final String selectedSubtitleId = selectedTextTrackId(player.getCurrentTracks());
        if (autoSyncPossible() && selectedSubtitleId != null && selectedSubtitleId.startsWith(API_SUB_ID_PREFIX)) {
            popup.addOption(getString(R.string.autosync_title), autoSyncStatusText(selectedSubtitleId), false, () -> {
                autoSyncDone.remove(selectedSubtitleId);
                startAutoSync(selectedSubtitleId);
            });
        }
        popup.addStepper(getString(R.string.popup_size), subtitleSizeText(), direction -> {
            final float size = direction == 0 ? 1f
                    : Math.max(0.5f, Math.min(2.5f, Math.round((mPrefs.subtitleSize + direction * 0.1f) * 10) / 10f));
            mPrefs.updateSubtitleSize(size);
            setSubtitleTextSize();
            return subtitleSizeText();
        });
        // ↓ lower, ↑ higher: 1% of the height per tap, 5% when held
        popup.addStepper(getString(R.string.popup_position), subtitlePositionText(), "\u2193", "\u2191", direction -> {
            final int step = Integer.signum(direction) * (Math.abs(direction) >= 10 ? 5 : 1);
            final int position = direction == 0 ? 0 : Math.max(Prefs.SUBTITLE_POSITION_MIN,
                    Math.min(Prefs.SUBTITLE_POSITION_MAX, mPrefs.subtitlePosition + step));
            mPrefs.updateSubtitlePosition(position);
            applySubtitlePosition();
            return subtitlePositionText();
        });
        // 0.05 s per tap, 1 s when held
        popup.addStepper(getString(R.string.popup_delay), subtitleDelayText(), direction -> {
            final long step = Integer.signum(direction) * (Math.abs(direction) >= 10 ? 1_000_000L : 50_000L);
            final long delay = direction == 0 ? 0
                    : Math.max(-60_000_000L, Math.min(60_000_000L, SubtitleDelayRenderer.getDelayUs() + step));
            SubtitleDelayRenderer.setDelayUs(delay);
            return subtitleDelayText();
        });
        // Speed: external subtitles made for another frame rate, which drift further off over time
        final boolean speedAvailable = com.brouken.player.subtitle.SubtitleSpeed.isAvailable();
        // (with the video's frame rate known, as the frame rate the subtitles were made for)
        final double videoFrameRate = com.brouken.player.subtitle.SubtitleSpeed.videoFrameRate(videoFrameRate());
        if (speedAvailable) {
            if (videoFrameRate > 0) {
                popup.addStepper(getString(R.string.popup_subtitle_made_for), subtitleMadeForText(videoFrameRate), direction -> {
                    com.brouken.player.subtitle.SubtitleSpeed.stepFrameRate(videoFrameRate, direction);
                    scheduleSubtitleResync();
                    return subtitleMadeForText(videoFrameRate);
                });
            } else {
                popup.addStepper(getString(R.string.popup_subtitle_speed), com.brouken.player.subtitle.SubtitleSpeed.percentLabel(), direction -> {
                    com.brouken.player.subtitle.SubtitleSpeed.stepPercent(Integer.signum(direction) * (Math.abs(direction) >= 10 ? 3 : 1));
                    scheduleSubtitleResync();
                    return com.brouken.player.subtitle.SubtitleSpeed.percentLabel();
                });
            }
        }
        popup.addHint(getString(R.string.popup_delay_hint));
        if (speedAvailable) {
            popup.addHint(videoFrameRate > 0
                    ? getString(R.string.popup_subtitle_made_for_hint,
                    com.brouken.player.subtitle.SubtitleSpeed.frameRateLabel(videoFrameRate),
                    com.brouken.player.subtitle.SubtitleSpeed.frameRateLabel(videoFrameRate == 23.976 ? 25 : 23.976))
                    : getString(R.string.popup_subtitle_speed_hint));
        }
        popup.addDivider();

        popup.addHeader(getString(R.string.popup_subtitles));
        boolean anySelected = false;
        int number = 0;
        // English tracks first, then the others, each in the file's order
        final java.util.List<Object[]> english = new java.util.ArrayList<>();
        final java.util.List<Object[]> others = new java.util.ArrayList<>();
        for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
            if (group.getType() != C.TRACK_TYPE_TEXT) {
                continue;
            }
            for (int i = 0; i < group.length; i++) {
                if (!group.isTrackSupported(i)) {
                    continue;
                }
                number++;
                final Format format = group.getTrackFormat(i);
                final boolean selected = group.isTrackSelected(i);
                anySelected |= selected;
                // "[AIO Streams] Korean (AIO Streams)": "Korean", with "AIO Streams" below
                final String[] nameAndSource = com.brouken.player.info.SubtitleChoice.splitSourceTag(format.label);
                final String language = com.brouken.player.info.MediaInfoText.language(format.language);
                final String name = nameAndSource[0] == null || nameAndSource[0].isEmpty() ? null : nameAndSource[0];
                final String title = language != null ? language
                        : name != null ? name : getString(R.string.popup_track, number);
                final String nameDetail = language != null && name != null && !name.equalsIgnoreCase(language) ? name : null;
                final String detail = com.brouken.player.info.MediaInfoText.join(nameDetail, nameAndSource[1],
                        com.brouken.player.info.MediaInfoText.subtitleFormat(format.sampleMimeType, format.codecs),
                        (format.selectionFlags & C.SELECTION_FLAG_FORCED) != 0 ? getString(R.string.popup_forced) : null);
                final TrackSelectionOverride override = new TrackSelectionOverride(group.getMediaTrackGroup(), i);
                final Object[] row = new Object[]{title, detail, selected, (Runnable) () -> {
                    if (player != null) {
                        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                .setOverrideForType(override)
                                .build());
                    }
                }};
                (com.brouken.player.info.SubtitleChoice.isEnglish(format.language, format.label) ? english : others).add(row);
            }
        }
        // Off: like Media3's own menu, forced subtitles still show
        popup.addOption(getString(R.string.popup_off), null, !anySelected, () -> {
            if (player != null) {
                player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                        .setIgnoredTextSelectionFlags(~C.SELECTION_FLAG_FORCED)
                        .build());
            }
        });
        popup.addAction(getString(R.string.popup_open_subtitle), () -> buttonOpen.performLongClick());
        // Online, in any language; a second line; a translation; the style
        final String subtitlesLabel = getString(R.string.panel_subtitles);
        final Runnable subtitlesPanel = () -> showSubtitlePopup(anchor);
        popup.addAction(getString(R.string.subtitle_find_online),
                sub(subtitlesLabel, subtitlesPanel, () -> findSubtitlesOnline(anchor, false)));
        popup.addAction(getString(R.string.subtitle_second) + "  \u00b7  " + (secondSubtitle != null
                ? secondSubtitleName : getString(R.string.sleep_timer_off)),
                sub(subtitlesLabel, subtitlesPanel, () -> showSecondSubtitlePopup(anchor)));
        final String translateTo = translationTarget(selectedSubtitleId);
        if (translateTo != null) {
            popup.addAction(getString(R.string.subtitle_translate,
                    com.brouken.player.info.OnlineSubtitles.languageName(translateTo)), () -> translateSubtitle(selectedSubtitleId, translateTo));
        }
        popup.addAction(getString(R.string.subtitle_style), sub(subtitlesLabel, subtitlesPanel, () -> showSubtitleStylePopup(anchor)));
        english.addAll(others);
        for (Object[] row : english) {
            popup.addOption((String) row[0], (String) row[1], (Boolean) row[2], (Runnable) row[3]);
        }
        showControlsPopup(popup, anchor);
    }

    // ---- Subtitle style panel: size, position, colour, background, edge, bold, seen live (a sample line
    // while no subtitle shows)

    private static final int[] SUBTITLE_COLORS = {0, Color.WHITE, 0xFFFFEB3B, 0xFF80DEEA, 0xFFA5D6A7, 0xFFF8BBD0};
    private static final int[] SUBTITLE_COLOR_NAMES = {R.string.subtitle_style_system, R.string.subtitle_color_white,
            R.string.subtitle_color_yellow, R.string.subtitle_color_cyan, R.string.subtitle_color_green, R.string.subtitle_color_pink};

    private void showSubtitleStylePopup(View anchor) {
        final ControlsPopup popup = new ControlsPopup(this);
        popup.addHeader(getString(R.string.subtitle_style));
        popup.addStepper(getString(R.string.popup_size), subtitleSizeText(), direction -> {
            final float size = direction == 0 ? 1f
                    : Math.max(0.5f, Math.min(2.5f, Math.round((mPrefs.subtitleSize + direction * 0.1f) * 10) / 10f));
            mPrefs.updateSubtitleSize(size);
            setSubtitleTextSize();
            showStyleSample();
            return subtitleSizeText();
        });
        popup.addHeader(getString(R.string.subtitle_style_color));
        for (int i = 0; i < SUBTITLE_COLORS.length; i++) {
            final int color = SUBTITLE_COLORS[i];
            popup.addLiveOption(getString(SUBTITLE_COLOR_NAMES[i]), null, mPrefs.subtitleColor == color, () -> {
                mPrefs.subtitleColor = color;
                mPrefs.putInt(Prefs.PREF_KEY_SUBTITLE_COLOR, color);
                updateSubtitleStyle(this);
                showStyleSample();
            });
        }
        popup.addDivider();
        popup.addHeader(getString(R.string.subtitle_style_background));
        final int[] backgrounds = {R.string.subtitle_style_system, R.string.subtitle_background_none,
                R.string.subtitle_background_translucent, R.string.subtitle_background_solid};
        final ControlsPopup.Group backgroundGroup = popup.newGroup();
        for (int i = 0; i < backgrounds.length; i++) {
            final int value = i;
            popup.addLiveOption(backgroundGroup, getString(backgrounds[i]), null, mPrefs.subtitleBackground == value, () -> {
                mPrefs.subtitleBackground = value;
                mPrefs.putInt(Prefs.PREF_KEY_SUBTITLE_BACKGROUND, value);
                updateSubtitleStyle(this);
                showStyleSample();
            });
        }
        popup.addDivider();
        popup.addHeader(getString(R.string.subtitle_style_edge));
        final int[] edges = {R.string.subtitle_style_system, R.string.subtitle_edge_shadow,
                R.string.subtitle_edge_outline, R.string.subtitle_edge_none};
        final ControlsPopup.Group edgeGroup = popup.newGroup();
        for (int i = 0; i < edges.length; i++) {
            final int value = i;
            popup.addLiveOption(edgeGroup, getString(edges[i]), null, mPrefs.subtitleEdge == value, () -> {
                mPrefs.subtitleEdge = value;
                mPrefs.putInt(Prefs.PREF_KEY_SUBTITLE_EDGE, value);
                updateSubtitleStyle(this);
                showStyleSample();
            });
        }
        popup.addDivider();
        popup.addToggle(getString(R.string.subtitle_style_bold), null, mPrefs.subtitleStyleBold, on -> {
            mPrefs.subtitleStyleBold = on;
            mPrefs.putBoolean("subtitleStyleBold", on);
            updateSubtitleStyle(this);
            showStyleSample();
        });
        popup.addAction(getString(R.string.subtitle_style_system_settings), () -> {
            enableRotation();
            safelyStartActivityForResult(new Intent(Settings.ACTION_CAPTIONING_SETTINGS), REQUEST_SYSTEM_CAPTIONS);
        });
        popup.setOnDismissListener(this::hideStyleSample);
        showControlsPopup(popup, anchor);
        showStyleSample();
    }

    private boolean styleSampleShown;

    /** While no subtitle is on screen, a sample line shows the style being set. */
    private void showStyleSample() {
        final SubtitleView subtitleView = playerView.getSubtitleView();
        if (subtitleView == null || player == null) {
            return;
        }
        if (!player.getCurrentCues().cues.isEmpty() && !styleSampleShown) {
            return;
        }
        styleSampleShown = true;
        subtitleView.setCues(java.util.Collections.singletonList(new androidx.media3.common.text.Cue.Builder()
                .setText(getString(R.string.subtitle_style_sample)).build()));
    }

    private void hideStyleSample() {
        if (!styleSampleShown) {
            return;
        }
        styleSampleShown = false;
        final SubtitleView subtitleView = playerView.getSubtitleView();
        if (subtitleView != null && player != null) {
            subtitleView.setCues(placedCues(player.getCurrentCues().cues));
        }
    }

    // ---- Subtitles online, in any language: the ones for this exact file first (OpenSubtitles hash)

    @Nullable
    private com.brouken.player.info.TitleLookup.Handle onlineSearchHandle;

    private void findSubtitlesOnline(View anchor, boolean asSecond) {
        if (mediaTitle == null || mediaTitle.title.isEmpty() || mPrefs.mediaUri == null) {
            showNotice(getString(R.string.subtitle_find_no_title));
            return;
        }
        showNotice(getString(R.string.subtitle_find_searching));
        final Runnable[] back = takePanelBack();
        final Uri video = mPrefs.mediaUri;
        final String fileName = streamFileName != null ? streamFileName : mediaFileName;
        final com.brouken.player.info.MediaTitle title = mediaTitle;
        new Thread(() -> {
            final com.brouken.player.info.SubtitleHash.Result hash = com.brouken.player.info.SubtitleHash.compute(this, video);
            runOnUiThread(() -> {
                if (!video.equals(mPrefs.mediaUri) || isFinishing()) {
                    return;
                }
                if (onlineSearchHandle != null) {
                    onlineSearchHandle.cancel();
                }
                onlineSearchHandle = com.brouken.player.info.OnlineSubtitles.findAll(title.title, title.year, title.episode,
                        fileName, hash != null ? hash.hash : null, hash != null ? hash.size : 0, found -> {
                            if (!video.equals(mPrefs.mediaUri) || isFinishing()) {
                                return;
                            }
                            if (found.isEmpty()) {
                                showNotice(getString(R.string.subtitle_find_none));
                            } else {
                                if (back != null) {
                                    back[0].run();
                                }
                                showOnlineResults(anchor, found, asSecond);
                            }
                        });
            });
        }, "NCP subtitle hash").start();
    }

    private void showOnlineResults(View anchor, List<com.brouken.player.info.OnlineSubtitles.Found> found, boolean asSecond) {
        // By language: the device's, English, then the others with the most subtitles
        final java.util.LinkedHashMap<String, List<com.brouken.player.info.OnlineSubtitles.Found>> byLanguage = new java.util.LinkedHashMap<>();
        for (com.brouken.player.info.OnlineSubtitles.Found subtitle : found) {
            final String language = com.brouken.player.info.OnlineSubtitles.iso3(subtitle.language);
            List<com.brouken.player.info.OnlineSubtitles.Found> list = byLanguage.get(language);
            if (list == null) {
                list = new ArrayList<>();
                byLanguage.put(language, list);
            }
            list.add(subtitle);
        }
        final List<String> order = new ArrayList<>(byLanguage.keySet());
        final String device = com.brouken.player.info.OnlineSubtitles.iso3(Locale.getDefault().getLanguage());
        order.sort((a, b) -> {
            final int ra = a.equals(device) ? 0 : a.equals("eng") ? 1 : 2;
            final int rb = b.equals(device) ? 0 : b.equals("eng") ? 1 : 2;
            if (ra != rb) {
                return ra - rb;
            }
            return byLanguage.get(b).size() - byLanguage.get(a).size();
        });
        final ControlsPopup popup = new ControlsPopup(this);
        popup.addHeader(getString(asSecond ? R.string.subtitle_second : R.string.subtitle_find_online));
        int rows = 0;
        for (String language : order) {
            if (rows >= 60) {
                break;
            }
            final List<com.brouken.player.info.OnlineSubtitles.Found> list = byLanguage.get(language);
            final String name = com.brouken.player.info.OnlineSubtitles.languageName(list.get(0).language);
            popup.addHeader(name + "  \u00b7  " + list.size());
            for (int i = 0; i < list.size() && i < 6 && rows < 60; i++, rows++) {
                final com.brouken.player.info.OnlineSubtitles.Found subtitle = list.get(i);
                popup.addOption(name, subtitle.release.isEmpty() ? null : subtitle.release, false, () -> {
                    if (asSecond) {
                        setSecondSubtitle(subtitle.url, name);
                    } else {
                        addFoundSubtitle(subtitle.url, subtitle.language, name);
                    }
                });
            }
        }
        popup.addHint(getString(R.string.subtitle_find_hint));
        showControlsPopup(popup, anchor);
    }

    /** A subtitle picked online: timed to the video first when possible, then loaded and turned on. */
    private void addFoundSubtitle(String url, String language, String name) {
        final String id = API_SUB_ID_PREFIX + apiSubs.size();
        apiSubs.add(new MediaItem.SubtitleConfiguration.Builder(Uri.parse(url))
                .setMimeType(MimeTypes.APPLICATION_SUBRIP)
                .setLanguage(language)
                .setLabel(getString(R.string.subtitle_found_label, name))
                .setId(id)
                .build());
        if (autoSyncMediaPossible()) {
            onlineSyncId = id;
            startAutoSync(id);
        } else {
            reloadWithSubtitles(id, getString(R.string.subtitle_found_added, name));
        }
    }

    // ---- Second subtitle line (another language), at the top of the picture, always or only while paused

    @Nullable
    private com.brouken.player.subtitle.SubtitleFile secondSubtitle;
    @Nullable
    private String secondSubtitleName;
    @Nullable
    private Uri secondSubtitleUri;
    @Nullable
    private TextView secondSubtitleView;

    private final Runnable secondSubtitleTick = new Runnable() {
        @Override
        public void run() {
            updateSecondSubtitle();
            if (secondSubtitle != null) {
                playerView.postDelayed(this, 120);
            }
        }
    };

    private void showSecondSubtitlePopup(View anchor) {
        final ControlsPopup popup = new ControlsPopup(this);
        popup.addHeader(getString(R.string.subtitle_second));
        popup.addLiveOption(getString(R.string.sleep_timer_off), null, secondSubtitle == null, () -> setSecondSubtitle(null, null));
        for (MediaItem.SubtitleConfiguration subtitle : apiSubs) {
            final String scheme = subtitle.uri.getScheme();
            if (scheme == null || !(scheme.startsWith("http") || scheme.equals("file"))) {
                continue;
            }
            final String name = subtitle.label != null ? subtitle.label.toString()
                    : subtitle.language != null ? com.brouken.player.info.OnlineSubtitles.languageName(subtitle.language) : "?";
            popup.addLiveOption(name, null, name.equals(secondSubtitleName), () -> setSecondSubtitle(subtitle.uri.toString(), name));
        }
        popup.addAction(getString(R.string.subtitle_find_online), sub(getString(R.string.subtitle_second),
                () -> showSecondSubtitlePopup(anchor), () -> findSubtitlesOnline(anchor, true)));
        popup.addToggle(getString(R.string.subtitle_second_paused), null, mPrefs.secondSubtitlePaused, on -> {
            mPrefs.secondSubtitlePaused = on;
            mPrefs.putBoolean(Prefs.PREF_KEY_SECOND_SUBTITLE_PAUSED, on);
            updateSecondSubtitle();
        });
        popup.addHint(getString(R.string.subtitle_second_hint));
        showControlsPopup(popup, anchor);
    }

    private void setSecondSubtitle(@Nullable String url, @Nullable String name) {
        playerView.removeCallbacks(secondSubtitleTick);
        secondSubtitle = null;
        secondSubtitleName = null;
        secondSubtitleUri = null;
        if (secondSubtitleView != null) {
            secondSubtitleView.setVisibility(View.GONE);
        }
        if (url == null) {
            return;
        }
        final Uri video = mPrefs.mediaUri;
        new Thread(() -> {
            final com.brouken.player.subtitle.SubtitleFile file = url.startsWith("file:")
                    ? readLocalSubtitle(Uri.parse(url)) : com.brouken.player.subtitle.SubtitleFile.load(url);
            runOnUiThread(() -> {
                if (video == null || !video.equals(mPrefs.mediaUri)) {
                    return;
                }
                if (file == null || file.cues.isEmpty()) {
                    showNotice(getString(R.string.subtitle_second_failed));
                    return;
                }
                secondSubtitle = file;
                secondSubtitleName = name;
                secondSubtitleUri = video;
                playerView.post(secondSubtitleTick);
            });
        }, "NCP second subtitle").start();
    }

    @Nullable
    private com.brouken.player.subtitle.SubtitleFile readLocalSubtitle(Uri uri) {
        try (java.io.InputStream input = getContentResolver().openInputStream(uri)) {
            if (input == null) {
                return null;
            }
            final java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            final byte[] buffer = new byte[16384];
            int read;
            while ((read = input.read(buffer)) > 0) {
                bytes.write(buffer, 0, read);
            }
            return com.brouken.player.subtitle.SubtitleFile.parse(bytes.toString("UTF-8"));
        } catch (Exception e) {
            return null;
        }
    }

    private void updateSecondSubtitle() {
        if (secondSubtitle == null || player == null || mPrefs.mediaUri == null || !mPrefs.mediaUri.equals(secondSubtitleUri)) {
            if (secondSubtitleView != null) {
                secondSubtitleView.setVisibility(View.GONE);
            }
            if (mPrefs.mediaUri != null && !mPrefs.mediaUri.equals(secondSubtitleUri)) {
                // (another video)
                secondSubtitle = null;
            }
            return;
        }
        final SubtitleView subtitleView = playerView.getSubtitleView();
        if (secondSubtitleView == null && subtitleView != null && subtitleView.getParent() instanceof FrameLayout) {
            secondSubtitleView = new TextView(this);
            secondSubtitleView.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            secondSubtitleView.setShadowLayer(6f, 0f, 2f, 0xE6000000);
            secondSubtitleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            final FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT, android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL);
            ((FrameLayout) subtitleView.getParent()).addView(secondSubtitleView, params);
            applySubtitleHalo();
        }
        if (secondSubtitleView == null) {
            return;
        }
        final View frame = (View) secondSubtitleView.getParent();
        final int height = frame.getHeight();
        // A little smaller than the main subtitles, near the top of the picture
        secondSubtitleView.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                Math.max(Utils.dpToPx(12), height * SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * subtitlesScale * mPrefs.subtitleSize * 0.85f));
        secondSubtitleView.setTextColor(mPrefs.subtitleColor != 0 ? mPrefs.subtitleColor : Color.WHITE);
        ((FrameLayout.LayoutParams) secondSubtitleView.getLayoutParams()).topMargin = Math.round(height * 0.05f);
        secondSubtitleView.setPadding(Utils.dpToPx(24), 0, Utils.dpToPx(24), 0);
        final boolean show = !mPrefs.secondSubtitlePaused || !player.isPlaying();
        final long position = player.getCurrentPosition() - SubtitleDelayRenderer.getDelayUs() / 1000;
        final String text = show ? secondSubtitle.textAt(position) : null;
        if (text == null) {
            secondSubtitleView.setVisibility(View.GONE);
        } else {
            if (!text.contentEquals(secondSubtitleView.getText())) {
                secondSubtitleView.setText(text);
            }
            secondSubtitleView.setVisibility(View.VISIBLE);
        }
    }

    // ---- Machine translation of a subtitle into the device's language (phones and tablets: ML Kit's
    // terms don't allow TVs), shown as translated by Google

    @Nullable
    private com.brouken.player.info.TitleLookup.Handle translationHandle;

    /** The device's language, when the selected subtitle can be translated into it; else null. */
    @Nullable
    private String translationTarget(@Nullable String subtitleId) {
        if (isTvBox || subtitleId == null || !subtitleId.startsWith(API_SUB_ID_PREFIX)) {
            return null;
        }
        final int index = apiSubIndex(subtitleId);
        if (index < 0) {
            return null;
        }
        final MediaItem.SubtitleConfiguration subtitle = apiSubs.get(index);
        final String scheme = subtitle.uri.getScheme();
        if (scheme == null || !scheme.startsWith("http")) {
            return null;
        }
        final String device = Locale.getDefault().getLanguage();
        final String from = subtitle.language != null && !subtitle.language.isEmpty() ? subtitle.language : "en";
        if (com.brouken.player.info.OnlineSubtitles.sameLanguage(from, device)) {
            return null;
        }
        try {
            if (com.brouken.player.subtitle.SubtitleTranslator.languageCode(device) == null
                    || com.brouken.player.subtitle.SubtitleTranslator.languageCode(from) == null) {
                return null;
            }
        } catch (Throwable e) {
            return null;
        }
        return device;
    }

    private void translateSubtitle(String subtitleId, String to) {
        final int index = apiSubIndex(subtitleId);
        if (index < 0) {
            return;
        }
        final MediaItem.SubtitleConfiguration subtitle = apiSubs.get(index);
        final String from = subtitle.language != null && !subtitle.language.isEmpty() ? subtitle.language : "en";
        final String name = com.brouken.player.info.OnlineSubtitles.languageName(to);
        final Uri video = mPrefs.mediaUri;
        if (translationHandle != null) {
            translationHandle.cancel();
        }
        translationHandle = com.brouken.player.subtitle.SubtitleTranslator.translate(this, subtitle.uri.toString(), from, to,
                (stage, percent, file) -> {
                    if (video == null || !video.equals(mPrefs.mediaUri)) {
                        return;
                    }
                    if (stage == 0) {
                        showNotice(getString(R.string.subtitle_translate_download, name));
                    } else if (stage == 1 && percent % 25 == 0) {
                        showNotice(getString(R.string.subtitle_translate_progress, percent));
                    } else if (stage == 2 && file != null) {
                        final String id = API_SUB_ID_PREFIX + apiSubs.size();
                        apiSubs.add(new MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(file))
                                .setMimeType(MimeTypes.APPLICATION_SUBRIP)
                                .setLanguage(to)
                                .setLabel(getString(R.string.subtitle_translated_label, name))
                                .setId(id)
                                .build());
                        // (already timed if the original was: the translation keeps its times)
                        autoSyncDone.add(id);
                        reloadWithSubtitles(id, getString(R.string.subtitle_translated_by_google));
                    } else if (stage == -1) {
                        showNotice(getString(R.string.subtitle_translate_failed));
                    }
                });
    }

    private String subtitleSizeText() {
        return Math.round(mPrefs.subtitleSize * 100) + "%";
    }

    private String subtitlePositionText() {
        final int position = mPrefs.subtitlePosition;
        if (position == 0) {
            return getString(R.string.popup_position_default);
        }
        return position > 0 ? getString(R.string.popup_position_up, position)
                : getString(R.string.popup_position_down, -position);
    }

    private static String subtitleDelayText() {
        final long delay = SubtitleDelayRenderer.getDelayUs();
        if (delay == 0) {
            return "0.00 s";
        }
        return String.format(java.util.Locale.ROOT, "%+.2f s", delay / 1_000_000f).replace('-', '\u2212');
    }

    /**
     * Subtitles moved from their usual place by 1% of the height per step, up or down; while the
     * controls show, lifted above the dock (and the Skip button) so they aren't hidden behind it.
     */
    private void applySubtitlePosition() {
        final SubtitleView subtitleView = playerView.getSubtitleView();
        if (subtitleView == null) {
            return;
        }
        final float base = Math.max(0f, SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION * 2f / 3f
                + mPrefs.subtitlePosition * 0.01f);
        float fraction = base;
        // Above the dock while it's on screen, from where it actually is right now (called every frame,
        // see subtitlesFollowDock): they rise and settle with the dock as it slides and fades, and come
        // down whenever it's gone, whichever way it went (before, the lift was worked out only when the
        // controls showed or hid, and was sometimes left up after they went)
        final View dock = findViewById(R.id.exo_bottom_bar);
        final int height = subtitleView.getHeight();
        if (mPrefs.subtitleAboveControls && dock != null && height > 0 && dock.getHeight() > 0 && dock.isShown()) {
            final float alpha = shownAlpha(dock);
            if (alpha > 0.02f) {
                dock.getLocationInWindow(dockOnScreen);
                subtitleView.getLocationInWindow(subtitlesOnScreen);
                final float needed = (subtitlesOnScreen[1] + height - dockOnScreen[1] + Utils.dpToPx(12)) / (float) height;
                if (needed > base) {
                    fraction = base + (needed - base) * Math.min(1f, alpha);
                }
            }
        }
        if (Math.abs(fraction - subtitleFractionApplied) > 0.0005f) {
            subtitleFractionApplied = fraction;
            subtitleView.setBottomPaddingFraction(fraction);
        }
    }

    /**
     * Lines the file puts at the top (an SRT {\an8}, a top region: usually to clear the opening credits or
     * a sign) brought down to the usual place, unless another line is already down there: then the top
     * one is the second of two and stays.
     */
    private List<androidx.media3.common.text.Cue> placedCues(List<androidx.media3.common.text.Cue> cues) {
        if (!mPrefs.subtitleAtBottom || cues.isEmpty()) {
            return cues;
        }
        boolean top = false;
        for (androidx.media3.common.text.Cue cue : cues) {
            if (placedAtTop(cue)) {
                top = true;
            } else if (cue.bitmap == null && cue.text != null && atBottom(cue)) {
                return cues;
            }
        }
        if (!top) {
            return cues;
        }
        final List<androidx.media3.common.text.Cue> placed = new ArrayList<>(cues.size());
        for (androidx.media3.common.text.Cue cue : cues) {
            placed.add(placedAtTop(cue) ? cue.buildUpon()
                    .setLine(androidx.media3.common.text.Cue.DIMEN_UNSET, androidx.media3.common.text.Cue.TYPE_UNSET)
                    .setLineAnchor(androidx.media3.common.text.Cue.TYPE_UNSET)
                    .build() : cue);
        }
        return placed;
    }

    /** A line of text at the top of the picture, across the middle (not a sign placed somewhere). */
    private static boolean placedAtTop(androidx.media3.common.text.Cue cue) {
        if (cue.bitmap != null || cue.text == null || cue.verticalType != androidx.media3.common.text.Cue.TYPE_UNSET
                || cue.line == androidx.media3.common.text.Cue.DIMEN_UNSET) {
            return false;
        }
        final boolean high = cue.lineType == androidx.media3.common.text.Cue.LINE_TYPE_FRACTION ? cue.line < 0.4f
                : cue.lineType == androidx.media3.common.text.Cue.LINE_TYPE_NUMBER && cue.line >= 0 && cue.line < 4;
        final boolean centred = cue.position == androidx.media3.common.text.Cue.DIMEN_UNSET
                || Math.abs(cue.position - 0.5f) < 0.06f;
        return high && centred;
    }

    private static boolean atBottom(androidx.media3.common.text.Cue cue) {
        return cue.line == androidx.media3.common.text.Cue.DIMEN_UNSET
                || (cue.lineType == androidx.media3.common.text.Cue.LINE_TYPE_FRACTION && cue.line >= 0.6f)
                || (cue.lineType == androidx.media3.common.text.Cue.LINE_TYPE_NUMBER && cue.line < 0);
    }

    private final int[] dockOnScreen = new int[2];
    private final int[] subtitlesOnScreen = new int[2];
    private float subtitleFractionApplied = -1f;

    /** Before each frame: the subtitles keep clear of the dock wherever it is in its animation. */
    private final ViewTreeObserver.OnPreDrawListener subtitlesFollowDock = () -> {
        applySubtitlePosition();
        return true;
    };

    /** How opaque {@code view} is on screen (its own alpha times its parents' within the player). */
    private float shownAlpha(View view) {
        float alpha = 1f;
        View current = view;
        while (current != null && current != playerView) {
            alpha *= current.getAlpha();
            current = current.getParent() instanceof View ? (View) current.getParent() : null;
        }
        return alpha;
    }

    /** "As video", "23.976 fps", with the speed in % when it matches no frame rate. */
    private String subtitleMadeForText(double videoFrameRate) {
        final double rate = com.brouken.player.subtitle.SubtitleSpeed.subtitleFrameRate(videoFrameRate);
        if (rate == 0) {
            return com.brouken.player.subtitle.SubtitleSpeed.percentLabel();
        }
        return rate == videoFrameRate ? getString(R.string.popup_subtitle_made_for_video)
                : com.brouken.player.subtitle.SubtitleSpeed.frameRateLabel(rate);
    }

    /** The video's frame rate, from its format or measured from the file; 0 if unknown. */
    private float videoFrameRate() {
        if (player == null) {
            return 0;
        }
        final Format video = player.getVideoFormat();
        if (video == null) {
            return 0;
        }
        return video.frameRate > 0 ? video.frameRate
                : com.brouken.player.info.BitrateMeter.getSampleRate(video.id,
                com.brouken.player.info.BitrateMeter.TYPE_VIDEO, player.getCurrentPosition() * 1000);
    }

    /** Cues already read were timed with the former speed: read them again shortly. */
    private void scheduleSubtitleResync() {
        playerView.removeCallbacks(subtitleResync);
        playerView.postDelayed(subtitleResync, 800);
    }

    /**
     * Seeks to the current position, exactly, so the subtitles are read again with the new speed (the
     * video rebuffers briefly).
     */
    private final Runnable subtitleResync = () -> {
        if (player != null && player.isCurrentMediaItemSeekable()) {
            final androidx.media3.exoplayer.SeekParameters previous = player.getSeekParameters();
            player.setSeekParameters(androidx.media3.exoplayer.SeekParameters.EXACT);
            player.seekTo(player.getCurrentPosition());
            player.setSeekParameters(previous);
        }
    };

    // ---- Subtitle AutoSync (Nuvio's, see com.brouken.player.autosync.SubtitleAutoSync)

    @Nullable
    private MediaItem lastMediaItem;
    /** Subtitle to select once the tracks of a reloaded video are known. */
    @Nullable
    private String pendingSubtitleId;
    @Nullable
    private com.brouken.player.autosync.SubtitleAutoSync subtitleAutoSync;
    /** Video whose subtitles {@link #autoSyncDone} are about. */
    @Nullable
    private Uri autoSyncUri;
    /** Subtitles (ids) already synced or tried for this video: not again unless asked. */
    private final java.util.Set<String> autoSyncDone = new java.util.HashSet<>();
    @Nullable
    private String autoSyncStateId;
    private int autoSyncState;

    /** Subtitles sent by an app (Nuvio) or found online, with a video streamed over http(s): what AutoSync works with. */
    private boolean autoSyncPossible() {
        return autoSyncMediaPossible() && !apiSubs.isEmpty();
    }

    /**
     * A video from an app streamed over http(s), with AutoSync on: its built-in subtitles are watched
     * from the start, for subtitles sent with it or found online later.
     */
    private boolean autoSyncMediaPossible() {
        return mPrefs.subtitleAutoSync && apiAccess && mPrefs.mediaUri != null
                && mPrefs.mediaUri.getScheme() != null && mPrefs.mediaUri.getScheme().toLowerCase(Locale.ROOT).startsWith("http");
    }

    /** The id of the selected text track ("sub:2" for one sent by the app or found online), or null. */
    @Nullable
    private static String selectedTextTrackId(Tracks tracks) {
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != C.TRACK_TYPE_TEXT) {
                continue;
            }
            for (int i = 0; i < group.length; i++) {
                if (group.isTrackSelected(i)) {
                    return subtitleId(group.getTrackFormat(i).id);
                }
            }
        }
        return null;
    }

    /**
     * A subtitle's id as NCP gave it: the player prefixes the ids of subtitles loaded from outside the
     * video with their source's number ("3:sub:2"), which is taken off ("sub:2"). Other ids as they are.
     */
    @Nullable
    static String subtitleId(@Nullable String formatId) {
        if (formatId == null) {
            return null;
        }
        final int at = formatId.indexOf(API_SUB_ID_PREFIX);
        if (at > 0 && formatId.substring(0, at).matches("(\\d+:)+")) {
            return formatId.substring(at);
        }
        return formatId;
    }

    /** A subtitle sent by the app was turned on (by NCP or by hand): sync it once. */
    private void maybeAutoSyncSubtitle(Tracks tracks) {
        if (!autoSyncPossible() || tracks.isEmpty()) {
            return;
        }
        forgetAutoSyncOfOtherVideo();
        final String id = selectedTextTrackId(tracks);
        if (id == null || !id.startsWith(API_SUB_ID_PREFIX) || autoSyncDone.contains(id)) {
            return;
        }
        startAutoSync(id);
    }

    /**
     * A new video: the subtitles synced for the last one are forgotten. (Also when a sync starts by
     * itself: a subtitle found online is synced before any other was, and forgetting it at the reload
     * that follows synced it a second time, which switched subtitles and reloaded the video again.)
     */
    private void forgetAutoSyncOfOtherVideo() {
        if (mPrefs.mediaUri != null && !mPrefs.mediaUri.equals(autoSyncUri)) {
            autoSyncUri = mPrefs.mediaUri;
            autoSyncDone.clear();
            autoSyncStateId = null;
        }
    }

    /** Syncs the subtitle with this id ("sub:3") to the video, in the background. */
    private void startAutoSync(String id) {
        final int index = apiSubIndex(id);
        if (index < 0 || mPrefs.mediaUri == null) {
            return;
        }
        forgetAutoSyncOfOtherVideo();
        autoSyncDone.add(id);
        if (subtitleAutoSync == null) {
            subtitleAutoSync = new com.brouken.player.autosync.SubtitleAutoSync(this);
        }
        final List<com.brouken.player.autosync.SubtitleAutoSync.Candidate> candidates = new ArrayList<>();
        for (MediaItem.SubtitleConfiguration subtitle : apiSubs) {
            candidates.add(new com.brouken.player.autosync.SubtitleAutoSync.Candidate(subtitle.uri.toString(),
                    autoSyncLanguage(subtitle), subtitle.label));
        }
        final HashMap<String, String> headers = new HashMap<>();
        final String userInfo = mPrefs.mediaUri.getUserInfo();
        if (userInfo != null && userInfo.contains(":")) {
            headers.put("Authorization", "Basic " + Base64.encodeToString(userInfo.getBytes(), Base64.NO_WRAP));
        }
        final Uri video = mPrefs.mediaUri;
        subtitleAutoSync.start(video.toString(), headers, candidates.get(index), candidates,
                new com.brouken.player.autosync.SubtitleAutoSync.Listener() {
                    @Override
                    public void onState(@NonNull String subtitleKey, int state) {
                        if (!video.equals(mPrefs.mediaUri)) {
                            return;
                        }
                        autoSyncStateId = id;
                        autoSyncState = state;
                        if (id.equals(onlineSyncId) && state != com.brouken.player.autosync.SubtitleAutoSync.STATE_IN_PROGRESS) {
                            // Found online, not re-timed (already in time, or nothing to time it with):
                            // loaded as it is
                            onlineSyncId = null;
                            reloadWithSubtitles(id, getString(R.string.subtitle_online_added));
                            return;
                        }
                        if (state == com.brouken.player.autosync.SubtitleAutoSync.STATE_NO_FIT) {
                            showNotice(getString(R.string.autosync_notice_no_fit));
                        } else if (state == com.brouken.player.autosync.SubtitleAutoSync.STATE_NO_REFERENCE) {
                            showNotice(getString(R.string.autosync_notice_no_reference));
                        } else if (state == com.brouken.player.autosync.SubtitleAutoSync.STATE_FAILED) {
                            showNotice(getString(R.string.autosync_notice_failed));
                        }
                    }

                    @Override
                    public void onSynced(@NonNull String selectedKey, @NonNull String subtitleKey, @NonNull java.io.File retimedFile) {
                        if (!video.equals(mPrefs.mediaUri) || player == null) {
                            return;
                        }
                        applyAutoSync(id, subtitleKey, retimedFile);
                    }
                });
    }

    private int apiSubIndex(String id) {
        for (int i = 0; i < apiSubs.size(); i++) {
            if (id.equals(apiSubs.get(i).id)) {
                return i;
            }
        }
        return -1;
    }

    /** The subtitle's language for AutoSync: its code, or "en" from a name like "[AIO Streams] English". */
    @Nullable
    private static String autoSyncLanguage(MediaItem.SubtitleConfiguration subtitle) {
        if (subtitle.language != null && !subtitle.language.isEmpty() && !"und".equals(subtitle.language)) {
            return subtitle.language;
        }
        return com.brouken.player.info.SubtitleChoice.isEnglish(null, subtitle.label) ? "en" : null;
    }

    /**
     * Puts the re-timed copy in place of the subtitle it was made from (the selected one, or another
     * that fits better) and reloads the video where it was, with that subtitle on.
     */
    private void applyAutoSync(String selectedId, String subtitleKey, java.io.File retimedFile) {
        int index = -1;
        for (int i = 0; i < apiSubs.size(); i++) {
            if (subtitleKey.equals(apiSubs.get(i).uri.toString())) {
                index = i;
            }
        }
        if (index < 0 || lastMediaItem == null) {
            autoSyncStateId = selectedId;
            autoSyncState = com.brouken.player.autosync.SubtitleAutoSync.STATE_FAILED;
            if (selectedId.equals(onlineSyncId)) {
                onlineSyncId = null;
                reloadWithSubtitles(selectedId, getString(R.string.subtitle_online_added));
            }
            return;
        }
        final MediaItem.SubtitleConfiguration original = apiSubs.get(index);
        final String extension = retimedFile.getName().substring(retimedFile.getName().lastIndexOf('.') + 1);
        final String mime = "vtt".equals(extension) ? androidx.media3.common.MimeTypes.TEXT_VTT
                : "ass".equals(extension) ? androidx.media3.common.MimeTypes.TEXT_SSA
                : androidx.media3.common.MimeTypes.APPLICATION_SUBRIP;
        apiSubs.set(index, original.buildUpon().setUri(Uri.fromFile(retimedFile)).setMimeType(mime).build());
        final String id = original.id;
        autoSyncDone.add(id);
        autoSyncStateId = id;
        autoSyncState = com.brouken.player.autosync.SubtitleAutoSync.STATE_SYNCED;
        // The copy is already in time: no manual fixes on top
        SubtitleDelayRenderer.setDelayUs(0);
        com.brouken.player.subtitle.SubtitleSpeed.reset();

        final boolean online = selectedId.equals(onlineSyncId);
        onlineSyncId = null;
        reloadWithSubtitles(id, getString(online ? R.string.subtitle_online_synced
                : id.equals(selectedId) ? R.string.autosync_done : R.string.autosync_done_other));
    }

    // ---- Reloading the video with new subtitles (the player can't add subtitles while it plays)

    /** The subtitle to turn on at a reload that waits for play, and the note to show then. */
    @Nullable
    private String reloadSelectId;
    @Nullable
    private String reloadNotice;

    /**
     * Reloads the video where it is, with the subtitles of apiSubs and [selectId] on. While paused, it
     * waits for play: as the video restarts an HDR picture dims and comes back, which is better hidden in
     * the start of playback than shown on a still picture.
     */
    private void reloadWithSubtitles(String selectId, @Nullable String notice) {
        if (player == null || lastMediaItem == null) {
            return;
        }
        reloadSelectId = selectId;
        reloadNotice = notice;
        if (player.getPlayWhenReady()) {
            applyReload();
        }
    }

    private void applyReload() {
        if (player == null || lastMediaItem == null || reloadSelectId == null) {
            return;
        }
        final String id = reloadSelectId;
        final String notice = reloadNotice;
        reloadSelectId = null;
        reloadNotice = null;
        final long position = player.getCurrentPosition();
        final boolean playWhenReady = player.getPlayWhenReady();
        lastMediaItem = lastMediaItem.buildUpon().setSubtitleConfigurations(new ArrayList<>(apiSubs)).build();
        pendingSubtitleId = id;
        player.setMediaItem(lastMediaItem, position);
        player.prepare();
        player.setPlayWhenReady(playWhenReady);
        if (notice != null) {
            showNotice(notice);
        }
    }

    /** The AutoSync line of the Subtitles panel, for the selected subtitle; null when it doesn't apply. */
    @Nullable
    private String autoSyncStatusText(@Nullable String selectedId) {
        if (selectedId == null || !selectedId.equals(autoSyncStateId)) {
            return selectedId != null && autoSyncDone.contains(selectedId) ? null : getString(R.string.autosync_tap);
        }
        switch (autoSyncState) {
            case com.brouken.player.autosync.SubtitleAutoSync.STATE_IN_PROGRESS:
                return getString(R.string.autosync_in_progress);
            case com.brouken.player.autosync.SubtitleAutoSync.STATE_SYNCED:
                return getString(R.string.autosync_synced);
            case com.brouken.player.autosync.SubtitleAutoSync.STATE_NOT_NEEDED:
                return getString(R.string.autosync_not_needed);
            case com.brouken.player.autosync.SubtitleAutoSync.STATE_NO_REFERENCE:
                return getString(R.string.autosync_no_reference);
            case com.brouken.player.autosync.SubtitleAutoSync.STATE_NO_FIT:
                return getString(R.string.autosync_no_fit);
            default:
                return getString(R.string.autosync_failed);
        }
    }

    // ---- Subtitle turned on by itself

    /** Video whose subtitle was already chosen, by NCP or by hand: not chosen again for a new player. */
    @Nullable
    private Uri subtitleAutoUri;
    /** Subtitle in use when the player was released, put back when the same video plays again. */
    @Nullable
    private String subtitleLastId;

    /** Remembers the subtitle in use, for {@link #autoSelectSubtitle(Tracks)} with the next player. */
    private void rememberSubtitle() {
        if (player != null && mPrefs.mediaUri != null && mPrefs.mediaUri.equals(subtitleAutoUri)
                && !player.getCurrentTracks().isEmpty()) {
            subtitleLastId = getSelectedTrack(C.TRACK_TYPE_TEXT);
        }
    }

    /**
     * When a video's tracks are first known, turns on its best English subtitle (SRT first, see
     * {@link com.brouken.player.info.SubtitleChoice}). For the same video in a new player (e.g. back from
     * the background) the subtitle in use before is put back instead.
     */
    private void autoSelectSubtitle(Tracks tracks) {
        if (player == null || mPrefs.mediaUri == null || tracks.isEmpty()) {
            return;
        }
        if (mPrefs.mediaUri.equals(subtitleAutoUri)) {
            final String lastId = subtitleLastId;
            subtitleLastId = null;
            // (files opened in NCP itself get theirs back from the saved settings, see setSelectedTracks)
            if (apiAccess && lastId != null) {
                selectSubtitle(tracks, lastId);
            }
            return;
        }
        subtitleAutoUri = mPrefs.mediaUri;
        subtitleLastId = null;
        if (!mPrefs.subtitleAutoEnglish) {
            return;
        }
        // A subtitle chosen earlier for this file is put back when it's ready (setSelectedTracks)
        if (!apiAccess && mPrefs.subtitleTrackId != null) {
            return;
        }
        Tracks.Group bestGroup = null;
        int bestIndex = -1;
        int bestScore = com.brouken.player.info.SubtitleChoice.NONE;
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != C.TRACK_TYPE_TEXT) {
                continue;
            }
            for (int i = 0; i < group.length; i++) {
                if (!group.isTrackSupported(i)) {
                    continue;
                }
                final Format format = group.getTrackFormat(i);
                final int score = com.brouken.player.info.SubtitleChoice.score(format.language, format.label,
                        format.sampleMimeType, format.codecs,
                        (format.selectionFlags & C.SELECTION_FLAG_FORCED) != 0,
                        (format.selectionFlags & C.SELECTION_FLAG_DEFAULT) != 0,
                        (format.roleFlags & C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND) != 0);
                if (score > bestScore) {
                    bestScore = score;
                    bestGroup = group;
                    bestIndex = i;
                }
            }
        }
        if (bestGroup == null || bestGroup.isTrackSelected(bestIndex)) {
            return;
        }
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(new TrackSelectionOverride(bestGroup.getMediaTrackGroup(), bestIndex))
                .build());
    }

    @Override
    protected void onDestroy() {
        if (together != null) {
            together.leave();
        }
        GlassBackdrop.detach();
        super.onDestroy();
    }

    /** A glass ring behind [view] when it has the remote's focus, and the lift of glass buttons. */
    private void addFocusRing(View view) {
        if (!(view instanceof ImageButton)) {
            return;
        }
        final android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused},
                GlassDrawable.focusRing(this, GlassDrawable.SHAPE_OVAL, 0));
        final android.graphics.drawable.Drawable original = view.getBackground();
        states.addState(new int[0], original != null ? original : new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        view.setBackground(states);
        GlassDrawable.makePressable(view);
    }

    // ---- Notices: a small pill at the top right, for news about subtitles

    @Nullable
    private TextView noticeView;
    private final Runnable noticeHide = () -> {
        if (noticeView != null) {
            noticeView.animate().alpha(0f).setDuration(300).withEndAction(() -> {
                if (noticeView != null) {
                    noticeView.setVisibility(View.GONE);
                }
            }).start();
        }
    };

    /** Shows [text] for a few seconds in the top right corner, out of the way of the picture. */
    private void showNotice(String text) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode()) {
            return;
        }
        if (noticeView == null) {
            final TextView notice = new TextView(this);
            notice.setBackground(LiquidGlassDrawable.regular(this, GlassDrawable.SHAPE_CAPSULE, 0));
            notice.setTextColor(Color.WHITE);
            notice.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            notice.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            notice.setPadding(Utils.dpToPx(16), Utils.dpToPx(10), Utils.dpToPx(18), Utils.dpToPx(10));
            notice.setMaxWidth(Utils.dpToPx(360));
            final android.graphics.drawable.Drawable icon = androidx.core.content.ContextCompat.getDrawable(this,
                    R.drawable.exo_ic_subtitle_on);
            if (icon != null) {
                icon.mutate().setTint(Color.WHITE);
                icon.setBounds(0, 0, Utils.dpToPx(18), Utils.dpToPx(18));
                notice.setCompoundDrawablesRelative(icon, null, null, null);
                notice.setCompoundDrawablePadding(Utils.dpToPx(8));
            }
            notice.setGravity(android.view.Gravity.CENTER_VERTICAL);
            notice.setVisibility(View.GONE);
            ((ViewGroup) findViewById(android.R.id.content)).addView(notice, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    android.view.Gravity.TOP | android.view.Gravity.END));
            noticeView = notice;
        }
        final TextView notice = noticeView;
        final FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) notice.getLayoutParams();
        params.topMargin = windowInsetTop + Utils.dpToPx(24);
        params.setMarginEnd(dockInsetRight + Utils.dpToPx(24));
        notice.setLayoutParams(params);
        notice.setText(text);
        notice.bringToFront();
        notice.removeCallbacks(noticeHide);
        notice.animate().cancel();
        if (notice.getVisibility() != View.VISIBLE) {
            notice.setAlpha(0f);
            notice.setTranslationY(-Utils.dpToPx(8));
            notice.setVisibility(View.VISIBLE);
        }
        notice.animate().alpha(1f).translationY(0f).setDuration(250).start();
        notice.postDelayed(noticeHide, 4000);
    }

    // ---- English subtitles from the internet

    /** Video already checked for (or given) subtitles from the internet. */
    @Nullable
    private Uri onlineSubsUri;
    @Nullable
    private com.brouken.player.info.TitleLookup.Handle onlineSubsHandle;

    /**
     * A video from Nuvio with no English subtitle in text (only picture-based ones like PGS, which can't
     * be restyled, or none at all): English subtitles are fetched from OpenSubtitles, the first is
     * turned on, and AutoSync times it to the video (the picture-based subtitle serves as reference).
     */
    private void maybeFindSubtitlesOnline(Tracks tracks) {
        if (!mPrefs.subtitleOnline || !mPrefs.subtitleAutoEnglish || !apiAccess || player == null
                || mPrefs.mediaUri == null || tracks.isEmpty() || mPrefs.mediaUri.equals(onlineSubsUri)
                || mediaTitle == null || mediaTitle.title.isEmpty()) {
            return;
        }
        onlineSubsUri = mPrefs.mediaUri;
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != C.TRACK_TYPE_TEXT) {
                continue;
            }
            for (int i = 0; i < group.length; i++) {
                final Format format = group.getTrackFormat(i);
                if (group.isTrackSupported(i) && com.brouken.player.info.SubtitleChoice.isEnglishText(format.language,
                        format.label, format.sampleMimeType, format.codecs,
                        (format.selectionFlags & C.SELECTION_FLAG_FORCED) != 0)) {
                    return;
                }
            }
        }
        if (onlineSubsHandle != null) {
            onlineSubsHandle.cancel();
        }
        final Uri video = mPrefs.mediaUri;
        final String fileName = streamFileName != null ? streamFileName : mediaFileName;
        onlineSubsHandle = com.brouken.player.info.OnlineSubtitles.findEnglish(mediaTitle.title, mediaTitle.year,
                mediaTitle.episode, fileName, 3, found -> {
                    if (found.isEmpty() || player == null || lastMediaItem == null || !video.equals(mPrefs.mediaUri)) {
                        return;
                    }
                    addOnlineSubtitles(found);
                });
    }

    /** Adds the subtitles found; the first is timed to the video, then loaded and turned on. */
    private void addOnlineSubtitles(List<com.brouken.player.info.OnlineSubtitles.Found> found) {
        String firstId = null;
        for (int i = 0; i < found.size(); i++) {
            final String id = API_SUB_ID_PREFIX + apiSubs.size();
            final String label = i == 0 ? getString(R.string.subtitle_online_name)
                    : getString(R.string.subtitle_online_name_more, i + 1);
            apiSubs.add(new MediaItem.SubtitleConfiguration.Builder(Uri.parse(found.get(i).url))
                    .setMimeType(MimeTypes.APPLICATION_SUBRIP)
                    .setLanguage("en")
                    .setLabel(label)
                    .setId(id)
                    .build());
            if (firstId == null) {
                firstId = id;
            }
        }
        if (autoSyncMediaPossible()) {
            // Timed to the video first, then loaded with one reload (not one to add it and one to fix it)
            onlineSyncId = firstId;
            startAutoSync(firstId);
        } else {
            reloadWithSubtitles(firstId, getString(R.string.subtitle_online_added));
        }
    }

    /** The subtitle found online being timed before it's loaded. */
    @Nullable
    private String onlineSyncId;

    /** Turns on the subtitle with this format id, or turns subtitles off for "#none". */
    private void selectSubtitle(Tracks tracks, String id) {
        if ("#none".equals(id)) {
            player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setIgnoredTextSelectionFlags(~C.SELECTION_FLAG_FORCED)
                    .build());
            return;
        }
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != C.TRACK_TYPE_TEXT) {
                continue;
            }
            for (int i = 0; i < group.length; i++) {
                final String formatId = group.getTrackFormat(i).id;
                if (id.equals(formatId) || subtitleId(id).equals(subtitleId(formatId))) {
                    if (!group.isTrackSelected(i)) {
                        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                .setOverrideForType(new TrackSelectionOverride(group.getMediaTrackGroup(), i))
                                .build());
                    }
                    return;
                }
            }
        }
    }

    // ---- Picture: fit, fill, stretch or a given shape, and zoom (as VLC or Kodi)

    private static final int PICTURE_FIT = 0;
    private static final int PICTURE_FILL = 1;
    private static final int PICTURE_STRETCH = 2;
    /** Fit, fill or stretch; with fit, {@link #pictureAspect} may give the shape. */
    private int pictureMode = PICTURE_FIT;
    /** The shape forced on the picture (width / height), 0 for the video's own. */
    private float pictureAspect = 0f;
    /** Zoom in percent, from the picture's size in that format. */
    private int pictureZoom = 100;
    /** The video these were picked for. */
    @Nullable
    private Uri pictureUri;

    private static final float[] PICTURE_SHAPES = {4 / 3f, 16 / 10f, 16 / 9f, 1.85f, 2f, 2.1f, 21 / 9f, 2.35f, 2.39f};
    private static final String[] PICTURE_SHAPE_LABELS = {"4:3", "16:10", "16:9", "1.85:1", "2:1", "21:10", "21:9", "2.35:1", "2.39:1"};

    private void showPicturePopup(View anchor) {
        if (player == null) {
            return;
        }
        readPictureFromView();
        final ControlsPopup popup = new ControlsPopup(this);
        popup.addHeader(getString(R.string.popup_picture));
        // Zoom first: a bit more of the picture, with less black bars, without stretching it
        popup.addStepper(getString(R.string.popup_zoom), pictureZoom + "%", direction -> {
            if (direction == 0) {
                pictureZoom = 100;
            } else {
                pictureZoom = Math.max(50, Math.min(300, pictureZoom + (Math.abs(direction) >= 10 ? 25 : 5) * Integer.signum(direction)));
            }
            pictureUri = mPrefs.mediaUri;
            applyPicture();
            return pictureZoom + "%";
        });
        popup.addDivider();
        popup.addLiveOption(getString(R.string.picture_fit), getString(R.string.picture_fit_detail),
                pictureMode == PICTURE_FIT && pictureAspect == 0f, () -> pickPicture(PICTURE_FIT, 0f));
        popup.addLiveOption(getString(R.string.picture_fill), getString(R.string.picture_fill_detail),
                pictureMode == PICTURE_FILL, () -> pickPicture(PICTURE_FILL, 0f));
        popup.addLiveOption(getString(R.string.picture_stretch), getString(R.string.picture_stretch_detail),
                pictureMode == PICTURE_STRETCH, () -> pickPicture(PICTURE_STRETCH, 0f));
        for (int i = 0; i < PICTURE_SHAPES.length; i++) {
            final float shape = PICTURE_SHAPES[i];
            popup.addLiveOption(PICTURE_SHAPE_LABELS[i], null,
                    pictureMode == PICTURE_FIT && Math.abs(pictureAspect - shape) < 0.001f, () -> pickPicture(PICTURE_FIT, shape));
        }
        popup.addHint(getString(R.string.popup_picture_hint));
        showControlsPopup(popup, anchor);
    }

    private void pickPicture(int mode, float aspect) {
        pictureMode = mode;
        pictureAspect = aspect;
        pictureUri = mPrefs.mediaUri;
        applyPicture();
    }

    /** Shows the picture as picked: its shape, how it fills the screen, and the zoom. */
    private void applyPicture() {
        playerView.setForcedAspectRatio(pictureMode == PICTURE_FIT ? pictureAspect : 0f);
        final float zoom = pictureZoom / 100f;
        if (pictureMode == PICTURE_STRETCH) {
            playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FILL);
            playerView.setScale(zoom);
        } else if (pictureMode == PICTURE_FILL) {
            playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_ZOOM);
            playerView.setScale(zoom);
        } else if (pictureZoom == 100) {
            playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
            playerView.setScale(1f);
        } else {
            // As pinching does: the picture's frame covers the screen and the picture is scaled from
            // its fitting size (so that a larger picture isn't cut to the fitting frame)
            playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_ZOOM);
            playerView.setScale(fitScale() * zoom);
        }
        updatebuttonAspectRatioIcon();
    }

    /** In the covering (zoom) mode, the scale at which the picture just fits the screen. */
    private float fitScale() {
        final float aspect = playerView.getPictureAspectRatio();
        if (aspect <= 0 || playerView.getWidth() <= 0 || playerView.getHeight() <= 0) {
            return 1f;
        }
        final float screen = playerView.getWidth() / (float) playerView.getHeight();
        return Math.min(screen / aspect, aspect / screen);
    }

    /** After pinching or the remote's zoom, the panel starts from what's on screen. */
    private void readPictureFromView() {
        final float scale = playerView.getVideoSurfaceView() != null ? playerView.getVideoSurfaceView().getScaleX() : 1f;
        switch (playerView.getResizeMode()) {
            case AspectRatioFrameLayout.RESIZE_MODE_FILL:
                pictureMode = PICTURE_STRETCH;
                pictureZoom = Math.round(scale * 20) * 5;
                break;
            case AspectRatioFrameLayout.RESIZE_MODE_ZOOM:
                if (pictureMode == PICTURE_FILL) {
                    pictureZoom = Math.round(scale * 20) * 5;
                } else {
                    pictureMode = PICTURE_FIT;
                    pictureZoom = Math.round(scale / fitScale() * 20) * 5;
                }
                break;
            default:
                if (pictureMode != PICTURE_FIT) {
                    pictureMode = PICTURE_FIT;
                    pictureAspect = playerView.getForcedAspectRatio();
                }
                pictureZoom = 100;
        }
        pictureZoom = Math.max(50, Math.min(300, pictureZoom));
    }

    private static String speedText(float speed) {
        // 1.25x, 1.5x, 2x
        final String text = String.format(java.util.Locale.ROOT, "%.2f", speed).replaceAll("0+$", "").replaceAll("\\.$", "");
        return text + "\u00d7";
    }

    // ---- Sleep timer: pauses after a time, or at the end of the video; the sound fades out over the
    // last 30 seconds

    private static final long SLEEP_FADE_MS = 30_000;
    /** When to pause (elapsedRealtime), or 0. */
    private long sleepAt;
    /** Pause at the end of the video. */
    private boolean sleepAtEnd;
    private int sleepCustomMinutes = 120;

    private final Runnable sleepTick = new Runnable() {
        @Override
        public void run() {
            if (player == null || (sleepAt == 0 && !sleepAtEnd)) {
                return;
            }
            long remaining;
            if (sleepAtEnd) {
                final long duration = player.getDuration();
                if (duration == C.TIME_UNSET) {
                    playerView.postDelayed(this, 1000);
                    return;
                }
                remaining = (long) ((duration - player.getCurrentPosition()) / Math.max(0.1f, player.getPlaybackParameters().speed)) - 1000;
            } else {
                remaining = sleepAt - android.os.SystemClock.elapsedRealtime();
            }
            if (remaining <= 0) {
                player.pause();
                cancelSleepTimer();
                showNotice(getString(R.string.sleep_timer_paused));
                return;
            }
            // (only while playing: a paused video keeps its full sound for when it's played)
            player.setVolume(player.isPlaying() && remaining < SLEEP_FADE_MS ? remaining / (float) SLEEP_FADE_MS : 1f);
            playerView.postDelayed(this, remaining < SLEEP_FADE_MS ? 250 : 1000);
        }
    };

    private void setSleepTimer(int minutes) {
        playerView.removeCallbacks(sleepTick);
        sleepAtEnd = false;
        sleepAt = minutes > 0 ? android.os.SystemClock.elapsedRealtime() + minutes * 60_000L : 0;
        if (player != null) {
            player.setVolume(1f);
        }
        if (sleepAt != 0) {
            playerView.post(sleepTick);
        }
    }

    private void setSleepAtEnd() {
        setSleepTimer(0);
        sleepAtEnd = true;
        playerView.post(sleepTick);
    }

    private void cancelSleepTimer() {
        playerView.removeCallbacks(sleepTick);
        sleepAt = 0;
        sleepAtEnd = false;
        if (player != null) {
            player.setVolume(1f);
        }
    }

    private String sleepTimerState() {
        if (sleepAtEnd) {
            return getString(R.string.sleep_timer_end);
        }
        if (sleepAt == 0) {
            return getString(R.string.sleep_timer_off);
        }
        final long minutes = Math.max(1, (sleepAt - android.os.SystemClock.elapsedRealtime() + 59_999) / 60_000);
        return getString(R.string.sleep_timer_left, minutes);
    }

    private void showSleepPopup(View anchor) {
        final ControlsPopup popup = new ControlsPopup(this);
        popup.addHeader(getString(R.string.sleep_timer));
        popup.addLiveOption(getString(R.string.sleep_timer_off), null, sleepAt == 0 && !sleepAtEnd, this::cancelSleepTimer);
        for (int minutes : new int[]{15, 30, 45, 60, 90}) {
            popup.addLiveOption(getString(R.string.sleep_timer_minutes, minutes), null, false, () -> setSleepTimer(minutes));
        }
        popup.addLiveOption(getString(R.string.sleep_timer_end), null, sleepAtEnd, this::setSleepAtEnd);
        // Any time up to 12 hours, in 5 minute steps (held: 30)
        popup.addStepper(getString(R.string.sleep_timer_custom), getString(R.string.sleep_timer_minutes, sleepCustomMinutes), direction -> {
            if (direction != 0) {
                sleepCustomMinutes = Math.max(5, Math.min(720, sleepCustomMinutes + (Math.abs(direction) >= 10 ? 30 : 5) * Integer.signum(direction)));
            }
            setSleepTimer(sleepCustomMinutes);
            return getString(R.string.sleep_timer_minutes, sleepCustomMinutes);
        });
        popup.addHint(getString(R.string.sleep_timer_hint));
        showControlsPopup(popup, anchor);
    }

    private void showSpeedPopup(View anchor) {
        if (player == null) {
            return;
        }
        final ControlsPopup popup = new ControlsPopup(this);
        popup.addHeader(getString(R.string.popup_speed));
        final float current = player.getPlaybackParameters().speed;
        // 0.25x to 4x in 0.05 steps (held: 0.25), the middle resets to 1x
        popup.addStepper(getString(R.string.popup_speed_exact), speedText(current), direction -> {
            if (player == null) {
                return speedText(1f);
            }
            float speed = player.getPlaybackParameters().speed;
            if (direction == 0) {
                speed = 1f;
            } else {
                speed = Math.round((speed + (Math.abs(direction) >= 10 ? 0.25f : 0.05f) * Integer.signum(direction)) * 20f) / 20f;
                speed = Math.max(0.25f, Math.min(4f, speed));
            }
            player.setPlaybackSpeed(speed);
            return speedText(speed);
        });
        final float[] speeds = {0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f};
        for (float speed : speeds) {
            final String label = speed == 1f ? getString(R.string.popup_speed_normal) : speedText(speed);
            popup.addOption(label, null, Math.abs(current - speed) < 0.01f, () -> {
                if (player != null) {
                    player.setPlaybackSpeed(speed);
                }
            });
        }
        popup.addDivider();
        // Sleep timer
        final String speedLabel = getString(R.string.popup_speed);
        final Runnable speedPanel = () -> showSpeedPopup(anchor);
        popup.addAction(getString(R.string.sleep_timer) + "  \u00b7  " + sleepTimerState(),
                sub(speedLabel, speedPanel, () -> showSleepPopup(anchor)));
        popup.addAction(getString(R.string.skip_panel) + "  \u00b7  " + skipState(),
                sub(speedLabel, speedPanel, () -> showSkipPopup(anchor)));
        popup.addAction(getString(R.string.together_panel) + "  \u00b7  " + togetherState(),
                sub(speedLabel, speedPanel, () -> showTogetherPopup(anchor)));
        if (playlist != null && playlist.size() > 1) {
            popup.addAction(getString(R.string.playlist_panel) + "  \u00b7  " + playlistState(),
                    sub(speedLabel, speedPanel, () -> showPlaylistPopup(anchor)));
        }
        if (playlistQualities().size() > 1) {
            final String quality = qualityState();
            popup.addAction(getString(R.string.quality_panel) + (quality != null ? "  \u00b7  " + quality : ""),
                    sub(speedLabel, speedPanel, () -> showQualityPopup(anchor)));
        }
        if (playlist != null && playlistVoice >= 0 && playlist.items.get(playlistIndex).voices.size() > 1) {
            popup.addAction(getString(R.string.voice_panel) + "  \u00b7  "
                    + playlist.items.get(playlistIndex).voices.get(playlistVoice).label,
                    sub(speedLabel, speedPanel, () -> showVoicePopup(anchor)));
        }
        // Lock: long press anywhere to unlock (a long press otherwise plays at 2x while held)
        if (!isTvBox) {
            popup.addAction(getString(R.string.popup_lock), () -> playerView.setLocked(true));
        }
        popup.addAction(getString(R.string.popup_all_settings), () ->
                startActivityForResult(new Intent(this, SettingsActivity.class), REQUEST_SETTINGS));
        popup.addHint(getString(R.string.popup_hold_hint));
        showControlsPopup(popup, anchor);
    }

    // ---- Media info panel

    @Nullable
    private TextView mediaInfoView;

    /** Refreshes the panel every second while the controls are visible (bitrates change). */
    private final Runnable mediaInfoRefresh = new Runnable() {
        @Override
        public void run() {
            if (controllerVisible && mPrefs.mediaInfo && player != null && mediaInfoView != null) {
                updateMediaInfo();
                playerView.postDelayed(this, 1000);
            }
        }
    };

    /** Below the title, aligned with its text (the title already keeps clear of cutouts). */
    private void positionMediaInfo() {
        if (mediaInfoView == null || backButton == null) {
            return;
        }
        // Top left, below the back button (and below the centred title's line)
        final FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) mediaInfoView.getLayoutParams();
        final int left = backButton.getLeft() + Utils.dpToPx(4);
        final int top = Math.max(backButton.getBottom(),
                titleView.getVisibility() == View.VISIBLE ? titleView.getBottom() : 0) + Utils.dpToPx(8);
        if (params.leftMargin != Math.max(0, left) || params.topMargin != top) {
            params.leftMargin = Math.max(0, left);
            params.topMargin = top;
            mediaInfoView.post(() -> mediaInfoView.setLayoutParams(params));
        }
    }

    /**
     * Media3 greys out the subtitles button when there is no subtitle track; ours stays usable, its
     * popup can open a subtitle file.
     */
    private void keepSubtitleButtonEnabled() {
        final ImageButton button = exoSubtitleButton;
        if (button != null) {
            playerView.post(() -> {
                button.setEnabled(true);
                button.setAlpha(1f);
            });
        }
    }

    private void updateMediaInfoVisibility() {
        if (controllerVisible) {
            keepSubtitleButtonEnabled();
        }
        if (mediaInfoView == null) {
            return;
        }
        playerView.removeCallbacks(mediaInfoRefresh);
        if (controllerVisible && mPrefs.mediaInfo && player != null) {
            updateMediaInfo();
            playerView.postDelayed(mediaInfoRefresh, 1000);
        } else {
            mediaInfoView.setVisibility(View.GONE);
        }
    }

    private void updateMediaInfo() {
        final CharSequence text = player != null ? buildMediaInfo(player) : null;
        if (mediaInfoView == null) {
            return;
        }
        if (text == null) {
            mediaInfoView.setVisibility(View.GONE);
            return;
        }
        mediaInfoView.setText(text);
        mediaInfoView.setVisibility(View.VISIBLE);
    }

    /**
     * Video: resolution, frame rate, codec, bitrate. HDR: format, and whether Dolby Vision is
     * converted. Audio: codec, channels, sample rate, bitrate. Bitrates are measured from the file
     * (see BitrateMeter) when it doesn't state them.
     */
    @Nullable
    private CharSequence buildMediaInfo(ExoPlayer player) {
        final String mediaSourceText = mediaSourceText();
        final long positionUs = player.getCurrentPosition() * 1000;
        final Format video = player.getVideoFormat();
        final Format audio = player.getAudioFormat();
        String videoRow = null;
        String hdrRow = null;
        String audioRow = null;
        if (video != null) {
            int width = video.width;
            int height = video.height;
            if (width <= 0 || height <= 0) {
                final androidx.media3.common.VideoSize size = player.getVideoSize();
                width = size.width;
                height = size.height;
            }
            final float fps = video.frameRate > 0 ? video.frameRate
                    : com.brouken.player.info.BitrateMeter.getSampleRate(video.id,
                            com.brouken.player.info.BitrateMeter.TYPE_VIDEO, positionUs);
            videoRow = com.brouken.player.info.MediaInfoText.join(
                    com.brouken.player.info.MediaInfoText.resolution(width, height),
                    com.brouken.player.info.MediaInfoText.frameRate(fps),
                    com.brouken.player.info.MediaInfoText.videoCodec(video.sampleMimeType, video.codecs),
                    com.brouken.player.info.MediaInfoText.bitrate(trackBitrate(video,
                            com.brouken.player.info.BitrateMeter.TYPE_VIDEO, positionUs)));
            if (upscaleModelOn != null && upscaleStats.upscaling) {
                // Upscaled: by which network (the panel under the sun has its time per frame)
                videoRow = com.brouken.player.info.MediaInfoText.join(videoRow, getString(R.string.media_info_upscaled,
                        com.brouken.player.picture.upscale.Upscaler.name(upscaleModelOn, upscaleQualityOn != null
                                ? upscaleQualityOn : com.brouken.player.picture.upscale.Upscaler.Quality.STANDARD)));
            }
            final boolean dolbyVisionSource = MimeTypes.VIDEO_DOLBY_VISION.equals(video.sampleMimeType)
                    || DoviConvertingExtractorsFactory.isHdr10PlusFormat(video);
            hdrRow = com.brouken.player.info.MediaInfoText.hdr(hdrFormatLabel(video), dolbyVisionSource);
        }
        if (audio != null) {
            audioRow = com.brouken.player.info.MediaInfoText.join(
                    com.brouken.player.info.MediaInfoText.audioCodec(audio.sampleMimeType,
                            com.brouken.player.info.AudioFeatures.isAtmos(audio.id, audio.sampleMimeType, audio.label, mediaReleaseName)),
                    com.brouken.player.info.MediaInfoText.channels(audio.channelCount),
                    com.brouken.player.info.MediaInfoText.sampleRate(audio.sampleRate),
                    com.brouken.player.info.MediaInfoText.bitrate(trackBitrate(audio,
                            com.brouken.player.info.BitrateMeter.TYPE_AUDIO, positionUs)));
            if (audioPassthrough) {
                // Sent as it is to the TV, soundbar or receiver (HDMI), which decodes it
                audioRow = com.brouken.player.info.MediaInfoText.join(audioRow, getString(R.string.media_info_passthrough));
            }
        }
        // Labels in a column: tab stop after the widest label
        final android.text.TextPaint labelPaint = new android.text.TextPaint(mediaInfoView.getPaint());
        labelPaint.setTypeface(Typeface.DEFAULT_BOLD);
        final android.text.TextPaint valuePaint = mediaInfoView.getPaint();
        final String sourceLabel = getString(R.string.media_info_source);
        final String videoLabel = getString(R.string.media_info_video);
        final String rangeLabel = getString(R.string.media_info_hdr);
        final String audioLabel = getString(R.string.media_info_audio);
        float labelWidth = 0;
        for (String label : new String[]{sourceLabel, videoLabel, rangeLabel, audioLabel}) {
            labelWidth = Math.max(labelWidth, labelPaint.measureText(label));
        }
        final float valueStart = labelWidth + Utils.dpToPx(12);
        final float pairGap = Utils.dpToPx(20);

        // Source and Range share the first line when that line is no wider than the Video/Audio ones
        // (short values like "Blu-ray Remux" and "SDR" otherwise leave the panel ragged)
        boolean shareLine = false;
        float rangeStop = 0;
        if (mediaSourceText != null && hdrRow != null) {
            final float widest = Math.max(videoRow != null ? valuePaint.measureText(videoRow) : 0,
                    audioRow != null ? valuePaint.measureText(audioRow) : 0);
            rangeStop = valueStart + valuePaint.measureText(mediaSourceText) + pairGap;
            final float shared = rangeStop - valueStart + labelPaint.measureText(rangeLabel)
                    + valuePaint.measureText("  ") + valuePaint.measureText(hdrRow);
            shareLine = widest > 0 && shared <= widest;
        }

        final android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder();
        if (shareLine) {
            appendInfoRow(text, sourceLabel, mediaSourceText);
            text.append('\t');
            appendInfoLabel(text, rangeLabel);
            text.append("  ").append(hdrRow);
            appendInfoRow(text, videoLabel, videoRow);
            appendInfoRow(text, audioLabel, audioRow);
        } else {
            appendInfoRow(text, sourceLabel, mediaSourceText);
            appendInfoRow(text, videoLabel, videoRow);
            appendInfoRow(text, rangeLabel, hdrRow);
            appendInfoRow(text, audioLabel, audioRow);
        }
        if (text.length() == 0) {
            return null;
        }
        text.setSpan(new android.text.style.TabStopSpan.Standard(Math.round(valueStart)),
                0, text.length(), android.text.Spanned.SPAN_INCLUSIVE_INCLUSIVE);
        if (shareLine) {
            text.setSpan(new android.text.style.TabStopSpan.Standard(Math.round(rangeStop)),
                    0, text.length(), android.text.Spanned.SPAN_INCLUSIVE_INCLUSIVE);
        }
        return text;
    }

    /**
     * Source from the first name that tells it: the stream's real file name, the file name in the
     * address, then the title sent by the app (Nuvio sends a clean one).
     */
    private void updateMediaSource() {
        String tag = null;
        String container = null;
        final Uri uri = mPrefs != null ? mPrefs.mediaUri : null;
        for (String name : new String[]{streamFileName, mediaFileName, uri != null ? uri.getLastPathSegment() : null, apiTitle}) {
            if (tag == null) {
                tag = com.brouken.player.info.MediaTitle.sourceTag(name);
            }
            if (container == null) {
                container = com.brouken.player.info.MediaTitle.container(name);
            }
        }
        mediaSourceTag = tag;
        mediaNameContainer = container;
    }

    /**
     * "Blu-ray Remux · MKV": the container comes from the demuxer when it's known, so there is
     * always a Source when a name says nothing.
     */
    @Nullable
    private String mediaSourceText() {
        String container = null;
        if (player != null) {
            final Format video = player.getVideoFormat();
            if (video != null) {
                container = com.brouken.player.info.MediaTitle.containerFromMimeType(video.containerMimeType);
            }
        }
        if (container == null) {
            container = mediaNameContainer;
        }
        return com.brouken.player.info.MediaInfoText.join(mediaSourceTag, container);
    }

    /**
     * Nuvio sends "Blade Runner 2049" without the year, but the file it plays usually has it
     * ("Blade.Runner.2049.2017.2160p…"): with the year, the catalogue lookup (logo, artwork, details,
     * content warnings) can tell a film from another of the same name. Also fixes "Wonder Woman 1984",
     * which alone reads as "Wonder Woman" from 1984.
     */
    private void refineTitleFromStream(String streamName) {
        if (mediaTitle == null || mediaTitle.title.isEmpty()) {
            return;
        }
        final com.brouken.player.info.MediaTitle fromStream = com.brouken.player.info.MediaTitle.parse(streamName);
        if (fromStream.year == null || fromStream.year.equals(mediaTitle.year)
                || (fromStream.episode != null) != (mediaTitle.episode != null)) {
            return;
        }
        final String streamTitle = com.brouken.player.info.MediaTitle.normalize(fromStream.title);
        final String title;
        if (streamTitle.equals(com.brouken.player.info.MediaTitle.normalize(mediaTitle.title))) {
            title = mediaTitle.title;
        } else if (mediaTitle.year != null && streamTitle.equals(com.brouken.player.info.MediaTitle.normalize(
                mediaTitle.title + " " + mediaTitle.year))) {
            title = mediaTitle.title + " " + mediaTitle.year;
        } else {
            return;
        }
        if (mediaTitle.year != null && title.equals(mediaTitle.title)) {
            // Both name a year for the same title: keep the one that was sent
            return;
        }
        mediaTitle = new com.brouken.player.info.MediaTitle(title, fromStream.year, mediaTitle.episode);
        titleLookupUri = null;
        startTitleLookup();
        if (parentalGuideUri != null && !videoLoading) {
            // Already looked up with the name alone
            parentalGuideUri = null;
            startParentalGuide();
        }
    }

    /** A line of the media info panel: label, tab, value (nothing when there's no value). */
    private static void appendInfoRow(android.text.SpannableStringBuilder text, String label, @Nullable String value) {
        if (value == null) {
            return;
        }
        if (text.length() > 0) {
            text.append('\n');
        }
        appendInfoLabel(text, label);
        text.append('\t').append(value);
    }

    private static void appendInfoLabel(android.text.SpannableStringBuilder text, String label) {
        final int start = text.length();
        text.append(label);
        text.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), start, text.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new android.text.style.ForegroundColorSpan(0xB3FFFFFF), start, text.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    /** Measured bitrate of the playing track, or the one stated in the file, in bits per second. */
    private static long trackBitrate(Format format, int type, long positionUs) {
        final long measured = com.brouken.player.info.BitrateMeter.getBitrate(format.id, type, positionUs);
        if (measured > 0) {
            return measured;
        }
        if (format.averageBitrate > 0) {
            return format.averageBitrate;
        }
        return format.bitrate;
    }

    // ---- Headphone virtual surround

    private void registerAudioDeviceCallback() {
        audioDeviceCallback = new AudioDeviceCallback() {
            @Override
            public void onAudioDevicesAdded(AudioDeviceInfo[] addedDevices) {
                onAudioDevicesChanged();
            }

            @Override
            public void onAudioDevicesRemoved(AudioDeviceInfo[] removedDevices) {
                onAudioDevicesChanged();
            }
        };
        // The callback is also called right away with the devices already connected
        mAudioManager.registerAudioDeviceCallback(audioDeviceCallback, null);
    }

    private void unregisterAudioDeviceCallback() {
        if (audioDeviceCallback != null) {
            mAudioManager.unregisterAudioDeviceCallback(audioDeviceCallback);
            audioDeviceCallback = null;
        }
    }

    private void onAudioDevicesChanged() {
        if (virtualSurround == null) {
            return;
        }
        final boolean headphones = AudioRoutes.hasHeadphones(this);
        if (headphones != virtualSurround.isHeadphonesConnected()) {
            virtualSurround.setHeadphonesConnected(headphones);
            updateButtonVirtualSurround();
        }
    }

    private void updateButtonVirtualSurround() {
        if (buttonVirtualSurround == null) {
            return;
        }
        final boolean on = virtualSurround != null && !virtualSurroundBypassed && virtualSurround.isHeadphonesConnected();
        buttonVirtualSurround.setImageAlpha(on ? 255 : 100);
    }

    private void showVirtualSurroundState() {
        if (virtualSurround == null) {
            return;
        }
        final String text;
        if (virtualSurroundBypassed) {
            text = getString(R.string.virtual_surround_off);
        } else if (!virtualSurround.isHeadphonesConnected()) {
            text = getString(R.string.virtual_surround_no_headphones);
        } else if (Prefs.getBundledProfile(this) != null) {
            text = getString(R.string.virtual_surround_on_profile);
        } else {
            text = getString(R.string.virtual_surround_on, getString(R.string.virtual_surround_room_virtual));
        }
        Utils.showText(playerView, text);
    }

    /** Live tuning of the virtual surround (long press on its button). */
    private void showVirtualSurroundTuning() {
        playerView.setControllerShowTimeoutMs(-1);
        VirtualSurroundTuning.show(this, mPrefs, !virtualSurroundBypassed,
                new VirtualSurroundTuning.Listener() {
                    @Override
                    public void onRoomChanged(RoomModel room) {
                        if (virtualSurround != null) {
                            virtualSurround.setRoom(room);
                        }
                    }

                    @Override
                    public void onDialogueChanged(int decibels) {
                        if (virtualSurround != null) {
                            virtualSurround.setDialogueBoost(decibels);
                        }
                    }

                    @Override
                    public void onEffectToggled(boolean on) {
                        virtualSurroundBypassed = !on;
                        if (virtualSurround != null) {
                            virtualSurround.setUserBypassed(virtualSurroundBypassed);
                        }
                        updateButtonVirtualSurround();
                    }

                    @Override
                    public void onClosed() {
                        resetHideCallbacks();
                    }
                });
    }

    /**
     * Collects how a Dolby Vision video is played and, with diagnostics enabled, shows it in a dialog
     * whenever playback is paused. Nothing is drawn over the video while it plays, since an overlay
     * can make the display leave Dolby Vision mode.
     */
    /** The audio goes out undecoded (HDMI passthrough to a TV, soundbar or receiver). */
    private boolean audioPassthrough;

    private class DoviDiagnostics implements AnalyticsListener {
        @Override
        public void onAudioTrackInitialized(@NonNull EventTime eventTime,
                                            @NonNull androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig config) {
            audioPassthrough = !androidx.media3.common.util.Util.isEncodingLinearPcm(config.encoding);
        }

        @Override
        public void onAudioTrackReleased(@NonNull EventTime eventTime,
                                         @NonNull androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig config) {
            audioPassthrough = false;
        }

        @Nullable
        private Format videoFormat;
        @Nullable
        private String decoderName;
        private boolean played;

        @Override
        public void onVideoInputFormatChanged(@NonNull EventTime eventTime, @NonNull Format format,
                                              @Nullable DecoderReuseEvaluation decoderReuseEvaluation) {
            videoFormat = format;
        }

        @Override
        public void onVideoDecoderInitialized(@NonNull EventTime eventTime, @NonNull String decoderName,
                                              long initializedTimestampMs, long initializationDurationMs) {
            this.decoderName = decoderName;
            played = false;
        }

        @Override
        public void onIsPlayingChanged(@NonNull EventTime eventTime, boolean isPlaying) {
            if (isPlaying) {
                played = true;
                return;
            }
            final Format format = videoFormat;
            final String decoder = decoderName;
            if (!played || format == null || decoder == null
                    || !(MimeTypes.VIDEO_DOLBY_VISION.equals(format.sampleMimeType)
                            || DoviConvertingExtractorsFactory.isHdr10PlusFormat(format))
                    || player == null || player.getPlaybackState() != Player.STATE_READY
                    // only when the user pauses, not when the app goes to the background
                    || !hasWindowFocus()
                    || (doviDiagnosticsDialog != null && doviDiagnosticsDialog.isShowing())) {
                return;
            }
            showDoviDiagnostics(format, decoder);
        }
    }

    @Nullable
    private AlertDialog doviDiagnosticsDialog;

    /** HDR format of the video (see MediaInfoText#hdr for the media info panel), or null for SDR. */
    @Nullable
    private String hdrFormatLabel(Format format) {
        if (MimeTypes.VIDEO_DOLBY_VISION.equals(DoviRenderersFactory.getLastVideoCodecMimeType())) {
            if (DoviConvertingExtractorsFactory.isConvertedFormat(format)) {
                // Profile 7 converted to 8.1: "Dolby Vision 8 (7MEL)" / "Dolby Vision 8 (7FEL)"
                final DoviSampleConverter converter = DoviConvertingExtractorsFactory.getLastActiveConverter();
                final DoviRpu.ElType elType = converter != null ? converter.getLastElType() : DoviRpu.ElType.NONE;
                return "Dolby Vision 8 (7" + (elType != DoviRpu.ElType.NONE ? elType.name() : "") + ")";
            }
            final int profile = dolbyVisionProfile(format.codecs);
            return profile > 0 ? "Dolby Vision " + profile : "Dolby Vision";
        }
        final boolean hevc = MimeTypes.VIDEO_H265.equals(format.sampleMimeType)
                || MimeTypes.VIDEO_DOLBY_VISION.equals(format.sampleMimeType);
        if (DoviConvertingExtractorsFactory.isHdr10PlusFormat(format)) {
            final DoviSampleConverter converter = DoviConvertingExtractorsFactory.getLastActiveConverter();
            if (converter != null && converter.getExistingHdr10PlusSeiCount() > 0) {
                return "HDR10+ original";
            }
            if (converter != null && converter.getInsertedHdr10PlusSeiCount() > 0) {
                return "HDR10+ converted";
            }
        } else if (hevc && DoviConvertingExtractorsFactory.getLastObservedHdr10Plus() == 1) {
            return "HDR10+ original";
        }
        if (format.colorInfo != null) {
            if (format.colorInfo.colorTransfer == C.COLOR_TRANSFER_ST2084) {
                return "HDR10";
            }
            if (format.colorInfo.colorTransfer == C.COLOR_TRANSFER_HLG) {
                return "HLG";
            }
        }
        // Dolby Vision played through the HEVC decoder: its base layer is HDR10
        if (MimeTypes.VIDEO_DOLBY_VISION.equals(format.sampleMimeType)
                || DoviConvertingExtractorsFactory.isHdr10PlusFormat(format)) {
            return "HDR10";
        }
        return null;
    }

    /** Dolby Vision profile from a codecs string such as "dvhe.08.06" or "dav1.10.09", or 0. */
    private static int dolbyVisionProfile(@Nullable String codecs) {
        if (codecs == null) {
            return 0;
        }
        final String[] parts = codecs.split("\\.");
        if (parts.length < 2) {
            return 0;
        }
        try {
            return Integer.parseInt(parts[1]);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void showDoviDiagnostics(Format format, String decoder) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        final DoviDeviceSupport support = DoviDeviceSupport.get();
        final String yes = getString(R.string.dv_yes);
        final String no = getString(R.string.dv_no);
        final StringBuilder text = new StringBuilder();
        final boolean hdr10Plus = DoviConvertingExtractorsFactory.isHdr10PlusFormat(format);
        if (hdr10Plus) {
            final DoviSampleConverter converter = DoviConvertingExtractorsFactory.getLastActiveConverter();
            if (converter != null) {
                final String profile = converter.getLastProfile()
                        + (converter.getLastElType() != DoviRpu.ElType.NONE ? " " + converter.getLastElType().name() : "");
                text.append(getString(R.string.dv_diag_hdr10plus_source, profile)).append('\n');
                final Hdr10PlusMetadata metadata = converter.getLastHdr10Plus();
                final long peak = metadata != null ? metadata.getMaxScl() / 10 : 0;
                final long average = metadata != null ? metadata.getAverageMaxrgb() / 10 : 0;
                if (converter.getInsertedHdr10PlusSeiCount() > 0) {
                    text.append(getString(R.string.dv_diag_hdr10plus_sei,
                            converter.getInsertedHdr10PlusSeiCount())).append('\n');
                }
                if (converter.getExistingHdr10PlusSeiCount() > 0) {
                    text.append(getString(R.string.dv_diag_hdr10plus_existing,
                            converter.getExistingHdr10PlusSeiCount())).append('\n');
                }
                if (metadata != null) {
                    text.append(getString(converter.isLastHdr10PlusFromFile()
                            ? R.string.dv_diag_hdr10plus_scene_file : R.string.dv_diag_hdr10plus_scene,
                            peak, average)).append('\n');
                }
                text.append(getString(R.string.dv_diag_rpu, converter.getConvertedRpuCount(),
                        converter.getFailedRpuCount(), converter.getDroppedElNalUnitCount())).append('\n');
                if (converter.getLastError() != null) {
                    text.append(getString(R.string.dv_diag_error, converter.getLastError())).append('\n');
                }
            }
        } else if (DoviConvertingExtractorsFactory.isConvertedFormat(format)) {
            final DoviSampleConverter converter = DoviConvertingExtractorsFactory.getLastActiveConverter();
            text.append(getString(R.string.dv_diag_converted,
                    converter != null ? converter.getLastElType().name() : "?")).append('\n');
            if (converter != null) {
                text.append(getString(R.string.dv_diag_rpu, converter.getConvertedRpuCount(),
                        converter.getFailedRpuCount(), converter.getDroppedElNalUnitCount())).append('\n');
                if (converter.getLastError() != null) {
                    text.append(getString(R.string.dv_diag_error, converter.getLastError())).append('\n');
                }
            }
        } else {
            text.append(getString(R.string.dv_diag_native)).append('\n');
        }
        final String frameRate = format.frameRate > 0
                ? String.format(Locale.US, "%.3f", format.frameRate) : "?";
        if (format.codecs != null) {
            text.append(getString(R.string.dv_diag_format, format.codecs,
                    DoviDeviceSupport.levelName(DoviDeviceSupport.levelFromCodecs(format.codecs)),
                    format.width, format.height, frameRate)).append('\n');
        } else {
            text.append(getString(R.string.dv_diag_format_plain, "HEVC",
                    format.width, format.height, frameRate)).append('\n');
        }
        final String codecMimeType = DoviRenderersFactory.getLastVideoCodecMimeType();
        final String mode;
        if (MimeTypes.VIDEO_DOLBY_VISION.equals(codecMimeType)) {
            mode = "Dolby Vision";
        } else if (MimeTypes.VIDEO_H265.equals(codecMimeType)) {
            mode = hdr10Plus ? "HEVC (HDR10+)" : "HEVC (HDR10)";
        } else {
            mode = codecMimeType != null ? codecMimeType : "?";
        }
        text.append(getString(R.string.dv_diag_decoder, decoder, mode)).append('\n');
        if (hdr10Plus) {
            text.append(getString(R.string.dv_diag_hdr10plus_profile,
                    DoviRenderersFactory.wasHdr10PlusProfileSet() ? yes : no)).append('\n');
        }
        text.append(getString(R.string.dv_diag_display,
                DoviDeviceSupport.isDisplayDolbyVision(this) ? yes : no)).append('\n');
        text.append(getString(R.string.dv_diag_display_hdr10plus,
                DoviDeviceSupport.isDisplayHdr10Plus(this) ? yes : no)).append("\n\n");
        text.append(getString(R.string.dv_diag_device));
        if (support.decoders.isEmpty()) {
            text.append("\n\u2022 ").append(getString(R.string.dv_diag_none));
        }
        for (Map.Entry<String, String> entry : support.decoders.entrySet()) {
            text.append("\n\u2022 ").append(entry.getKey()).append(": ").append(entry.getValue());
        }
        doviDiagnosticsDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.dv_diag_title)
                .setMessage(text)
                .setPositiveButton(android.R.string.ok, (dialogInterface, i) -> dialogInterface.dismiss())
                .show();
    }

    private class PlayerListener implements Player.Listener {
        @Override
        public void onVideoSizeChanged(@NonNull androidx.media3.common.VideoSize videoSize) {
            // Another shape of picture may have another ambient light
            updateAmbientShape();
        }

        @Override
        public void onAudioSessionIdChanged(int audioSessionId) {
            try {
                if (loudnessEnhancer != null) {
                    loudnessEnhancer.release();
                }
                loudnessEnhancer = new LoudnessEnhancer(audioSessionId);
            } catch (Exception e) {
                e.printStackTrace();
            }
            AudioEffects.attach(audioSessionId);
            notifyAudioSessionUpdate(true);
        }

        @Override
        public void onTracksChanged(@NonNull Tracks tracks) {
            keepSubtitleButtonEnabled();
            restoreAudio(tracks);
            reportUnplayableVideo(tracks);
            boolean selecting = false;
            if (pendingSubtitleId != null && !tracks.isEmpty()) {
                final String id = pendingSubtitleId;
                pendingSubtitleId = null;
                selectSubtitle(tracks, id);
                selecting = true;
            }
            autoSelectSubtitle(tracks);
            maybeFindSubtitlesOnline(tracks);
            onTracksForUpscale(tracks);
            // (with video effects on, the player reports no video size: the frame takes the format's shape)
            for (Tracks.Group group : tracks.getGroups()) {
                if (group.getType() != C.TRACK_TYPE_VIDEO) {
                    continue;
                }
                for (int i = 0; i < group.length; i++) {
                    if (group.isTrackSelected(i)) {
                        applyFormatAspect(group.getTrackFormat(i));
                    }
                }
            }
            if (!selecting) {
                // (after a reload, these tracks still show the subtitle selected before it: the next
                // call has the right one)
                maybeAutoSyncSubtitle(tracks);
            }
            // (picture-based subtitles are laid out over the picture only)
            updateSubtitleViewMargin();
        }

        @Override
        public void onRenderedFirstFrame() {
            // (for the glass too, where frames aren't reported one by one: tunneled playback)
            playerView.postDelayed(glassVideoShown, 100);
            // (with a still up, it goes when the video reaches the still's frame, see onVideoFrameShown)
            if (stillTargetUs == C.TIME_UNSET) {
                hideResumeStill();
            }
        }

        @Override
        public void onCues(@NonNull androidx.media3.common.text.CueGroup cueGroup) {
            // (after the player view's own listener: the lines as placed here replace its)
            final SubtitleView subtitleView = playerView.getSubtitleView();
            if (subtitleView != null && !styleSampleShown) {
                subtitleView.setCues(placedCues(cueGroup.cues));
            }
        }

        @Override
        public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) {
            if (playWhenReady && reloadSelectId != null) {
                applyReload();
            }
            updatePictureInPicturePlayPause();
        }

        @Override
        public void onPositionDiscontinuity(@NonNull Player.PositionInfo oldPosition,
                                            @NonNull Player.PositionInfo newPosition, int reason) {
            // (frames are late just after a jump, upscaled or not)
            resetUpscalePace();
        }

        @Override
        public void onIsPlayingChanged(boolean isPlaying) {
            videoPlaying = isPlaying;
            // (the video widget shows a frame of it: a new one shortly after it plays, or as it pauses)
            playerView.removeCallbacks(widgetFrame);
            playerView.postDelayed(widgetFrame, isPlaying ? 1500 : 300);
            resetUpscalePace();
            if (isPlaying) {
                // Played (the play button, or the choice itself): the question is answered
                hideResumeChoice();
            }
            playerView.setKeepScreenOn(isPlaying);
            if (isPlaying) {
                hidePauseScreen();
            } else {
                schedulePauseScreen();
            }

            updatePictureInPicturePlayPause();

            if (!isScrubbing) {
                if (isPlaying) {
                    if (shortControllerTimeout) {
                        playerView.setControllerShowTimeoutMs(CONTROLLER_TIMEOUT / 3);
                        shortControllerTimeout = false;
                        restoreControllerTimeout = true;
                    } else {
                        playerView.setControllerShowTimeoutMs(CONTROLLER_TIMEOUT);
                    }
                } else {
                    playerView.setControllerShowTimeoutMs(-1);
                }
            }

            if (!isPlaying) {
                PlayerActivity.locked = false;
            }
        }

        @SuppressLint("SourceLockedOrientationActivity")
        @Override
        public void onPlaybackStateChanged(int state) {
            updatePictureInPicturePlayPause();
            if (state == Player.STATE_BUFFERING) {
                playerView.removeCallbacks(loadingScreenShow);
                // Before the first picture: at once (the title, not a spinner, while it opens); later, a
                // stall shows it only if it lasts
                if (frameRendered) {
                    playerView.postDelayed(loadingScreenShow, LOADING_SCREEN_DELAY_MS);
                } else {
                    playerView.post(loadingScreenShow);
                }
            } else {
                playerView.removeCallbacks(loadingScreenShow);
                hideLoadingScreen();
            }
            boolean isNearEnd = false;
            final long duration = player.getDuration();
            if (duration != C.TIME_UNSET) {
                final long position = player.getCurrentPosition();
                if (position + 4000 >= duration) {
                    isNearEnd = true;
                }
            }
            setEndControlsVisible(haveMedia && (state == Player.STATE_ENDED || isNearEnd));

            if (state == Player.STATE_READY) {
                frameRendered = true;
                frameRenderedUri = mPrefs.mediaUri;
                playlistPlayed = true;
                checkVideoEffects();
                if (askResumeAt != C.TIME_UNSET) {
                    showResumeChoice(askResumeAt);
                    askResumeAt = C.TIME_UNSET;
                }
                // The length is known now: the segments in it, the lookup's second wave, the chapters
                rebuildSkip();
                maybeFetchSegmentsOnline();
                startChapterLookup();

                if (videoLoading) {
                    videoLoading = false;
                    startParentalGuide();

                    if (mPrefs.orientation == Utils.Orientation.UNSPECIFIED) {
                        mPrefs.orientation = Utils.getNextOrientation(mPrefs.orientation);
                        Utils.setOrientation(PlayerActivity.this, mPrefs.orientation);
                    }

                    final Format format = player.getVideoFormat();

                    if (format != null) {
                        if (!isTvBox && mPrefs.orientation == Utils.Orientation.VIDEO) {
                            if (Utils.isPortrait(format)) {
                                PlayerActivity.this.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
                            } else {
                                PlayerActivity.this.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
                            }
                            updateButtonRotation();
                        }

                        updateSubtitleViewMargin(format);
                    }

                    if (duration != C.TIME_UNSET && duration > TimeUnit.MINUTES.toMillis(20)) {
                        timeBar.setKeyTimeIncrement(TimeUnit.MINUTES.toMillis(1));
                    } else {
                        timeBar.setKeyCountIncrement(20);
                    }

                    boolean switched = false;
                    if (mPrefs.frameRateMatching || (mPrefs.resolutionMatching && isTvBox)) {
                        if (play) {
                            if (displayManager == null) {
                                displayManager = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
                            }
                            if (displayListener == null) {
                                displayListener = new DisplayManager.DisplayListener() {
                                    @Override
                                    public void onDisplayAdded(int displayId) {

                                    }

                                    @Override
                                    public void onDisplayRemoved(int displayId) {

                                    }

                                    @Override
                                    public void onDisplayChanged(int displayId) {
                                        if (play) {
                                            play = false;
                                            displayManager.unregisterDisplayListener(this);
                                            if (player != null) {
                                                player.play();
                                            }
                                            if (playerView != null) {
                                                playerView.hideController();
                                            }
                                        }
                                    }
                                };
                            }
                            displayManager.registerDisplayListener(displayListener, null);
                        }
                        final Format videoFormat = player.getVideoFormat();
                        switched = Utils.switchFrameRate(PlayerActivity.this, mPrefs.mediaUri, play,
                                videoFormat != null ? videoFormat.width : 0, videoFormat != null ? videoFormat.height : 0,
                                mPrefs.resolutionMatching && isTvBox, mPrefs.frameRateMatching);
                    }
                    if (!switched) {
                        if (displayManager != null) {
                            displayManager.unregisterDisplayListener(displayListener);
                        }
                        if (play) {
                            play = false;
                            player.play();
                            playerView.hideController();
                        }
                    }

                    updateLoading(false);

                    if (mPrefs.speed <= 0.99f || mPrefs.speed >= 1.01f) {
                        player.setPlaybackSpeed(mPrefs.speed);
                    }
                    if (!apiAccess) {
                        setSelectedTracks(mPrefs.subtitleTrackId, mPrefs.audioTrackId);
                    }
                }
            } else if (state == Player.STATE_ENDED) {
                playbackFinished = true;
                if (playlist != null) {
                    onPlaylistItemEnded();
                } else if (apiAccess) {
                    finish();
                }
            }
        }

        @Override
        public void onPlayerError(PlaybackException error) {
            updateLoading(false);
            if (error instanceof ExoPlaybackException) {
                final ExoPlaybackException exoPlaybackException = (ExoPlaybackException) error;
                if (exoPlaybackException.type == ExoPlaybackException.TYPE_SOURCE) {
                    // The file or stream could not be read: say why instead of stopping silently
                    releasePlayer(false);
                    if (controllerVisible && controllerVisibleFully) {
                        showError(exoPlaybackException);
                    } else {
                        errorToShow = exoPlaybackException;
                    }
                    return;
                }
                if (maybeFallBackToAppAudioDecoder(exoPlaybackException)) {
                    return;
                }
                if (maybeDropUpscaling(exoPlaybackException)) {
                    return;
                }
                if (controllerVisible && controllerVisibleFully) {
                    showError(exoPlaybackException);
                } else {
                    errorToShow = exoPlaybackException;
                }
            }
        }
    }

    /** The GPU couldn't run the upscaler (this session): the video plays again without it. */
    private static boolean upscaleFailed;

    private boolean maybeDropUpscaling(ExoPlaybackException error) {
        if (!effectsActive || upscaleModelOn == null || upscaleFailed) {
            return false;
        }
        boolean effects = error.errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED
                || error.errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED;
        for (Throwable cause = error; cause != null && !effects; cause = cause.getCause()) {
            effects = cause instanceof androidx.media3.common.VideoFrameProcessingException;
        }
        if (!effects) {
            return false;
        }
        Log.w("Upscaler", "failed, playing without it", error);
        upscaleFailed = true;
        playerView.post(() -> {
            restorePlayState = true;
            releasePlayer();
            initializePlayer();
            showNotice(getString(R.string.upscale_failed));
        });
        return true;
    }

    /**
     * A device audio decoder (e.g. c2.dolby.eac3.decoder) failed while decoding: the file is played
     * again from the same position with the app's audio decoders (FFmpeg) first. Once per file.
     *
     * @return whether the player is being restarted
     */
    private boolean maybeFallBackToAppAudioDecoder(ExoPlaybackException error) {
        if (error.type != ExoPlaybackException.TYPE_RENDERER
                || error.rendererFormat == null
                || !MimeTypes.isAudio(error.rendererFormat.sampleMimeType)
                || !(error.getRendererException() instanceof MediaCodecDecoderException)
                || mPrefs.decoderPriority != DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
                || mPrefs.mediaUri == null
                || mPrefs.mediaUri.equals(audioDecoderFallbackUri)) {
            return false;
        }
        audioDecoderFallbackUri = mPrefs.mediaUri;
        final MediaCodecDecoderException decoderException = (MediaCodecDecoderException) error.getRendererException();
        final String decoder = decoderException.codecInfo != null ? decoderException.codecInfo.name : "?";
        Log.w("DVPlayer", "Audio decoder " + decoder + " failed, playing again with the app's audio decoders", error);
        playerView.post(() -> {
            restorePlayState = true;
            releasePlayer();
            initializePlayer();
            Utils.showText(playerView, getString(R.string.audio_decoder_fallback, decoder), 4000);
        });
        return true;
    }

    private void enableRotation() {
        try {
            if (Settings.System.getInt(getContentResolver(), Settings.System.ACCELEROMETER_ROTATION) == 0) {
                Settings.System.putInt(getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, 1);
                restoreOrientationLock = true;
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    boolean useMediaStore() {
        final int targetSdkVersion = getApplicationContext().getApplicationInfo().targetSdkVersion;
        return (isTvBox && Build.VERSION.SDK_INT >= 30 && targetSdkVersion >= 30 && mPrefs.fileAccess.equals("auto")) || mPrefs.fileAccess.equals("mediastore");
    }

    private void openFile(Uri pickerInitialUri) {
        if (useMediaStore()) {
            Intent intent = new Intent(this, MediaStoreChooserActivity.class);
            startActivityForResult(intent, REQUEST_CHOOSER_VIDEO_MEDIASTORE);
        } else if ((isTvBox && mPrefs.fileAccess.equals("auto")) || mPrefs.fileAccess.equals("legacy")) {
            Utils.alternativeChooser(this, pickerInitialUri, true);
        } else {
            enableRotation();

            if (pickerInitialUri == null || Utils.isSupportedNetworkUri(pickerInitialUri)) {
                pickerInitialUri = Utils.getMoviesFolderUri();
            }

            final Intent intent = createBaseFileIntent(Intent.ACTION_OPEN_DOCUMENT, pickerInitialUri);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("video/*");
            intent.putExtra(Intent.EXTRA_MIME_TYPES, Utils.supportedMimeTypesVideo);

            if (Build.VERSION.SDK_INT < 30) {
                final ComponentName systemComponentName = Utils.getSystemComponent(this, intent);
                if (systemComponentName != null) {
                    intent.setComponent(systemComponentName);
                }
            }

            safelyStartActivityForResult(intent, REQUEST_CHOOSER_VIDEO);
        }
    }

    private void loadSubtitleFile(Uri pickerInitialUri) {
        Toast.makeText(PlayerActivity.this, R.string.open_subtitles, Toast.LENGTH_SHORT).show();
        final int targetSdkVersion = getApplicationContext().getApplicationInfo().targetSdkVersion;
        if ((isTvBox && Build.VERSION.SDK_INT >= 30 && targetSdkVersion >= 30 && mPrefs.fileAccess.equals("auto")) || mPrefs.fileAccess.equals("mediastore")) {
            Intent intent = new Intent(this, MediaStoreChooserActivity.class);
            intent.putExtra(MediaStoreChooserActivity.SUBTITLES, true);
            startActivityForResult(intent, REQUEST_CHOOSER_SUBTITLE_MEDIASTORE);
        } else if ((isTvBox && mPrefs.fileAccess.equals("auto")) || mPrefs.fileAccess.equals("legacy")) {
            Utils.alternativeChooser(this, pickerInitialUri, false);
        } else {
            enableRotation();

            final Intent intent = createBaseFileIntent(Intent.ACTION_OPEN_DOCUMENT, pickerInitialUri);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");

            final String[] supportedMimeTypes = {
                    MimeTypes.APPLICATION_SUBRIP,
                    MimeTypes.TEXT_SSA,
                    MimeTypes.TEXT_VTT,
                    MimeTypes.APPLICATION_TTML,
                    "text/*",
                    "application/octet-stream"
            };
            intent.putExtra(Intent.EXTRA_MIME_TYPES, supportedMimeTypes);

            if (Build.VERSION.SDK_INT < 30) {
                final ComponentName systemComponentName = Utils.getSystemComponent(this, intent);
                if (systemComponentName != null) {
                    intent.setComponent(systemComponentName);
                }
            }

            safelyStartActivityForResult(intent, REQUEST_CHOOSER_SUBTITLE);
        }
    }

    private void requestDirectoryAccess() {
        enableRotation();
        final Intent intent = createBaseFileIntent(Intent.ACTION_OPEN_DOCUMENT_TREE, Utils.getMoviesFolderUri());
        safelyStartActivityForResult(intent, REQUEST_CHOOSER_SCOPE_DIR);
    }

    private Intent createBaseFileIntent(final String action, final Uri initialUri) {
        final Intent intent = new Intent(action);

        // http://stackoverflow.com/a/31334967/1615876
        intent.putExtra("android.content.extra.SHOW_ADVANCED", true);

        if (Build.VERSION.SDK_INT >= 26 && initialUri != null) {
            intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri);
        }

        return intent;
    }

    void safelyStartActivityForResult(final Intent intent, final int code) {
        if (intent.resolveActivity(getPackageManager()) == null)
            showSnack(getText(R.string.error_files_missing).toString(), intent.toString());
        else
            startActivityForResult(intent, code);
    }

    private TrackGroup getTrackGroupFromFormatId(int trackType, String id) {
        if ((id == null && trackType == C.TRACK_TYPE_AUDIO ) || player == null) {
            return null;
        }
        for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
            if (group.getType() == trackType) {
                final TrackGroup trackGroup = group.getMediaTrackGroup();
                final Format format = trackGroup.getFormat(0);
                if (Objects.equals(id, format.id)) {
                    return trackGroup;
                }
            }
        }
        return null;
    }

    public void setSelectedTracks(final String subtitleId, final String audioId) {
        if ("#none".equals(subtitleId)) {
            if (trackSelector == null) {
                return;
            }
            trackSelector.setParameters(trackSelector.buildUponParameters().setDisabledTextTrackSelectionFlags(C.SELECTION_FLAG_DEFAULT | C.SELECTION_FLAG_FORCED));
        }

        TrackGroup subtitleGroup = getTrackGroupFromFormatId(C.TRACK_TYPE_TEXT, subtitleId);
        TrackGroup audioGroup = getTrackGroupFromFormatId(C.TRACK_TYPE_AUDIO, audioId);

        TrackSelectionParameters.Builder overridesBuilder = new TrackSelectionParameters.Builder(this);
        TrackSelectionOverride trackSelectionOverride = null;
        final List<Integer> tracks = new ArrayList<>(); tracks.add(0);
        if (subtitleGroup != null) {
            trackSelectionOverride = new TrackSelectionOverride(subtitleGroup, tracks);
            overridesBuilder.addOverride(trackSelectionOverride);
        }
        if (audioGroup != null) {
            trackSelectionOverride = new TrackSelectionOverride(audioGroup, tracks);
            overridesBuilder.addOverride(trackSelectionOverride);
        }

        if (player != null) {
            TrackSelectionParameters.Builder trackSelectionParametersBuilder = player.getTrackSelectionParameters().buildUpon();
            if (trackSelectionOverride != null) {
                trackSelectionParametersBuilder.setOverrideForType(trackSelectionOverride);
            }
            player.setTrackSelectionParameters(trackSelectionParametersBuilder.build());
        }
    }

    private boolean hasOverrideType(final int trackType) {
        TrackSelectionParameters trackSelectionParameters = player.getTrackSelectionParameters();
        for (TrackSelectionOverride override : trackSelectionParameters.overrides.values()) {
            if (override.getType() == trackType)
                return true;
        }
        return false;
    }

    public String getSelectedTrack(final int trackType) {
        if (player == null) {
            return null;
        }
        Tracks tracks = player.getCurrentTracks();

        // Disabled (e.g. selected subtitle "None" - different than default)
        if (!tracks.isTypeSelected(trackType)) {
            return "#none";
        }

        // Audio track set to "Auto"
        if (trackType == C.TRACK_TYPE_AUDIO) {
            if (!hasOverrideType(C.TRACK_TYPE_AUDIO)) {
                return null;
            }
        }

        for (Tracks.Group group : tracks.getGroups()) {
            if (group.isSelected() && group.getType() == trackType) {
                Format format = group.getMediaTrackGroup().getFormat(0);
                return format.id;
            }
        }

        return null;
    }

    void setSubtitleTextSize() {
        setSubtitleTextSize(getResources().getConfiguration().orientation);
    }

    void setSubtitleTextSize(final int orientation) {
        // Tweak text size as fraction size doesn't work well in portrait
        final SubtitleView subtitleView = playerView.getSubtitleView();
        if (subtitleView != null) {
            final float size;
            if (orientation == Configuration.ORIENTATION_LANDSCAPE) {
                size = SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * subtitlesScale * mPrefs.subtitleSize;
            } else {
                DisplayMetrics metrics = getResources().getDisplayMetrics();
                float ratio = ((float)metrics.heightPixels / (float)metrics.widthPixels);
                if (ratio < 1)
                    ratio = 1 / ratio;
                size = SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * subtitlesScale * mPrefs.subtitleSize / ratio;
            }

            subtitleView.setFractionalTextSize(size);
        }
    }

    void updateSubtitleViewMargin() {
        if (player == null) {
            return;
        }

        updateSubtitleViewMargin(player.getVideoFormat());
    }

    /**
     * Margins so that subtitles are laid out over the picture, as the subtitle view is outside of the
     * content frame: at the sides when the picture has bars there (text subtitles too, as before), and
     * above and below (portrait) for picture-based subtitles (PGS…), which are drawn in proportion to the
     * view and would otherwise be stretched to the whole screen. Text subtitles keep the whole height in
     * portrait, so they can sit in the bar under the picture.
     */
    void updateSubtitleViewMargin(Format format) {
        if (format == null) {
            return;
        }

        final Rational aspectVideo = Utils.getRational(format);
        final View frame = playerView;
        final DisplayMetrics metrics = getResources().getDisplayMetrics();
        final int width = frame.getWidth() > 0 ? frame.getWidth() : metrics.widthPixels;
        final int height = frame.getHeight() > 0 ? frame.getHeight() : metrics.heightPixels;
        final float videoAspect = aspectVideo.floatValue();
        final float displayAspect = width / (float) height;

        int marginHorizontal = 0;
        int marginVertical = 0;

        if (videoAspect > 0 && displayAspect > videoAspect) {
            // Left & right bars
            final int videoWidth = Math.round(height * videoAspect);
            marginHorizontal = Math.max(0, (width - videoWidth) / 2);
        } else if (videoAspect > 0 && displayAspect < videoAspect && selectedSubtitleIsPicture()) {
            // Top & bottom bars (portrait): picture-based subtitles over the picture only
            final int videoHeight = Math.round(width / videoAspect);
            marginVertical = Math.max(0, (height - videoHeight) / 2);
        }

        Utils.setViewParams(playerView.getSubtitleView(), 0, 0, 0, 0,
                marginHorizontal, marginVertical, marginHorizontal, marginVertical);
    }

    /** Whether the subtitle on is picture-based (PGS, VobSub, DVB). */
    private boolean selectedSubtitleIsPicture() {
        if (player == null) {
            return false;
        }
        for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
            if (group.getType() != C.TRACK_TYPE_TEXT) {
                continue;
            }
            for (int i = 0; i < group.length; i++) {
                if (group.isTrackSelected(i)) {
                    final Format format = group.getTrackFormat(i);
                    final String type = com.brouken.player.info.MediaInfoText.subtitleFormat(format.sampleMimeType, format.codecs);
                    return "PGS".equals(type) || "VobSub".equals(type) || "DVB".equals(type);
                }
            }
        }
        return false;
    }

    void setSubtitleTextSizePiP() {
        setSubtitleTextSizePiP(getResources().getConfiguration());
    }

    /**
     * In the small window: as big a share of the picture as on the full screen, but never under about
     * 14 dp (times the subtitle size setting), so they can still be read; and no bigger than twice the
     * usual share (what it always was before, two lines then took a fifth of a tablet's window).
     */
    void setSubtitleTextSizePiP(Configuration config) {
        final SubtitleView subtitleView = playerView.getSubtitleView();
        if (subtitleView == null) {
            return;
        }
        final float usual = SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * subtitlesScale * mPrefs.subtitleSize;
        final int heightDp = config.screenHeightDp;
        final float readable = heightDp > 0 && heightDp != Configuration.SCREEN_HEIGHT_DP_UNDEFINED
                ? 14f * mPrefs.subtitleSize / heightDp : SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * 2;
        subtitleView.setFractionalTextSize(Math.min(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * 2, Math.max(usual, readable)));
    }

    /** The small window's middle button: 0 not set yet, else CONTROL_TYPE_PLAY or CONTROL_TYPE_PAUSE. */
    private int pictureInPictureButton;

    /**
     * The small window's middle button follows what was asked for, not whether a frame is moving: a 10-second
     * skip loads for a moment, and the button flashed from pause to play and back.
     */
    void updatePictureInPicturePlayPause() {
        if (player == null || !Utils.isPiPSupported(this)) {
            return;
        }
        final int state = player.getPlaybackState();
        final boolean on = player.getPlayWhenReady() && (state == Player.STATE_READY || state == Player.STATE_BUFFERING);
        final int button = on ? CONTROL_TYPE_PAUSE : CONTROL_TYPE_PLAY;
        if (button == pictureInPictureButton) {
            return;
        }
        pictureInPictureButton = button;
        if (on) {
            updatePictureInPictureActions(R.drawable.ic_pause_24dp, R.string.exo_controls_pause_description, CONTROL_TYPE_PAUSE, REQUEST_PAUSE);
        } else {
            updatePictureInPictureActions(R.drawable.ic_play_arrow_24dp, R.string.exo_controls_play_description, CONTROL_TYPE_PLAY, REQUEST_PLAY);
        }
    }

    @TargetApi(26)
    boolean updatePictureInPictureActions(final int iconId, final int resTitle, final int controlType, final int requestCode) {
        try {
            final ArrayList<RemoteAction> actions = new ArrayList<>();
            // Back 10 s, play/pause, forward 10 s (as the buttons on the video), where the window has room
            final boolean seekButtons = getMaxNumPictureInPictureActions() >= 3;
            if (seekButtons) {
                actions.add(pictureInPictureAction(R.drawable.ncp_replay_10, R.string.pip_back_10, CONTROL_TYPE_BACK, REQUEST_BACK));
            }
            actions.add(pictureInPictureAction(iconId, resTitle, controlType, requestCode));
            if (seekButtons) {
                actions.add(pictureInPictureAction(R.drawable.ncp_forward_10, R.string.pip_forward_10, CONTROL_TYPE_FORWARD, REQUEST_FORWARD));
            }
            ((PictureInPictureParams.Builder) mPictureInPictureParamsBuilder).setActions(actions);
            setPictureInPictureParams(((PictureInPictureParams.Builder) mPictureInPictureParamsBuilder).build());
            return true;
        } catch (IllegalStateException e) {
            // On Samsung devices with Talkback active:
            // Caused by: java.lang.IllegalStateException: setPictureInPictureParams: Device doesn't support picture-in-picture mode.
            e.printStackTrace();
        }
        return false;
    }

    @TargetApi(26)
    private RemoteAction pictureInPictureAction(int iconId, int resTitle, int controlType, int requestCode) {
        final PendingIntent intent = PendingIntent.getBroadcast(PlayerActivity.this, requestCode,
                new Intent(ACTION_MEDIA_CONTROL).setPackage(getPackageName()).putExtra(EXTRA_CONTROL_TYPE, controlType),
                PendingIntent.FLAG_IMMUTABLE);
        final Icon icon = Icon.createWithResource(PlayerActivity.this, iconId);
        final String title = getString(resTitle);
        return new RemoteAction(icon, title, title, intent);
    }

    @RequiresApi(api = Build.VERSION_CODES.N)
    private boolean isInPip() {
        if (!Utils.isPiPSupported(this))
            return false;
        return isInPictureInPictureMode();
    }

    @RequiresApi(api = Build.VERSION_CODES.N)
    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);

        if (!isInPip()) {
            setSubtitleTextSize(newConfig.orientation);
        } else {
            // (the picture-in-picture window resized)
            setSubtitleTextSizePiP(newConfig);
        }
        updateSubtitleViewMargin();
        // again once the player has its new size
        playerView.post(this::updateSubtitleViewMargin);

        updateButtonRotation();
        // Another orientation may have another ambient light
        if (ambientView != null) {
            setupAmbientLight();
        }
        // Upscaling for the screen as it's held now (live: the effects are already there)
        if (effectsActive) {
            applyVideoEffects();
        }
    }

    /** What went wrong, in a sentence anyone can act on (Just+ Player's plain-language report). */
    private String errorAdvice(ExoPlaybackException error) {
        switch (error.errorCode) {
            case PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED:
            case PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT:
                return getString(R.string.error_advice_network);
            case PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS:
            case PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE:
                return getString(R.string.error_advice_server);
            case PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND:
            case PlaybackException.ERROR_CODE_IO_NO_PERMISSION:
            case PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE:
                return getString(R.string.error_advice_file);
            case PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED:
            case PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED:
            case PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED:
            case PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED:
                return getString(R.string.error_advice_format);
            case PlaybackException.ERROR_CODE_DECODER_INIT_FAILED:
            case PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED:
            case PlaybackException.ERROR_CODE_DECODING_FAILED:
            case PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES:
            case PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED:
                return getString(R.string.error_advice_decoder);
            case PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED:
            case PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED:
                return getString(R.string.error_advice_audio);
            case PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW:
                return getString(R.string.error_advice_live);
            case PlaybackException.ERROR_CODE_DRM_UNSPECIFIED:
            case PlaybackException.ERROR_CODE_DRM_SCHEME_UNSUPPORTED:
            case PlaybackException.ERROR_CODE_DRM_PROVISIONING_FAILED:
            case PlaybackException.ERROR_CODE_DRM_CONTENT_ERROR:
            case PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED:
                return getString(R.string.error_advice_drm);
            default:
                return error.type == ExoPlaybackException.TYPE_SOURCE ? getString(R.string.error_source)
                        : getString(R.string.error_advice_other);
        }
    }

    void showError(ExoPlaybackException error) {
        String errorGeneral = errorAdvice(error);
        if (NetworkFiles.needsPassword(error)) {
            errorGeneral = getString(R.string.error_advice_password);
        }
        // The report: what happened in plain words, then the error code and the chain of causes (enough
        // to tell a network timeout from a server error or a file that can't be read), and what played
        // on what (nothing private: the address is left out, only its kind)
        final Format videoFormat = player != null ? player.getVideoFormat() : null;
        final Format audioFormat = player != null ? player.getAudioFormat() : null;
        final StringBuilder errorDetailed = new StringBuilder(errorGeneral).append("\n\n")
                .append("Prism Player ").append(BuildConfig.VERSION_NAME).append(" \u00b7 ")
                .append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" \u00b7 Android ")
                .append(Build.VERSION.RELEASE).append('\n')
                .append(mPrefs.mediaUri != null ? mPrefs.mediaUri.getScheme() : "-")
                .append(videoFormat != null ? " \u00b7 " + videoFormat.sampleMimeType + " " + videoFormat.width + "x" + videoFormat.height : "")
                .append(audioFormat != null ? " \u00b7 " + audioFormat.sampleMimeType + " " + audioFormat.channelCount + "ch" : "")
                .append("\n\n").append(error.getErrorCodeName());
        Throwable cause = error.getCause() != null ? error.getCause() : error;
        Throwable rootCause = cause;
        for (int depth = 0; cause != null && depth < 5; depth++, cause = cause.getCause()) {
            errorDetailed.append("\n\n").append(cause.getClass().getSimpleName());
            if (cause.getLocalizedMessage() != null) {
                errorDetailed.append(": ").append(cause.getLocalizedMessage());
            }
            rootCause = cause;
        }
        // Where the root cause happened (class.method:line)
        final StackTraceElement[] frames = rootCause.getStackTrace();
        if (frames.length > 0) {
            errorDetailed.append('\n');
        }
        for (int i = 0; i < Math.min(frames.length, 8); i++) {
            final String className = frames[i].getClassName();
            errorDetailed.append('\n').append(className.substring(className.lastIndexOf('.') + 1))
                    .append('.').append(frames[i].getMethodName())
                    .append(':').append(frames[i].getLineNumber());
        }

        showSnack(errorGeneral, errorDetailed.toString());
        // Long enough to tap Details
        snackbar.setDuration(10_000);
    }

    void showSnack(final String textPrimary, final String textSecondary) {
        snackbar = Snackbar.make(coordinatorLayout, textPrimary, Snackbar.LENGTH_LONG);
        if (textSecondary != null) {
            snackbar.setAction(R.string.error_details, v -> {
                final AlertDialog.Builder builder = new AlertDialog.Builder(PlayerActivity.this);
                builder.setMessage(textSecondary);
                builder.setPositiveButton(android.R.string.ok, (dialogInterface, i) -> dialogInterface.dismiss());
                // The report to pass on: Copy and Share on phones (a TV has neither a clipboard anyone
                // reads nor apps to share to: Just+ issue 102)
                if (!isTvBox) {
                    builder.setNeutralButton(R.string.error_copy, (dialogInterface, i) -> {
                        final android.content.ClipboardManager clipboard =
                                (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                        if (clipboard != null) {
                            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Prism Player", textSecondary));
                        }
                    });
                    builder.setNegativeButton(R.string.error_share, (dialogInterface, i) -> {
                        final Intent send = new Intent(Intent.ACTION_SEND);
                        send.setType("text/plain");
                        send.putExtra(Intent.EXTRA_TEXT, textSecondary);
                        try {
                            startActivity(Intent.createChooser(send, getString(R.string.error_share)));
                        } catch (android.content.ActivityNotFoundException ignored) {
                        }
                    });
                }
                final AlertDialog dialog = builder.create();
                dialog.show();
            });
        }
        snackbar.setAnchorView(R.id.exo_bottom_bar);
        snackbar.show();
    }

    void reportScrubbing(long position) {
        final long diff = position - scrubbingStart;
        if (Math.abs(diff) > 1000) {
            scrubbingNoticeable = true;
        }
        if (scrubbingNoticeable) {
            playerView.clearIcon();
            playerView.setCustomErrorMessage(Utils.formatMilisSign(diff));
        }
        if (frameRendered) {
            frameRendered = false;
            if (player != null) {
                player.seekTo(position);
            }
        }
    }

    void updateSubtitleStyle(final Context context) {
        final CaptioningManager captioningManager = (CaptioningManager) getSystemService(Context.CAPTIONING_SERVICE);
        final SubtitleView subtitleView = playerView.getSubtitleView();
        final boolean isTablet = Utils.isTablet(context);
        subtitlesScale = SubtitleUtils.normalizeFontScale(captioningManager.getFontScale(), isTvBox || isTablet);
        if (subtitleView != null) {
            final CaptioningManager.CaptionStyle userStyle = captioningManager.getUserStyle();
            final CaptionStyleCompat userStyleCompat = CaptionStyleCompat.createFromCaptionStyle(userStyle);
            // NCP's own style (the subtitle style panel) where set, else the system's captions style
            final int foreground = mPrefs.subtitleColor != 0 ? mPrefs.subtitleColor
                    : userStyle.hasForegroundColor() ? userStyleCompat.foregroundColor : Color.WHITE;
            final int background = mPrefs.subtitleBackground == 1 ? Color.TRANSPARENT
                    : mPrefs.subtitleBackground == 2 ? 0x99000000 : mPrefs.subtitleBackground == 3 ? Color.BLACK
                    : userStyle.hasBackgroundColor() ? userStyleCompat.backgroundColor : Color.TRANSPARENT;
            final int edge = mPrefs.subtitleEdge == 1 ? CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
                    : mPrefs.subtitleEdge == 2 ? CaptionStyleCompat.EDGE_TYPE_OUTLINE
                    : mPrefs.subtitleEdge == 3 ? CaptionStyleCompat.EDGE_TYPE_NONE
                    : userStyle.hasEdgeType() ? userStyleCompat.edgeType : CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW;
            final CaptionStyleCompat captionStyle = new CaptionStyleCompat(
                    foreground,
                    background,
                    mPrefs.subtitleBackground != 0 ? Color.TRANSPARENT
                            : userStyle.hasWindowColor() ? userStyleCompat.windowColor : Color.TRANSPARENT,
                    edge,
                    mPrefs.subtitleEdge != 0 ? 0xE6000000 : userStyle.hasEdgeColor() ? userStyleCompat.edgeColor : 0xE6000000,
                    Typeface.create(userStyleCompat.typeface != null ? userStyleCompat.typeface
                                    : Typeface.create("sans-serif-medium", Typeface.NORMAL),
                            mPrefs.subtitleStyleBold ? Typeface.BOLD : Typeface.NORMAL));
            subtitleView.setStyle(captionStyle);
            subtitleView.setApplyEmbeddedStyles(mPrefs.subtitleStyleEmbedded);
        }
        applySubtitlePosition();
        setSubtitleTextSize();
    }

    void searchSubtitles() {
        if (mPrefs.mediaUri == null)
            return;

        if (Utils.isSupportedNetworkUri(mPrefs.mediaUri) && Utils.isProgressiveContainerUri(mPrefs.mediaUri)) {
            SubtitleUtils.clearCache(this);
            if (SubtitleFinder.isUriCompatible(mPrefs.mediaUri)) {
                subtitleFinder = new SubtitleFinder(PlayerActivity.this, mPrefs.mediaUri);
                subtitleFinder.start();
            }
            return;
        }

        if (mPrefs.scopeUri != null || isTvBox) {
            DocumentFile video = null;
            File videoRaw = null;
            final String scheme = mPrefs.mediaUri.getScheme();

            if (mPrefs.scopeUri != null) {
                if ("com.android.externalstorage.documents".equals(mPrefs.mediaUri.getHost()) ||
                        "org.courville.nova.provider".equals(mPrefs.mediaUri.getHost())) {
                    // Fast search based on path in uri
                    video = SubtitleUtils.findUriInScope(this, mPrefs.scopeUri, mPrefs.mediaUri);
                } else {
                    // Slow search based on matching metadata, no path in uri
                    // Provider "com.android.providers.media.documents" when using "Videos" tab in file picker
                    DocumentFile fileScope = DocumentFile.fromTreeUri(this, mPrefs.scopeUri);
                    DocumentFile fileMedia = DocumentFile.fromSingleUri(this, mPrefs.mediaUri);
                    video = SubtitleUtils.findDocInScope(fileScope, fileMedia);
                }
            } else if (ContentResolver.SCHEME_FILE.equals(scheme)) {
                videoRaw = new File(mPrefs.mediaUri.getSchemeSpecificPart());
                video = DocumentFile.fromFile(videoRaw);
            }

            if (video != null) {
                DocumentFile subtitle = null;
                if (mPrefs.scopeUri != null) {
                    subtitle = SubtitleUtils.findSubtitle(video);
                } else if (ContentResolver.SCHEME_FILE.equals(scheme)) {
                    File parentRaw = videoRaw.getParentFile();
                    DocumentFile dir = DocumentFile.fromFile(parentRaw);
                    subtitle = SubtitleUtils.findSubtitle(video, dir);
                }

                if (subtitle != null) {
                    handleSubtitles(subtitle.getUri());
                }
            }
        }
    }

    Uri findNext() {
        // TODO: Unify with searchSubtitles()
        if (mPrefs.scopeUri != null || isTvBox) {
            DocumentFile video = null;
            File videoRaw = null;

            if (!isTvBox && mPrefs.scopeUri != null) {
                if ("com.android.externalstorage.documents".equals(mPrefs.mediaUri.getHost())) {
                    // Fast search based on path in uri
                    video = SubtitleUtils.findUriInScope(this, mPrefs.scopeUri, mPrefs.mediaUri);
                } else {
                    // Slow search based on matching metadata, no path in uri
                    // Provider "com.android.providers.media.documents" when using "Videos" tab in file picker
                    DocumentFile fileScope = DocumentFile.fromTreeUri(this, mPrefs.scopeUri);
                    DocumentFile fileMedia = DocumentFile.fromSingleUri(this, mPrefs.mediaUri);
                    video = SubtitleUtils.findDocInScope(fileScope, fileMedia);
                }
            } else if (isTvBox) {
                videoRaw = new File(mPrefs.mediaUri.getSchemeSpecificPart());
                video = DocumentFile.fromFile(videoRaw);
            }

            if (video != null) {
                DocumentFile next;
                if (!isTvBox) {
                    next = SubtitleUtils.findNext(video);
                } else {
                    File parentRaw = videoRaw.getParentFile();
                    DocumentFile dir = DocumentFile.fromFile(parentRaw);
                    next = SubtitleUtils.findNext(video, dir);
                }
                if (next != null) {
                    return next.getUri();
                }
            }
        }
        return null;
    }

    void askForScope(boolean loadSubtitlesOnCancel, boolean skipToNextOnCancel) {
        final AlertDialog.Builder builder = new AlertDialog.Builder(PlayerActivity.this);
        builder.setMessage(String.format(getString(R.string.request_scope), getString(R.string.app_name)));
        builder.setPositiveButton(android.R.string.ok, (dialogInterface, i) -> requestDirectoryAccess()
        );
        builder.setNegativeButton(android.R.string.cancel, (dialog, which) -> {
            mPrefs.markScopeAsked();
            if (loadSubtitlesOnCancel) {
                loadSubtitleFile(mPrefs.mediaUri);
            }
            if (skipToNextOnCancel) {
                nextUri = findNext();
                if (nextUri != null) {
                    skipToNext();
                }
            }
        });
        final AlertDialog dialog = builder.create();
        dialog.show();
    }

    void resetHideCallbacks() {
        if (haveMedia && player != null && player.isPlaying()) {
            // Keep controller UI visible - alternative to resetHideCallbacks()
            playerView.setControllerShowTimeoutMs(PlayerActivity.CONTROLLER_TIMEOUT);
        }
    }

    // ---- Controls layout: floating dock and round centre buttons

    private int dockInsetLeft;
    private int dockInsetRight;
    private int dockInsetBottom;

    /**
     * Margins of the floating dock. On tablets it stays clear of the side edges where the hands hold
     * the device: about a sixth of the width on each side, the dock between 560 and 880 dp wide.
     */
    private void layoutDock() {
        final View dock = findViewById(R.id.exo_bottom_bar);
        if (dock == null) {
            return;
        }
        final float density = getResources().getDisplayMetrics().density;
        final int width = controlView != null && controlView.getWidth() > 0 ? controlView.getWidth()
                : Math.round(getResources().getConfiguration().screenWidthDp * density);
        int side = getResources().getDimensionPixelSize(R.dimen.ncp_dock_margin_side);
        if (isTvBox) {
            // TVs: inside the safe area at the sides (5 %), at most 1280 dp wide
            final int available = width - dockInsetLeft - dockInsetRight;
            side = Math.max(side, Math.max(Math.round(available * 0.05f), (available - Math.round(1280 * density)) / 2));
        } else if (getResources().getConfiguration().smallestScreenWidthDp >= 600) {
            // No panel: the controls float over the bottom gradient, wide like in streaming apps
            // (up to 1280 dp), but clear of the grip band at each side where the hands hold the tablet
            final int available = width - dockInsetLeft - dockInsetRight;
            final int band = Math.round(GripGuard.bandFor(getResources(), available)) + Math.round(24 * density);
            int grip = Math.max(band, (available - Math.round(1280 * density)) / 2);
            grip = Math.min(grip, Math.max(0, (available - Math.round(560 * density)) / 2));
            side = Math.max(side, grip);
        }
        final int bottom = getResources().getDimensionPixelSize(R.dimen.ncp_dock_margin_bottom) + dockInsetBottom;
        Utils.setViewMargins(dock, dockInsetLeft + side, 0, dockInsetRight + side, bottom);
        if (!(dock.getBackground() instanceof LiquidGlassDrawable)) {
            // A floating glass platter for the time bar and the buttons
            dock.setBackground(LiquidGlassDrawable.dock(this,
                    Utils.isLargeUi(this) ? 30 : 24));
        }
        dockSide = side;
        layoutSkipButton();
    }

    /** "· ends 5:42 PM" after "12:34 / 45:00" (tablets), when it fits between the buttons. */
    @Nullable
    private TextView clockView;

    private void updateEndsAt(long positionMs) {
        if (clockView != null) {
            clockView.setText(android.text.format.DateFormat.getTimeFormat(this).format(new java.util.Date()));
        }
        final TextView endsAt = playerView.findViewById(R.id.ncp_ends_at);
        final ViewGroup timeGroup = playerView.findViewById(R.id.exo_time);
        if (endsAt == null || timeGroup == null) {
            return;
        }
        final long duration = player != null ? player.getDuration() : C.TIME_UNSET;
        if (player == null || duration == C.TIME_UNSET || duration <= 0 || player.isCurrentMediaItemLive()) {
            if (endsAt.getVisibility() != View.GONE) {
                endsAt.setVisibility(View.GONE);
            }
            return;
        }
        final float speed = Math.max(0.1f, player.getPlaybackParameters().speed);
        final long remainingMs = (long) (Math.max(0, duration - positionMs) / speed);
        final String time = android.text.format.DateFormat.getTimeFormat(this)
                .format(new java.util.Date(System.currentTimeMillis() + remainingMs));
        endsAt.setText(getString(R.string.ends_at, time));

        int needed = timeGroup.getPaddingLeft() + timeGroup.getPaddingRight();
        for (int i = 0; i < timeGroup.getChildCount(); i++) {
            final View child = timeGroup.getChildAt(i);
            if (child != endsAt && child.getVisibility() != View.GONE) {
                needed += child.getMeasuredWidth();
            }
        }
        endsAt.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        needed += endsAt.getMeasuredWidth() + ((ViewGroup.MarginLayoutParams) endsAt.getLayoutParams()).leftMargin;
        final int visibility = timeGroup.getWidth() > 0 && needed <= timeGroup.getWidth() ? View.VISIBLE : View.GONE;
        if (endsAt.getVisibility() != visibility) {
            endsAt.setVisibility(visibility);
        }
    }

    // ---- Time bubble while scrubbing

    @Nullable
    private TextView scrubBubble;

    /** "12:34" in a pill just above the scrubber, following it. */
    private void showScrubBubble(long positionMs) {
        final FrameLayout parent = playerView.findViewById(R.id.exo_controls_background);
        if (parent == null || player == null) {
            return;
        }
        if (scrubBubble == null) {
            final TextView bubble = new TextView(this);
            bubble.setTextColor(Color.WHITE);
            bubble.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            bubble.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            bubble.setBackground(LiquidGlassDrawable.regular(this, GlassDrawable.SHAPE_CAPSULE, 0));
            bubble.setPadding(Utils.dpToPx(14), Utils.dpToPx(6), Utils.dpToPx(14), Utils.dpToPx(7));
            bubble.setAlpha(0f);
            parent.addView(bubble, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.TOP | android.view.Gravity.LEFT));
            scrubBubble = bubble;
        }
        final TextView bubble = scrubBubble;
        bubble.setText(Utils.formatMilis(positionMs));
        bubble.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        final long duration = player.getDuration();
        final float fraction = duration > 0 ? Math.max(0f, Math.min(1f, positionMs / (float) duration)) : 0f;
        final int[] barLocation = new int[2];
        final int[] parentLocation = new int[2];
        timeBar.getLocationInWindow(barLocation);
        parent.getLocationInWindow(parentLocation);
        final int pad = Utils.dpToPx(9);
        final float scrubberX = barLocation[0] - parentLocation[0] + pad + fraction * (timeBar.getWidth() - 2 * pad);
        final float x = Math.max(Utils.dpToPx(8), Math.min(parent.getWidth() - bubble.getMeasuredWidth() - Utils.dpToPx(8),
                scrubberX - bubble.getMeasuredWidth() / 2f));
        final float y = barLocation[1] - parentLocation[1] - bubble.getMeasuredHeight() - Utils.dpToPx(2);
        bubble.setTranslationX(x);
        bubble.setTranslationY(y);
        if (bubble.getAlpha() < 1f) {
            bubble.animate().cancel();
            bubble.animate().alpha(1f).setDuration(120).start();
        }
    }

    // ---- Loading screen: the title's logo while the stream loads, as in Nuvio

    /** Buffering this long shows the loading screen (sooner before the first picture). */
    private static final long LOADING_SCREEN_DELAY_MS = 1500;
    @Nullable
    private Uri titleLookupUri;
    @Nullable
    private com.brouken.player.info.TitleLookup.Handle titleLookupHandle;
    @Nullable
    private android.graphics.Bitmap titleLogo;
    @Nullable
    private android.graphics.Bitmap titleBackdrop;
    /** {@link #titleLogo} is the one in the device's language (from TMDB). */
    private boolean titleLogoLocal;
    /** Ratings, age rating, genres, people and summary, for the pause screen. */
    @Nullable
    private com.brouken.player.info.TitleDetails.Details titleDetails;
    @Nullable
    private FrameLayout loadingScreen;
    private final Runnable loadingScreenShow = this::showLoadingScreen;

    /**
     * Once per video: its logo and backdrop from the catalogue (for the loading and pause screens), and
     * its ratings (for the pause screen).
     */
    private void startTitleLookup() {
        if (mPrefs.mediaUri == null || mPrefs.mediaUri.equals(titleLookupUri)) {
            return;
        }
        titleLookupUri = mPrefs.mediaUri;
        skipVideoChanged();
        loadApiArtwork();
        titleLogo = null;
        titleLogoLocal = false;
        titleBackdrop = null;
        titleBackdropSent = false;
        titleDetails = null;
        if (titleLookupHandle != null) {
            titleLookupHandle.cancel();
        }
        titleLogoPending = 0;
        if ((!mPrefs.loadingLogo && !mPrefs.pauseRatings && !mPrefs.skipOnline && !"auto".equals(mPrefs.upscale))
                || ((mediaTitle == null || mediaTitle.title.isEmpty()) && apiImdbId == null)) {
            return;
        }
        final Uri video = mPrefs.mediaUri;
        final boolean series = mediaTitle != null ? mediaTitle.episode != null : apiSeason > 0;
        // (the loading screen waits a moment for the logo before showing the title in plain text)
        titleLogoPending = mPrefs.loadingLogo && apiLogoUrl == null ? 1 : 0;
        final com.brouken.player.info.TitleLookup.MetaCallback onMeta = meta -> {
                    if (!video.equals(mPrefs.mediaUri)) {
                        return;
                    }
                    if (meta == null) {
                        logoAttemptDone(video);
                        return;
                    }
                    // Animation from Japan: upscaled with Anime4K
                    onTitleOrigin(meta);
                    // Its IMDb id, for the intro and credits times
                    onTitleIdFound(meta.imdbId);
                    if (mPrefs.pauseRatings) {
                        int season = 0;
                        int episode = 0;
                        if (mediaTitle != null && mediaTitle.episode != null) {
                            final java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("(?i)S(\\d+)\\s*E(\\d+)")
                                    .matcher(mediaTitle.episode);
                            if (matcher.find()) {
                                season = Integer.parseInt(matcher.group(1));
                                episode = Integer.parseInt(matcher.group(2));
                            }
                        }
                        com.brouken.player.info.TitleDetails.fetch(meta.imdbId, series, season, episode, mPrefs.mdblistKey,
                                mPrefs.tmdbKey, details -> {
                            if (details != null && video.equals(mPrefs.mediaUri)) {
                                titleDetails = details;
                                refreshPauseScreen();
                                // The title's logo in the device's language, when TMDB has one
                                if (details.logoUrl != null && mPrefs.loadingLogo) {
                                    com.brouken.player.info.TitleLookup.loadImage(details.logoUrl,
                                            Math.min(getResources().getDisplayMetrics().widthPixels, Utils.dpToPx(480)), bitmap -> {
                                        if (bitmap != null && video.equals(mPrefs.mediaUri)) {
                                            titleLogo = bitmap;
                                            titleLogoLocal = true;
                                            updateLoadingScreen();
                                            refreshPauseScreen();
                                        }
                                    });
                                }
                            }
                        });
                    }
                    if (!mPrefs.loadingLogo) {
                        return;
                    }
                    final int width = getResources().getDisplayMetrics().widthPixels;
                    com.brouken.player.info.TitleLookup.loadImage(meta.logoUrl, Math.min(width, Utils.dpToPx(480)), bitmap -> {
                        // (not over the logo in the device's language, if that came first)
                        if (bitmap != null && video.equals(mPrefs.mediaUri) && !titleLogoLocal) {
                            titleLogo = bitmap;
                            updateLoadingScreen();
                            refreshPauseScreen();
                        }
                        logoAttemptDone(video);
                    });
                    com.brouken.player.info.TitleLookup.loadImage(meta.backgroundUrl, width, bitmap -> {
                        if (bitmap != null && video.equals(mPrefs.mediaUri) && !titleBackdropSent) {
                            titleBackdrop = bitmap;
                            updateLoadingScreen();
                            refreshPauseScreen();
                        }
                    });
                };
        // The IMDb id the app sent (Nuvio, Stremio): no search, so no wrong match and one request less
        titleLookupHandle = apiImdbId != null
                ? com.brouken.player.info.TitleLookup.findById(apiImdbId, mediaTitle != null ? mediaTitle.title : null,
                        mediaTitle != null ? mediaTitle.year : null, series, onMeta)
                : com.brouken.player.info.TitleLookup.find(mediaTitle.title, mediaTitle.year, series, onMeta);
    }

    /** The title's logo is still being looked for: the loading screen holds the plain title back a moment. */
    private int titleLogoPending;
    /** When the loading screen last appeared. */
    private long loadingScreenShownAt;
    /** How long the loading screen waits for the logo before showing the title in plain text. */
    private static final long LOGO_WAIT_MS = 1500;
    private final Runnable loadingScreenRefresh = this::updateLoadingScreen;

    private void logoAttemptDone(Uri video) {
        if (video.equals(mPrefs.mediaUri) && titleLogoPending > 0) {
            titleLogoPending--;
            updateLoadingScreen();
        }
    }

    /**
     * Before the first picture: black with the title's backdrop dimmed behind its logo. Later (the stream
     * stalls): the paused picture dimmed, with the logo. The logo breathes slowly; without one, the title
     * is shown in large type.
     */
    private void showLoadingScreen() {
        if (player == null || player.getPlaybackState() != Player.STATE_BUFFERING || !mPrefs.loadingLogo
                || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode())) {
            return;
        }
        // Not over the time readout while the user scrubs: wait for the scrubbing to end
        if (isScrubbing || playerView.isGestureSeeking()) {
            playerView.postDelayed(loadingScreenShow, 500);
            return;
        }
        if (loadingScreen == null) {
            final FrameLayout screen = new FrameLayout(this);
            final android.widget.ImageView backdrop = new android.widget.ImageView(this);
            backdrop.setId(R.id.ncp_loading_backdrop);
            backdrop.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            screen.addView(backdrop, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            final View shade = new View(this);
            shade.setId(R.id.ncp_loading_shade);
            shade.setBackgroundResource(R.drawable.ncp_loading_shade);
            screen.addView(shade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            final android.widget.ImageView logo = new android.widget.ImageView(this);
            logo.setId(R.id.ncp_loading_logo);
            logo.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
            logo.setAdjustViewBounds(true);
            // (narrower than the screen, so it has room to grow)
            final int logoWidth = Math.min(Utils.dpToPx(360), (int) (Math.min(getResources().getDisplayMetrics().widthPixels,
                    getResources().getDisplayMetrics().heightPixels) * 0.78f));
            screen.addView(logo, new FrameLayout.LayoutParams(logoWidth, logoWidth / 2, android.view.Gravity.CENTER));
            final TextView title = new TextView(this);
            title.setId(R.id.ncp_loading_title);
            title.setTextColor(Color.WHITE);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, Utils.isLargeUi(this) ? 42 : 30);
            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            title.setLetterSpacing(0.02f);
            title.setGravity(android.view.Gravity.CENTER);
            title.setMaxLines(2);
            title.setShadowLayer(16f, 0f, 2f, 0x99000000);
            final FrameLayout.LayoutParams titleParams = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.CENTER);
            titleParams.leftMargin = titleParams.rightMargin = Utils.dpToPx(32);
            screen.addView(title, titleParams);
            screen.setVisibility(View.GONE);
            playerView.getOverlayFrameLayout().addView(screen, 0, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            loadingScreen = screen;
        }
        if (loadingScreenLeaving) {
            // Buffering again while it fades out: start it over
            loadingScreen.animate().cancel();
            loadingScreenGone(loadingScreen);
        }
        if (loadingScreen.getVisibility() != View.VISIBLE) {
            loadingScreenShownAt = android.os.SystemClock.uptimeMillis();
        }
        updateLoadingScreen();
        final FrameLayout screen = loadingScreen;
        if (screen.getVisibility() != View.VISIBLE) {
            screen.post(this::holdLoadingBackdrop);
            // (the play and back/forward 10 s buttons would sit on the logo)
            final View center = findViewById(R.id.exo_center_controls);
            if (center != null) {
                center.setVisibility(View.INVISIBLE);
            }
            screen.setAlpha(0f);
            screen.setVisibility(View.VISIBLE);
            screen.animate().alpha(1f).setDuration(frameRendered ? 400 : 250).start();
            // The logo (or title) grows in from small, then breathes: 95 % to 105 % and back, eased,
            // about every 1.4 s, so it's plainly moving
            for (int id : new int[]{R.id.ncp_loading_logo, R.id.ncp_loading_title}) {
                final View view = screen.findViewById(id);
                final android.animation.ObjectAnimator grow = android.animation.ObjectAnimator.ofPropertyValuesHolder(view,
                        android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, 0.72f, 1.05f),
                        android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.72f, 1.05f),
                        android.animation.PropertyValuesHolder.ofFloat(View.ALPHA, 0f, 1f));
                grow.setDuration(750);
                grow.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));
                final android.animation.ObjectAnimator pulse = android.animation.ObjectAnimator.ofPropertyValuesHolder(view,
                        android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, 1.05f, 0.95f),
                        android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, 1.05f, 0.95f));
                pulse.setDuration(1400);
                pulse.setRepeatCount(android.animation.ValueAnimator.INFINITE);
                pulse.setRepeatMode(android.animation.ValueAnimator.REVERSE);
                pulse.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
                final android.animation.AnimatorSet motion = new android.animation.AnimatorSet();
                motion.playSequentially(grow, pulse);
                motion.start();
                view.setTag(R.id.ncp_loading_logo, motion);
            }
        }
    }

    /** Puts the logo (or the title) and the backdrop in, when they arrive. */
    private void updateLoadingScreen() {
        final FrameLayout screen = loadingScreen;
        if (screen == null) {
            return;
        }
        final android.widget.ImageView backdrop = screen.findViewById(R.id.ncp_loading_backdrop);
        final View shade = screen.findViewById(R.id.ncp_loading_shade);
        final android.widget.ImageView logo = screen.findViewById(R.id.ncp_loading_logo);
        final TextView title = screen.findViewById(R.id.ncp_loading_title);
        if (frameRendered) {
            // The stream stalls: over the paused picture
            screen.setBackgroundColor(0xA6000000);
            backdrop.setVisibility(View.GONE);
            shade.setVisibility(View.GONE);
        } else {
            screen.setBackgroundColor(Color.BLACK);
            backdrop.setImageBitmap(titleBackdrop);
            backdrop.setVisibility(titleBackdrop != null ? View.VISIBLE : View.GONE);
            shade.setVisibility(titleBackdrop != null ? View.VISIBLE : View.GONE);
        }
        if (titleLogo != null) {
            final boolean arriving = logo.getVisibility() != View.VISIBLE && screen.getVisibility() == View.VISIBLE;
            logo.setImageBitmap(titleLogo);
            logo.setVisibility(View.VISIBLE);
            title.setVisibility(View.GONE);
            if (arriving) {
                // (it takes the title's place: faded in, keeping the breathing)
                logo.setAlpha(0f);
                logo.animate().alpha(1f).setDuration(350).start();
            }
        } else {
            logo.setVisibility(View.GONE);
            title.setText(mediaTitle != null && !mediaTitle.title.isEmpty() ? mediaTitle.title : displayTitle);
            final boolean hasTitle = title.getText() != null && title.getText().length() > 0;
            // While the logo is on its way (usually well under a second, at once when it was seen
            // before), the plain title waits: it would only flash before the logo replaced it
            final long waited = android.os.SystemClock.uptimeMillis() - loadingScreenShownAt;
            final boolean waitForLogo = titleLogoPending > 0 && !frameRendered && waited < LOGO_WAIT_MS;
            title.setVisibility(!hasTitle ? View.GONE : waitForLogo ? View.INVISIBLE : View.VISIBLE);
            screen.removeCallbacks(loadingScreenRefresh);
            if (waitForLogo) {
                screen.postDelayed(loadingScreenRefresh, LOGO_WAIT_MS - waited);
            }
        }
        if (screen.getVisibility() == View.VISIBLE) {
            // (the artwork or the logo arrived)
            screen.post(this::holdLoadingBackdrop);
        }
    }

    /**
     * The glass sees the video, which the loading screen covers (black with the artwork before the first
     * picture, the stalled picture dimmed later): while it shows, the glass is given a picture of it
     * instead, so that the controls bend and blur the artwork like they do the video.
     */
    private void holdLoadingBackdrop() {
        final FrameLayout screen = loadingScreen;
        final GlassBackdrop glass = GlassBackdrop.current();
        // (not once it's going: a picture of it would then stay on the glass over the video)
        if (screen == null || glass == null || screen.getVisibility() != View.VISIBLE || loadingScreenLeaving
                || !LiquidGlassDrawable.supported()) {
            return;
        }
        if (screen.getWidth() <= 0 || screen.getHeight() <= 0) {
            // Just shown, not laid out yet: as it will be (it fills the player)
            final View parent = (View) screen.getParent();
            if (parent == null || parent.getWidth() <= 0 || parent.getHeight() <= 0) {
                return;
            }
            screen.measure(View.MeasureSpec.makeMeasureSpec(parent.getWidth(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(parent.getHeight(), View.MeasureSpec.EXACTLY));
            screen.layout(0, 0, parent.getWidth(), parent.getHeight());
        }
        final int scale = 3;
        final android.graphics.Bitmap picture;
        try {
            picture = android.graphics.Bitmap.createBitmap(Math.max(16, screen.getWidth() / scale),
                    Math.max(16, screen.getHeight() / scale), android.graphics.Bitmap.Config.ARGB_8888);
        } catch (OutOfMemoryError e) {
            return;
        }
        final int[] screenOnScreen = new int[2];
        screen.getLocationOnScreen(screenOnScreen);
        final android.graphics.Canvas canvas = new android.graphics.Canvas(picture);
        canvas.drawColor(Color.BLACK);
        canvas.scale(picture.getWidth() / (float) screen.getWidth(), picture.getHeight() / (float) screen.getHeight());
        // The video under it, when there's a picture (the stream stalls)
        final android.graphics.Bitmap video = frameRendered && !glass.isHeldBy(loadingScreen) ? glass.frame() : null;
        if (video != null && glass.surfaceWidth() > 0 && glass.surfaceHeight() > 0) {
            final float left = glass.surfaceLeft() - screenOnScreen[0];
            final float top = glass.surfaceTop() - screenOnScreen[1];
            canvas.drawBitmap(video, null, new android.graphics.RectF(left, top, left + glass.surfaceWidth(),
                    top + glass.surfaceHeight()), new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
        }
        try {
            // (its content at full opacity, whatever its fade)
            screen.draw(canvas);
        } catch (RuntimeException e) {
            // (a hardware bitmap can't be drawn here: the glass keeps the video)
            return;
        }
        glass.hold(loadingScreen, picture, screenOnScreen[0], screenOnScreen[1], screen.getWidth(), screen.getHeight());
    }

    /** Fading out: it no longer gives the glass its picture. */
    private boolean loadingScreenLeaving;

    private void hideLoadingScreen() {
        final FrameLayout screen = loadingScreen;
        if (screen == null) {
            return;
        }
        screen.removeCallbacks(loadingScreenRefresh);
        // The glass sees the video again (always: a picture of the loading screen must never be left on it)
        final GlassBackdrop glass = GlassBackdrop.current();
        if (glass != null) {
            glass.release(screen);
        }
        if (screen.getVisibility() != View.VISIBLE || loadingScreenLeaving) {
            return;
        }
        loadingScreenLeaving = true;
        final View center = findViewById(R.id.exo_center_controls);
        if (center != null) {
            center.setVisibility(View.VISIBLE);
        }
        screen.animate().cancel();
        screen.animate().alpha(0f).setDuration(250).withEndAction(() -> loadingScreenGone(screen)).start();
    }

    private void loadingScreenGone(FrameLayout screen) {
        loadingScreenLeaving = false;
        screen.setVisibility(View.GONE);
        for (int id : new int[]{R.id.ncp_loading_logo, R.id.ncp_loading_title}) {
            final Object pulse = screen.findViewById(id).getTag(R.id.ncp_loading_logo);
            if (pulse instanceof android.animation.Animator) {
                ((android.animation.Animator) pulse).cancel();
            }
            screen.findViewById(id).setScaleX(1f);
            screen.findViewById(id).setScaleY(1f);
            screen.findViewById(id).setAlpha(1f);
        }
        final GlassBackdrop glass = GlassBackdrop.current();
        if (glass != null) {
            glass.release(screen);
        }
    }

    // ---- Content warnings when a video starts (IMDb parents guide, as in Nuvio)

    private int windowInsetTop;
    @Nullable
    private Uri parentalGuideUri;
    @Nullable
    private com.brouken.player.info.ParentalGuide.Handle parentalGuideHandle;
    @Nullable
    private View parentalGuideView;

    /** Once per video: look up the warnings, and show them if they come within 20 s of the start. */
    private void startParentalGuide() {
        if (!mPrefs.parentalGuide || mediaTitle == null || mediaTitle.title.isEmpty() || mPrefs.mediaUri == null
                || mPrefs.mediaUri.equals(parentalGuideUri)) {
            return;
        }
        parentalGuideUri = mPrefs.mediaUri;
        final Uri video = mPrefs.mediaUri;
        final long started = android.os.SystemClock.uptimeMillis();
        if (parentalGuideHandle != null) {
            parentalGuideHandle.cancel();
        }
        parentalGuideHandle = com.brouken.player.info.ParentalGuide.load(mediaTitle.title, mediaTitle.year,
                mediaTitle.episode != null, (rating, warnings) -> {
                    if (player == null || !video.equals(mPrefs.mediaUri) || (rating == null && warnings.isEmpty())) {
                        return;
                    }
                    pendingRating = rating;
                    pendingWarnings = warnings;
                    parentalGuideDeadline = started + 20_000;
                    maybeShowParentalGuide();
                });
    }

    @Nullable
    private String pendingRating;
    @Nullable
    private List<com.brouken.player.info.ParentalGuide.Warning> pendingWarnings;
    private long parentalGuideDeadline;

    /** As soon as the guide arrives, if that is within 20 s of the start. */
    private void maybeShowParentalGuide() {
        if (pendingWarnings == null
                || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode())) {
            return;
        }
        final String rating = pendingRating;
        final List<com.brouken.player.info.ParentalGuide.Warning> warnings = pendingWarnings;
        pendingRating = null;
        pendingWarnings = null;
        if (android.os.SystemClock.uptimeMillis() < parentalGuideDeadline) {
            showParentalGuide(rating, warnings);
        }
    }

    /**
     * Top left: an accent line growing down beside the age rating ("TV-MA" in an outlined box) and
     * "Violence · Moderate" rows, for 10 s.
     */
    private void showParentalGuide(@Nullable String rating, List<com.brouken.player.info.ParentalGuide.Warning> warnings) {
        hideParentalGuide();
        final LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.HORIZONTAL);
        container.setBackground(LiquidGlassDrawable.regular(this, GlassDrawable.SHAPE_ROUND_RECT, 18));
        container.setPadding(Utils.dpToPx(14), Utils.dpToPx(12), Utils.dpToPx(18), Utils.dpToPx(12));
        final View bar = new View(this);
        final android.graphics.drawable.GradientDrawable barShape = new android.graphics.drawable.GradientDrawable();
        barShape.setColor(0xE6FFFFFF);
        barShape.setCornerRadius(Utils.dpToPx(2));
        bar.setBackground(barShape);
        container.addView(bar, new LinearLayout.LayoutParams(Utils.dpToPx(3), ViewGroup.LayoutParams.MATCH_PARENT));
        final LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(Utils.dpToPx(10), 0, 0, 0);
        final List<View> rows = new ArrayList<>();
        if (rating != null) {
            final TextView badge = new TextView(this);
            badge.setText(rating);
            badge.setTextColor(Color.WHITE);
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            badge.setLetterSpacing(0.04f);
            final android.graphics.drawable.GradientDrawable outline = new android.graphics.drawable.GradientDrawable();
            outline.setColor(0x1FFFFFFF);
            outline.setStroke(Utils.dpToPx(1), 0xB3FFFFFF);
            outline.setCornerRadius(Utils.dpToPx(6));
            badge.setBackground(outline);
            badge.setPadding(Utils.dpToPx(7), Utils.dpToPx(1), Utils.dpToPx(7), Utils.dpToPx(2));
            badge.setAlpha(0f);
            final LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            badgeParams.bottomMargin = warnings.isEmpty() ? 0 : Utils.dpToPx(6);
            column.addView(badge, badgeParams);
            rows.add(badge);
        }
        for (com.brouken.player.info.ParentalGuide.Warning warning : warnings) {
            final String label = getString(parentalCategoryText(warning.category));
            final String severity = getString(parentalSeverityText(warning.severity));
            final android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder(label);
            text.setSpan(new android.text.style.ForegroundColorSpan(0xD9FFFFFF), 0, text.length(), 0);
            text.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), 0, text.length(), 0);
            int start = text.length();
            text.append("  ·  ");
            text.setSpan(new android.text.style.ForegroundColorSpan(0x66FFFFFF), start, text.length(), 0);
            start = text.length();
            text.append(severity);
            text.setSpan(new android.text.style.ForegroundColorSpan(0x99FFFFFF), start, text.length(), 0);
            final TextView row = new TextView(this);
            row.setText(text);
            row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            row.setPadding(0, Utils.dpToPx(1), 0, Utils.dpToPx(1));
            row.setAlpha(0f);
            // Own width, not the column's default MATCH_PARENT: next to the WRAP_CONTENT age badge, the
            // column would take the badge's width and cut "Violence · Moderate" down to "Violence"
            column.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            rows.add(row);
        }
        container.addView(column);
        final FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.TOP | android.view.Gravity.LEFT);
        params.leftMargin = dockInsetLeft + Utils.dpToPx(24);
        params.topMargin = windowInsetTop + Utils.dpToPx(24);
        ((ViewGroup) findViewById(android.R.id.content)).addView(container, params);
        parentalGuideView = container;
        container.setTranslationY(parentalGuideOffset());

        container.setAlpha(0f);
        container.animate().alpha(1f).setDuration(300).start();
        bar.setPivotY(0f);
        bar.setScaleY(0f);
        bar.animate().scaleY(1f).setStartDelay(300).setDuration(400)
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        for (int i = 0; i < rows.size(); i++) {
            rows.get(i).animate().alpha(1f).setStartDelay(700 + 80L * i).setDuration(200).start();
        }
        // On screen for 10 s
        final long shown = 700 + 80L * rows.size() + 10_000;
        container.postDelayed(() -> {
            if (parentalGuideView != container) {
                return;
            }
            for (int i = rows.size() - 1; i >= 0; i--) {
                rows.get(i).animate().alpha(0f).setStartDelay(60L * (rows.size() - 1 - i)).setDuration(150).start();
            }
            final long rowsOut = 60L * rows.size() + 150;
            bar.animate().scaleY(0f).setStartDelay(rowsOut + 100).setDuration(300).start();
            container.animate().alpha(0f).setStartDelay(rowsOut + 600).setDuration(200)
                    .withEndAction(this::hideParentalGuide).start();
        }, shown);
    }

    /**
     * How far below the top left corner the warnings go: none while the controls are hidden; below the
     * back button and the stats panel while they show.
     */
    private float parentalGuideOffset() {
        final View guide = parentalGuideView;
        if (!controllerVisible || guide == null) {
            return 0f;
        }
        final View root = (View) guide.getParent();
        if (root == null) {
            return 0f;
        }
        final int[] rootLocation = new int[2];
        root.getLocationInWindow(rootLocation);
        int bottom = 0;
        for (View view : new View[]{backButton, mediaInfoView}) {
            if (view != null && view.getVisibility() == View.VISIBLE && view.getHeight() > 0) {
                final int[] location = new int[2];
                view.getLocationInWindow(location);
                bottom = Math.max(bottom, location[1] - rootLocation[1] + view.getHeight());
            }
        }
        final int top = ((FrameLayout.LayoutParams) guide.getLayoutParams()).topMargin;
        return Math.max(0, bottom + Utils.dpToPx(16) - top);
    }

    /** Moves the warnings out of the way of the controls (or back) as they show or hide. */
    private void placeParentalGuide() {
        if (parentalGuideView != null) {
            parentalGuideView.animate().translationY(parentalGuideOffset()).setStartDelay(0).setDuration(250)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        }
    }

    private void hideParentalGuide() {
        if (parentalGuideView != null) {
            final View view = parentalGuideView;
            parentalGuideView = null;
            view.animate().cancel();
            if (view.getParent() instanceof ViewGroup) {
                ((ViewGroup) view.getParent()).removeView(view);
            }
        }
    }

    private static int parentalCategoryText(int category) {
        switch (category) {
            case com.brouken.player.info.ParentalGuide.NUDITY:
                return R.string.parental_nudity;
            case com.brouken.player.info.ParentalGuide.VIOLENCE:
                return R.string.parental_violence;
            case com.brouken.player.info.ParentalGuide.PROFANITY:
                return R.string.parental_profanity;
            case com.brouken.player.info.ParentalGuide.ALCOHOL:
                return R.string.parental_alcohol;
            default:
                return R.string.parental_frightening;
        }
    }

    private static int parentalSeverityText(int severity) {
        switch (severity) {
            case com.brouken.player.info.ParentalGuide.SEVERE:
                return R.string.parental_severity_severe;
            case com.brouken.player.info.ParentalGuide.MODERATE:
                return R.string.parental_severity_moderate;
            default:
                return R.string.parental_severity_mild;
        }
    }

    // ---- Pause screen ("You're watching"), as in streaming apps

    private static final long PAUSE_SCREEN_DELAY_MS = 7_000;
    @Nullable
    private View pauseScreen;
    private final Runnable pauseScreenShow = this::showPauseScreen;

    /** After 7 s paused, the controls give way to the pause screen. */
    private void schedulePauseScreen() {
        playerView.removeCallbacks(pauseScreenShow);
        if (player != null && haveMedia && !player.isPlaying() && player.getPlaybackState() == Player.STATE_READY
                && !playbackFinished) {
            playerView.postDelayed(pauseScreenShow, PAUSE_SCREEN_DELAY_MS);
        }
    }

    private static boolean isInfoKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_INFO || keyCode == KeyEvent.KEYCODE_GUIDE
                || keyCode == KeyEvent.KEYCODE_TV_DATA_SERVICE;
    }

    private void showPauseScreen() {
        showPauseScreen(false);
    }

    /** {@code asked}: the Info button, which shows it at once, also while the video plays. */
    private void showPauseScreen(boolean asked) {
        if (asked && controlsPopup != null) {
            controlsPopup.dismiss();
            // (its dismiss listener runs later)
            controlsPopup = null;
        }
        if (player == null || (player.isPlaying() && !asked) || locked || controlsPopup != null
                || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode())) {
            return;
        }
        if (pauseScreen == null) {
            pauseScreen = createPauseScreen();
        }
        final View screen = pauseScreen;
        fillPauseScreen(screen);

        final boolean wasShown = pauseScreenShown;
        pauseScreenShown = true;
        playerView.hideController();
        if (wasShown) {
            // already up: no second fade from black
            return;
        }
        screen.animate().cancel();
        if (screen.getVisibility() != View.VISIBLE) {
            screen.setAlpha(0f);
            screen.setVisibility(View.VISIBLE);
        }
        screen.animate().alpha(1f).setDuration(600).withEndAction(null).start();
        startPauseScreenDrift(screen);
    }

    /** The pause screen is up (not on its way out). */
    private boolean pauseScreenShown;
    @Nullable
    private android.animation.ValueAnimator pauseScreenDrift;

    /**
     * The artwork drifts very slowly while the pause screen shows, as on Apple TV. This also keeps the
     * screen from going completely still: a second after the glass controls stopped redrawing, the
     * display would otherwise switch to its idle mode (a lower refresh rate), which on the dark pause
     * screen shows as a flicker.
     */
    private void startPauseScreenDrift(View screen) {
        if (pauseScreenDrift != null && pauseScreenDrift.isRunning()) {
            return;
        }
        final View backdrop = screen.findViewById(R.id.ncp_pause_backdrop);
        final View scrim = screen.findViewById(R.id.ncp_pause_scrim);
        final android.animation.ValueAnimator drift = android.animation.ValueAnimator.ofFloat(0f, 1f);
        drift.setDuration(24_000);
        drift.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        drift.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        drift.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
        drift.addUpdateListener(animation -> {
            final float value = (float) animation.getAnimatedValue();
            // (around the artwork's middle, on the left)
            backdrop.setPivotX(backdrop.getWidth() * 0.25f);
            backdrop.setPivotY(backdrop.getHeight() * 0.5f);
            final float scale = 1f + 0.05f * value;
            backdrop.setScaleX(scale);
            backdrop.setScaleY(scale);
            // (without artwork: a change too small to see, so that the screen still isn't still)
            scrim.setAlpha(1f - 0.025f * value);
        });
        pauseScreenDrift = drift;
        drift.start();
    }

    private void stopPauseScreenDrift() {
        if (pauseScreenDrift != null) {
            pauseScreenDrift.cancel();
            pauseScreenDrift = null;
        }
    }

    /**
     * Laid out like a streaming app's details page: the logo, "9 Seasons [TV-MA]", the ratings, genres,
     * director and cast, the episode and its summary, then time left and the source.
     */
    private View createPauseScreen() {
        final boolean tablet = Utils.isLargeUi(this);
        final FrameLayout screen = new FrameLayout(this);
        screen.setClickable(true);
        screen.setOnClickListener(view -> {
            hidePauseScreen();
            playerView.showController();
        });
        // The show's or film's artwork on the left, softening and fading into the paused picture
        final PauseBackdropView backdrop = new PauseBackdropView(this);
        backdrop.setId(R.id.ncp_pause_backdrop);
        screen.addView(backdrop, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        final View scrim = new View(this);
        scrim.setId(R.id.ncp_pause_scrim);
        scrim.setBackgroundResource(R.drawable.ncp_pause_scrim);
        screen.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        final LinearLayout column = new LinearLayout(this);
        column.setId(R.id.ncp_pause_column);
        column.setOrientation(LinearLayout.VERTICAL);

        final TextView label = pauseText(15, 0xB3FFFFFF, "sans-serif");
        label.setText(R.string.pause_watching);
        final TextView title = pauseText(36, Color.WHITE, "sans-serif-medium");
        title.setId(R.id.ncp_pause_title);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        // The show's or film's own logo in place of the name, when the catalogue has one
        final ImageView logo = new ImageView(this);
        logo.setId(R.id.ncp_pause_logo);
        logo.setAdjustViewBounds(true);
        logo.setScaleType(ImageView.ScaleType.FIT_START);
        logo.setMaxHeight(Utils.dpToPx(tablet ? 140 : 84));
        logo.setVisibility(View.GONE);

        // "9 Seasons" or "2021 · 2h 35m", then the age rating in an outlined box
        final LinearLayout facts = new LinearLayout(this);
        facts.setId(R.id.ncp_pause_facts);
        facts.setOrientation(LinearLayout.HORIZONTAL);
        facts.setGravity(android.view.Gravity.CENTER_VERTICAL);
        final TextView factsText = pauseText(18, Color.WHITE, "sans-serif-medium");
        factsText.setId(R.id.ncp_pause_facts_text);
        factsText.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        final TextView age = pauseText(13, 0xD9FFFFFF, "sans-serif-medium");
        age.setId(R.id.ncp_pause_age);
        age.setShadowLayer(0f, 0f, 0f, 0);
        age.setLetterSpacing(0.06f);
        final android.graphics.drawable.GradientDrawable outline = new android.graphics.drawable.GradientDrawable();
        outline.setColor(0x26000000);
        outline.setStroke(Utils.dpToPx(1), 0x99FFFFFF);
        outline.setCornerRadius(Utils.dpToPx(5));
        age.setBackground(outline);
        age.setPadding(Utils.dpToPx(8), Utils.dpToPx(2), Utils.dpToPx(8), Utils.dpToPx(3));
        facts.addView(factsText);
        facts.addView(age);

        final LinearLayout ratings = new LinearLayout(this);
        ratings.setId(R.id.ncp_pause_ratings);
        ratings.setOrientation(LinearLayout.HORIZONTAL);
        ratings.setGravity(android.view.Gravity.CENTER_VERTICAL);
        final TextView genres = pauseText(15, 0x99FFFFFF, "sans-serif-medium");
        genres.setId(R.id.ncp_pause_genres);
        final TextView people = pauseText(15, 0xE6FFFFFF, "sans-serif");
        people.setId(R.id.ncp_pause_people);
        people.setLineSpacing(Utils.dpToPx(4), 1f);
        final TextView detail = pauseText(17, Color.WHITE, "sans-serif-medium");
        detail.setId(R.id.ncp_pause_detail);
        detail.setMaxLines(1);
        detail.setEllipsize(TextUtils.TruncateAt.END);
        final TextView summary = pauseText(16, 0xE6FFFFFF, "sans-serif");
        summary.setId(R.id.ncp_pause_summary);
        summary.setMaxLines(tablet ? 4 : 2);
        summary.setEllipsize(TextUtils.TruncateAt.END);
        summary.setLineSpacing(Utils.dpToPx(3), 1f);
        final TextView meta = pauseText(14, 0x99FFFFFF, "sans-serif");
        meta.setId(R.id.ncp_pause_meta);

        addPauseRow(column, label, 0, false);
        addPauseRow(column, title, 6, true);
        addPauseRow(column, logo, 12, false);
        addPauseRow(column, facts, 18, false);
        addPauseRow(column, ratings, 14, false);
        addPauseRow(column, genres, 14, true);
        addPauseRow(column, people, 8, true);
        addPauseRow(column, detail, 20, true);
        addPauseRow(column, summary, 6, true);
        addPauseRow(column, meta, 16, true);
        ((LinearLayout.LayoutParams) age.getLayoutParams()).leftMargin = Utils.dpToPx(14);

        final FrameLayout.LayoutParams columnParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.START);
        screen.addView(column, columnParams);
        screen.setVisibility(View.GONE);
        ((ViewGroup) findViewById(android.R.id.content)).addView(screen, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return screen;
    }

    private static void addPauseRow(LinearLayout column, View view, int topMarginDp, boolean fullWidth) {
        final LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                fullWidth ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = Utils.dpToPx(topMarginDp);
        column.addView(view, params);
    }

    /** The logo or the details arrived while the pause screen shows. */
    private void refreshPauseScreen() {
        if (pauseScreen != null && pauseScreen.getVisibility() == View.VISIBLE && player != null) {
            fillPauseScreen(pauseScreen);
        }
    }

    private void fillPauseScreen(View screen) {
        final View column = screen.findViewById(R.id.ncp_pause_column);
        final PauseBackdropView backdrop = screen.findViewById(R.id.ncp_pause_backdrop);
        backdrop.setBitmap(titleBackdrop);
        screen.findViewById(R.id.ncp_pause_scrim).setBackgroundResource(backdrop.hasBitmap()
                ? R.drawable.ncp_pause_scrim_backdrop : R.drawable.ncp_pause_scrim);
        final int width = ((View) screen.getParent()).getWidth();
        final FrameLayout.LayoutParams columnParams = (FrameLayout.LayoutParams) column.getLayoutParams();
        columnParams.leftMargin = Math.max(Utils.dpToPx(32), Math.round(width * 0.08f)) + dockInsetLeft;
        columnParams.width = Math.round(width * 0.52f);
        column.setLayoutParams(columnParams);
        final com.brouken.player.info.TitleDetails.Details details = mPrefs.pauseRatings ? titleDetails : null;
        final boolean series = mediaTitle != null && mediaTitle.episode != null;

        // Logo, else the name
        final String titleTextValue = mediaTitle != null && !mediaTitle.title.isEmpty() ? mediaTitle.title : displayTitle;
        final TextView titleView = screen.findViewById(R.id.ncp_pause_title);
        titleView.setText(titleTextValue);
        final ImageView logoView = screen.findViewById(R.id.ncp_pause_logo);
        if (titleLogo != null) {
            logoView.setImageBitmap(titleLogo);
            logoView.setMaxWidth(Math.min(columnParams.width, Utils.dpToPx(480)));
            logoView.setContentDescription(titleTextValue);
            logoView.setVisibility(View.VISIBLE);
            titleView.setVisibility(View.GONE);
        } else {
            logoView.setImageDrawable(null);
            logoView.setVisibility(View.GONE);
            titleView.setVisibility(View.VISIBLE);
        }

        // "9 Seasons [TV-MA]" / "2021 · 2h 35m [PG-13]"
        String factsValue;
        if (series) {
            factsValue = details != null && details.seasons > 0
                    ? getResources().getQuantityString(R.plurals.pause_seasons, details.seasons, details.seasons) : null;
        } else {
            final String year = details != null && details.year != null ? details.year : mediaTitle != null ? mediaTitle.year : null;
            factsValue = com.brouken.player.info.MediaInfoText.join(year,
                    details != null ? runtimeText(details.runtimeMinutes) : null);
        }
        final TextView factsText = screen.findViewById(R.id.ncp_pause_facts_text);
        factsText.setText(factsValue);
        factsText.setVisibility(factsValue != null ? View.VISIBLE : View.GONE);
        final String ageRating = details != null ? details.ageRating : null;
        final TextView ageView = screen.findViewById(R.id.ncp_pause_age);
        ageView.setText(ageRating);
        ageView.setVisibility(ageRating != null ? View.VISIBLE : View.GONE);
        ((LinearLayout.LayoutParams) ageView.getLayoutParams()).leftMargin = factsValue != null ? Utils.dpToPx(14) : 0;
        screen.findViewById(R.id.ncp_pause_facts).setVisibility(factsValue != null || ageRating != null ? View.VISIBLE : View.GONE);

        fillPauseRatings(screen.findViewById(R.id.ncp_pause_ratings), details);

        // "Animation • Adventure • Comedy"
        final TextView genresView = screen.findViewById(R.id.ncp_pause_genres);
        final String genres = details != null && !details.genres.isEmpty() ? TextUtils.join("  •  ", details.genres) : null;
        genresView.setText(genres);
        genresView.setVisibility(genres != null ? View.VISIBLE : View.GONE);

        // "Director: …" (films) or "Created by: …" (shows), "Starring: …"
        final android.text.SpannableStringBuilder people = new android.text.SpannableStringBuilder();
        if (details != null) {
            if (!details.directors.isEmpty()) {
                appendPauseCredit(people, getString(R.string.pause_director), details.directors);
            } else if (!details.creators.isEmpty()) {
                appendPauseCredit(people, getString(R.string.pause_created_by), details.creators);
            }
            if (!details.cast.isEmpty()) {
                appendPauseCredit(people, getString(R.string.pause_starring), details.cast);
            }
        }
        final TextView peopleView = screen.findViewById(R.id.ncp_pause_people);
        peopleView.setText(people);
        peopleView.setVisibility(people.length() > 0 ? View.VISIBLE : View.GONE);

        // The episode playing ("Season 8 · Episode 2 · Valkyrick"), then its summary (or the film's)
        String episodeLine = null;
        if (series) {
            episodeLine = episodeText(mediaTitle.episode);
            if (details != null && details.episodeTitle != null) {
                episodeLine = episodeLine + "  ·  " + details.episodeTitle;
            }
        }
        final TextView detail = screen.findViewById(R.id.ncp_pause_detail);
        detail.setText(episodeLine);
        detail.setVisibility(episodeLine != null ? View.VISIBLE : View.GONE);
        final String summary = details != null ? details.summary : null;
        final TextView summaryView = screen.findViewById(R.id.ncp_pause_summary);
        summaryView.setText(summary);
        summaryView.setVisibility(summary != null ? View.VISIBLE : View.GONE);
        ((LinearLayout.LayoutParams) summaryView.getLayoutParams()).topMargin = Utils.dpToPx(episodeLine != null ? 6 : 20);

        final long duration = player.getDuration();
        final String left = duration != C.TIME_UNSET && duration > 0
                ? getString(R.string.pause_left, Math.max(1, Math.round((duration - player.getCurrentPosition()) / 60000f)))
                : null;
        final String meta = com.brouken.player.info.MediaInfoText.join(left, mediaSourceText());
        final TextView metaView = screen.findViewById(R.id.ncp_pause_meta);
        metaView.setText(meta);
        metaView.setVisibility(meta != null && !meta.isEmpty() ? View.VISIBLE : View.GONE);
    }

    @Nullable
    private String runtimeText(int minutes) {
        if (minutes <= 0) {
            return null;
        }
        return minutes >= 60 ? getString(R.string.pause_runtime_hours, minutes / 60, minutes % 60)
                : getString(R.string.pause_runtime_minutes, minutes);
    }

    /** "Starring: " dimmed, then the names. */
    private static void appendPauseCredit(android.text.SpannableStringBuilder text, String label, List<String> names) {
        if (text.length() > 0) {
            text.append('\n');
        }
        final int start = text.length();
        text.append(label).append("  ");
        text.setSpan(new android.text.style.ForegroundColorSpan(0x99FFFFFF), start, text.length(), 0);
        text.append(TextUtils.join(", ", names));
    }

    /** "IMDb 9.0", then the tomato and the critics score, the popcorn and the audience score. */
    private void fillPauseRatings(LinearLayout row, @Nullable com.brouken.player.info.TitleDetails.Details details) {
        row.removeAllViews();
        if (details == null || (details.imdb == null && details.critics == null && details.audience == null)) {
            row.setVisibility(View.GONE);
            return;
        }
        if (details.imdb != null) {
            final android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder();
            text.append(getString(R.string.pause_rating_imdb));
            text.setSpan(new android.text.style.ForegroundColorSpan(0xB3FFFFFF), 0, text.length(), 0);
            text.append(' ');
            final int start = text.length();
            text.append(details.imdb);
            text.setSpan(new android.text.style.ForegroundColorSpan(0xFFF5C518), start, text.length(), 0);
            addPauseRating(row, 0, text, getString(R.string.pause_rating_imdb_description, details.imdb));
        }
        if (details.critics != null) {
            addPauseRating(row, R.drawable.ncp_rating_critics, pauseScore(details.critics),
                    getString(R.string.pause_rating_critics, details.critics));
        }
        if (details.audience != null) {
            addPauseRating(row, R.drawable.ncp_rating_audience, pauseScore(details.audience),
                    getString(R.string.pause_rating_audience, details.audience));
        }
        row.setVisibility(View.VISIBLE);
    }

    /** "91%": warm when 60 % or more, green below. */
    private CharSequence pauseScore(int percent) {
        final android.text.SpannableString text = new android.text.SpannableString(getString(R.string.pause_rating_percent, percent));
        text.setSpan(new android.text.style.ForegroundColorSpan(percent >= 60 ? 0xFFF2553A : 0xFF8BC34A), 0, text.length(), 0);
        return text;
    }

    private void addPauseRating(LinearLayout row, int iconId, CharSequence value, String description) {
        final LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(android.view.Gravity.CENTER_VERTICAL);
        item.setContentDescription(description);
        if (iconId != 0) {
            final ImageView icon = new ImageView(this);
            icon.setImageResource(iconId);
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            item.addView(icon, new LinearLayout.LayoutParams(Utils.dpToPx(22), Utils.dpToPx(22)));
        }
        final TextView valueView = pauseText(18, Color.WHITE, "sans-serif-medium");
        valueView.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        valueView.setText(value);
        valueView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        final LinearLayout.LayoutParams valueParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        valueParams.leftMargin = iconId != 0 ? Utils.dpToPx(6) : 0;
        item.addView(valueView, valueParams);
        final LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (row.getChildCount() > 0) {
            params.leftMargin = Utils.dpToPx(22);
        }
        row.addView(item, params);
    }

    private TextView pauseText(int sizeSp, int color, String family) {
        final TextView text = new TextView(this);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        text.setTextColor(color);
        text.setTypeface(Typeface.create(family, Typeface.NORMAL));
        text.setShadowLayer(12f, 0f, 2f, 0x80000000);
        return text;
    }

    private void hidePauseScreen() {
        playerView.removeCallbacks(pauseScreenShow);
        pauseScreenShown = false;
        if (pauseScreen != null && pauseScreen.getVisibility() == View.VISIBLE) {
            pauseScreen.animate().cancel();
            pauseScreen.animate().alpha(0f).setDuration(200).withEndAction(() -> {
                pauseScreen.setVisibility(View.GONE);
                stopPauseScreenDrift();
            }).start();
        } else {
            stopPauseScreenDrift();
        }
    }

    // ---- Playlists, qualities and voices sent by the app that opened the player
    //
    // Just+ Player's Playlist API (the "playlist" Bundle) and MX Player's video_list: each item is
    // played in turn (the next one starts at its beginning when one ends), with the item's title, ids,
    // segments, subtitles, headers and logo, and the session's positions go back in the result (and to
    // the result_callback). An item can come in several qualities and voices (one dub per stream).

    @Nullable
    private com.brouken.player.playlist.Playlist playlist;
    private int playlistIndex;
    /** Per item: the last position, ms (the length when watched to the end); -1 never opened. */
    private long[] playlistPositions = new long[0];
    private long[] playlistDurations = new long[0];
    /** Index into the playing item's (or voice's) qualities; -1 for the item's own uri. */
    private int playlistQuality = -1;
    private int playlistVoice = -1;
    /** The resolution picked in the quality panel, carried to the next items. */
    private int playlistPickedResolution;
    @Nullable
    private String playlistPickedVoice;
    private boolean playlistCompleted;
    private boolean playlistPlayed;
    private final List<long[]> playlistHistory = new ArrayList<>();
    @Nullable
    private String playlistLastReport;
    /** HTTP headers sent by the app, for every request of the video. */
    private Map<String, String> apiHeaders = new HashMap<>();
    @Nullable
    private String apiLogoUrl;
    @Nullable
    private String apiBackgroundUrl;
    private long apiClipStartMs;
    private long apiClipEndMs = -1;

    private final Runnable playlistReportTick = new Runnable() {
        @Override
        public void run() {
            if (playlist == null || playlist.reportIntervalMs <= 0) {
                return;
            }
            if (player != null && player.isPlaying()) {
                sendPlaylistReport("interval");
            }
            playerView.postDelayed(this, playlist.reportIntervalMs);
        }
    };

    private void startPlaylist(com.brouken.player.playlist.Playlist launched, long sentPositionMs) {
        playlist = launched;
        if (launched.local) {
            // A folder from the start page: positions saved and resumed as for any file
            apiAccess = false;
            apiAccessPartial = false;
            mPrefs.setPersistent(true);
            intentReturnResult = false;
        } else {
            apiAccess = true;
            mPrefs.setPersistent(false);
            intentReturnResult = true;
        }
        playlistPositions = new long[launched.size()];
        playlistDurations = new long[launched.size()];
        java.util.Arrays.fill(playlistPositions, -1);
        java.util.Arrays.fill(playlistDurations, -1);
        playlistHistory.clear();
        playlistCompleted = false;
        playlistPlayed = false;
        playlistLastReport = null;
        playlistPickedResolution = 0;
        playlistPickedVoice = null;
        final com.brouken.player.playlist.Playlist.Item start = launched.items.get(launched.startIndex);
        preparePlaylistItem(launched.startIndex, start.positionMs >= 0 ? start.positionMs : Math.max(0, sentPositionMs), false);
        // (at launch the views don't exist yet: the reports start with the player, in initializePlayer)
        if (playerView != null) {
            playerView.removeCallbacks(playlistReportTick);
            if (launched.reportIntervalMs > 0) {
                playerView.postDelayed(playlistReportTick, launched.reportIntervalMs);
            }
        }
    }

    /** Everything about the item but the player: its stream, title, ids, segments, subtitles, headers. */
    private void preparePlaylistItem(int index, long positionMs, boolean keepChoices) {
        if (playlist == null) {
            return;
        }
        final com.brouken.player.playlist.Playlist.Item item = playlist.items.get(index);
        if (index != playlistIndex || playlistHistory.isEmpty()) {
            playlistHistory.add(new long[]{index, System.currentTimeMillis() / 1000, positionMs, -1});
            while (playlistHistory.size() > 500) {
                playlistHistory.remove(0);
            }
        }
        playlistIndex = index;
        // The voice: the one picked earlier in this launch (by name), else the item's
        playlistVoice = -1;
        if (!item.voices.isEmpty()) {
            playlistVoice = Math.max(0, Math.min(item.startVoice, item.voices.size() - 1));
            if (playlistPickedVoice != null) {
                for (int i = 0; i < item.voices.size(); i++) {
                    if (item.voices.get(i).label.equalsIgnoreCase(playlistPickedVoice)) {
                        playlistVoice = i;
                    }
                }
            }
        }
        // The quality: the item's, or the resolution picked earlier in this launch where it has it
        if (!keepChoices) {
            final List<com.brouken.player.playlist.Playlist.Quality> qualities = playlistQualities();
            playlistQuality = playlistVoice >= 0 ? item.voices.get(playlistVoice).startQuality : item.startQuality;
            if (playlistQuality < 0 && item.uri == null && !qualities.isEmpty()) {
                playlistQuality = 0;
            }
            if (playlistPickedResolution > 0) {
                for (int i = 0; i < qualities.size(); i++) {
                    if (qualities.get(i).resolution() == playlistPickedResolution) {
                        playlistQuality = i;
                    }
                }
            }
        }
        final Uri uri = playlistUri();
        if (uri == null) {
            return;
        }
        apiHeaders = playlist.headersFor(item);
        final String series = item.title != null ? item.title : playlist.title;
        if (series != null && item.season > 0 && item.episode > 0) {
            apiTitle = String.format(Locale.ROOT, "%s S%02dE%02d", series, item.season, item.episode);
        } else if (series != null) {
            apiTitle = series;
        } else {
            apiTitle = item.episodeTitle;
        }
        apiLogoUrl = item.logo != null ? item.logo : playlist.logo;
        apiBackgroundUrl = item.background != null ? item.background : playlist.background;
        apiClipStartMs = item.clipStartMs;
        apiClipEndMs = item.clipEndMs;
        // Subtitles: the voice's, else the item's
        apiSubs.clear();
        final List<com.brouken.player.playlist.Playlist.Subtitle> subtitles =
                playlistVoice >= 0 && item.voices.get(playlistVoice).subtitles != null
                        ? item.voices.get(playlistVoice).subtitles : item.subtitles;
        boolean selected = false;
        for (int i = 0; i < subtitles.size(); i++) {
            final com.brouken.player.playlist.Playlist.Subtitle subtitle = subtitles.get(i);
            final boolean on = subtitle.selected && !selected;
            selected |= on;
            MediaItem.SubtitleConfiguration.Builder builder = SubtitleUtils.buildSubtitle(this, subtitle.uri,
                    subtitle.label != null ? subtitle.label : subtitle.language, on).buildUpon()
                    .setId(API_SUB_ID_PREFIX + i);
            if (subtitle.mime != null) {
                builder.setMimeType(subtitle.mime);
            }
            if (subtitle.language != null) {
                builder.setLanguage(subtitle.language);
            }
            apiSubs.add(builder.build());
        }
        mPrefs.updateMedia(this, uri, null);
        if (!playlist.local) {
            mPrefs.updatePosition(positionMs);
        }
        // Segments and ids, as for one video
        final Bundle extras = new Bundle();
        if (item.segments != null) {
            extras.putString("segments", item.segments);
        }
        if (item.imdbId != null) {
            extras.putString("imdb_id", item.imdbId);
        }
        if (item.tmdbId != null) {
            extras.putString("tmdb_id", item.tmdbId);
        }
        extras.putInt("season", item.season);
        extras.putInt("episode", item.episode);
        readSkipExtras(extras);
        if (apiSubs.isEmpty()) {
            searchSubtitles();
        }
    }

    private List<com.brouken.player.playlist.Playlist.Quality> playlistQualities() {
        if (playlist == null) {
            return Collections.emptyList();
        }
        final com.brouken.player.playlist.Playlist.Item item = playlist.items.get(playlistIndex);
        return playlistVoice >= 0 ? item.voices.get(playlistVoice).qualities : item.qualities;
    }

    @Nullable
    private Uri playlistUri() {
        if (playlist == null) {
            return null;
        }
        final com.brouken.player.playlist.Playlist.Item item = playlist.items.get(playlistIndex);
        final List<com.brouken.player.playlist.Playlist.Quality> qualities = playlistQualities();
        if (playlistQuality >= 0 && playlistQuality < qualities.size()) {
            return qualities.get(playlistQuality).uri;
        }
        if (playlistVoice >= 0) {
            final com.brouken.player.playlist.Playlist.Voice voice = item.voices.get(playlistVoice);
            return voice.uri != null ? voice.uri : (voice.qualities.isEmpty() ? null : voice.qualities.get(0).uri);
        }
        return item.uri != null ? item.uri : (qualities.isEmpty() ? null : qualities.get(0).uri);
    }

    /** Remembers where the playing item is, before another one (or another quality) is loaded. */
    private void notePlaylistPosition() {
        if (playlist == null || player == null) {
            return;
        }
        final long duration = player.getDuration();
        if (duration != C.TIME_UNSET && duration > 0) {
            playlistDurations[playlistIndex] = duration;
        }
        final long position = player.getPlaybackState() == Player.STATE_ENDED && duration != C.TIME_UNSET
                ? duration : player.getCurrentPosition();
        playlistPositions[playlistIndex] = position;
        if (!playlistHistory.isEmpty()) {
            final long[] visit = playlistHistory.get(playlistHistory.size() - 1);
            visit[2] = position;
            visit[3] = duration != C.TIME_UNSET ? duration : -1;
        }
    }

    /** Plays another item: from its beginning when it follows on by itself, else where the app said. */
    private void playPlaylistItem(int index, boolean fromUser) {
        if (playlist == null || index < 0 || index >= playlist.size()) {
            return;
        }
        notePlaylistPosition();
        final com.brouken.player.playlist.Playlist.Item item = playlist.items.get(index);
        long position = 0;
        if (fromUser) {
            position = playlistPositions[index] >= 0 && playlistPositions[index] < playlistDurations[index]
                    ? playlistPositions[index] : Math.max(0, item.positionMs);
        }
        releasePlayer();
        preparePlaylistItem(index, position, false);
        playbackFinished = false;
        focusPlay = true;
        initializePlayer();
        if (together != null && together.isActive()) {
            if (together.isOwner()) {
                together.mediaStepped(sessionDescription());
            } else {
                together.leave();
                updateRoomBadge();
            }
        }
    }

    /** Another quality or voice of the same item, at the same moment. */
    private void switchPlaylistStream() {
        if (playlist == null || player == null) {
            return;
        }
        final long position = player.getCurrentPosition();
        notePlaylistPosition();
        releasePlayer();
        preparePlaylistItem(playlistIndex, position, true);
        initializePlayer();
    }

    private boolean playlistHasNext() {
        return playlist != null && playlistIndex + 1 < playlist.size();
    }

    /** The video ended: the next item, or the end of the session. */
    private void onPlaylistItemEnded() {
        notePlaylistPosition();
        if (playlistHasNext() && mPrefs.playNext) {
            playPlaylistItem(playlistIndex + 1, false);
        } else if (playlist != null && playlist.local) {
            // (the end of a folder: the player stays, as with any file)
            playbackFinished = true;
        } else {
            if (!playlistHasNext()) {
                playlistCompleted = true;
            }
            finish();
        }
    }

    /** The session as Just+ Player reports it (docs/PLAYLIST_API.md, section 7). */
    private Intent playlistResult(String endBy) {
        final Intent intent = new Intent("com.justplus.player.result");
        if (playlist == null) {
            return intent;
        }
        final Uri uri = mPrefs.mediaUri;
        if (uri != null) {
            intent.setData(uri);
            intent.putExtra("uri", uri.toString());
        }
        intent.putExtra("index", playlistIndex);
        final long position = Math.max(0, playlistPositions[playlistIndex]);
        final long duration = Math.max(0, playlistDurations[playlistIndex]);
        intent.putExtra("position_sec", (int) (position / 1000));
        intent.putExtra("position_ms", position);
        intent.putExtra("duration_sec", (int) (duration / 1000));
        intent.putExtra("duration_ms", duration);
        final int[] positionsSec = new int[playlistPositions.length];
        for (int i = 0; i < positionsSec.length; i++) {
            positionsSec[i] = playlistPositions[i] < 0 ? -1 : (int) (playlistPositions[i] / 1000);
        }
        intent.putExtra("positions_sec", positionsSec);
        intent.putExtra("positions_ms", playlistPositions.clone());
        intent.putExtra("end_by", endBy);
        final Bundle[] history = new Bundle[playlistHistory.size()];
        for (int i = 0; i < history.length; i++) {
            final long[] visit = playlistHistory.get(i);
            final Bundle entry = new Bundle();
            entry.putInt("index", (int) visit[0]);
            entry.putLong("started_at", visit[1]);
            entry.putLong("ended_at", System.currentTimeMillis() / 1000);
            entry.putInt("position_sec", (int) (visit[2] / 1000));
            entry.putLong("position_ms", visit[2]);
            entry.putInt("duration_sec", visit[3] < 0 ? -1 : (int) (visit[3] / 1000));
            entry.putLong("duration_ms", visit[3]);
            history[i] = entry;
        }
        intent.putExtra("history", history);
        if (playlistVoice >= 0) {
            intent.putExtra("voice_label", playlist.items.get(playlistIndex).voices.get(playlistVoice).label);
        }
        if (player != null) {
            for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
                if (!group.isSelected()) {
                    continue;
                }
                for (int i = 0; i < group.length; i++) {
                    if (!group.isTrackSelected(i)) {
                        continue;
                    }
                    final Format format = group.getTrackFormat(i);
                    if (group.getType() == C.TRACK_TYPE_AUDIO) {
                        intent.putExtra("audio_language", format.language);
                        intent.putExtra("audio_label", format.label);
                    } else if (group.getType() == C.TRACK_TYPE_TEXT) {
                        intent.putExtra("subtitle_language", format.language);
                        intent.putExtra("subtitle_label", format.label);
                    }
                }
            }
        }
        return intent;
    }

    /** To the app's result_callback, when it gave one; the same report is not sent twice. */
    private void sendPlaylistReport(String endBy) {
        if (playlist == null || playlist.resultCallback == null) {
            return;
        }
        if (player != null) {
            notePlaylistPosition();
        }
        final Intent result = playlistResult(endBy);
        final String signature = endBy + "|" + playlistIndex + "|" + java.util.Arrays.toString(playlistPositions);
        if (signature.equals(playlistLastReport)) {
            return;
        }
        playlistLastReport = signature;
        try {
            playlist.resultCallback.send(this, Activity.RESULT_OK, result);
        } catch (android.app.PendingIntent.CanceledException e) {
            android.util.Log.w("Playlist", "result callback gone", e);
        }
    }

    private String playlistEndBy() {
        if (!playlistPlayed) {
            return "cancelled";
        }
        return playlistCompleted ? "completion" : "user";
    }

    private void showPlaylistPopup(View anchor) {
        if (playlist == null) {
            return;
        }
        final ControlsPopup popup = new ControlsPopup(this);
        popup.addHeader(playlist.title != null ? playlist.title : getString(R.string.playlist_panel));
        for (int i = 0; i < playlist.size(); i++) {
            final int index = i;
            final com.brouken.player.playlist.Playlist.Item item = playlist.items.get(i);
            String detail = null;
            if (playlistPositions[i] >= 0 && playlistDurations[i] > 0) {
                detail = playlistPositions[i] >= playlistDurations[i] - 1000 ? getString(R.string.playlist_watched)
                        : getString(R.string.playlist_left, formatMinutes(playlistDurations[i] - playlistPositions[i]));
            }
            popup.addOption(item.label(i), detail, i == playlistIndex, () -> {
                if (index != playlistIndex) {
                    playPlaylistItem(index, true);
                }
            });
        }
        popup.addDivider();
        popup.addToggle(getString(R.string.playlist_play_next), null, mPrefs.playNext, on -> {
            mPrefs.playNext = on;
            mPrefs.putBoolean("playNext", on);
        });
        showControlsPopup(popup, anchor);
    }

    private String formatMinutes(long ms) {
        final long minutes = Math.max(1, Math.round(ms / 60000.0));
        return getResources().getQuantityString(R.plurals.minutes_short, (int) minutes, (int) minutes);
    }

    private void showQualityPopup(View anchor) {
        final List<com.brouken.player.playlist.Playlist.Quality> qualities = playlistQualities();
        if (qualities.isEmpty()) {
            return;
        }
        final ControlsPopup popup = new ControlsPopup(this);
        popup.addHeader(getString(R.string.quality_panel));
        final Uri playing = mPrefs.mediaUri;
        for (int i = 0; i < qualities.size(); i++) {
            final int index = i;
            final com.brouken.player.playlist.Playlist.Quality quality = qualities.get(i);
            popup.addOption(quality.label, null, quality.uri.equals(playing), () -> {
                if (!quality.uri.equals(mPrefs.mediaUri)) {
                    playlistQuality = index;
                    playlistPickedResolution = quality.resolution();
                    switchPlaylistStream();
                }
            });
        }
        showControlsPopup(popup, anchor);
    }

    private void showVoicePopup(View anchor) {
        if (playlist == null || playlistVoice < 0) {
            return;
        }
        final com.brouken.player.playlist.Playlist.Item item = playlist.items.get(playlistIndex);
        final ControlsPopup popup = new ControlsPopup(this);
        popup.addHeader(getString(R.string.voice_panel));
        for (int i = 0; i < item.voices.size(); i++) {
            final int index = i;
            final com.brouken.player.playlist.Playlist.Voice voice = item.voices.get(i);
            popup.addOption(voice.label, null, i == playlistVoice, () -> {
                if (index == playlistVoice) {
                    return;
                }
                // Same moment, and the same resolution where the voice has it
                final List<com.brouken.player.playlist.Playlist.Quality> now = playlistQualities();
                final int resolution = playlistQuality >= 0 && playlistQuality < now.size()
                        ? now.get(playlistQuality).resolution() : playlistPickedResolution;
                playlistVoice = index;
                playlistPickedVoice = voice.label;
                playlistQuality = voice.startQuality;
                for (int q = 0; q < voice.qualities.size(); q++) {
                    if (resolution > 0 && voice.qualities.get(q).resolution() == resolution) {
                        playlistQuality = q;
                    }
                }
                switchPlaylistStream();
            });
        }
        showControlsPopup(popup, anchor);
    }

    /** For the controls panel: the item, as "3 of 10". */
    private String playlistState() {
        return playlist == null ? "" : getString(R.string.playlist_state, playlistIndex + 1, playlist.size());
    }

    @Nullable
    private String qualityState() {
        final List<com.brouken.player.playlist.Playlist.Quality> qualities = playlistQualities();
        for (com.brouken.player.playlist.Playlist.Quality quality : qualities) {
            if (quality.uri.equals(mPrefs.mediaUri)) {
                return quality.label;
            }
        }
        return null;
    }

    // ---- Resume or start over

    /** A video was started before: asked once it shows (the saved place), or C.TIME_UNSET. */
    private long askResumeAt = C.TIME_UNSET;
    /** The video the question was settled for (not asked again when the player comes back). */
    @Nullable
    private Uri resumeSettledUri;
    @Nullable
    private LinearLayout resumeChoice;

    /** Before the video loads: resume, start over, or ask (Prism Player's own saved places, or when the app asks). */
    private void decideResume() {
        askResumeAt = C.TIME_UNSET;
        final Uri video = mPrefs.mediaUri;
        if (video == null || video.equals(resumeSettledUri) || applyingRoomMedia) {
            return;
        }
        resumeSettledUri = video;
        long saved = mPrefs.getPosition();
        final boolean ownMemory = !apiAccess && !apiAccessPartial;
        final boolean appAsks = playlist != null && Boolean.TRUE.equals(playlist.askResume);
        if (!ownMemory && !appAsks) {
            // Opened by another app (Nuvio): where this episode or film was left the last time it played
            // here (that's where you stopped: the app's own record can be older, as it only hears of it
            // when the player closes), or else where the app sent it to start; asked about as set
            final String key = appResumeKey();
            final long remembered = key != null ? AppResume.get(this, key) : 0L;
            if (remembered >= 10_000) {
                saved = remembered;
                mPrefs.updatePosition(remembered);
            } else if (saved < 10_000) {
                return;
            }
        } else if (saved < 10_000) {
            return;
        }
        if ("start".equals(mPrefs.resumeMode)) {
            mPrefs.updatePosition(0);
        } else if ("ask".equals(mPrefs.resumeMode) || appAsks) {
            askResumeAt = saved;
            play = false;
            // (not played on by itself either, as when the player was in the background playing: that
            // took the question away at once, and it went on from where the app said)
            restorePlayState = false;
        }
    }

    /**
     * What's playing, for a video another app opened: its IMDb or TMDB id and the episode (the season
     * and episode sent, or the S01E02 in its name), or else its clean name; null for Prism Player's own
     * videos (those are kept by their link, as always).
     */
    @Nullable
    private String appResumeKey() {
        if (!apiAccess && !apiAccessPartial) {
            return null;
        }
        // (worked out once per video: the name can be refined later, from the stream)
        if (appResumeKeyFor != null && appResumeKeyFor.equals(mPrefs.mediaUri)) {
            return appResumeKey;
        }
        appResumeKeyFor = mPrefs.mediaUri;
        appResumeKey = appResumeKeyNow();
        return appResumeKey;
    }

    @Nullable
    private Uri appResumeKeyFor;
    @Nullable
    private String appResumeKey;

    @Nullable
    private String appResumeKeyNow() {
        String episode = apiSeason > 0 && apiEpisode > 0 ? "s" + apiSeason + "e" + apiEpisode : null;
        if (episode == null && mediaTitle != null && mediaTitle.episode != null) {
            episode = mediaTitle.episode.toLowerCase(java.util.Locale.ROOT).replaceAll("([se])0+(\\d)", "$1$2");
        }
        final String id = apiImdbId != null ? "imdb:" + apiImdbId : apiTmdbId != null ? "tmdb:" + apiTmdbId : null;
        if (id != null) {
            return episode != null ? id + ":" + episode : id;
        }
        if (mediaTitle != null && !mediaTitle.title.isEmpty()) {
            final String name = "title:" + mediaTitle.title.toLowerCase(java.util.Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
            return episode != null ? name + ":" + episode : mediaTitle.year != null ? name + ":" + mediaTitle.year : name;
        }
        final Uri video = mPrefs.mediaUri;
        return video != null ? "link:" + video.buildUpon().clearQuery().fragment(null).build() : null;
    }

    /**
     * Keeps where a video another app opened was left (see {@link #appResumeKey()}), so that opening it
     * again offers to resume; forgotten once it's watched (in its last minute, or last 5 %) or barely begun.
     */
    private void rememberForApp(long positionMs) {
        final String key = appResumeKey();
        if (key == null || player == null || !player.isCurrentMediaItemSeekable()) {
            return;
        }
        final long duration = player.getDuration();
        final boolean watched = player.getPlaybackState() == Player.STATE_ENDED
                || (duration != C.TIME_UNSET && duration > 0 && duration - positionMs < Math.max(60_000L, duration / 20));
        if (watched || positionMs < 10_000) {
            AppResume.remove(this, key);
        } else {
            AppResume.put(this, key, positionMs);
        }
    }

    /** Two glass pills over the paused picture: Resume at 12:34, Start over. */
    private void showResumeChoice(long position) {
        hideResumeChoice();
        final LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER);
        final TextView resume = resumePill(getString(R.string.resume_from, Utils.formatMilis(position)), true);
        final TextView over = resumePill(getString(R.string.resume_start_over), false);
        resume.setOnClickListener(v -> {
            hideResumeChoice();
            if (player != null) {
                player.play();
                playerView.hideController();
            }
        });
        over.setOnClickListener(v -> {
            hideResumeChoice();
            if (player != null) {
                player.seekTo(0);
                player.play();
                playerView.hideController();
            }
        });
        final LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        gap.setMarginEnd(Utils.dpToPx(14));
        row.addView(resume, gap);
        row.addView(over);
        final FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.CENTER_HORIZONTAL | android.view.Gravity.BOTTOM);
        params.bottomMargin = Utils.dpToPx(isTvBox ? 150 : 130);
        ((ViewGroup) findViewById(android.R.id.content)).addView(row, params);
        resumeChoice = row;
        row.setAlpha(0f);
        row.animate().alpha(1f).setDuration(200).start();
        resume.requestFocus();
    }

    private TextView resumePill(String text, boolean primary) {
        final TextView pill = new TextView(this);
        pill.setText(text);
        pill.setTextColor(Color.WHITE);
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        pill.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        pill.setPadding(Utils.dpToPx(24), Utils.dpToPx(13), Utils.dpToPx(24), Utils.dpToPx(13));
        pill.setBackground(primary ? LiquidGlassDrawable.regular(this, GlassDrawable.SHAPE_CAPSULE, 0)
                : LiquidGlassDrawable.clear(this, GlassDrawable.SHAPE_CAPSULE, 0));
        pill.setFocusable(true);
        pill.setClickable(true);
        GlassDrawable.makePressable(pill);
        return pill;
    }

    private void hideResumeChoice() {
        if (resumeChoice != null) {
            ((ViewGroup) resumeChoice.getParent()).removeView(resumeChoice);
            resumeChoice = null;
        }
    }

    // ---- Volume above 100 % (app volume, on top of the device's)

    /** The boost the volume slider asks for, in millibels (0: none); volume buttons past the maximum add their own. */
    public static int sliderBoostMb;
    private static int volumePercent = 100;

    private void applyVolumeBoost() {
        sliderBoostMb = volumePercent <= 100 ? 0 : (int) Math.round(2000 * Math.log10(volumePercent / 100.0));
        if (loudnessEnhancer == null) {
            return;
        }
        try {
            final int gain = Math.max(boostLevel * 200, sliderBoostMb);
            loudnessEnhancer.setTargetGain(gain);
            loudnessEnhancer.setEnabled(gain > 0);
        } catch (RuntimeException ignored) {
        }
    }

    // ---- Video effects (Media3's): AI upscaling, then the picture adjustments (SDR only)
    //
    // They are set before the player loads (Media3 can't add them later without a reload), from what the
    // release name says; once the video's format is known (READY) they are checked: upscaling only under
    // 4K and not Dolby Vision, adjustments only for SDR. Nothing left: the video plays again without them.

    /** The effects pipeline is in use for this player (set before it loaded). */
    private boolean effectsActive;
    /** What the effects in use are (upscaler, its network and quality, adjustments), to tell a change. */
    @Nullable
    private String effectsSignature;
    /** The video's format, once known, for the reload after it (the new player doesn't know it yet). */
    @Nullable
    private Format effectsFormat;
    @Nullable
    private Uri effectsFormatUri;
    /** Reloaded once to add effects the release name had ruled out. */
    @Nullable
    private Uri effectsReloadedUri;

    private final com.brouken.player.picture.upscale.Upscaler.Stats upscaleStats =
            new com.brouken.player.picture.upscale.Upscaler.Stats();
    /** The upscaler's network and quality in the effects now; null when it's not in them. */
    @Nullable
    private com.brouken.player.picture.upscale.Upscaler.Model upscaleModelOn;
    @Nullable
    private com.brouken.player.picture.upscale.Upscaler.Quality upscaleQualityOn;
    /** Why there's no upscaling for this video (a string), 0 when there is or may be. */
    private int upscaleOffReason;
    // For the video playing (upscaleVideoUri): the network picked in the panel ("film", "anime", or
    // null for the settings' choice), what tells anime, and what the pace check did
    @Nullable
    private Uri upscaleVideoUri;
    @Nullable
    private String upscaleModelChoice;
    @Nullable
    private Boolean titleAnimation;
    private boolean titleJapan;
    private boolean japaneseAudio;
    private boolean animeRelease;
    private boolean upscaleEased;
    private boolean upscaleTooSlow;
    private long upscalePaceFrom;
    private long upscalePaceDropped;
    private int upscaleSlowChecks;

    /** Another video: what was found or chosen for the last one is forgotten. */
    private void upscaleNewVideo() {
        if (mPrefs.mediaUri == null || mPrefs.mediaUri.equals(upscaleVideoUri)) {
            return;
        }
        upscaleVideoUri = mPrefs.mediaUri;
        upscaleModelChoice = null;
        titleAnimation = null;
        titleJapan = false;
        japaneseAudio = false;
        upscaleEased = false;
        upscaleTooSlow = false;
        animeRelease = looksLikeAnimeRelease(mediaReleaseName);
    }

    /** "[SubsPlease] Show - 05 (1080p)", "[Erai-raws] …": named the way anime is released. */
    static boolean looksLikeAnimeRelease(@Nullable String name) {
        if (name == null) {
            return false;
        }
        final String trimmed = name.trim();
        if (java.util.regex.Pattern.compile("(?i)\\[(SubsPlease|Erai-raws|HorribleSubs|Judas|ASW|EMBER|Anime Time|Commie|"
                + "Golumpa|Yameii|Tsundere-Raws|Kawaiika-Raws|SakuraCircle|Cleo|Kametsu|NanDesuKa|Ohys-Raws|Leopard-Raws|"
                + "Moozzi2|Beatrice-Raws|Nyanpasu|Coalgirls|Kaleido-subs|GJM|Doki|FFF|Underwater|Chihiro|Hi10)\\]")
                .matcher(trimmed).find()) {
            return true;
        }
        // "[Group] Name - 05 [1080p]": a group in brackets first, then an episode number after a dash
        return java.util.regex.Pattern.compile("^\\[[^\\]]{2,30}\\]\\s*[^\\[]+?\\s-\\s\\d{1,4}(v\\d)?(\\s|\\[|\\(|\\.|$)")
                .matcher(trimmed).find();
    }

    /** Anime, as far as is known: Japanese animation (by the catalogue, or animation with Japanese sound). */
    private boolean animeGuess() {
        if (titleAnimation != null) {
            return titleAnimation && (titleJapan || japaneseAudio || animeRelease);
        }
        return animeRelease;
    }

    /** The catalogue's genres and country came in. */
    private void onTitleOrigin(com.brouken.player.info.TitleLookup.Meta meta) {
        // (a lookup known already answers before the player is set up)
        upscaleNewVideo();
        final boolean before = animeGuess();
        titleAnimation = meta.isAnimation();
        titleJapan = meta.isJapaneseAnimation();
        if (animeGuess() != before) {
            onAnimeGuessChanged();
        }
    }

    /** Anime or not changed: the other network, if the upscaler is running for this video. */
    private void onAnimeGuessChanged() {
        if (effectsActive && upscaleModelOn != null && mPrefs.mediaUri != null && mPrefs.mediaUri.equals(effectsUri)) {
            applyVideoEffects();
        }
    }

    private void onTracksForUpscale(Tracks tracks) {
        upscaleNewVideo();
        boolean japanese = false;
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != C.TRACK_TYPE_AUDIO) {
                continue;
            }
            for (int i = 0; i < group.length; i++) {
                final String language = group.getTrackFormat(i).language;
                if (language != null && (language.startsWith("ja") || language.startsWith("jp"))) {
                    japanese = true;
                }
            }
        }
        if (japanese != japaneseAudio) {
            final boolean before = animeGuess();
            japaneseAudio = japanese;
            if (animeGuess() != before) {
                onAnimeGuessChanged();
            }
        }
    }

    /** The network for this video: picked in the panel, set in the settings, or by whether it's anime. */
    private com.brouken.player.picture.upscale.Upscaler.Model upscaleModel() {
        final String choice = upscaleModelChoice != null ? upscaleModelChoice : mPrefs.upscaleModel;
        if ("film".equals(choice)) {
            return com.brouken.player.picture.upscale.Upscaler.Model.FILM;
        }
        if ("anime".equals(choice)) {
            return com.brouken.player.picture.upscale.Upscaler.Model.ANIME;
        }
        return animeGuess() ? com.brouken.player.picture.upscale.Upscaler.Model.ANIME
                : com.brouken.player.picture.upscale.Upscaler.Model.FILM;
    }

    /**
     * The screen as it's held now (the display's own resolution): what the picture is upscaled for. In
     * portrait a 1080p picture is no bigger than the screen's width, so it isn't upscaled there (and
     * scaling a doubled picture down by half would only make it shimmer).
     */
    private int[] upscaleTarget() {
        final int[] largest = upscaleTargetLargest();
        return portraitNow() ? new int[]{largest[1], largest[0]} : largest;
    }

    /** Whether the picture is clearly smaller than the screen as it's held now. */
    private boolean upscaleFitsNow(@Nullable Format video, com.brouken.player.picture.upscale.Upscaler.Model model) {
        final float aspect = formatAspect(video);
        if (aspect <= 0) {
            return true;
        }
        final boolean turned = video.rotationDegrees % 180 != 0;
        final float par = video.pixelWidthHeightRatio > 0 ? video.pixelWidthHeightRatio : 1f;
        final float width = (turned ? video.height : video.width) * Math.max(1f, par);
        final float height = (turned ? video.width : video.height) / Math.min(1f, par);
        final int[] target = upscaleTarget();
        final float min = com.brouken.player.picture.upscale.Upscaler.minScale(model);
        return target[0] / width > min && target[1] / height > min;
    }

    /** The screen in its larger orientation (longer side first): whether a video is ever upscaled. */
    private int[] upscaleTargetLargest() {
        int width;
        int height;
        final android.view.Display display = getWindowManager().getDefaultDisplay();
        final android.view.Display.Mode mode = display.getMode();
        width = mode.getPhysicalWidth();
        height = mode.getPhysicalHeight();
        if (width <= 0 || height <= 0) {
            final android.graphics.Point size = new android.graphics.Point();
            display.getRealSize(size);
            width = size.x;
            height = size.y;
        }
        return new int[]{Math.max(width, height), Math.min(width, height)};
    }

    /** Dolby Vision (or HDR10+, whose scene-by-scene metadata the GPU path loses too). */
    private boolean dynamicHdr(Format video) {
        return MimeTypes.VIDEO_DOLBY_VISION.equals(video.sampleMimeType)
                || (video.codecs != null && (video.codecs.startsWith("dvh") || video.codecs.startsWith("dva")
                || video.codecs.startsWith("dav1")))
                || DoviConvertingExtractorsFactory.isConvertedFormat(video)
                || DoviConvertingExtractorsFactory.isHdr10PlusFormat(video)
                // HDR10+ of its own (not from Dolby Vision): seen in the first frames, or in the name
                || (MimeTypes.VIDEO_H265.equals(video.sampleMimeType)
                && (DoviConvertingExtractorsFactory.getLastObservedHdr10Plus() == 1
                || (hdr10PlusKnown && mPrefs.mediaUri != null && mPrefs.mediaUri.equals(effectsFormatUri))))
                || releaseNameDynamicHdr();
    }

    /** This video (effectsFormatUri) was seen to carry HDR10+ metadata. */
    private boolean hdr10PlusKnown;

    /** The release name says Dolby Vision or HDR10+ (which the file's format may not tell). */
    private boolean releaseNameDynamicHdr() {
        final String name = mediaReleaseName != null ? mediaReleaseName : "";
        return java.util.regex.Pattern.compile("(?i)(^|[^a-z0-9])(dv|dovi|dolby[ .]?vision|hdr10\\+|hdr10plus)([^a-z0-9]|$)")
                .matcher(name).find();
    }

    /**
     * Whether to upscale, and with which network; null (and why, in upscaleOffReason) when not.
     * {@code video} null: not known yet, judged by the release name.
     */
    @Nullable
    private com.brouken.player.picture.upscale.Upscaler.Model upscaleDecision(@Nullable Format video) {
        upscaleOffReason = 0;
        if (mPrefs.tunneling) {
            upscaleOffReason = R.string.upscale_reason_tunneling;
            return null;
        }
        if (!"auto".equals(mPrefs.upscale)) {
            upscaleOffReason = R.string.upscale_reason_off;
            return null;
        }
        if (upscaleTooSlow) {
            upscaleOffReason = R.string.upscale_reason_slow;
            return null;
        }
        if (upscaleFailed) {
            upscaleOffReason = R.string.upscale_reason_failed;
            return null;
        }
        final com.brouken.player.picture.upscale.Upscaler.Model model = upscaleModel();
        if (video == null) {
            final String name = mediaReleaseName != null ? mediaReleaseName : "";
            if (java.util.regex.Pattern.compile("(?i)(^|[^a-z0-9])(dv|dovi|dolby[ .]?vision|hdr10\\+|hdr10plus)([^a-z0-9]|$)")
                    .matcher(name).find()) {
                upscaleOffReason = R.string.upscale_reason_dv;
                return null;
            }
            if (java.util.regex.Pattern.compile("(?i)(^|[^a-z0-9])(2160p|4k|uhd)([^a-z0-9]|$)").matcher(name).find()) {
                upscaleOffReason = R.string.upscale_reason_4k;
                return null;
            }
            return model;
        }
        if (video.width <= 0 || video.height <= 0) {
            return null;
        }
        if (dynamicHdr(video)) {
            upscaleOffReason = R.string.upscale_reason_dv;
            return null;
        }
        if (Math.max(video.width, video.height) >= 3200 || Math.min(video.width, video.height) >= 2000) {
            upscaleOffReason = R.string.upscale_reason_4k;
            return null;
        }
        final float par = video.pixelWidthHeightRatio > 0 ? video.pixelWidthHeightRatio : 1f;
        final boolean turned = video.rotationDegrees % 180 != 0;
        final float width = (turned ? video.height : video.width) * Math.max(1f, par);
        final float height = (turned ? video.width : video.height) / Math.min(1f, par);
        // (in the screen's larger orientation: held the other way, the same video may be upscaled)
        final int[] target = upscaleTargetLargest();
        final float longer = Math.max(width, height);
        final float shorter = Math.min(width, height);
        if (target[0] / longer <= com.brouken.player.picture.upscale.Upscaler.minScale(model)
                || target[1] / shorter <= com.brouken.player.picture.upscale.Upscaler.minScale(model)) {
            upscaleOffReason = R.string.upscale_reason_screen;
            return null;
        }
        final int slow = mPrefs.upscaleSlowPixels(model == com.brouken.player.picture.upscale.Upscaler.Model.ANIME ? "anime" : "film");
        if (slow > 0 && width * height >= slow) {
            upscaleOffReason = R.string.upscale_reason_slow;
            return null;
        }
        return model;
    }

    private com.brouken.player.picture.upscale.Upscaler.Quality upscaleQuality() {
        return "high".equals(mPrefs.upscaleQuality) && !upscaleEased
                ? com.brouken.player.picture.upscale.Upscaler.Quality.HIGH
                : com.brouken.player.picture.upscale.Upscaler.Quality.STANDARD;
    }

    private static boolean hdr(@Nullable Format video) {
        return video != null && (androidx.media3.common.ColorInfo.isTransferHdr(video.colorInfo)
                || MimeTypes.VIDEO_DOLBY_VISION.equals(video.sampleMimeType));
    }

    /** The effects for this video (format null: not known yet); sets effectsSignature's value in nextSignature. */
    private List<androidx.media3.common.Effect> videoEffects(@Nullable Format video) {
        final List<androidx.media3.common.Effect> effects = new ArrayList<>();
        final StringBuilder signature = new StringBuilder();
        upscaleModelOn = null;
        upscaleQualityOn = null;
        final com.brouken.player.picture.upscale.Upscaler.Model model = upscaleDecision(video);
        if (model != null) {
            final com.brouken.player.picture.upscale.Upscaler.Quality quality = upscaleQuality();
            final int[] target = upscaleTarget();
            try {
                effects.add(com.brouken.player.picture.upscale.Upscaler.effect(this, model, quality, target[0], target[1],
                        upscaleStats));
                upscaleModelOn = model;
                upscaleQualityOn = quality;
                signature.append("up:").append(model).append(':').append(quality).append(':').append(target[0]).append('x')
                        .append(target[1]).append(';');
            } catch (java.io.IOException | RuntimeException e) {
                Log.w("Upscaler", "shaders", e);
            }
        }
        if (!com.brouken.player.picture.PictureAdjustments.neutral(mPrefs.picture) && !hdr(video) && !mPrefs.tunneling) {
            effects.add(com.brouken.player.picture.PictureAdjustments.effect(mPrefs.picture));
            signature.append("pic:").append(com.brouken.player.picture.PictureAdjustments.format(mPrefs.picture));
        }
        nextSignature = signature.toString();
        return effects;
    }

    private String nextSignature = "";

    @Nullable
    private Format knownVideoFormat() {
        return mPrefs.mediaUri != null && mPrefs.mediaUri.equals(effectsFormatUri) ? effectsFormat : null;
    }

    /** Before the player loads: the effects this video may take. */
    /** The video the effects were set up for. */
    @Nullable
    private Uri effectsUri;

    private void setupVideoEffects() {
        playerView.setPreferFormatAspectRatio(false);
        applyFormatAspect(knownVideoFormat());
        effectsUri = mPrefs.mediaUri;
        effectsActive = false;
        effectsChecked = false;
        effectsSignature = null;
        upscaleNewVideo();
        upscaleStats.reset();
        resetUpscalePace();
        if (player == null || mPrefs.tunneling) {
            upscaleDecision(null);
            return;
        }
        final List<androidx.media3.common.Effect> effects = videoEffects(knownVideoFormat());
        if (effects.isEmpty()) {
            return;
        }
        try {
            player.setVideoEffects(effects);
            effectsActive = true;
            effectsSignature = nextSignature;
        } catch (RuntimeException e) {
            android.util.Log.w("Picture", "no video effects", e);
        }
        playerView.setPreferFormatAspectRatio(effectsActive);
    }

    /** Checked against the video's format once for each load. */
    private boolean effectsChecked;

    /** The video's format is known: the effects are checked against it. */
    private void checkVideoEffects() {
        if (player == null || effectsChecked || mPrefs.mediaUri == null) {
            return;
        }
        final Format video = player.getVideoFormat();
        if (video == null) {
            return;
        }
        applyFormatAspect(video);
        effectsChecked = true;
        if (!mPrefs.mediaUri.equals(effectsFormatUri)) {
            hdr10PlusKnown = false;
        }
        if (MimeTypes.VIDEO_H265.equals(video.sampleMimeType) && DoviConvertingExtractorsFactory.getLastObservedHdr10Plus() == 1) {
            hdr10PlusKnown = true;
        }
        final boolean known = video.equals(knownVideoFormat());
        effectsFormat = video;
        effectsFormatUri = mPrefs.mediaUri;
        final List<androidx.media3.common.Effect> effects = videoEffects(video);
        if (effectsActive) {
            if (effects.isEmpty()) {
                // Nothing applies (HDR with adjustments only, Dolby Vision, 4K): played as it is
                if (!com.brouken.player.picture.PictureAdjustments.neutral(mPrefs.picture) && hdr(video)) {
                    showNotice(getString(R.string.picture_sdr_only));
                }
                reloadForPicture();
            } else if (!nextSignature.equals(effectsSignature)) {
                setEffects(effects);
            }
        } else if (!effects.isEmpty() && !known && !mPrefs.mediaUri.equals(effectsReloadedUri)) {
            // The release name ruled them out, but they apply: once
            effectsReloadedUri = mPrefs.mediaUri;
            reloadForPicture();
        }
    }

    private void setEffects(List<androidx.media3.common.Effect> effects) {
        try {
            player.setVideoEffects(effects);
            effectsSignature = nextSignature;
            upscaleStats.reset();
            resetUpscalePace();
        } catch (RuntimeException e) {
            android.util.Log.w("Picture", "effects", e);
        }
    }

    /** Something changed (adjustments, upscaling, the network): live when the pipeline is there, else a reload. */
    private void applyVideoEffects() {
        if (player == null) {
            return;
        }
        final Format video = player.getVideoFormat() != null ? player.getVideoFormat() : knownVideoFormat();
        final List<androidx.media3.common.Effect> effects = videoEffects(video);
        if (effectsActive) {
            if (!nextSignature.equals(effectsSignature)) {
                setEffects(effects);
            }
        } else if (!effects.isEmpty() && !mPrefs.tunneling) {
            reloadForPicture();
        }
    }

    private void resetUpscalePace() {
        upscalePaceFrom = android.os.SystemClock.elapsedRealtime();
        upscalePaceDropped = -1;
        upscaleSlowChecks = 0;
    }

    /**
     * Every two seconds while playing: the upscaler keeps up, or it's eased (high to standard quality),
     * then turned off for this video, and the device remembered as too slow for videos this big.
     */
    private void checkUpscalePace(long now) {
        if (player == null || upscaleModelOn == null || !upscaleStats.upscaling || !player.isPlaying()
                || player.getPlaybackState() != Player.STATE_READY) {
            resetUpscalePace();
            return;
        }
        final androidx.media3.exoplayer.DecoderCounters counters = player.getVideoDecoderCounters();
        if (counters == null) {
            return;
        }
        counters.ensureUpdated();
        final long dropped = counters.droppedBufferCount;
        // (not just after starting, a jump or a change: frames are late then anyway)
        if (now - upscalePaceFrom < 4000 || upscalePaceDropped < 0) {
            upscalePaceDropped = dropped;
            return;
        }
        final long droppedNow = dropped - upscalePaceDropped;
        upscalePaceDropped = dropped;
        final float speed = player.getPlaybackParameters().speed;
        final float budgetMs = upscaleStats.frameUs / 1000f / Math.max(0.25f, speed);
        final boolean gpuSlow = upscaleStats.gpuMs > 0 && budgetMs > 0 && upscaleStats.gpuMs > budgetMs * 0.9f;
        if (gpuSlow || droppedNow >= 4) {
            upscaleSlowChecks++;
        } else {
            upscaleSlowChecks = 0;
        }
        if (upscaleSlowChecks < 2) {
            return;
        }
        Log.w("Upscaler", "too slow: " + upscaleStats.gpuMs + " ms of " + budgetMs + ", " + droppedNow + " dropped");
        if (upscaleQualityOn == com.brouken.player.picture.upscale.Upscaler.Quality.HIGH) {
            // Standard from now on: High only when picked again
            upscaleEased = true;
            mPrefs.setUpscaleQuality("standard");
            showNotice(getString(R.string.upscale_eased));
        } else {
            upscaleTooSlow = true;
            mPrefs.setUpscaleSlowPixels(upscaleModelOn == com.brouken.player.picture.upscale.Upscaler.Model.ANIME
                    ? "anime" : "film", Math.max(1, upscaleStats.inputWidth * upscaleStats.inputHeight));
            showNotice(getString(R.string.upscale_too_slow));
        }
        applyVideoEffects();
    }

    /** One line for the panel: what the upscaler is doing for this video, or why it isn't. */
    private String upscaleStatus() {
        if (upscaleModelOn != null && upscaleStats.upscaling && upscaleStats.inputWidth > 0) {
            final String sizes = getString(R.string.upscale_status_sizes, upscaleStats.inputWidth, upscaleStats.inputHeight,
                    upscaleStats.outputWidth, upscaleStats.outputHeight);
            final String name = com.brouken.player.picture.upscale.Upscaler.name(upscaleModelOn,
                    upscaleQualityOn != null ? upscaleQualityOn : com.brouken.player.picture.upscale.Upscaler.Quality.STANDARD);
            if (upscaleStats.gpuMs > 0 && upscaleStats.frameUs > 0) {
                return getString(R.string.upscale_status_timed, name, sizes,
                        String.format(java.util.Locale.ROOT, "%.1f", upscaleStats.gpuMs),
                        String.format(java.util.Locale.ROOT, "%.1f", upscaleStats.frameUs / 1000f));
            }
            return getString(R.string.upscale_status_on, name, sizes);
        }
        if (upscaleModelOn != null && player != null && player.getVideoFormat() != null
                && !upscaleFitsNow(player.getVideoFormat(), upscaleModelOn)) {
            return getString(R.string.upscale_reason_orientation);
        }
        if (upscaleModelOn != null) {
            return getString(R.string.upscale_status_starting, com.brouken.player.picture.upscale.Upscaler.name(upscaleModelOn,
                    upscaleQualityOn != null ? upscaleQualityOn : com.brouken.player.picture.upscale.Upscaler.Quality.STANDARD));
        }
        if (upscaleOffReason != 0) {
            return getString(upscaleOffReason);
        }
        return getString(R.string.upscale_reason_screen);
    }

    private void setUpscaleMode(String mode) {
        mPrefs.setUpscale(mode);
        if ("auto".equals(mode)) {
            // (asked for again: the device gets another chance)
            mPrefs.forgetUpscaleSlow();
            upscaleTooSlow = false;
            upscaleFailed = false;
            upscaleEased = false;
        }
        applyVideoEffects();
    }

    private void reloadForPicture() {
        if (player == null) {
            return;
        }
        final long position = player.getCurrentPosition();
        final boolean wasPlaying = player.isPlaying();
        releasePlayer();
        mPrefs.updatePosition(position);
        if (wasPlaying) {
            play = true;
        }
        initializePlayer();
        if (wasPlaying && player != null) {
            player.setPlayWhenReady(true);
        }
    }

    private String pictureName(String preset) {
        switch (preset) {
            case "vivid":
                return getString(R.string.picture_vivid);
            case "cinema":
                return getString(R.string.picture_cinema);
            case "bright":
                return getString(R.string.picture_bright);
            case "night":
                return getString(R.string.picture_night);
            case "custom":
                return getString(R.string.eq_custom);
            default:
                return getString(R.string.eq_off);
        }
    }

    /** What a look does, in a line. */
    @Nullable
    private String pictureDetail(String preset) {
        switch (preset) {
            case "vivid":
                return getString(R.string.picture_vivid_detail);
            case "cinema":
                return getString(R.string.picture_cinema_detail);
            case "bright":
                return getString(R.string.picture_bright_detail);
            case "night":
                return getString(R.string.picture_night_detail);
            case "off":
                return getString(R.string.picture_off_detail);
            default:
                return null;
        }
    }

    private void showPictureAdjustPopup(View anchor) {
        final ControlsPopup popup = new ControlsPopup(this);
        popup.addHeader(getString(R.string.picture_by_hand));
        final int[] labels = {R.string.picture_brightness, R.string.picture_contrast, R.string.picture_saturation,
                R.string.picture_gamma, R.string.picture_warmth, R.string.picture_shadows, R.string.picture_sharpness};
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            popup.addStepper(getString(labels[i]), com.brouken.player.picture.PictureAdjustments.valueText(mPrefs.picture[i]), direction -> {
                final int[] values = mPrefs.picture.clone();
                values[index] = direction == 0 ? 0 : Math.max(index == 6 ? 0 : -50,
                        Math.min(50, values[index] + (Math.abs(direction) >= 10 ? 10 : 2) * Integer.signum(direction)));
                mPrefs.setPicture("custom", values);
                applyVideoEffects();
                return com.brouken.player.picture.PictureAdjustments.valueText(values[index]);
            });
        }
        popup.addHint(getString(mPrefs.tunneling ? R.string.picture_adjust_tunneling : R.string.picture_adjust_hint));
        showControlsPopup(popup, anchor);
    }

    // ---- Ambient light around the picture

    @Nullable
    /** (read from the player's thread too, for each video frame) */
    private volatile com.brouken.player.picture.AmbientLightView ambientView;

    private void setupAmbientLight() {
        if (ambientView == null) {
            ambientView = new com.brouken.player.picture.AmbientLightView(this);
            // Over the video (to fill black bars that are part of the video itself) but under the
            // subtitles: it draws only outside the picture
            final int subtitles = playerView.getSubtitleView() != null ? playerView.indexOfChild(playerView.getSubtitleView()) : -1;
            playerView.addView(ambientView, subtitles >= 0 ? subtitles : Math.min(1, playerView.getChildCount()),
                    new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        ambientView.setVideoView(playerView.getVideoSurfaceView());
        ambientView.setBarsListener((vertical, horizontal) -> updateAmbientShape());
        ambientView.configure(currentAmbientMode(), mPrefs.ambientBrightnessFor(ambientBigScreen()), mPrefs.ambientReach,
                mPrefs.ambientAnywhere());
        applySubtitleHalo();
    }

    // ---- Ambient light remembered per orientation and picture shape

    /** The picture's shape on screen, as ambient light is remembered for it (see Prefs.AMBIENT_SHAPES). */
    private String ambientShape = "standard";
    /** Width over height of the picture itself (bars inside the video not counted); 0 when unknown. */
    private float ambientAspect;

    private boolean portraitNow() {
        return !isTvBox && getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT;
    }

    private String currentAmbientMode() {
        return mPrefs.ambientModeFor(portraitNow(), ambientShape);
    }

    /**
     * The video's shape (width / height as shown): as the player reports it, or from its format when it
     * reports none (with video effects on, Media3 doesn't). 0 when not known.
     */
    private float videoAspect() {
        if (player == null) {
            return 0f;
        }
        final androidx.media3.common.VideoSize size = player.getVideoSize();
        if (size.width > 0 && size.height > 0) {
            return size.width * (size.pixelWidthHeightRatio > 0 ? size.pixelWidthHeightRatio : 1f) / size.height;
        }
        return formatAspect(player.getVideoFormat() != null ? player.getVideoFormat() : knownVideoFormat());
    }

    private static float formatAspect(@Nullable Format video) {
        if (video == null || video.width <= 0 || video.height <= 0) {
            return 0f;
        }
        final float par = video.pixelWidthHeightRatio > 0 ? video.pixelWidthHeightRatio : 1f;
        final boolean turned = video.rotationDegrees % 180 != 0;
        return turned ? video.height / (video.width * par) : video.width * par / video.height;
    }

    /** The picture's frame takes the video's shape from its format (needed with video effects on). */
    private void applyFormatAspect(@Nullable Format video) {
        final float aspect = formatAspect(video);
        playerView.setFormatAspectRatio(aspect);
        if (aspect > 0) {
            updateAmbientShape();
        }
    }

    /**
     * The picture's shape from the video's size and the black bars found inside it (a 2.39:1 film in a
     * 16:9 file is a wide film): when it moves into another shape, that shape's ambient light takes over.
     * A little give at the edges between shapes, so a picture right at one doesn't flip back and forth.
     */
    private void updateAmbientShape() {
        if (player == null) {
            return;
        }
        float aspect = videoAspect();
        if (aspect <= 0) {
            return;
        }
        if (ambientView != null) {
            final float v = ambientView.barsVertical();
            final float h = ambientView.barsHorizontal();
            if (v < 0.45f && h < 0.45f) {
                aspect = aspect * (1 - 2 * h) / (1 - 2 * v);
            }
        }
        ambientAspect = aspect;
        final float give = 0.03f;
        String shape;
        if (aspect >= 1.95f + ("wide".equals(ambientShape) ? -give : give)) {
            shape = "wide";
        } else if (aspect >= 1.55f + ("narrow".equals(ambientShape) ? give : -give)) {
            shape = "standard";
        } else {
            shape = "narrow";
        }
        if (!shape.equals(ambientShape)) {
            ambientShape = shape;
            if (ambientView != null) {
                setupAmbientLight();
            }
        }
    }

    /** "landscape · wide films (2.39:1)": what an ambient light chosen now is remembered for. */
    private String ambientShapeName() {
        final String shape = getString("wide".equals(ambientShape) ? R.string.ambient_shape_wide
                : "narrow".equals(ambientShape) ? R.string.ambient_shape_narrow : R.string.ambient_shape_standard);
        final String ratio = ambientAspect > 0 ? String.format(Locale.US, " (%.2f:1)", ambientAspect) : "";
        return getString(portraitNow() ? R.string.ambient_portrait : R.string.ambient_landscape) + " · " + shape + ratio;
    }

    /**
     * With ambient light on, subtitles in the bars sit over light: a soft dark halo around the letters
     * (their own shape, black, blurred, under them) keeps them easy to read.
     */
    private void applySubtitleHalo() {
        final boolean on = ambientView != null && ambientView.isOn();
        final SubtitleView subtitleView = playerView.getSubtitleView();
        if (subtitleView != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (on) {
                final float radius = getResources().getDisplayMetrics().density * 5f;
                final android.graphics.ColorMatrix black = new android.graphics.ColorMatrix(new float[]{
                        0, 0, 0, 0, 0,
                        0, 0, 0, 0, 0,
                        0, 0, 0, 0, 0,
                        0, 0, 0, 2f, 0});
                final android.graphics.RenderEffect halo = android.graphics.RenderEffect.createBlurEffect(radius, radius,
                        android.graphics.RenderEffect.createColorFilterEffect(new android.graphics.ColorMatrixColorFilter(black)),
                        android.graphics.Shader.TileMode.DECAL);
                subtitleView.setRenderEffect(android.graphics.RenderEffect.createBlendModeEffect(halo,
                        android.graphics.RenderEffect.createOffsetEffect(0f, 0f), android.graphics.BlendMode.SRC_OVER));
            } else {
                subtitleView.setRenderEffect(null);
            }
        }
        if (secondSubtitleView != null) {
            secondSubtitleView.setShadowLayer(on ? 16f : 6f, 0f, on ? 0f : 2f, on ? 0xF5000000 : 0xE6000000);
        }
    }

    private String ambientName(String mode) {
        switch (mode) {
            case com.brouken.player.picture.AmbientLightView.GLOW:
                return getString(R.string.ambient_glow);
            case com.brouken.player.picture.AmbientLightView.CINEMA:
                return getString(R.string.ambient_cinema);
            case com.brouken.player.picture.AmbientLightView.ECHO:
                return getString(R.string.ambient_echo);
            case com.brouken.player.picture.AmbientLightView.MIRROR:
                return getString(R.string.ambient_mirror);
            default:
                return getString(R.string.eq_off);
        }
    }

    /**
     * The sun in the dock: a look for the picture (Vivid, Cinema…, or by hand) and the ambient light in
     * the bars, each with its finer settings one step further (and a way back here).
     */
    private void showLookPopup(View anchor) {
        final ControlsPopup popup = new ControlsPopup(this);
        final String lookLabel = getString(R.string.popup_look);
        final Runnable lookPanel = () -> showLookPopup(anchor);

        popup.addHeader(getString(R.string.upscale));
        final ControlsPopup.Group upscaleModes = popup.newGroup();
        popup.addLiveOption(upscaleModes, getString(R.string.upscale_off), null, !"auto".equals(mPrefs.upscale),
                () -> setUpscaleMode("off"));
        popup.addLiveOption(upscaleModes, getString(R.string.upscale_auto), getString(R.string.upscale_auto_detail),
                "auto".equals(mPrefs.upscale), () -> setUpscaleMode("auto"));
        popup.addHint(upscaleStatus());
        popup.addAction(getString(R.string.upscale_model_quality), sub(lookLabel, lookPanel, () -> showUpscalePopup(anchor)));

        popup.addDivider();
        popup.addHeader(getString(R.string.picture_adjust));
        final ControlsPopup.Group looks = popup.newGroup();
        for (String preset : com.brouken.player.picture.PictureAdjustments.PRESETS) {
            popup.addLiveOption(looks, pictureName(preset), pictureDetail(preset), preset.equals(mPrefs.picturePreset), () -> {
                final int[] values = com.brouken.player.picture.PictureAdjustments.preset(preset);
                mPrefs.setPicture(preset, values != null ? values : new int[7]);
                applyVideoEffects();
            });
        }
        popup.addAction(getString(R.string.picture_by_hand) + ("custom".equals(mPrefs.picturePreset)
                        ? "  \u00b7  " + getString(R.string.eq_custom) : ""),
                sub(lookLabel, lookPanel, () -> showPictureAdjustPopup(anchor)));
        if (hdr(player != null && player.getVideoFormat() != null ? player.getVideoFormat() : knownVideoFormat())) {
            popup.addHint(getString(R.string.picture_sdr_only));
        } else if (mPrefs.tunneling) {
            popup.addHint(getString(R.string.picture_adjust_tunneling));
        }

        popup.addDivider();
        popup.addHeader(getString(R.string.ambient_light));
        final ControlsPopup.Group lights = popup.newGroup();
        final String[] modes = {com.brouken.player.picture.AmbientLightView.OFF, com.brouken.player.picture.AmbientLightView.GLOW,
                com.brouken.player.picture.AmbientLightView.CINEMA, com.brouken.player.picture.AmbientLightView.ECHO,
                com.brouken.player.picture.AmbientLightView.MIRROR};
        final int[] details = {0, R.string.ambient_glow_detail, R.string.ambient_cinema_detail, R.string.ambient_echo_detail,
                R.string.ambient_mirror_detail};
        for (int i = 0; i < modes.length; i++) {
            final String mode = modes[i];
            popup.addLiveOption(lights, ambientName(mode), details[i] == 0 ? null : getString(details[i]),
                    mode.equals(currentAmbientMode()), () -> {
                        mPrefs.setAmbientModeFor(portraitNow(), ambientShape, mode);
                        setupAmbientLight();
                    });
        }
        popup.addHint(getString(R.string.ambient_remembered_for, ambientShapeName()));
        final boolean portrait = portraitNow();
        if (!isTvBox) {
            popup.addAction(getString(portrait ? R.string.ambient_all_portrait : R.string.ambient_all_landscape), () -> {
                final String mode = currentAmbientMode();
                mPrefs.setAmbientModeForOrientation(portrait, mode);
                setupAmbientLight();
                showNotice(getString(portrait ? R.string.ambient_all_portrait_done : R.string.ambient_all_landscape_done,
                        ambientName(mode)));
            });
        }
        popup.addAction(getString(R.string.ambient_everywhere), () -> {
            final String mode = currentAmbientMode();
            mPrefs.setAmbientModeEverywhere(mode);
            setupAmbientLight();
            showNotice(getString(R.string.ambient_everywhere_done, ambientName(mode)));
        });
        popup.addAction(getString(R.string.ambient_settings), sub(lookLabel, lookPanel, () -> showAmbientPopup(anchor)));
        popup.addHint(getString(R.string.ambient_hint));
        showControlsPopup(popup, anchor);
    }

    private void showUpscalePopup(View anchor) {
        final ControlsPopup popup = new ControlsPopup(this);
        popup.addHeader(getString(R.string.upscale_model));
        final ControlsPopup.Group models = popup.newGroup();
        final String choice = upscaleModelChoice != null ? upscaleModelChoice : mPrefs.upscaleModel;
        popup.addLiveOption(models, getString(R.string.upscale_model_detect),
                getString(animeGuess() ? R.string.upscale_model_detected_anime : R.string.upscale_model_detected_film),
                !"film".equals(choice) && !"anime".equals(choice), () -> {
                    upscaleModelChoice = "detect";
                    applyVideoEffects();
                });
        popup.addLiveOption(models, getString(R.string.upscale_model_film), getString(R.string.upscale_model_film_detail),
                "film".equals(choice), () -> {
                    upscaleModelChoice = "film";
                    applyVideoEffects();
                });
        popup.addLiveOption(models, getString(R.string.upscale_model_anime), getString(R.string.upscale_model_anime_detail),
                "anime".equals(choice), () -> {
                    upscaleModelChoice = "anime";
                    applyVideoEffects();
                });
        popup.addHint(getString(R.string.upscale_model_hint));

        popup.addDivider();
        popup.addHeader(getString(R.string.upscale_quality));
        final ControlsPopup.Group qualities = popup.newGroup();
        popup.addLiveOption(qualities, getString(R.string.upscale_quality_standard), getString(R.string.upscale_quality_standard_detail),
                !"high".equals(mPrefs.upscaleQuality), () -> {
                    mPrefs.setUpscaleQuality("standard");
                    applyVideoEffects();
                });
        popup.addLiveOption(qualities, getString(R.string.upscale_quality_high), getString(R.string.upscale_quality_high_detail),
                "high".equals(mPrefs.upscaleQuality), () -> {
                    mPrefs.setUpscaleQuality("high");
                    upscaleEased = false;
                    applyVideoEffects();
                });
        popup.addHint(upscaleStatus());
        popup.addHint(getString(R.string.upscale_credits));
        showControlsPopup(popup, anchor);
    }

    /**
     * Playing on a TV or a projector (an Android TV device), or on another screen than the device's own
     * (an external display): the ambient light has its own brightness there, brighter by default, as the
     * light falls on a screen that's never really black.
     */
    private boolean ambientBigScreen() {
        if (Utils.isTvBox(this)) {
            return true;
        }
        final android.view.Display display = Build.VERSION.SDK_INT >= 30 ? getDisplay() : getWindowManager().getDefaultDisplay();
        return display != null && display.getDisplayId() != android.view.Display.DEFAULT_DISPLAY;
    }

    private void showAmbientPopup(View anchor) {
        final ControlsPopup popup = new ControlsPopup(this);
        popup.addHeader(getString(R.string.ambient_settings));
        final boolean big = ambientBigScreen();
        popup.addStepper(getString(big ? R.string.ambient_brightness_big : R.string.ambient_brightness),
                mPrefs.ambientBrightnessFor(big) + "%", direction -> {
            final int now = mPrefs.ambientBrightnessFor(big);
            final int value = direction == 0 ? (big ? Prefs.AMBIENT_BRIGHTNESS_BIG_DEFAULT : 80)
                    : Math.max(10, Math.min(200, now + (Math.abs(direction) >= 10 ? 20 : 10) * Integer.signum(direction)));
            mPrefs.setAmbientBrightness(big, value);
            setupAmbientLight();
            return value + "%";
        });
        popup.addStepper(getString(R.string.ambient_reach), mPrefs.ambientReach + "%", direction -> {
            final int value = direction == 0 ? 70 : Math.max(10, Math.min(100, mPrefs.ambientReach + (Math.abs(direction) >= 10 ? 20 : 10) * Integer.signum(direction)));
            mPrefs.setAmbient(mPrefs.ambientMode, mPrefs.ambientBrightness, value);
            setupAmbientLight();
            return value + "%";
        });
        popup.addHint(getString(R.string.ambient_hint));
        showControlsPopup(popup, anchor);
    }

    // ---- Watch together (Just+ Player's, on LAMPA's lparty rooms: the same room as LAMPA's web player)
    //
    // Everyone plays the same link on their own device; play, pause, seek and speed are shared. A room
    // has a six-character code (and a password if wanted); an invite is a link with the room in it.

    @Nullable
    private com.brouken.player.together.TogetherManager together;
    /** The intent the playing video came with: what a room carries to the others. */
    @Nullable
    private Intent sessionIntent;
    /** An invite that opened the player: joined once the player is up. */
    @Nullable
    private com.brouken.player.together.Room.Invite pendingInvite;
    /** The room itself is opening this video (it is not this device changing it). */
    private boolean applyingRoomMedia;
    @Nullable
    private TextView roomBadge;

    private void ensureTogether() {
        com.brouken.player.together.Relay.setBase(mPrefs.togetherRelay);
        if (together == null) {
            together = new com.brouken.player.together.TogetherManager(togetherHost());
        }
    }

    private void joinRoom(String code, String password) {
        ensureTogether();
        together.join(code, password, roomNick());
        showNotice(getString(R.string.together_joining, code));
    }

    private String roomNick() {
        if (mPrefs.togetherNick.isEmpty()) {
            mPrefs.setTogetherNick(com.brouken.player.together.AliasGenerator.random());
        }
        return mPrefs.togetherNick;
    }

    /** Only a link the others can open too: http(s) or rtsp, not a file or a share of this device. */
    private boolean shareable(@Nullable Uri uri) {
        final String scheme = uri != null && uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
        return scheme.equals("http") || scheme.equals("https") || scheme.equals("rtsp");
    }

    /** The launch payload of this video, as the room carries it (Just+ Player's session description). */
    @Nullable
    private org.json.JSONObject sessionDescription() {
        final Uri uri = mPrefs.mediaUri;
        if (!shareable(uri)) {
            return null;
        }
        try {
            final org.json.JSONObject session = new org.json.JSONObject().put("uri", uri.toString());
            final Intent intent = sessionIntent;
            if (intent != null && uri.equals(intent.getData())) {
                if (intent.getType() != null) {
                    session.put("type", intent.getType());
                }
                final Bundle extras = intent.getExtras();
                if (extras != null) {
                    final Bundle copy = new Bundle(extras);
                    // Not the guest's to honour: it would report to an app on their device that never asked
                    copy.remove(API_RETURN_RESULT);
                    copy.remove("playlist");
                    if (copy.containsKey(API_POSITION) && player != null) {
                        copy.putInt(API_POSITION, (int) Math.max(0, player.getCurrentPosition()));
                    }
                    session.put("extras", com.brouken.player.together.SessionCodec.toJson(copy));
                }
            } else if (apiTitle != null) {
                session.put("title", apiTitle);
            }
            return session;
        } catch (Exception e) {
            return null;
        }
    }

    /** The thin card a LAMPA web player understands. */
    @Nullable
    private org.json.JSONObject roomCard() {
        final Uri uri = mPrefs.mediaUri;
        if (!shareable(uri)) {
            return null;
        }
        int tmdb = 0;
        try {
            tmdb = apiTmdbId != null ? Integer.parseInt(apiTmdbId) : 0;
        } catch (NumberFormatException ignored) {
        }
        try {
            return new org.json.JSONObject()
                    .put("url", uri.toString())
                    .put("title", displayTitle != null ? displayTitle : "")
                    .put("poster", apiBackgroundUrl != null ? apiBackgroundUrl : "")
                    .put("tmdb", tmdb)
                    .put("source", "tmdb")
                    .put("type", apiSeason > 0 ? "tv" : "movie");
        } catch (Exception e) {
            return null;
        }
    }

    /** Plays what the room plays, through the same path an app's intent takes. */
    private void openSession(org.json.JSONObject session) {
        final String uriText = session == null ? null : session.optString("uri", null);
        if (uriText == null) {
            return;
        }
        final Uri uri = Uri.parse(uriText);
        if (!shareable(uri)) {
            return;
        }
        final Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, session.optString("type", null));
        final org.json.JSONObject extras = session.optJSONObject("extras");
        if (extras != null) {
            intent.putExtras(com.brouken.player.together.SessionCodec.toBundle(extras));
        }
        final String title = session.optString("title", null);
        if (extras == null && title != null && !title.isEmpty()) {
            intent.putExtra(API_TITLE, title);
        }
        applyingRoomMedia = true;
        try {
            releasePlayer();
            handleViewIntent(intent);
            // Start where the room is, not where this device last left this video
            final long roomPosition = together == null ? -1 : together.roomPositionMs();
            if (roomPosition >= 0) {
                mPrefs.updatePosition(roomPosition);
            }
            focusPlay = true;
            initializePlayer();
        } finally {
            applyingRoomMedia = false;
        }
    }

    private com.brouken.player.together.TogetherManager.Host togetherHost() {
        return new com.brouken.player.together.TogetherManager.Host() {
            @Override
            public boolean ready() {
                return player != null && haveMedia;
            }

            @Override
            public boolean scrubbing() {
                return isScrubbing || playerView.isGestureSeeking();
            }

            @Override
            public long positionMs() {
                return player == null ? 0 : Math.max(0, player.getCurrentPosition());
            }

            @Override
            public boolean playWhenReady() {
                return player != null && player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_ENDED;
            }

            @Override
            public float speed() {
                return player == null ? 1f : player.getPlaybackParameters().speed;
            }

            @Override
            public boolean buffering() {
                return player != null && player.getPlaybackState() == Player.STATE_BUFFERING;
            }

            @Override
            public boolean ended() {
                return player != null && player.getPlaybackState() == Player.STATE_ENDED;
            }

            @Override
            public long durationMs() {
                if (player == null) {
                    return 0;
                }
                final long duration = player.getDuration();
                return duration == C.TIME_UNSET ? 0 : duration;
            }

            @Override
            public String playingUri() {
                return mPrefs.mediaUri == null ? null : mPrefs.mediaUri.toString();
            }

            @Override
            public long bufferedAheadMs() {
                return player == null ? 0 : Math.max(0, player.getTotalBufferedDuration());
            }

            @Override
            public void applyPlay(boolean play) {
                if (player != null) {
                    player.setPlayWhenReady(play);
                }
            }

            @Override
            public void applySeek(long positionMs) {
                if (player != null) {
                    // Exactly where the room asked, not the nearest key frame
                    player.setSeekParameters(androidx.media3.exoplayer.SeekParameters.EXACT);
                    player.seekTo(positionMs);
                }
            }

            @Override
            public void applySpeed(float speed) {
                if (player != null) {
                    player.setPlaybackSpeed(speed);
                }
            }

            @Override
            public void onRoomChanged() {
                updateRoomBadge();
            }

            @Override
            public void onRoomAction(String nick, com.brouken.player.together.TogetherManager.Act act) {
                final String who = nick == null || nick.isEmpty() ? getString(R.string.together_somebody) : nick;
                final int verb;
                switch (act) {
                    case PAUSED:
                        verb = R.string.together_paused;
                        break;
                    case RESUMED:
                        verb = R.string.together_resumed;
                        break;
                    case SEEKED:
                        verb = R.string.together_seeked;
                        break;
                    default:
                        verb = R.string.together_left;
                        break;
                }
                showNotice(getString(verb, who));
            }

            @Override
            public org.json.JSONObject sessionDescription() {
                return PlayerActivity.this.sessionDescription();
            }

            @Override
            public org.json.JSONObject roomCard() {
                return PlayerActivity.this.roomCard();
            }

            @Override
            public void openSession(org.json.JSONObject session) {
                PlayerActivity.this.openSession(session);
            }

            @Override
            public void onJoinFailed() {
                showNotice(getString(R.string.together_no_room));
                updateRoomBadge();
            }

            @Override
            public void onHoldLifted() {
                showNotice(getString(R.string.together_hold_lifted));
            }
        };
    }

    /** A glass badge at the top while in a room: its code, how many watch, and what it waits for. */
    private void updateRoomBadge() {
        final boolean inRoom = together != null && together.isActive();
        if (!inRoom || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode())) {
            if (roomBadge != null) {
                roomBadge.setVisibility(View.GONE);
            }
            return;
        }
        if (roomBadge == null) {
            final TextView badge = new TextView(this);
            badge.setTextColor(Color.WHITE);
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            badge.setPadding(Utils.dpToPx(14), Utils.dpToPx(6), Utils.dpToPx(14), Utils.dpToPx(6));
            badge.setBackground(LiquidGlassDrawable.regular(this, GlassDrawable.SHAPE_CAPSULE, 0));
            final FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL);
            params.topMargin = Utils.dpToPx(isTvBox ? 24 : 12);
            ((ViewGroup) findViewById(android.R.id.content)).addView(badge, params);
            roomBadge = badge;
        }
        String text = getString(R.string.together_badge, together.code(),
                getResources().getQuantityString(R.plurals.together_watching, together.peers(), together.peers()));
        if (!together.connected()) {
            text += "  ·  " + getString(R.string.together_reconnecting);
        } else if (together.waitingFor() != null) {
            text += "  ·  " + getString(R.string.together_waiting, together.waitingFor());
        }
        roomBadge.setText(text);
        roomBadge.setVisibility(View.VISIBLE);
    }

    private String togetherState() {
        return together != null && together.isActive() ? together.code() : getString(R.string.together_off);
    }

    private void showTogetherPopup(View anchor) {
        final ControlsPopup popup = new ControlsPopup(this);
        popup.addHeader(getString(R.string.together_panel));
        if (together != null && together.isActive()) {
            popup.addHint(getString(R.string.together_badge, together.code(),
                    getResources().getQuantityString(R.plurals.together_watching, together.peers(), together.peers())));
            popup.addAction(getString(R.string.together_share), this::shareInvite);
            final String reach = browserReach();
            if (reach != null) {
                popup.addHint(reach);
            }
            popup.addAction(getString(R.string.together_leave), () -> {
                together.leave();
                updateRoomBadge();
            });
        } else {
            if (sessionDescription() != null) {
                popup.addAction(getString(R.string.together_create), this::askCreateRoom);
                // Said before the room exists, so a source browsers can play can be picked first
                final String reach = browserReach();
                if (reach != null) {
                    popup.addHint(reach);
                }
            }
            popup.addAction(getString(R.string.together_join_code), this::askRoomCode);
            popup.addAction(getString(R.string.together_find),
                    sub(getString(R.string.together_panel), () -> showTogetherPopup(anchor), this::findRooms));
            if (sessionDescription() == null && haveMedia) {
                popup.addHint(getString(R.string.together_not_shareable));
            }
        }
        showControlsPopup(popup, anchor);
    }

    /**
     * Who can join this video's room from a browser, through the invite page: Safari on Apple devices,
     * Chrome and Edge elsewhere. Worked out from what the browsers play — MP4 and HLS everywhere, MKV in
     * Chrome and Edge (and in Safari only repackaged, which its server has to allow), H.264 everywhere,
     * HEVC on Apple devices and most PCs, Dolby audio in Safari and Edge, DTS and TrueHD nowhere. Null
     * while nothing is known about the video yet.
     */
    @Nullable
    private String browserReach() {
        final Uri uri = mPrefs.mediaUri;
        if (player == null || uri == null) {
            return null;
        }
        if ("http".equalsIgnoreCase(uri.getScheme())) {
            return getString(R.string.together_browsers_http);
        }
        final Format video = player.getVideoFormat();
        if (video == null) {
            return null;
        }
        final String vmime = video.sampleMimeType == null ? "" : video.sampleMimeType;
        final boolean h264 = MimeTypes.VIDEO_H264.equals(vmime);
        final boolean hevc = MimeTypes.VIDEO_H265.equals(vmime) || MimeTypes.VIDEO_DOLBY_VISION.equals(vmime);
        final boolean webVideo = h264 || hevc || MimeTypes.VIDEO_AV1.equals(vmime) || MimeTypes.VIDEO_VP9.equals(vmime);
        if (!webVideo) {
            return getString(R.string.together_browsers_none);
        }
        String container = video.containerMimeType == null ? "" : video.containerMimeType;
        final String path = uri.getLastPathSegment() == null ? "" : uri.getLastPathSegment().toLowerCase(Locale.ROOT);
        final boolean mkv = MimeTypes.VIDEO_MATROSKA.equals(container) || (container.isEmpty() && path.endsWith(".mkv"));
        // What the page can pick from: every audio track, as it plays whichever one the browser can
        boolean webSound = false;
        boolean dolby = false;
        String other = null;
        for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
            if (group.getType() != C.TRACK_TYPE_AUDIO) {
                continue;
            }
            for (int i = 0; i < group.length; i++) {
                final String a = group.getTrackFormat(i).sampleMimeType == null ? "" : group.getTrackFormat(i).sampleMimeType;
                if (MimeTypes.AUDIO_AAC.equals(a) || MimeTypes.AUDIO_MPEG.equals(a) || MimeTypes.AUDIO_OPUS.equals(a)) {
                    webSound = true;
                } else if (MimeTypes.AUDIO_AC3.equals(a) || MimeTypes.AUDIO_E_AC3.equals(a) || MimeTypes.AUDIO_E_AC3_JOC.equals(a)) {
                    dolby = true;
                } else if (other == null) {
                    other = a.startsWith("audio/vnd.dts") ? "DTS" : MimeTypes.AUDIO_TRUEHD.equals(a) ? "Dolby TrueHD"
                            : MimeTypes.AUDIO_FLAC.equals(a) ? "FLAC" : a.replace("audio/", "").toUpperCase(Locale.ROOT);
                }
            }
        }
        final StringBuilder text = new StringBuilder(getString(mkv ? R.string.together_browsers_mkv : R.string.together_browsers_all));
        if (hevc) {
            text.append(' ').append(getString(R.string.together_browsers_hevc));
        }
        if (!webSound && dolby) {
            text.append(' ').append(getString(R.string.together_browsers_dolby));
        } else if (!webSound && other != null) {
            text.append(' ').append(getString(R.string.together_browsers_no_sound, other));
        }
        return text.toString();
    }

    private android.widget.EditText dialogField(LinearLayout form, String hint, int inputType) {
        final android.widget.EditText field = new android.widget.EditText(this);
        field.setHint(hint);
        field.setSingleLine(true);
        field.setInputType(inputType);
        form.addView(field);
        return field;
    }

    private LinearLayout dialogForm() {
        final LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(Utils.dpToPx(20), Utils.dpToPx(8), Utils.dpToPx(20), 0);
        return form;
    }

    private void askCreateRoom() {
        final org.json.JSONObject session = sessionDescription();
        if (session == null) {
            return;
        }
        final String code = com.brouken.player.together.Room.newCode();
        final LinearLayout form = dialogForm();
        final android.widget.EditText name = dialogField(form, getString(R.string.together_room_name),
                android.text.InputType.TYPE_CLASS_TEXT);
        name.setText(displayTitle != null ? displayTitle : getString(R.string.together_room_default_name, code));
        final android.widget.EditText password = dialogField(form, getString(R.string.together_password),
                android.text.InputType.TYPE_CLASS_TEXT);
        password.setText(mPrefs.togetherPassword);
        final android.widget.CheckBox listed = new android.widget.CheckBox(this);
        listed.setText(R.string.together_public);
        listed.setChecked(mPrefs.togetherPublic);
        form.addView(listed);
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.together_create)
                .setView(form)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    final String pass = password.getText().toString();
                    // A listed room needs a password: it is open to whoever reads the list
                    final boolean isListed = listed.isChecked() && !pass.isEmpty();
                    mPrefs.setTogetherPublic(listed.isChecked());
                    ensureTogether();
                    together.create(code, pass, isListed, name.getText().toString().trim(), session, roomNick());
                    copyInvite();
                    showNotice(getString(R.string.together_created, code));
                    updateRoomBadge();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void askRoomCode() {
        final LinearLayout form = dialogForm();
        final android.widget.EditText code = dialogField(form, getString(R.string.together_code),
                android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        final android.widget.EditText password = dialogField(form, getString(R.string.together_password),
                android.text.InputType.TYPE_CLASS_TEXT);
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.together_join_code)
                .setView(form)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    final String entered = code.getText().toString().trim().toUpperCase(Locale.US);
                    if (com.brouken.player.together.Room.isCode(entered)) {
                        joinRoom(entered, password.getText().toString());
                    } else {
                        showNotice(getString(R.string.together_code_invalid));
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void findRooms() {
        com.brouken.player.together.Relay.setBase(mPrefs.togetherRelay);
        showNotice(getString(R.string.together_searching));
        final Runnable[] back = takePanelBack();
        com.brouken.player.together.TogetherManager.discover(rooms -> {
            if (isFinishing()) {
                return;
            }
            if (back != null && !rooms.isEmpty()) {
                back[0].run();
            }
            if (rooms.isEmpty()) {
                showNotice(getString(R.string.together_none_found));
                return;
            }
            final ControlsPopup popup = new ControlsPopup(this);
            popup.addHeader(getString(R.string.together_find));
            for (org.json.JSONObject ad : rooms) {
                final String id = ad.optString("id");
                final boolean locked = ad.optInt("pwd") == 1;
                final String title = ad.optString("title", "").isEmpty() ? ad.optString("name", id) : ad.optString("title");
                popup.addOption((locked ? "🔒 " : "") + title, getString(R.string.together_room_summary,
                        ad.optString("owner", ""), ad.optInt("members")), false, () -> {
                    if (locked) {
                        final LinearLayout form = dialogForm();
                        final android.widget.EditText password = dialogField(form, getString(R.string.together_password),
                                android.text.InputType.TYPE_CLASS_TEXT);
                        password.setText(mPrefs.togetherPassword);
                        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                                .setTitle(id)
                                .setView(form)
                                .setPositiveButton(android.R.string.ok, (d, w) -> joinRoom(id, password.getText().toString()))
                                .setNegativeButton(android.R.string.cancel, null)
                                .show();
                    } else {
                        joinRoom(id, "");
                    }
                });
            }
            showControlsPopup(popup, findViewById(R.id.exo_settings));
        });
    }

    private void copyInvite() {
        if (together == null || together.invite() == null) {
            return;
        }
        final android.content.ClipboardManager clipboard =
                (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText(getString(R.string.together_panel), together.invite()));
        }
    }

    /** Phone: the share sheet. TV: a QR code to scan with a phone. */
    private void shareInvite() {
        if (together == null || together.invite() == null) {
            return;
        }
        final String invite = together.invite();
        if (!isTvBox) {
            final Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_TEXT, invite);
            try {
                startActivity(Intent.createChooser(send, getString(R.string.together_share)));
                return;
            } catch (android.content.ActivityNotFoundException ignored) {
            }
        }
        try {
            final int size = Utils.dpToPx(240);
            final com.google.zxing.common.BitMatrix matrix = new com.google.zxing.qrcode.QRCodeWriter()
                    .encode(invite, com.google.zxing.BarcodeFormat.QR_CODE, size, size);
            final android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888);
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    bitmap.setPixel(x, y, matrix.get(x, y) ? Color.BLACK : Color.WHITE);
                }
            }
            final android.widget.ImageView image = new android.widget.ImageView(this);
            image.setImageBitmap(bitmap);
            image.setPadding(Utils.dpToPx(16), Utils.dpToPx(16), Utils.dpToPx(16), Utils.dpToPx(16));
            new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle(getString(R.string.together_badge, together.code(),
                            getString(R.string.together_scan)))
                    .setView(image)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        } catch (Exception e) {
            showNotice(invite);
        }
    }

    // ---- Skip intros, recaps and credits
    //
    // From Just+ Player (public domain): its online lookup with cross-source voting (skip/SegmentFinder),
    // its four ways to offer a segment, the announcement before an automatic skip, Undo after any skip,
    // and the session offset. Sources, best first: the file's own chapters, the app that opened the
    // video (Nuvio's skip_segments, LAMPA's segments), and the online lookup by IMDb/TMDB id, the ids
    // sent by the app or, when it sent none (Nuvio sends none: Just+ issue 261), found from the title.

    /** Before an automatic skip, how long it is announced (and can be cancelled). */
    private static final long SKIP_LEAD_MS = 3000;
    /** How long a brief Skip button and the Undo button stay. */
    private static final long SKIP_NOTICE_MS = 5000;
    private static final int PILL_NONE = 0;
    private static final int PILL_OFFER = 1;
    private static final int PILL_HEADS_UP = 2;
    private static final int PILL_UNDO = 3;

    private final com.brouken.player.skip.SkipManager skipManager = new com.brouken.player.skip.SkipManager();
    @Nullable
    private com.brouken.player.skip.IntentSegmentsSource skipIntentSource;
    private List<com.brouken.player.skip.SkipSegment> skipOnlineSegments = Collections.emptyList();
    @Nullable
    private com.brouken.player.skip.ChapterSegments skipChapters;
    @Nullable
    private Thread segmentFinderThread;
    private int segmentFetchGeneration;
    @Nullable
    private String segmentLookupKey;
    @Nullable
    private Uri skipVideoUri;
    // The title's ids: from the app that opened it, else from the title lookup
    @Nullable
    private String apiImdbId;
    @Nullable
    private String apiTmdbId;
    private int apiSeason = -1;
    private int apiEpisode = -1;
    @Nullable
    private String titleImdbId;
    private int titleSeason = -1;
    private int titleEpisode = -1;
    // This video only
    private double skipOffsetSec;
    private boolean skipOffThisVideo;
    private long skipUndoFromMs = C.TIME_UNSET;
    private long skipUndoToMs = C.TIME_UNSET;
    /** After Undo (or a cancelled announcement), nothing is skipped automatically before this position. */
    private long skipUndoneUntilMs = C.TIME_UNSET;
    private long skipUndoHideAt;
    @Nullable
    private com.brouken.player.skip.SkipSegment skipBriefSegment;
    private long skipBriefHideAt;
    // The pill
    @Nullable
    private TextView skipButton;
    @Nullable
    private PillFill skipButtonFill;
    @Nullable
    private android.animation.ValueAnimator skipFillAnimator;
    private int pillState = PILL_NONE;
    @Nullable
    private com.brouken.player.skip.SkipSegment pillSegment;
    private int dockSide;

    private final Runnable skipTick = new Runnable() {
        @Override
        public void run() {
            updateSkipButton();
            if (player != null && (skipManager.hasSegments() || pillState != PILL_NONE)) {
                playerView.postDelayed(this, 250);
            }
        }
    };

    /** The logo and backdrop the app sent (they outrank what the lookup finds). */
    private void loadApiArtwork() {
        final Uri video = mPrefs.mediaUri;
        final int width = getResources().getDisplayMetrics().widthPixels;
        if (apiLogoUrl != null) {
            com.brouken.player.info.TitleLookup.loadImage(apiLogoUrl, Math.min(width, Utils.dpToPx(480)), bitmap -> {
                if (bitmap != null && video != null && video.equals(mPrefs.mediaUri)) {
                    titleLogo = bitmap;
                    titleLogoLocal = true;
                    updateLoadingScreen();
                    refreshPauseScreen();
                }
            });
        }
        if (apiBackgroundUrl != null) {
            com.brouken.player.info.TitleLookup.loadImage(apiBackgroundUrl, width, bitmap -> {
                if (bitmap != null && video != null && video.equals(mPrefs.mediaUri)) {
                    titleBackdrop = bitmap;
                    titleBackdropSent = true;
                    updateLoadingScreen();
                    refreshPauseScreen();
                }
            });
        }
    }

    /** {@link #titleBackdrop} came from the app: the lookup's doesn't replace it. */
    private boolean titleBackdropSent;

    /**
     * A video sent to the player (ACTION_VIEW): its title, subtitles, position, segments, ids,
     * headers and playlist, at launch and when a second one arrives while the player runs (as Just+
     * Player does: the new extras replace the old).
     */
    private void handleViewIntent(Intent intent) {
        final String type = intent.getType();
        sessionIntent = intent;
        resetApiAccess();
        // (opened again: resume or not is decided again, even for the same link)
        resumeSettledUri = null;
        appResumeKeyFor = null;
        launchedBy = referrerPackage(intent);
        com.brouken.player.widget.LiveFrame.set(null);
        final Uri uri = intent.getData();
        if (SubtitleUtils.isSubtitle(uri, type)) {
            handleSubtitles(uri);
        } else {
            Bundle bundle = intent.getExtras();
            if (bundle != null) {
                apiAccess = bundle.containsKey(API_POSITION) || bundle.containsKey(API_RETURN_RESULT)
                        || bundle.containsKey(API_SUBS) || bundle.containsKey(API_SUBS_ENABLE);
                if (apiAccess) {
                    mPrefs.setPersistent(false);
                } else if (bundle.containsKey(API_TITLE)) {
                    apiAccessPartial = true;
                }
                apiTitle = bundle.getString(API_TITLE);
            }

            mPrefs.updateMedia(this, uri, type);

            if (bundle != null) {
                Uri defaultSub = null;
                Parcelable[] subsEnable = bundle.getParcelableArray(API_SUBS_ENABLE);
                if (subsEnable != null && subsEnable.length > 0) {
                    defaultSub = (Uri) subsEnable[0];
                }

                Parcelable[] subs = bundle.getParcelableArray(API_SUBS);
                String[] subsName = bundle.getStringArray(API_SUBS_NAME);
                if (subs != null && subs.length > 0) {
                    for (int i = 0; i < subs.length; i++) {
                        Uri sub = (Uri) subs[i];
                        String name = null;
                        if (subsName != null && subsName.length > i) {
                            name = subsName[i];
                        }
                        apiSubs.add(SubtitleUtils.buildSubtitle(this, sub, name, sub.equals(defaultSub))
                                .buildUpon().setId(API_SUB_ID_PREFIX + i).build());
                    }
                }
            }

            if (apiSubs.isEmpty()) {
                searchSubtitles();
            }

            readSkipExtras(bundle);

            if (bundle != null) {
                intentReturnResult = bundle.getBoolean(API_RETURN_RESULT);

                if (bundle.containsKey(API_POSITION)) {
                    mPrefs.updatePosition((long) bundle.getInt(API_POSITION));
                }
                readApiStreamExtras(bundle);
                // A list of videos (Just+ Player's playlist, MX Player's video_list) or one video in
                // several qualities: played item by item
                final com.brouken.player.playlist.Playlist launched =
                        com.brouken.player.playlist.Playlist.from(bundle, uri);
                if (launched != null) {
                    final List<MediaItem.SubtitleConfiguration> sentSubs = new ArrayList<>(apiSubs);
                    final boolean returnResult = intentReturnResult;
                    startPlaylist(launched, bundle.containsKey(API_POSITION) ? bundle.getInt(API_POSITION) : 0);
                    if (launched.mx) {
                        intentReturnResult = returnResult;
                        if (apiSubs.isEmpty() && uri.equals(mPrefs.mediaUri)) {
                            apiSubs.addAll(sentSubs);
                        }
                    }
                }
            }
        }
    }

    /** One video's headers, logo and backdrop (MX Player style launch). */
    private void readApiStreamExtras(Bundle bundle) {
        apiHeaders = com.brouken.player.playlist.Playlist.headers(bundle.get("headers"));
        final Object logo = bundle.get("logo");
        final Object background = bundle.get("background");
        apiLogoUrl = logo instanceof String ? (String) logo : null;
        apiBackgroundUrl = background instanceof String ? (String) background : null;
    }

    /** The extras the app sent with the video: segments, and the title's ids for the online lookup. */
    private void readSkipExtras(@Nullable Bundle bundle) {
        skipVideoChanged();
        apiImdbId = null;
        apiTmdbId = null;
        apiSeason = -1;
        apiEpisode = -1;
        skipIntentSource = null;
        if (bundle != null) {
            Object segments = bundle.get("segments");
            if (!(segments instanceof String)) {
                segments = bundle.get(API_SKIP_SEGMENTS);
            }
            if (segments instanceof String) {
                final com.brouken.player.skip.IntentSegmentsSource source =
                        new com.brouken.player.skip.IntentSegmentsSource((String) segments);
                skipIntentSource = source.hasSegments() ? source : null;
            }
            apiImdbId = imdbIdOf(bundle.get("imdb_id"));
            if (apiImdbId == null) {
                apiImdbId = imdbIdOf(bundle.get("imdb"));
            }
            for (String key : new String[]{"tmdb_id", "tmdb", "id"}) {
                final Object value = bundle.get(key);
                if (value == null) {
                    continue;
                }
                if (apiImdbId == null && imdbIdOf(value) != null) {
                    apiImdbId = imdbIdOf(value);
                } else if (apiTmdbId == null && wholeNumber(value) > 0) {
                    apiTmdbId = String.valueOf(wholeNumber(value));
                }
            }
            // Ints or strings, both are sent (Just+ issue 223)
            apiSeason = wholeNumber(bundle.get("season"));
            apiEpisode = wholeNumber(bundle.get("episode"));
        }
        rebuildSkip();
        maybeFetchSegmentsOnline();
    }

    @Nullable
    private static String imdbIdOf(@Nullable Object value) {
        if (value == null) {
            return null;
        }
        final String text = String.valueOf(value).trim();
        return text.matches("tt\\d{5,}") ? text : null;
    }

    /** An int, long or string extra as a whole number, -1 when there is none. */
    private static int wholeNumber(@Nullable Object value) {
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        if (value instanceof String) {
            try {
                return Integer.parseInt(((String) value).trim());
            } catch (NumberFormatException e) {
                return -1;
            }
        }
        return -1;
    }

    /** A different video: what was found or chosen for the last one goes. */
    private void skipVideoChanged() {
        if (Objects.equals(mPrefs.mediaUri, skipVideoUri)) {
            return;
        }
        skipVideoUri = mPrefs.mediaUri;
        cancelSegmentFinder();
        segmentLookupKey = null;
        skipOnlineSegments = Collections.emptyList();
        skipChapters = null;
        titleImdbId = null;
        titleSeason = -1;
        titleEpisode = -1;
        skipOffsetSec = 0;
        skipOffThisVideo = false;
        clearSkipUndo();
        skipBriefSegment = null;
        if (skipManager.hasSegments() || skipIntentSource != null) {
            rebuildSkip();
        }
    }

    /** The title lookup found the title: its id, for the online lookup. */
    private void onTitleIdFound(@Nullable String imdbId) {
        titleImdbId = imdbId;
        titleSeason = -1;
        titleEpisode = -1;
        if (mediaTitle != null && mediaTitle.episode != null) {
            final java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("(?i)S(\\d+)\\s*E(\\d+)")
                    .matcher(mediaTitle.episode);
            if (matcher.find()) {
                titleSeason = Integer.parseInt(matcher.group(1));
                titleEpisode = Integer.parseInt(matcher.group(2));
            }
        }
        maybeFetchSegmentsOnline();
    }

    private double currentDurationSec() {
        if (player == null) {
            return 0;
        }
        final long durationMs = player.getDuration();
        return durationMs != C.TIME_UNSET && durationMs > 0 ? durationMs / 1000.0 : 0;
    }

    /**
     * Asks the online sources, once without the length (as soon as the ids are known) and once more with
     * it (when the video is ready): the second wave adds the sources that answer in this file's cut.
     */
    private void maybeFetchSegmentsOnline() {
        if (player == null || !mPrefs.skipOnline) {
            return;
        }
        final String imdb = apiImdbId != null ? apiImdbId : (apiTmdbId == null ? titleImdbId : null);
        final String tmdb = apiTmdbId;
        if (imdb == null && tmdb == null) {
            return;
        }
        final boolean fromApi = apiImdbId != null || apiTmdbId != null;
        int season = fromApi ? apiSeason : titleSeason;
        int episode = fromApi ? apiEpisode : titleEpisode;
        if (fromApi && season < 1 && titleSeason > 0 && titleImdbId != null && titleImdbId.equals(apiImdbId)) {
            season = titleSeason;
            episode = titleEpisode;
        }
        final double durationSec = currentDurationSec();
        final String key = imdb + "|" + tmdb + "|" + season + "|" + episode + "|" + Math.round(durationSec);
        if (key.equals(segmentLookupKey)) {
            return;
        }
        segmentLookupKey = key;
        cancelSegmentFinder();
        final int generation = segmentFetchGeneration;
        final Uri video = mPrefs.mediaUri;
        com.brouken.player.skip.SegmentFinder.setCacheDir(getCacheDir());
        segmentFinderThread = com.brouken.player.skip.SegmentFinder.find(imdb, tmdb, season, episode, durationSec,
                segments -> runOnUiThread(() -> {
                    if (generation != segmentFetchGeneration || !Objects.equals(video, mPrefs.mediaUri)) {
                        return;
                    }
                    if (player == null) {
                        segmentLookupKey = null;
                        return;
                    }
                    try {
                        skipOnlineSegments = segments;
                        rebuildSkip();
                    } catch (RuntimeException e) {
                        android.util.Log.w("Segments", "applying failed", e);
                    }
                }));
    }

    private void cancelSegmentFinder() {
        segmentFetchGeneration++;
        if (segmentFinderThread != null) {
            segmentFinderThread.interrupt();
            segmentFinderThread = null;
        }
    }

    /** Puts the sources together for the current length and offset, and marks them on the time bar. */
    private void rebuildSkip() {
        final List<com.brouken.player.skip.SkipSegment> online = skipOnlineSegments;
        if (skipChapters != null) {
            skipManager.setSource(skipChapters.over(skipIntentSource, online));
        } else if (skipIntentSource == null && online.isEmpty()) {
            skipManager.clear();
        } else {
            skipManager.setSource(new com.brouken.player.skip.MergedSegmentsSource(skipIntentSource, online));
        }
        skipManager.setOffsetSec(skipOffsetSec);
        skipManager.rebuild(currentDurationSec());
        updateSkipMarks();
        startSkipButtonUpdates();
    }

    /** Intros and recaps in a cool tint, credits in a warm one; ads (always skipped) in grey. */
    private void updateSkipMarks() {
        if (timeBar == null) {
            return;
        }
        final long durationMs = player != null ? player.getDuration() : C.TIME_UNSET;
        final List<com.brouken.player.skip.SkipSegment> segments = skipManager.getSegments();
        if (!mPrefs.skipMarks || segments.isEmpty() || durationMs == C.TIME_UNSET || durationMs <= 0) {
            timeBar.clearSkipMarks();
            return;
        }
        final int n = segments.size();
        final long[] starts = new long[n];
        final long[] ends = new long[n];
        final int[] colors = new int[n];
        for (int i = 0; i < n; i++) {
            final com.brouken.player.skip.SkipSegment segment = segments.get(i);
            starts[i] = segment.startMs();
            ends[i] = segment.endMs();
            colors[i] = segment.type == com.brouken.player.skip.SkipSegment.Type.AD ? 0xCC9E9E9E
                    : isCredits(segment) ? 0xF2FFC48A : 0xF28FD8FF;
        }
        timeBar.setSkipMarks(starts, ends, colors, durationMs);
    }

    private static boolean isCredits(com.brouken.player.skip.SkipSegment segment) {
        return segment.category == com.brouken.player.skip.SkipSegment.Category.CREDITS
                || (segment.category == com.brouken.player.skip.SkipSegment.Category.UNKNOWN && segment.credits);
    }

    private void startSkipButtonUpdates() {
        // (the launch's extras are read before the views exist)
        if (playerView == null) {
            return;
        }
        playerView.removeCallbacks(skipTick);
        if (player != null && (skipManager.hasSegments() || pillState != PILL_NONE)) {
            playerView.post(skipTick);
        }
    }

    /** How segments of this kind are offered now: nothing for this video if asked, else the setting. */
    private String skipModeFor(com.brouken.player.skip.SkipSegment segment) {
        if (segment.type == com.brouken.player.skip.SkipSegment.Type.AD) {
            return Prefs.SKIP_MODE_AUTO;
        }
        if (skipOffThisVideo) {
            return Prefs.SKIP_MODE_OFF;
        }
        return isCredits(segment) ? mPrefs.skipModeCredits : mPrefs.skipMode;
    }

    /** True while playback is inside a stretch that was given back with Undo or Cancel. */
    private boolean autoSkipUndone(long positionMs) {
        if (skipUndoneUntilMs == C.TIME_UNSET) {
            return false;
        }
        if (positionMs >= skipUndoneUntilMs) {
            skipUndoneUntilMs = C.TIME_UNSET;
            return false;
        }
        return true;
    }

    private void updateSkipButton() {
        if (player == null || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode())) {
            hideSkipButton();
            return;
        }
        final long now = android.os.SystemClock.uptimeMillis();
        final long positionMs = player.getCurrentPosition();
        final double positionSec = positionMs / 1000.0;
        // Undo stays its five seconds, unless the next segment starts right away (a recap, then the intro)
        if (pillState == PILL_UNDO) {
            if (now < skipUndoHideAt && skipManager.activeSegment(positionSec) == null) {
                return;
            }
            if (now >= skipUndoHideAt) {
                clearSkipUndo();
            }
            hideSkipButton();
        }
        final com.brouken.player.skip.SkipSegment segment = skipManager.activeSegment(positionSec);
        if (segment == null) {
            skipBriefSegment = null;
            // A segment about to start is announced when it will be skipped automatically
            final com.brouken.player.skip.SkipSegment upcoming = skipManager.upcomingSegment(positionSec, SKIP_LEAD_MS / 1000.0);
            if (upcoming != null && player.isPlaying() && !autoSkipUndone(upcoming.startMs())
                    && Prefs.SKIP_MODE_AUTO.equals(skipModeFor(upcoming))
                    && upcoming.type != com.brouken.player.skip.SkipSegment.Type.AD) {
                showPill(PILL_HEADS_UP, upcoming);
                setPillFill((upcoming.startMs() - positionMs) / (float) SKIP_LEAD_MS, upcoming.startMs() - positionMs);
            } else if (upcoming != null && Prefs.SKIP_MODE_BUTTON.equals(skipModeFor(upcoming))) {
                // The button a moment early, so the start of the intro can be skipped too
                showPill(PILL_OFFER, upcoming);
                setPillFill(0, 0);
            } else {
                hideSkipButton();
            }
            return;
        }
        final String mode = skipModeFor(segment);
        if (Prefs.SKIP_MODE_OFF.equals(mode)) {
            hideSkipButton();
            return;
        }
        if (Prefs.SKIP_MODE_AUTO.equals(mode)) {
            if (!autoSkipUndone(positionMs) && player.isPlaying()) {
                segment.skipped = true;
                skipSegment(segment, true);
            } else {
                // Given back with Undo or Cancel: offered as a button instead
                showPill(PILL_OFFER, segment);
                setPillFill(0, 0);
            }
            return;
        }
        if (Prefs.SKIP_MODE_BRIEF.equals(mode)) {
            if (skipBriefSegment == null || skipBriefSegment.startSec != segment.startSec) {
                skipBriefSegment = segment;
                skipBriefHideAt = now + SKIP_NOTICE_MS;
            }
            if (now < skipBriefHideAt) {
                showPill(PILL_OFFER, segment);
                setPillFill((skipBriefHideAt - now) / (float) SKIP_NOTICE_MS, skipBriefHideAt - now);
            } else if (controllerVisible) {
                // Brief over, but the controls are up: the button is there with them
                showPill(PILL_OFFER, segment);
                setPillFill(0, 0);
            } else {
                hideSkipButton();
            }
            return;
        }
        // Button for the whole segment, its fill showing how much of it is left
        showPill(PILL_OFFER, segment);
        final long left = segment.endMs() - positionMs;
        final long length = Math.max(1, segment.endMs() - segment.startMs());
        setPillFill(left / (float) length, player.isPlaying() ? left : 0);
    }

    /** Seeks past the segment; credits that run to the end end the video. */
    private void skipSegment(com.brouken.player.skip.SkipSegment segment, boolean automatic) {
        if (player == null) {
            return;
        }
        final long duration = player.getDuration();
        long target = segment.endMs();
        if (segment.reachesEnd || (duration != C.TIME_UNSET && target >= duration - 2000)) {
            target = duration;
        }
        skipUndoFromMs = player.getCurrentPosition();
        skipUndoToMs = target;
        // Exactly: the nearest key frame could be back inside the segment
        final androidx.media3.exoplayer.SeekParameters previous = player.getSeekParameters();
        player.setSeekParameters(androidx.media3.exoplayer.SeekParameters.EXACT);
        player.seekTo(target);
        player.setSeekParameters(previous);
        if (segment.type == com.brouken.player.skip.SkipSegment.Type.AD || target == duration || !undoOffered(automatic)) {
            clearSkipUndo();
            hideSkipButton();
            if (automatic && segment.type != com.brouken.player.skip.SkipSegment.Type.AD && target != duration) {
                showNotice(skippedText(segment));
            }
            return;
        }
        skipUndoHideAt = android.os.SystemClock.uptimeMillis() + SKIP_NOTICE_MS;
        showPill(PILL_UNDO, segment);
        setPillFill(1f, 0);
        setPillFill(0f, SKIP_NOTICE_MS);
        startSkipButtonUpdates();
    }

    private boolean undoOffered(boolean automatic) {
        switch (mPrefs.skipUndo) {
            case Prefs.SKIP_UNDO_ALL:
                return true;
            case Prefs.SKIP_UNDO_AUTO:
                return automatic;
            case Prefs.SKIP_UNDO_MANUAL:
                return !automatic;
            default:
                return false;
        }
    }

    /** Back to where the skip was made; nothing there is skipped automatically again. */
    private void undoSkip() {
        if (player == null || skipUndoFromMs == C.TIME_UNSET) {
            return;
        }
        final long back = skipUndoFromMs;
        skipUndoneUntilMs = skipUndoToMs;
        skipUndoFromMs = C.TIME_UNSET;
        skipUndoToMs = C.TIME_UNSET;
        hideSkipButton();
        player.seekTo(back);
    }

    private void clearSkipUndo() {
        skipUndoFromMs = C.TIME_UNSET;
        skipUndoToMs = C.TIME_UNSET;
        skipUndoneUntilMs = C.TIME_UNSET;
        skipUndoHideAt = 0;
    }

    /** The pill tapped (or OK on the remote): what it offers. */
    private void onSkipPillClick() {
        final com.brouken.player.skip.SkipSegment segment = pillSegment;
        switch (pillState) {
            case PILL_UNDO:
                undoSkip();
                break;
            case PILL_HEADS_UP:
                // Not skipped after all: watch it (the Skip button is still offered inside it)
                if (segment != null) {
                    skipUndoneUntilMs = segment.endMs();
                }
                showPill(PILL_OFFER, segment);
                setPillFill(0, 0);
                break;
            case PILL_OFFER:
                // (not marked as skipped: seeking back into it offers the button again)
                if (segment != null) {
                    skipSegment(segment, false);
                }
                break;
            default:
                break;
        }
    }

    private String skipButtonText(com.brouken.player.skip.SkipSegment segment) {
        switch (segment.category) {
            case RECAP:
                return getString(R.string.skip_recap);
            case CREDITS:
                return getString(R.string.skip_credits);
            case PREVIEW:
                return getString(R.string.skip_preview);
            case INTRO:
                return getString(R.string.skip_intro);
            default:
                return getString(segment.credits ? R.string.skip_credits : R.string.skip_intro);
        }
    }

    private String skippedText(com.brouken.player.skip.SkipSegment segment) {
        switch (segment.category) {
            case RECAP:
                return getString(R.string.skipped_recap);
            case CREDITS:
                return getString(R.string.skipped_credits);
            case PREVIEW:
                return getString(R.string.skipped_preview);
            case INTRO:
                return getString(R.string.skipped_intro);
            default:
                return getString(segment.credits ? R.string.skipped_credits : R.string.skipped_intro);
        }
    }

    private String skippingText(com.brouken.player.skip.SkipSegment segment) {
        switch (segment.category) {
            case RECAP:
                return getString(R.string.skipping_recap);
            case CREDITS:
                return getString(R.string.skipping_credits);
            case PREVIEW:
                return getString(R.string.skipping_preview);
            case INTRO:
                return getString(R.string.skipping_intro);
            default:
                return getString(segment.credits ? R.string.skipping_credits : R.string.skipping_intro);
        }
    }

    private void showPill(int state, @Nullable com.brouken.player.skip.SkipSegment segment) {
        if (segment == null) {
            hideSkipButton();
            return;
        }
        if (skipButton == null) {
            final float density = getResources().getDisplayMetrics().density;
            final TextView button = new TextView(this);
            button.setTextColor(Color.WHITE);
            button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            button.setGravity(android.view.Gravity.CENTER);
            button.setSingleLine(true);
            button.setPadding(Math.round(22 * density), Math.round(12 * density), Math.round(22 * density), Math.round(12 * density));
            skipButtonFill = new PillFill();
            button.setBackground(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                    LiquidGlassDrawable.regular(this, GlassDrawable.SHAPE_CAPSULE, 0), skipButtonFill}));
            GlassDrawable.makePressable(button);
            button.setElevation(6 * density);
            button.setOnClickListener(view -> onSkipPillClick());
            // Long press: how skipping works (modes, offset)
            button.setOnLongClickListener(view -> {
                showSkipPopup(view);
                return true;
            });
            button.setVisibility(View.GONE);
            final ViewGroup root = findViewById(android.R.id.content);
            root.addView(button, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.BOTTOM | android.view.Gravity.END));
            skipButton = button;
            layoutSkipButton();
        }
        final boolean changed = state != pillState || segment != pillSegment;
        pillState = state;
        pillSegment = segment;
        final String text;
        if (state == PILL_UNDO) {
            text = getString(R.string.skip_undo_label, skippedText(segment));
        } else if (state == PILL_HEADS_UP) {
            text = getString(R.string.skip_cancel_label, skippingText(segment));
        } else {
            text = skipButtonText(segment);
        }
        if (!text.contentEquals(skipButton.getText())) {
            skipButton.setText(text);
        }
        if (skipButton.getVisibility() != View.VISIBLE) {
            skipButton.setAlpha(0f);
            skipButton.setVisibility(View.VISIBLE);
            skipButton.animate().alpha(1f).setDuration(200).start();
            skipButton.post(this::applySubtitlePosition);
        }
        if (changed && isTvBox && !controllerVisibleFully) {
            // Focused (lit), so OK on the remote does what it says, as on streaming apps' TV players
            skipButton.setFocusable(true);
            skipButton.requestFocus();
        }
    }

    /** Fills the pill to {@code fraction} at once, then runs it down to empty over {@code durationMs}. */
    private void setPillFill(float fraction, long durationMs) {
        if (skipButtonFill == null) {
            return;
        }
        if (skipFillAnimator != null) {
            skipFillAnimator.cancel();
            skipFillAnimator = null;
        }
        fraction = Math.max(0f, Math.min(1f, fraction));
        if (durationMs <= 0 || fraction == 0f) {
            skipButtonFill.setFraction(fraction);
            return;
        }
        if (Math.abs(skipButtonFill.fraction - fraction) > 0.08f) {
            skipButtonFill.setFraction(fraction);
        }
        skipFillAnimator = android.animation.ValueAnimator.ofFloat(skipButtonFill.fraction, 0f);
        skipFillAnimator.setDuration(durationMs);
        skipFillAnimator.setInterpolator(new android.view.animation.LinearInterpolator());
        skipFillAnimator.addUpdateListener(animation -> {
            if (skipButtonFill != null) {
                skipButtonFill.setFraction((float) animation.getAnimatedValue());
            }
        });
        skipFillAnimator.start();
    }

    private void hideSkipButton() {
        pillState = PILL_NONE;
        pillSegment = null;
        if (skipFillAnimator != null) {
            skipFillAnimator.cancel();
            skipFillAnimator = null;
        }
        if (skipButton != null && skipButton.getVisibility() == View.VISIBLE) {
            skipButton.animate().cancel();
            skipButton.setVisibility(View.GONE);
            applySubtitlePosition();
        }
    }

    /** The countdown inside the pill: a light wash from the left, as long as what is left. */
    private static final class PillFill extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path clip = new android.graphics.Path();
        private final android.graphics.RectF rect = new android.graphics.RectF();
        float fraction;

        PillFill() {
            paint.setColor(0x33FFFFFF);
        }

        void setFraction(float value) {
            if (value != fraction) {
                fraction = value;
                invalidateSelf();
            }
        }

        @Override
        protected void onBoundsChange(@NonNull android.graphics.Rect bounds) {
            super.onBoundsChange(bounds);
            clip.reset();
            rect.set(bounds);
            final float r = bounds.height() / 2f;
            clip.addRoundRect(rect, r, r, android.graphics.Path.Direction.CW);
        }

        @Override
        public void draw(@NonNull android.graphics.Canvas canvas) {
            if (fraction <= 0f) {
                return;
            }
            final android.graphics.Rect b = getBounds();
            canvas.save();
            canvas.clipPath(clip);
            canvas.drawRect(b.left, b.top, b.left + b.width() * fraction, b.bottom, paint);
            canvas.restore();
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(@Nullable android.graphics.ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }

    /** Skipping, for this video: how each kind is offered (saved), off for this video, the offset. */
    private void showSkipPopup(View anchor) {
        final ControlsPopup popup = new ControlsPopup(this);
        popup.addHeader(getString(R.string.skip_panel));
        final String[] modes = {Prefs.SKIP_MODE_BRIEF, Prefs.SKIP_MODE_BUTTON, Prefs.SKIP_MODE_AUTO};
        final String[] labels = {getString(R.string.skip_mode_brief), getString(R.string.skip_mode_button),
                getString(R.string.skip_mode_auto)};
        for (int kind = 0; kind < 2; kind++) {
            final boolean credits = kind == 1;
            popup.addHeader(getString(credits ? R.string.skip_panel_credits : R.string.skip_panel_intros));
            final ControlsPopup.Group group = popup.newGroup();
            final String current = credits ? mPrefs.skipModeCredits : mPrefs.skipMode;
            for (int i = 0; i < modes.length; i++) {
                final String mode = modes[i];
                popup.addLiveOption(group, labels[i], null, mode.equals(current), () -> {
                    mPrefs.setSkipMode(credits, mode);
                    updateSkipButton();
                });
            }
        }
        popup.addDivider();
        popup.addToggle(getString(R.string.skip_off_video), null, skipOffThisVideo, on -> {
            skipOffThisVideo = on;
            updateSkipButton();
        });
        // Shifts every mark, for a cut that is longer or shorter at the start (0.5 s steps, held: 5 s)
        popup.addStepper(getString(R.string.skip_offset), skipOffsetText(), direction -> {
            if (direction == 0) {
                skipOffsetSec = 0;
            } else {
                skipOffsetSec += (Math.abs(direction) >= 10 ? 5 : 0.5) * Integer.signum(direction);
                skipOffsetSec = Math.max(-120, Math.min(120, Math.round(skipOffsetSec * 2) / 2.0));
            }
            rebuildSkip();
            return skipOffsetText();
        });
        if (!skipManager.hasSegments()) {
            popup.addHint(getString(mPrefs.skipOnline ? R.string.skip_none_found : R.string.skip_none_sent));
        }
        popup.addAction(getString(R.string.popup_all_settings), () ->
                startActivityForResult(new Intent(this, SettingsActivity.class), REQUEST_SETTINGS));
        showControlsPopup(popup, anchor);
    }

    private String skipOffsetText() {
        if (skipOffsetSec == 0) {
            return getString(R.string.skip_offset_none);
        }
        final String number = skipOffsetSec == Math.rint(skipOffsetSec)
                ? String.valueOf((long) skipOffsetSec) : String.format(Locale.US, "%.1f", skipOffsetSec);
        return (skipOffsetSec > 0 ? "+" : "") + number + " s";
    }

    /** For the controls panel: how skipping is set, in a word. */
    private String skipState() {
        if (skipOffThisVideo) {
            return getString(R.string.skip_state_off);
        }
        if (!skipManager.hasSegments()) {
            return getString(R.string.skip_state_none);
        }
        int count = 0;
        for (com.brouken.player.skip.SkipSegment segment : skipManager.getSegments()) {
            if (segment.type == com.brouken.player.skip.SkipSegment.Type.SKIP) {
                count++;
            }
        }
        return getResources().getQuantityString(R.plurals.skip_state_found, count, count);
    }

    // ---- The file's own chapters (MKV): an "Intro" or "Credits" chapter is skipped like a segment

    @Nullable
    private Uri chapterLookupUri;

    private void startChapterLookup() {
        final Uri video = mPrefs.mediaUri;
        if (video == null || video.equals(chapterLookupUri)) {
            return;
        }
        chapterLookupUri = video;
        new Thread(() -> {
            final com.brouken.player.skip.ChapterSegments found =
                    com.brouken.player.skip.ChapterSegments.read(getApplicationContext(), video);
            if (found == null) {
                return;
            }
            runOnUiThread(() -> {
                if (player != null && video.equals(mPrefs.mediaUri)) {
                    skipChapters = found;
                    rebuildSkip();
                }
            });
        }, "Chapters").start();
    }

    /**
     * On the right, its right edge in line with the dock's, just above the dock (the same place whether
     * the controls show or not).
     */
    private void layoutSkipButton() {
        if (skipButton == null) {
            return;
        }
        final FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) skipButton.getLayoutParams();
        final int bottom = skipButtonBottom();
        int right = dockInsetRight + Math.max(dockSide, Utils.dpToPx(24));
        final View dock = findViewById(R.id.exo_bottom_bar);
        final View root = (View) skipButton.getParent();
        if (dock != null && dock.getWidth() > 0 && root != null && root.getWidth() > 0) {
            final int[] dockLocation = new int[2];
            final int[] rootLocation = new int[2];
            dock.getLocationInWindow(dockLocation);
            root.getLocationInWindow(rootLocation);
            right = root.getWidth() - (dockLocation[0] - rootLocation[0] + dock.getWidth());
        }
        // (absolute RIGHT, not END, and plain margins)
        final int gravity = android.view.Gravity.BOTTOM | android.view.Gravity.RIGHT;
        if (params.gravity != gravity || params.bottomMargin != bottom || params.rightMargin != right) {
            params.gravity = gravity;
            params.leftMargin = 0;
            params.rightMargin = right;
            params.bottomMargin = bottom;
            skipButton.setLayoutParams(params);
        }
    }

    /** Distance from the bottom of the screen to the Skip button: the dock's top + 16 dp. */
    private int skipButtonBottom() {
        final float density = getResources().getDisplayMetrics().density;
        final View dock = findViewById(R.id.exo_bottom_bar);
        final int dockHeight = dock != null && dock.getHeight() > 0 ? dock.getHeight()
                : getResources().getDimensionPixelSize(R.dimen.ncp_dock_height);
        return dockInsetBottom + getResources().getDimensionPixelSize(R.dimen.ncp_dock_margin_bottom)
                + dockHeight + Math.round(16 * density);
    }

    @Nullable
    private TextView seekAmountView;
    private int seekAmountSeconds;
    private boolean seekAmountForward;
    private long seekAmountTime;
    private final Runnable seekAmountHide = () -> {
        if (seekAmountView != null) {
            seekAmountView.animate().alpha(0f).setDuration(200).start();
        }
    };

    /** Back/forward 10 s button tapped: its arrow spins, and "+20 s" (adding up) shows just above it. */
    private void animateSeekButton(View button, boolean forward) {
        button.animate().cancel();
        button.setRotation(0f);
        button.animate().rotation(forward ? 40f : -40f).setDuration(110)
                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                .withEndAction(() -> button.animate().rotation(0f).setDuration(260)
                        .setInterpolator(new android.view.animation.OvershootInterpolator(2f)).start())
                .start();

        final long now = android.os.SystemClock.uptimeMillis();
        if (seekAmountForward == forward && now - seekAmountTime < 1200) {
            seekAmountSeconds += 10;
        } else {
            seekAmountSeconds = 10;
        }
        seekAmountForward = forward;
        seekAmountTime = now;

        final FrameLayout parent = playerView.findViewById(R.id.exo_controls_background);
        if (parent == null) {
            return;
        }
        if (seekAmountView == null) {
            final TextView pill = new TextView(this);
            pill.setTextColor(Color.WHITE);
            pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            pill.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            pill.setBackground(LiquidGlassDrawable.regular(this, GlassDrawable.SHAPE_CAPSULE, 0));
            pill.setPadding(Utils.dpToPx(12), Utils.dpToPx(4), Utils.dpToPx(12), Utils.dpToPx(5));
            pill.setAlpha(0f);
            parent.addView(pill, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.TOP | android.view.Gravity.LEFT));
            seekAmountView = pill;
        }
        final TextView pill = seekAmountView;
        pill.setText((forward ? "+" : "\u2212") + seekAmountSeconds + " s");
        pill.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        final int[] buttonLocation = new int[2];
        final int[] parentLocation = new int[2];
        button.getLocationInWindow(buttonLocation);
        parent.getLocationInWindow(parentLocation);
        final float x = buttonLocation[0] - parentLocation[0] + (button.getWidth() - pill.getMeasuredWidth()) / 2f;
        final float y = buttonLocation[1] - parentLocation[1] - pill.getMeasuredHeight() - Utils.dpToPx(10);
        pill.animate().cancel();
        pill.setTranslationX(x);
        if (pill.getAlpha() < 0.5f) {
            pill.setTranslationY(y + Utils.dpToPx(6));
        }
        pill.animate().alpha(1f).translationY(y).setDuration(160).start();
        playerView.removeCallbacks(seekAmountHide);
        playerView.postDelayed(seekAmountHide, 900);
    }

    /** Round centre buttons: clear glass circles for play/pause and back/forward 10 s. */
    private void styleCenterControls() {
        final int playSize = getResources().getDimensionPixelSize(R.dimen.ncp_play_size);
        final int playPadding = getResources().getDimensionPixelSize(R.dimen.ncp_play_padding);
        final int seekSize = getResources().getDimensionPixelSize(R.dimen.ncp_seek_size);
        final int seekPadding = getResources().getDimensionPixelSize(R.dimen.ncp_seek_padding);
        final int gap = getResources().getDimensionPixelSize(R.dimen.ncp_center_gap);

        exoPlayPause.setBackground(LiquidGlassDrawable.clear(this, GlassDrawable.SHAPE_OVAL, 0));
        GlassDrawable.makePressable(exoPlayPause);
        exoPlayPause.setImageTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
        exoPlayPause.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        exoPlayPause.setPadding(playPadding, playPadding, playPadding, playPadding);
        setCenterButtonSize(exoPlayPause, playSize, gap);
        if (loadingProgressBar != null) {
            setCenterButtonSize(loadingProgressBar, playSize, gap);
            loadingProgressBar.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
        }

        final int[] ids = {R.id.exo_rew, R.id.exo_ffwd};
        for (int id : ids) {
            final View view = findViewById(id);
            if (!(view instanceof ImageButton)) {
                continue;
            }
            final ImageButton button = (ImageButton) view;
            // Media3 puts its own icon on a plain rewind / forward button: use ours
            button.setImageResource(id == R.id.exo_rew ? R.drawable.ncp_replay_10 : R.drawable.ncp_forward_10);
            button.setBackground(LiquidGlassDrawable.clear(this, GlassDrawable.SHAPE_OVAL, 0));
            GlassDrawable.makePressable(button);
            // (Media3 still does the seeking: the touch listener only adds the animation)
            final boolean forward = id == R.id.exo_ffwd;
            button.setOnTouchListener((v, event) -> {
                if (event.getActionMasked() == android.view.MotionEvent.ACTION_UP
                        && event.getX() >= 0 && event.getY() >= 0 && event.getX() <= v.getWidth() && event.getY() <= v.getHeight()) {
                    animateSeekButton(v, forward);
                }
                return false;
            });
            button.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
            button.setPadding(seekPadding, seekPadding, seekPadding, seekPadding);
            setCenterButtonSize(button, seekSize, gap);
        }
    }

    private static void setCenterButtonSize(View view, int size, int gap) {
        final ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params == null) {
            return;
        }
        params.width = size;
        params.height = size;
        if (params instanceof ViewGroup.MarginLayoutParams) {
            ((ViewGroup.MarginLayoutParams) params).leftMargin = gap / 2;
            ((ViewGroup.MarginLayoutParams) params).rightMargin = gap / 2;
        }
        view.setLayoutParams(params);
    }

    /** The loading screen will show the title (or its logo): no spinner then. */
    private boolean loadingShowsTitle() {
        return mPrefs.loadingLogo && (titleLogo != null || (mediaTitle != null && !mediaTitle.title.isEmpty())
                || (displayTitle != null && !displayTitle.isEmpty()));
    }

    private void updateLoading(final boolean enableLoading) {
        if (enableLoading) {
            exoPlayPause.setVisibility(View.GONE);
            // The title on the loading screen is the sign it's loading; the spinner only without one
            loadingProgressBar.setVisibility(loadingShowsTitle() ? View.INVISIBLE : View.VISIBLE);
        } else {
            loadingProgressBar.setVisibility(View.GONE);
            exoPlayPause.setVisibility(View.VISIBLE);
            if (focusPlay) {
                focusPlay = false;
                exoPlayPause.requestFocus();
            }
        }
    }

    @RequiresApi(api = Build.VERSION_CODES.O)
    @Override
    protected void onUserLeaveHint() {
        if (mPrefs!= null && mPrefs.autoPiP && player != null && player.isPlaying() && Utils.isPiPSupported(this))
            enterPiP();
        else
            super.onUserLeaveHint();
    }

    @RequiresApi(api = Build.VERSION_CODES.O)
    private void enterPiP() {
        final AppOpsManager appOpsManager = (AppOpsManager) getSystemService(Context.APP_OPS_SERVICE);
        if (AppOpsManager.MODE_ALLOWED != appOpsManager.checkOpNoThrow(AppOpsManager.OPSTR_PICTURE_IN_PICTURE, android.os.Process.myUid(), getPackageName())) {
            final Intent intent = new Intent("android.settings.PICTURE_IN_PICTURE_SETTINGS", Uri.fromParts("package", getPackageName(), null));
            if (intent.resolveActivity(getPackageManager()) != null) {
                startActivity(intent);
            }
            return;
        }

        if (player == null) {
            return;
        }

        playerView.setControllerAutoShow(false);
        playerView.hideController();

        final Format format = player.getVideoFormat();

        if (format != null) {
            // https://github.com/google/ExoPlayer/issues/8611
            // TODO: Test/disable on Android 11+
            final View videoSurfaceView = playerView.getVideoSurfaceView();
            if (videoSurfaceView instanceof SurfaceView) {
                ((SurfaceView)videoSurfaceView).getHolder().setFixedSize(format.width, format.height);
            }

            Rational rational = Utils.getRational(format);
            if (Build.VERSION.SDK_INT >= 33 &&
                    getPackageManager().hasSystemFeature(FEATURE_EXPANDED_PICTURE_IN_PICTURE) &&
                    (rational.floatValue() > rationalLimitWide.floatValue() || rational.floatValue() < rationalLimitTall.floatValue())) {
                ((PictureInPictureParams.Builder)mPictureInPictureParamsBuilder).setExpandedAspectRatio(rational);
            }
            if (rational.floatValue() > rationalLimitWide.floatValue())
                rational = rationalLimitWide;
            else if (rational.floatValue() < rationalLimitTall.floatValue())
                rational = rationalLimitTall;

            ((PictureInPictureParams.Builder)mPictureInPictureParamsBuilder).setAspectRatio(rational);
        }
        enterPictureInPictureMode(((PictureInPictureParams.Builder)mPictureInPictureParamsBuilder).build());
    }

    void setEndControlsVisible(boolean visible) {
        final int deleteVisible = (visible && haveMedia && Utils.isDeletable(this, mPrefs.mediaUri)) ? View.VISIBLE : View.INVISIBLE;
        final int nextVisible = (visible && haveMedia && (playlist != null ? playlistHasNext()
                : (nextUri != null || (mPrefs.askScope && !isTvBox)))) ? View.VISIBLE : View.INVISIBLE;
        findViewById(R.id.delete).setVisibility(deleteVisible);
        findViewById(R.id.next).setVisibility(nextVisible);
    }

    void askDeleteMedia() {
        final AlertDialog.Builder builder = new AlertDialog.Builder(PlayerActivity.this);
        builder.setMessage(getString(R.string.delete_query));
        builder.setPositiveButton(R.string.delete_confirmation, (dialogInterface, i) -> {
            releasePlayer();
            deleteMedia();
            if (nextUri == null) {
                haveMedia = false;
                setEndControlsVisible(false);
                playerView.setControllerShowTimeoutMs(-1);
            } else {
                skipToNext();
            }
        });
        builder.setNegativeButton(android.R.string.cancel, (dialog, which) -> {});
        final AlertDialog dialog = builder.create();
        dialog.show();
    }

    void deleteMedia() {
        try {
            if (ContentResolver.SCHEME_CONTENT.equals(mPrefs.mediaUri.getScheme())) {
                DocumentsContract.deleteDocument(getContentResolver(), mPrefs.mediaUri);
            } else if (ContentResolver.SCHEME_FILE.equals(mPrefs.mediaUri.getScheme())) {
                final File file = new File(mPrefs.mediaUri.getSchemeSpecificPart());
                if (file.canWrite()) {
                    file.delete();
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void dispatchPlayPause() {
        if (player == null)
            return;

        @Player.State int state = player.getPlaybackState();
        if (state == Player.STATE_IDLE || state == Player.STATE_ENDED || !player.getPlayWhenReady()) {
            shortControllerTimeout = true;
            androidx.media3.common.util.Util.handlePlayButtonAction(player);
        } else {
            androidx.media3.common.util.Util.handlePauseButtonAction(player);
        }
    }

    void skipToNext() {
        if (playlist != null) {
            if (playlistHasNext()) {
                playPlaylistItem(playlistIndex + 1, false);
            }
            return;
        }
        if (nextUri != null) {
            releasePlayer();
            mPrefs.updateMedia(this, nextUri, null);
            searchSubtitles();
            initializePlayer();
        }
    }

    void notifyAudioSessionUpdate(final boolean active) {
        final Intent intent = new Intent(active ? AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION
                : AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION);
        intent.putExtra(AudioEffect.EXTRA_AUDIO_SESSION, player.getAudioSessionId());
        intent.putExtra(AudioEffect.EXTRA_PACKAGE_NAME, getPackageName());
        if (active) {
            intent.putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MOVIE);
        }
        try {
            sendBroadcast(intent);
        } catch (SecurityException e) {
            e.printStackTrace();
        }
    }

    void updateButtons(final boolean enable) {
        if (buttonPiP != null) {
            Utils.setButtonEnabled(this, buttonPiP, enable);
        }
        Utils.setButtonEnabled(this, buttonAspectRatio, enable);
        if (buttonLook != null) {
            Utils.setButtonEnabled(this, buttonLook, enable);
        }
        if (isTvBox) {
            Utils.setButtonEnabled(this, exoSettings, true);
        } else {
            Utils.setButtonEnabled(this, exoSettings, enable);
        }
    }

    private void scaleStart() {
        isScaling = true;
        if (playerView.getResizeMode() != AspectRatioFrameLayout.RESIZE_MODE_ZOOM) {
            playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_ZOOM);
        }
        scaleFactor = playerView.getVideoSurfaceView().getScaleX();
        playerView.removeCallbacks(playerView.textClearRunnable);
        playerView.clearIcon();
        playerView.setCustomErrorMessage((int)(scaleFactor * 100) + "%");
        playerView.hideController();
        isScaleStarting = true;
    }

    private void scale(boolean up) {
        if (up) {
            scaleFactor += 0.01;
        } else {
            scaleFactor -= 0.01;
        }
        scaleFactor = Utils.normalizeScaleFactor(scaleFactor, playerView.getScaleFit());
        playerView.setScale(scaleFactor);
        playerView.setCustomErrorMessage((int)(scaleFactor * 100) + "%");
    }

    private void scaleEnd() {
        isScaling = false;
        playerView.postDelayed(playerView.textClearRunnable, 200);
        if (player != null && !player.isPlaying()) {
            playerView.showController();
        }
        if (Math.abs(playerView.getScaleFit() - scaleFactor) < 0.01 / 2) {
            playerView.setScale(1.f);
            playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
        }
        updatebuttonAspectRatioIcon();
    }

    private void updatebuttonAspectRatioIcon() {
        if (playerView.getResizeMode() == AspectRatioFrameLayout.RESIZE_MODE_ZOOM) {
            buttonAspectRatio.setImageResource(R.drawable.ic_fit_screen_24dp);
        } else {
            buttonAspectRatio.setImageResource(R.drawable.ic_aspect_ratio_24dp);
        }
    }

    private void updateButtonRotation() {
        boolean portrait = getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT;
        boolean auto = false;
        try {
            auto = Settings.System.getInt(getContentResolver(), Settings.System.ACCELEROMETER_ROTATION) == 1;
        } catch (Settings.SettingNotFoundException e) {
            e.printStackTrace();
        }

        if (mPrefs.orientation == Utils.Orientation.VIDEO) {
            if (auto) {
                buttonRotation.setImageResource(R.drawable.ic_screen_lock_rotation_24dp);
            } else if (portrait) {
                buttonRotation.setImageResource(R.drawable.ic_screen_lock_portrait_24dp);
            } else {
                buttonRotation.setImageResource(R.drawable.ic_screen_lock_landscape_24dp);
            }
        } else {
            if (auto) {
                buttonRotation.setImageResource(R.drawable.ic_screen_rotation_24dp);
            } else if (portrait) {
                buttonRotation.setImageResource(R.drawable.ic_screen_portrait_24dp);
            } else {
                buttonRotation.setImageResource(R.drawable.ic_screen_landscape_24dp);
            }
        }
    }
}