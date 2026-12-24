package com.brouken.player;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.net.Uri;
import android.preference.PreferenceManager;

import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.ui.AspectRatioFrameLayout;

import com.brouken.player.audio.HesuviResponses;
import com.brouken.player.audio.RoomModel;
import com.brouken.player.audio.RoomParams;
import com.brouken.player.dovi.DoviDeviceSupport;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Set;

class Prefs {
    // Previously used
    // private static final String PREF_KEY_AUDIO_TRACK = "audioTrack";
    // private static final String PREF_KEY_AUDIO_TRACK_FFMPEG = "audioTrackFfmpeg";
    // private static final String PREF_KEY_SUBTITLE_TRACK = "subtitleTrack";

    private static final String PREF_KEY_MEDIA_URI = "mediaUri";
    private static final String PREF_KEY_MEDIA_TYPE = "mediaType";
    private static final String PREF_KEY_BRIGHTNESS = "brightness";
    private static final String PREF_KEY_FIRST_RUN = "firstRun";
    private static final String PREF_KEY_SUBTITLE_URI = "subtitleUri";

    private static final String PREF_KEY_AUDIO_TRACK_ID = "audioTrackId";
    private static final String PREF_KEY_SUBTITLE_TRACK_ID = "subtitleTrackId";
    private static final String PREF_KEY_RESIZE_MODE = "resizeMode";
    private static final String PREF_KEY_ORIENTATION = "orientation";
    private static final String PREF_KEY_SCALE = "scale";
    private static final String PREF_KEY_SCOPE_URI = "scopeUri";
    private static final String PREF_KEY_ASK_SCOPE = "askScope";
    private static final String PREF_KEY_AUTO_PIP = "autoPiP";
    private static final String PREF_KEY_TUNNELING = "tunneling";
    private static final String PREF_KEY_SKIP_SILENCE = "skipSilence";
    private static final String PREF_KEY_FRAMERATE_MATCHING = "frameRateMatching";
    private static final String PREF_KEY_REPEAT_TOGGLE = "repeatToggle";
    private static final String PREF_KEY_SPEED = "speed";
    private static final String PREF_KEY_FILE_ACCESS = "fileAccess";
    private static final String PREF_KEY_DECODER_PRIORITY = "decoderPriority";
    private static final String PREF_KEY_MAP_DV7 = "mapDV7ToHevc";
    static final String PREF_KEY_CONVERT_DV7 = "convertDV7ToP81";
    static final String PREF_KEY_CONVERT_DV_HDR10PLUS = "convertDVToHdr10Plus";
    private static final String PREF_KEY_DV_DIAGNOSTICS = "dvDiagnostics";
    private static final String PREF_KEY_MEDIA_INFO = "mediaInfo";
    private static final String PREF_KEY_SUBTITLE_SIZE = "subtitleSize";
    /** Former position, in steps of 3% (up only). */
    private static final String PREF_KEY_SUBTITLE_POSITION_OLD = "subtitlePosition";
    private static final String PREF_KEY_SUBTITLE_POSITION = "subtitleOffset";
    private static final String PREF_KEY_SUBTITLE_AUTO_ENGLISH = "subtitleAutoEnglish";
    private static final String PREF_KEY_SUBTITLE_ONLINE = "subtitleOnline";
    private static final String PREF_KEY_SKIP_SEGMENTS_AUTO = "skipSegmentsAuto";
    private static final String PREF_KEY_SKIP_MODE = "skipMode";
    private static final String PREF_KEY_SKIP_MODE_CREDITS = "skipModeCredits";
    private static final String PREF_KEY_SKIP_ONLINE = "skipOnline";
    private static final String PREF_KEY_SKIP_UNDO = "skipUndo";
    private static final String PREF_KEY_SKIP_MARKS = "skipMarks";
    private static final String PREF_KEY_PLAY_NEXT = "playNext";
    private static final String PREF_KEY_RESUME = "resumeMode";
    private static final String PREF_KEY_PICTURE = "pictureAdjust";
    private static final String PREF_KEY_PICTURE_PRESET = "picturePreset";
    private static final String PREF_KEY_AMBIENT = "ambientMode";
    private static final String PREF_KEY_AMBIENT_BRIGHTNESS = "ambientBrightness";
    private static final String PREF_KEY_AMBIENT_REACH = "ambientReach";
    private static final String PREF_KEY_AMBIENT_BRIGHTNESS_BIG = "ambientBrightness.bigScreen";
    /** The ambient light's brightness on a TV, a projector or another screen than the device's own. */
    public static final int AMBIENT_BRIGHTNESS_BIG_DEFAULT = 140;
    private static final String PREF_KEY_UPSCALE = "upscale";
    private static final String PREF_KEY_UPSCALE_QUALITY = "upscaleQuality";
    private static final String PREF_KEY_UPSCALE_MODEL = "upscaleModel";
    private static final String PREF_KEY_UPSCALE_SLOW = "upscaleSlow.";
    private static final String PREF_KEY_RESOLUTION_MATCHING = "resolutionMatching";
    private static final String PREF_KEY_EQ_PRESET = "eqPreset";
    private static final String PREF_KEY_EQ_GAINS = "eqGains";
    private static final String PREF_KEY_TOGETHER_NICK = "togetherNick";
    private static final String PREF_KEY_TOGETHER_PASSWORD = "togetherPassword";
    private static final String PREF_KEY_TOGETHER_RELAY = "togetherRelay";
    private static final String PREF_KEY_TOGETHER_PUBLIC = "togetherPublic";

    /** A Skip button for a few seconds as the segment starts (and while the controls show). */
    public static final String SKIP_MODE_BRIEF = "brief";
    /** A Skip button for the whole segment. */
    public static final String SKIP_MODE_BUTTON = "button";
    /** Skipped without asking, announced a few seconds before and undoable after. */
    public static final String SKIP_MODE_AUTO = "auto";
    /** Neither: the segment is only marked on the time bar. */
    public static final String SKIP_MODE_OFF = "off";
    public static final String SKIP_UNDO_ALL = "all";
    public static final String SKIP_UNDO_AUTO = "auto";
    public static final String SKIP_UNDO_MANUAL = "manual";
    public static final String SKIP_UNDO_OFF = "off";
    private static final String PREF_KEY_SWIPE_BRIGHTNESS_VOLUME = "swipeBrightnessVolume";
    private static final String PREF_KEY_SUBTITLE_AUTO_SYNC = "subtitleAutoSync";
    private static final String PREF_KEY_PARENTAL_GUIDE = "parentalGuide";
    private static final String PREF_KEY_LOADING_LOGO = "loadingLogo";
    private static final String PREF_KEY_PAUSE_RATINGS = "pauseRatings";
    public static final String PREF_KEY_NIGHT_MODE = "nightMode";
    public static final String PREF_KEY_DIALOGUE_BOOST = "dialogueBoost";
    public static final String PREF_KEY_AUDIO_DELAY = "audioDelayMs";
    public static final String PREF_KEY_PASSTHROUGH_DELAY = "passthroughDelayMs";
    public static final String PREF_KEY_CLOCK = "clock";
    public static final String PREF_KEY_BACK_TWICE = "backTwice";
    public static final String PREF_KEY_SUBTITLE_COLOR = "subtitleColor";
    public static final String PREF_KEY_SUBTITLE_BACKGROUND = "subtitleBackground";
    public static final String PREF_KEY_SUBTITLE_EDGE = "subtitleEdge";
    public static final String PREF_KEY_SECOND_SUBTITLE_PAUSED = "secondSubtitlePaused";
    private static final String PREF_KEY_GLASS_EFFECTS = "glassEffects";
    private static final String PREF_KEY_SUBTITLE_ABOVE_CONTROLS = "subtitleAboveControls";
    private static final String PREF_KEY_SUBTITLE_AT_BOTTOM = "subtitleAtBottom";
    public static final String PREF_KEY_MDBLIST_KEY = "mdblistKey";
    public static final String PREF_KEY_TMDB_KEY = "tmdbKey";
    private static final String PREF_KEY_LANGUAGE_AUDIO = "languageAudio";
    private static final String PREF_KEY_SUBTITLE_STYLE_EMBEDDED = "subtitleStyleEmbedded";
    private static final String PREF_KEY_SUBTITLE_STYLE_BOLD = "subtitleStyleBold";
    private static final String PREF_KEY_VIRTUAL_SURROUND = "virtualSurround";
    /** Previously used: the room chosen among presets and imported HeSuVi files (up to 1.0.50). */
    private static final String PREF_KEY_VIRTUAL_SURROUND_ROOM = "virtualSurroundRoom";
    private static final String PREF_KEY_VIRTUAL_SURROUND_DIALOGUE = "virtualSurroundDialogue";
    private static final String PREF_KEY_VIRTUAL_SURROUND_CUSTOM = "virtualSurroundCustom";

    public static final String TRACK_DEFAULT = "default";
    public static final String TRACK_DEVICE = "device";

    final Context mContext;
    final SharedPreferences mSharedPreferences;

    public Uri mediaUri;
    public Uri subtitleUri;
    public Uri scopeUri;
    public String mediaType;
    public int resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT;
    public Utils.Orientation orientation = Utils.Orientation.UNSPECIFIED;
    public float scale = 1.f;
    public float speed = 1.f;

    public String subtitleTrackId;
    public String audioTrackId;

    public int brightness = -1;
    public boolean firstRun = true;
    public boolean askScope = true;
    public boolean autoPiP = false;

    public boolean tunneling = false;
    public boolean skipSilence = false;
    public boolean frameRateMatching = false;
    public boolean repeatToggle = false;
    public String fileAccess = "auto";
    public int decoderPriority = DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON;
    public boolean mapDV7ToHevc = false;
    public boolean convertDV7ToP81 = false;
    public boolean convertDVToHdr10Plus = false;
    public boolean dvDiagnostics = false;
    public boolean mediaInfo = true;
    /** Subtitle size, relative to the size from the system caption settings (1 = 100%). */
    public float subtitleSize = 1f;
    /** Subtitles moved from their usual place, in % of the height: above 0 up, below 0 down. */
    public int subtitlePosition = 0;
    public static final int SUBTITLE_POSITION_MIN = -5;
    public static final int SUBTITLE_POSITION_MAX = 40;
    /** Turn on an English subtitle (SRT first) when a video starts. */
    public boolean subtitleAutoEnglish = true;
    /** English subtitles from the internet when a video has none in text. */
    public boolean subtitleOnline = true;
    /** How intros and recaps are offered, and end credits (SKIP_MODE_*). */
    public String skipMode = SKIP_MODE_BUTTON;
    public String skipModeCredits = SKIP_MODE_BUTTON;
    /** Look the skip times up online (IntroDB, TheIntroDB, SkipDB, AniSkip…) when the app sent none. */
    public boolean skipOnline = true;
    /** Which skips offer "Undo" afterwards (SKIP_UNDO_*). */
    public String skipUndo = SKIP_UNDO_ALL;
    /** Intros, recaps and credits drawn on the time bar. */
    public boolean skipMarks = true;
    /** In a playlist, the next video starts when one ends. */
    public boolean playNext = true;
    /** A video started before: "ask", "resume" or "start" (over). */
    public String resumeMode = "ask";
    /** Picture adjustments (PictureAdjustments.NAMES, -50..50) and the preset they came from. */
    public int[] picture = new int[7];
    public String picturePreset = "off";
    /** Ambient light around the picture (AmbientLightView modes), and how it looks. */
    public String ambientMode = "off";
    public int ambientBrightness = 80;
    public int ambientReach = 70;
    public int ambientBrightnessBig = AMBIENT_BRIGHTNESS_BIG_DEFAULT;
    /** AI upscaling: "auto" (videos under 4K that aren't Dolby Vision, on a bigger screen) or "off". */
    public String upscale = "auto";
    /** "standard" (FSRCNNX 8, Anime4K M) or "high" (FSRCNNX 16, Anime4K VL). */
    public String upscaleQuality = "standard";
    /** Which network: "detect" (Anime4K for anime, FSRCNNX for the rest), "film" or "anime". */
    public String upscaleModel = "detect";
    /** With frame-rate matching: the TV's resolution matched to the video's too. */
    public boolean resolutionMatching = false;
    /** The equalizer: off, a preset (AudioEffects.EQ_PRESETS) or "custom", and its ten gains in dB. */
    public String eqPreset = "off";
    public float[] eqGains = new float[10];
    /** Watch together: the name others see, the default room password, a relay of one's own. */
    public String togetherNick = "";
    public String togetherPassword = "";
    public String togetherRelay = "";
    public boolean togetherPublic = false;
    /** Swipe up/down on the left for brightness, on the right for volume (off: the device's). */
    public boolean swipeBrightnessVolume = false;
    /** Sync subtitles sent by Nuvio to the video's built-in subtitles (Nuvio's AutoSync). */
    public boolean subtitleAutoSync = true;
    /** Content warnings (IMDb parents guide) when a video starts. */
    public boolean parentalGuide = true;
    /** The title's logo while the stream loads. */
    public boolean loadingLogo = true;
    /** IMDb and Rotten Tomatoes ratings on the pause screen. */
    public boolean pauseRatings = true;
    /** Night mode: loud and quiet passages brought closer (decoded sound). */
    public boolean nightMode = false;
    /** Speech made louder (decoded sound). */
    public boolean dialogueBoost = false;
    /** Audio delay of decoded sound, and of pass-through sound, in ms (positive: sound later). */
    public int audioDelayMs = 0;
    public int passthroughDelayMs = 0;
    /** The clock and the time the video ends, at the top with the controls. */
    public boolean clock = true;
    /** TV: Back has to be pressed twice to leave the player (once: the controls). */
    public boolean backTwice = true;
    /** Subtitle text colour, or 0 for the system's captions style. */
    public int subtitleColor = 0;
    /** Subtitle background: 0 the system's, 1 none, 2 a translucent box, 3 a black box. */
    public int subtitleBackground = 0;
    /** Subtitle edge: 0 the system's, 1 shadow, 2 outline, 3 none. */
    public int subtitleEdge = 0;
    /** The second subtitle line only shows while paused. */
    public boolean secondSubtitlePaused = false;
    /** Liquid Glass that bends the picture (Android 13+); off: drawn glass. */
    public boolean glassEffects = true;
    /** Subtitles move up above the dock while it shows. */
    public boolean subtitleAboveControls = true;
    /** Lines the subtitle file puts at the top (to clear credits and signs) shown at the bottom too. */
    public boolean subtitleAtBottom = true;
    /** The user's MDBList API key, for the Rotten Tomatoes scores (empty: IMDb only). */
    public String mdblistKey = "";
    /** The user's TMDB API key or read access token, for details in the device's language (empty: English). */
    public String tmdbKey = "";
    public String languageAudio = TRACK_DEVICE;
    /** When the first choice isn't there: a second language ("" none). */
    public String languageAudio2 = "";
    public boolean subtitleStyleEmbedded = true;
    public boolean subtitleStyleBold = false;
    public boolean virtualSurround = false;
    static final int DEFAULT_VIRTUAL_SURROUND_DIALOGUE = 3;
    /** Dialogue boost of the virtual surround, dB (virtual room only). */
    public int virtualSurroundDialogue = DEFAULT_VIRTUAL_SURROUND_DIALOGUE;
    /** The built-in virtual room, as tuned by the listener. */
    public RoomParams virtualSurroundCustom = RoomParams.DEFAULT;

    private LinkedHashMap positions;

    public boolean persistentMode = true;
    public long nonPersitentPosition = -1L;

    public Prefs(Context context) {
        mContext = context;
        mSharedPreferences = PreferenceManager.getDefaultSharedPreferences(context);
        initDefaults(mSharedPreferences, context);
        loadSavedPreferences();
        loadPositions();
    }

    private void loadSavedPreferences() {
        if (mSharedPreferences.contains(PREF_KEY_MEDIA_URI))
            mediaUri = Uri.parse(mSharedPreferences.getString(PREF_KEY_MEDIA_URI, null));
        if (mSharedPreferences.contains(PREF_KEY_MEDIA_TYPE))
            mediaType = mSharedPreferences.getString(PREF_KEY_MEDIA_TYPE, null);
        brightness = mSharedPreferences.getInt(PREF_KEY_BRIGHTNESS, brightness);
        firstRun = mSharedPreferences.getBoolean(PREF_KEY_FIRST_RUN, firstRun);
        if (mSharedPreferences.contains(PREF_KEY_SUBTITLE_URI))
            subtitleUri = Uri.parse(mSharedPreferences.getString(PREF_KEY_SUBTITLE_URI, null));
        if (mSharedPreferences.contains(PREF_KEY_AUDIO_TRACK_ID))
            audioTrackId = mSharedPreferences.getString(PREF_KEY_AUDIO_TRACK_ID, audioTrackId);
        if (mSharedPreferences.contains(PREF_KEY_SUBTITLE_TRACK_ID))
            subtitleTrackId = mSharedPreferences.getString(PREF_KEY_SUBTITLE_TRACK_ID, subtitleTrackId);
        if (mSharedPreferences.contains(PREF_KEY_RESIZE_MODE))
            resizeMode = mSharedPreferences.getInt(PREF_KEY_RESIZE_MODE, resizeMode);
        orientation = Utils.Orientation.values()[mSharedPreferences.getInt(PREF_KEY_ORIENTATION, orientation.value)];
        scale = mSharedPreferences.getFloat(PREF_KEY_SCALE, scale);
        if (mSharedPreferences.contains(PREF_KEY_SCOPE_URI))
            scopeUri = Uri.parse(mSharedPreferences.getString(PREF_KEY_SCOPE_URI, null));
        askScope = mSharedPreferences.getBoolean(PREF_KEY_ASK_SCOPE, askScope);
        speed = mSharedPreferences.getFloat(PREF_KEY_SPEED, speed);
        loadUserPreferences();
    }

    /**
     * Enables the Dolby Vision profile 7 to 8.1 conversion by default on devices whose Dolby Vision
     * decoder supports profile 8 but not profile 7, and the Dolby Vision to HDR10+ conversion on
     * devices with HDR10+ but without Dolby Vision.
     */
    static void initDefaults(SharedPreferences sharedPreferences, Context context) {
        if (!sharedPreferences.contains(PREF_KEY_CONVERT_DV7)) {
            sharedPreferences.edit()
                    .putBoolean(PREF_KEY_CONVERT_DV7, DoviDeviceSupport.get().isConversionUseful())
                    .apply();
        }
        // TVs: switch the TV to the video's frame rate (24 Hz for films), as TV players do
        if (!sharedPreferences.contains(PREF_KEY_FRAMERATE_MATCHING) && Utils.isTvBox(context)) {
            sharedPreferences.edit().putBoolean(PREF_KEY_FRAMERATE_MATCHING, true).apply();
        }
        // Dolby Vision -> HDR10+ on devices without Dolby Vision but with HDR10+ (e.g. Samsung, Pixel)
        if (!sharedPreferences.contains(PREF_KEY_CONVERT_DV_HDR10PLUS)) {
            sharedPreferences.edit()
                    .putBoolean(PREF_KEY_CONVERT_DV_HDR10PLUS,
                            DoviDeviceSupport.get().isHdr10PlusConversionUseful(context))
                    .apply();
        }
        // Imported HeSuVi files are no longer used (up to 1.0.50): remove them
        if (sharedPreferences.contains(PREF_KEY_VIRTUAL_SURROUND_ROOM)) {
            sharedPreferences.edit().remove(PREF_KEY_VIRTUAL_SURROUND_ROOM).apply();
            final File[] files = new File(context.getFilesDir(), "hesuvi").listFiles();
            if (files != null) {
                for (File file : files) {
                    //noinspection ResultOfMethodCallIgnored
                    file.delete();
                }
            }
            //noinspection ResultOfMethodCallIgnored
            new File(context.getFilesDir(), "hesuvi").delete();
        }
    }

    public void loadUserPreferences() {
        autoPiP = mSharedPreferences.getBoolean(PREF_KEY_AUTO_PIP, autoPiP);
        tunneling = mSharedPreferences.getBoolean(PREF_KEY_TUNNELING, tunneling);
        skipSilence = mSharedPreferences.getBoolean(PREF_KEY_SKIP_SILENCE, skipSilence);
        frameRateMatching = mSharedPreferences.getBoolean(PREF_KEY_FRAMERATE_MATCHING, frameRateMatching);
        repeatToggle = mSharedPreferences.getBoolean(PREF_KEY_REPEAT_TOGGLE, repeatToggle);
        fileAccess = mSharedPreferences.getString(PREF_KEY_FILE_ACCESS, fileAccess);
        decoderPriority = Integer.parseInt(mSharedPreferences.getString(PREF_KEY_DECODER_PRIORITY, String.valueOf(decoderPriority)));
        mapDV7ToHevc = mSharedPreferences.getBoolean(PREF_KEY_MAP_DV7, mapDV7ToHevc);
        convertDV7ToP81 = mSharedPreferences.getBoolean(PREF_KEY_CONVERT_DV7, convertDV7ToP81);
        convertDVToHdr10Plus = mSharedPreferences.getBoolean(PREF_KEY_CONVERT_DV_HDR10PLUS, convertDVToHdr10Plus);
        dvDiagnostics = mSharedPreferences.getBoolean(PREF_KEY_DV_DIAGNOSTICS, dvDiagnostics);
        mediaInfo = mSharedPreferences.getBoolean(PREF_KEY_MEDIA_INFO, mediaInfo);
        subtitleSize = mSharedPreferences.getFloat(PREF_KEY_SUBTITLE_SIZE, subtitleSize);
        subtitlePosition = mSharedPreferences.contains(PREF_KEY_SUBTITLE_POSITION)
                ? mSharedPreferences.getInt(PREF_KEY_SUBTITLE_POSITION, subtitlePosition)
                : mSharedPreferences.getInt(PREF_KEY_SUBTITLE_POSITION_OLD, 0) * 3;
        subtitlePosition = Math.max(SUBTITLE_POSITION_MIN, Math.min(SUBTITLE_POSITION_MAX, subtitlePosition));
        subtitleAutoEnglish = mSharedPreferences.getBoolean(PREF_KEY_SUBTITLE_AUTO_ENGLISH, subtitleAutoEnglish);
        subtitleOnline = mSharedPreferences.getBoolean(PREF_KEY_SUBTITLE_ONLINE, subtitleOnline);
        // (the old "skip automatically" switch becomes the automatic mode for both)
        final String oldSkipMode = mSharedPreferences.getBoolean(PREF_KEY_SKIP_SEGMENTS_AUTO, false)
                ? SKIP_MODE_AUTO : SKIP_MODE_BUTTON;
        if (!mSharedPreferences.contains(PREF_KEY_SKIP_MODE)) {
            // (written, so the settings screen shows what is used)
            mSharedPreferences.edit().putString(PREF_KEY_SKIP_MODE, oldSkipMode)
                    .putString(PREF_KEY_SKIP_MODE_CREDITS, oldSkipMode).apply();
        }
        skipMode = mSharedPreferences.getString(PREF_KEY_SKIP_MODE, oldSkipMode);
        skipModeCredits = mSharedPreferences.getString(PREF_KEY_SKIP_MODE_CREDITS, oldSkipMode);
        skipOnline = mSharedPreferences.getBoolean(PREF_KEY_SKIP_ONLINE, skipOnline);
        skipUndo = mSharedPreferences.getString(PREF_KEY_SKIP_UNDO, skipUndo);
        skipMarks = mSharedPreferences.getBoolean(PREF_KEY_SKIP_MARKS, skipMarks);
        playNext = mSharedPreferences.getBoolean(PREF_KEY_PLAY_NEXT, playNext);
        resumeMode = mSharedPreferences.getString(PREF_KEY_RESUME, "ask");
        picture = com.brouken.player.picture.PictureAdjustments.parse(mSharedPreferences.getString(PREF_KEY_PICTURE, ""));
        picturePreset = mSharedPreferences.getString(PREF_KEY_PICTURE_PRESET, "off");
        ambientMode = com.brouken.player.picture.AmbientLightView.normalise(mSharedPreferences.getString(PREF_KEY_AMBIENT, "off"));
        ambientBrightness = mSharedPreferences.getInt(PREF_KEY_AMBIENT_BRIGHTNESS, 80);
        ambientReach = mSharedPreferences.getInt(PREF_KEY_AMBIENT_REACH, 70);
        ambientBrightnessBig = mSharedPreferences.getInt(PREF_KEY_AMBIENT_BRIGHTNESS_BIG, AMBIENT_BRIGHTNESS_BIG_DEFAULT);
        upscale = mSharedPreferences.getString(PREF_KEY_UPSCALE, "auto");
        upscaleQuality = mSharedPreferences.getString(PREF_KEY_UPSCALE_QUALITY, "standard");
        if (!mSharedPreferences.getBoolean(PREF_KEY_UPSCALE_QUALITY + ".standardOnce", false)) {
            // Standard to begin with (High only when picked again)
            upscaleQuality = "standard";
            mSharedPreferences.edit().putString(PREF_KEY_UPSCALE_QUALITY, "standard")
                    .putBoolean(PREF_KEY_UPSCALE_QUALITY + ".standardOnce", true).apply();
        }
        upscaleModel = mSharedPreferences.getString(PREF_KEY_UPSCALE_MODEL, "detect");
        resolutionMatching = mSharedPreferences.getBoolean(PREF_KEY_RESOLUTION_MATCHING, false);
        eqPreset = mSharedPreferences.getString(PREF_KEY_EQ_PRESET, "off");
        eqGains = new float[10];
        final String[] gains = mSharedPreferences.getString(PREF_KEY_EQ_GAINS, "").split(",");
        for (int i = 0; i < Math.min(10, gains.length); i++) {
            try {
                eqGains[i] = Float.parseFloat(gains[i]);
            } catch (NumberFormatException ignored) {
            }
        }
        togetherNick = mSharedPreferences.getString(PREF_KEY_TOGETHER_NICK, "");
        togetherPassword = mSharedPreferences.getString(PREF_KEY_TOGETHER_PASSWORD, "");
        togetherRelay = mSharedPreferences.getString(PREF_KEY_TOGETHER_RELAY, "");
        togetherPublic = mSharedPreferences.getBoolean(PREF_KEY_TOGETHER_PUBLIC, false);
        // Swiping up or down never changes the volume or the brightness (the setting is gone)
        swipeBrightnessVolume = false;
        subtitleAutoSync = mSharedPreferences.getBoolean(PREF_KEY_SUBTITLE_AUTO_SYNC, subtitleAutoSync);
        parentalGuide = mSharedPreferences.getBoolean(PREF_KEY_PARENTAL_GUIDE, parentalGuide);
        loadingLogo = mSharedPreferences.getBoolean(PREF_KEY_LOADING_LOGO, loadingLogo);
        pauseRatings = mSharedPreferences.getBoolean(PREF_KEY_PAUSE_RATINGS, pauseRatings);
        nightMode = mSharedPreferences.getBoolean(PREF_KEY_NIGHT_MODE, nightMode);
        dialogueBoost = mSharedPreferences.getBoolean(PREF_KEY_DIALOGUE_BOOST, dialogueBoost);
        audioDelayMs = mSharedPreferences.getInt(PREF_KEY_AUDIO_DELAY, audioDelayMs);
        passthroughDelayMs = mSharedPreferences.getInt(PREF_KEY_PASSTHROUGH_DELAY, passthroughDelayMs);
        clock = mSharedPreferences.getBoolean(PREF_KEY_CLOCK, clock);
        backTwice = mSharedPreferences.getBoolean(PREF_KEY_BACK_TWICE, backTwice);
        subtitleColor = mSharedPreferences.getInt(PREF_KEY_SUBTITLE_COLOR, subtitleColor);
        subtitleBackground = mSharedPreferences.getInt(PREF_KEY_SUBTITLE_BACKGROUND, subtitleBackground);
        subtitleEdge = mSharedPreferences.getInt(PREF_KEY_SUBTITLE_EDGE, subtitleEdge);
        secondSubtitlePaused = mSharedPreferences.getBoolean(PREF_KEY_SECOND_SUBTITLE_PAUSED, secondSubtitlePaused);
        glassEffects = mSharedPreferences.getBoolean(PREF_KEY_GLASS_EFFECTS, glassEffects);
        subtitleAboveControls = mSharedPreferences.getBoolean(PREF_KEY_SUBTITLE_ABOVE_CONTROLS, subtitleAboveControls);
        subtitleAtBottom = mSharedPreferences.getBoolean(PREF_KEY_SUBTITLE_AT_BOTTOM, subtitleAtBottom);
        tmdbKey = mSharedPreferences.getString(PREF_KEY_TMDB_KEY, "");
        if (tmdbKey == null) {
            tmdbKey = "";
        }
        mdblistKey = mSharedPreferences.getString(PREF_KEY_MDBLIST_KEY, "");
        if (mdblistKey == null) {
            mdblistKey = "";
        }
        languageAudio = mSharedPreferences.getString(PREF_KEY_LANGUAGE_AUDIO, languageAudio);
        languageAudio2 = mSharedPreferences.getString("languageAudio2", "");
        subtitleStyleEmbedded = mSharedPreferences.getBoolean(PREF_KEY_SUBTITLE_STYLE_EMBEDDED, subtitleStyleEmbedded);
        subtitleStyleBold = mSharedPreferences.getBoolean(PREF_KEY_SUBTITLE_STYLE_BOLD, subtitleStyleBold);
        virtualSurround = mSharedPreferences.getBoolean(PREF_KEY_VIRTUAL_SURROUND, virtualSurround);
        try {
            virtualSurroundDialogue = Integer.parseInt(mSharedPreferences.getString(PREF_KEY_VIRTUAL_SURROUND_DIALOGUE,
                    String.valueOf(virtualSurroundDialogue)));
        } catch (NumberFormatException e) {
            virtualSurroundDialogue = DEFAULT_VIRTUAL_SURROUND_DIALOGUE;
        }
        virtualSurroundCustom = RoomParams.parse(mSharedPreferences.getString(PREF_KEY_VIRTUAL_SURROUND_CUSTOM, null),
                RoomParams.DEFAULT);
    }

    public void updateSubtitleSize(float size) {
        subtitleSize = size;
        mSharedPreferences.edit().putFloat(PREF_KEY_SUBTITLE_SIZE, size).apply();
    }

    public void updateSubtitlePosition(int position) {
        subtitlePosition = position;
        mSharedPreferences.edit().putInt(PREF_KEY_SUBTITLE_POSITION, position).apply();
    }

    /** Room tuned from the player: becomes the custom room. */
    public void updateVirtualSurroundCustom(RoomParams room) {
        virtualSurroundCustom = room;
        mSharedPreferences.edit().putString(PREF_KEY_VIRTUAL_SURROUND_CUSTOM, room.serialize()).apply();
    }

    /** Virtual room and dialogue back to the defaults. */
    public void resetVirtualSurround() {
        virtualSurroundCustom = RoomParams.DEFAULT;
        virtualSurroundDialogue = DEFAULT_VIRTUAL_SURROUND_DIALOGUE;
        mSharedPreferences.edit()
                .remove(PREF_KEY_VIRTUAL_SURROUND_CUSTOM)
                .remove(PREF_KEY_VIRTUAL_SURROUND_DIALOGUE)
                .apply();
    }

    /**
     * Dialogue boost in use, dB: none with the profile built into the app, which is played as it
     * was measured.
     */
    public int getVirtualSurroundDialogue() {
        return getBundledProfile(mContext) != null ? 0 : virtualSurroundDialogue;
    }

    public void updateVirtualSurroundDialogue(int decibels) {
        virtualSurroundDialogue = decibels;
        mSharedPreferences.edit().putString(PREF_KEY_VIRTUAL_SURROUND_DIALOGUE, String.valueOf(decibels)).apply();
    }

    /**
     * Folder, in the assets of the app, of a profile built into the app: a HeSuVi style 14 channel
     * WAV file, whose name (without extension) is shown in the player. Optional: without it the
     * virtual surround uses the built-in virtual room. The repository holds none (see README).
     */
    static final String BUNDLED_PROFILE_DIR = "virtual_surround";

    private static HesuviResponses bundledProfile;
    private static boolean bundledProfileChecked;

    /** @return the profile built into the app, or null */
    static synchronized HesuviResponses getBundledProfile(Context context) {
        if (!bundledProfileChecked) {
            bundledProfileChecked = true;
            final AssetManager assets = context.getApplicationContext().getAssets();
            try {
                final String[] names = assets.list(BUNDLED_PROFILE_DIR);
                if (names != null) {
                    Arrays.sort(names);
                    for (String name : names) {
                        if (name.toLowerCase(Locale.ROOT).endsWith(".wav")) {
                            bundledProfile = HesuviResponses.fromAsset(assets, BUNDLED_PROFILE_DIR + "/" + name);
                            break;
                        }
                    }
                }
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
        return bundledProfile;
    }

    /** The room in use: the profile built into the app if there is one, otherwise the virtual room. */
    public RoomModel getVirtualSurroundRoomModel() {
        final HesuviResponses bundled = getBundledProfile(mContext);
        return bundled != null ? bundled : virtualSurroundCustom;
    }

    public void updateMedia(final Context context, final Uri uri, final String type) {
        mediaUri = uri;
        mediaType = type;
        updateSubtitle(null);
        updateMeta(null, null, AspectRatioFrameLayout.RESIZE_MODE_FIT, 1.f, 1.f);

        if (mediaType != null && mediaType.endsWith("/*")) {
            mediaType = null;
        }

        if (mediaType == null) {
            if (ContentResolver.SCHEME_CONTENT.equals(mediaUri.getScheme())) {
                mediaType = context.getContentResolver().getType(mediaUri);
            }
        }

        if (persistentMode) {
            final SharedPreferences.Editor sharedPreferencesEditor = mSharedPreferences.edit();
            if (mediaUri == null)
                sharedPreferencesEditor.remove(PREF_KEY_MEDIA_URI);
            else
                sharedPreferencesEditor.putString(PREF_KEY_MEDIA_URI, mediaUri.toString());
            if (mediaType == null)
                sharedPreferencesEditor.remove(PREF_KEY_MEDIA_TYPE);
            else
                sharedPreferencesEditor.putString(PREF_KEY_MEDIA_TYPE, mediaType);
            sharedPreferencesEditor.apply();
        }
    }

    public void updateSubtitle(final Uri uri) {
        subtitleUri = uri;
        subtitleTrackId = null;
        if (persistentMode) {
            final SharedPreferences.Editor sharedPreferencesEditor = mSharedPreferences.edit();
            if (uri == null)
                sharedPreferencesEditor.remove(PREF_KEY_SUBTITLE_URI);
            else
                sharedPreferencesEditor.putString(PREF_KEY_SUBTITLE_URI, uri.toString());
            sharedPreferencesEditor.remove(PREF_KEY_SUBTITLE_TRACK_ID);
            sharedPreferencesEditor.apply();
        }
    }

    public void updatePosition(final long position) {
        if (mediaUri == null)
            return;

        while (positions.size() > 100)
            positions.remove(positions.keySet().toArray()[0]);

        if (persistentMode) {
            positions.put(mediaUri.toString(), position);
            savePositions();
        } else {
            nonPersitentPosition = position;
        }
    }

    public void updateBrightness(final int brightness) {
        if (brightness >= -1) {
            this.brightness = brightness;
            final SharedPreferences.Editor sharedPreferencesEditor = mSharedPreferences.edit();
            sharedPreferencesEditor.putInt(PREF_KEY_BRIGHTNESS, brightness);
            sharedPreferencesEditor.apply();
        }
    }

    public void markFirstRun() {
        this.firstRun = false;
        final SharedPreferences.Editor sharedPreferencesEditor = mSharedPreferences.edit();
        sharedPreferencesEditor.putBoolean(PREF_KEY_FIRST_RUN, false);
        sharedPreferencesEditor.apply();
    }

    public void markScopeAsked() {
        this.askScope = false;
        final SharedPreferences.Editor sharedPreferencesEditor = mSharedPreferences.edit();
        sharedPreferencesEditor.putBoolean(PREF_KEY_ASK_SCOPE, false);
        sharedPreferencesEditor.apply();
    }

    private void savePositions() {
        try {
            FileOutputStream fos = mContext.openFileOutput("positions", Context.MODE_PRIVATE);
            ObjectOutputStream os = new ObjectOutputStream(fos);
            os.writeObject(positions);
            os.close();
            fos.close();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void loadPositions() {
        try {
            FileInputStream fis = mContext.openFileInput("positions");
            ObjectInputStream is = new ObjectInputStream(fis);
            positions = (LinkedHashMap) is.readObject();
            is.close();
            fis.close();
        } catch (Exception e) {
            e.printStackTrace();
            positions = new LinkedHashMap(10);
        }
    }

    public long getPosition() {
        if (!persistentMode) {
            return nonPersitentPosition;
        }

        Object val = positions.get(mediaUri.toString());
        if (val != null)
            return (long) val;

        // Return position for uri from limited scope (loaded after using Next action)
        if (ContentResolver.SCHEME_CONTENT.equals(mediaUri.getScheme())) {
            final String searchPath = SubtitleUtils.getTrailPathFromUri(mediaUri);
            if (searchPath == null || searchPath.length() < 1)
                return 0L;
            final Set<String> keySet = positions.keySet();
            final Object[] keys = keySet.toArray();
            for (int i = keys.length; i > 0; i--) {
                final String key = (String) keys[i - 1];
                final Uri uri = Uri.parse(key);
                if (ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) {
                    final String keyPath = SubtitleUtils.getTrailPathFromUri(uri);
                    if (searchPath.equals(keyPath)) {
                        return (long) positions.get(key);
                    }
                }
            }
        }

        return 0L;
    }

    public void updateOrientation() {
        final SharedPreferences.Editor sharedPreferencesEditor = mSharedPreferences.edit();
        sharedPreferencesEditor.putInt(PREF_KEY_ORIENTATION, orientation.value);
        sharedPreferencesEditor.apply();
    }

    public void updateMeta(final String audioTrackId, final String subtitleTrackId, final int resizeMode, final float scale, final float speed) {
        this.audioTrackId = audioTrackId;
        this.subtitleTrackId = subtitleTrackId;
        this.resizeMode = resizeMode;
        this.scale = scale;
        this.speed = speed;
        if (persistentMode) {
            final SharedPreferences.Editor sharedPreferencesEditor = mSharedPreferences.edit();
            if (audioTrackId == null)
                sharedPreferencesEditor.remove(PREF_KEY_AUDIO_TRACK_ID);
            else
                sharedPreferencesEditor.putString(PREF_KEY_AUDIO_TRACK_ID, audioTrackId);
            if (subtitleTrackId == null)
                sharedPreferencesEditor.remove(PREF_KEY_SUBTITLE_TRACK_ID);
            else
                sharedPreferencesEditor.putString(PREF_KEY_SUBTITLE_TRACK_ID, subtitleTrackId);
            sharedPreferencesEditor.putInt(PREF_KEY_RESIZE_MODE, resizeMode);
            sharedPreferencesEditor.putFloat(PREF_KEY_SCALE, scale);
            sharedPreferencesEditor.putFloat(PREF_KEY_SPEED, speed);
            sharedPreferencesEditor.apply();
        }
    }

    public void updateScope(final Uri uri) {
        scopeUri = uri;
        final SharedPreferences.Editor sharedPreferencesEditor = mSharedPreferences.edit();
        if (uri == null)
            sharedPreferencesEditor.remove(PREF_KEY_SCOPE_URI);
        else
            sharedPreferencesEditor.putString(PREF_KEY_SCOPE_URI, uri.toString());
        sharedPreferencesEditor.apply();
    }

    public void setPersistent(boolean persistentMode) {
        this.persistentMode = persistentMode;
    }

    /** Saves a setting changed in the player's panels. */
    public void putBoolean(String key, boolean value) {
        mSharedPreferences.edit().putBoolean(key, value).apply();
    }

    public void putInt(String key, int value) {
        mSharedPreferences.edit().putInt(key, value).apply();
    }

    public void setSkipMode(boolean credits, String mode) {
        if (credits) {
            skipModeCredits = mode;
        } else {
            skipMode = mode;
        }
        mSharedPreferences.edit().putString(credits ? PREF_KEY_SKIP_MODE_CREDITS : PREF_KEY_SKIP_MODE, mode).apply();
    }


    /** Writes one position into the saved positions (a TorrServer's timecode, read while listing). */
    @SuppressWarnings("unchecked")
    static void rememberPosition(final Context context, final Uri uri, final long position) {
        if (uri == null) {
            return;
        }
        java.util.LinkedHashMap<String, Long> known;
        try (FileInputStream fis = context.openFileInput("positions");
             java.io.ObjectInputStream is = new java.io.ObjectInputStream(fis)) {
            known = (java.util.LinkedHashMap<String, Long>) is.readObject();
        } catch (Exception e) {
            known = new java.util.LinkedHashMap<>(10);
        }
        final Long had = known.get(uri.toString());
        if (had != null && had == position) {
            return;
        }
        while (known.size() > 100) {
            known.remove(known.keySet().toArray()[0]);
        }
        known.put(uri.toString(), position);
        try (FileOutputStream fos = context.openFileOutput("positions", Context.MODE_PRIVATE);
             java.io.ObjectOutputStream os = new java.io.ObjectOutputStream(fos)) {
            os.writeObject(known);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }


    public void setTogetherNick(String nick) {
        togetherNick = nick;
        mSharedPreferences.edit().putString(PREF_KEY_TOGETHER_NICK, nick).apply();
    }

    public void setTogetherPublic(boolean listed) {
        togetherPublic = listed;
        mSharedPreferences.edit().putBoolean(PREF_KEY_TOGETHER_PUBLIC, listed).apply();
    }


    /** The gains the equalizer plays with now: none when off. */
    public float[] activeEq() {
        return "off".equals(eqPreset) ? new float[10] : eqGains.clone();
    }

    public void setEq(String preset, float[] gains) {
        eqPreset = preset;
        eqGains = gains.clone();
        final StringBuilder text = new StringBuilder();
        for (int i = 0; i < gains.length; i++) {
            if (i > 0) {
                text.append(',');
            }
            text.append(gains[i]);
        }
        mSharedPreferences.edit().putString(PREF_KEY_EQ_PRESET, preset).putString(PREF_KEY_EQ_GAINS, text.toString()).apply();
    }


    /** The audio language every video starts in (set once, from the audio panel or the settings). */
    public void setLanguageAudio(String language) {
        languageAudio = language;
        mSharedPreferences.edit().putString(PREF_KEY_LANGUAGE_AUDIO, language).apply();
    }


    public void setPicture(String preset, int[] values) {
        picturePreset = preset;
        picture = values.clone();
        mSharedPreferences.edit().putString(PREF_KEY_PICTURE_PRESET, preset)
                .putString(PREF_KEY_PICTURE, com.brouken.player.picture.PictureAdjustments.format(values)).apply();
    }

    /** Picture shapes ambient light is remembered for: wider than 2:1, 16:9-ish, 4:3 and narrower. */
    public static final String[] AMBIENT_SHAPES = {"wide", "standard", "narrow"};

    public static String ambientKey(boolean portrait, String shape) {
        return PREF_KEY_AMBIENT + "." + (portrait ? "portrait" : "landscape") + "." + shape;
    }

    /** The ambient light for every shape in this orientation ("default": as everywhere else). */
    public static String ambientOrientationKey(boolean portrait) {
        return PREF_KEY_AMBIENT + "." + (portrait ? "portrait" : "landscape");
    }

    /**
     * The ambient light for this orientation and picture shape: the shape's own, else the orientation's,
     * else the one for everywhere else.
     */
    public String ambientModeFor(boolean portrait, String shape) {
        String value = mSharedPreferences.getString(ambientKey(portrait, shape), "default");
        if (value == null || "default".equals(value)) {
            value = mSharedPreferences.getString(ambientOrientationKey(portrait), "default");
        }
        return value == null || "default".equals(value) ? ambientMode
                : com.brouken.player.picture.AmbientLightView.normalise(value);
    }

    /** One ambient light for every shape in this orientation: the shapes' own ones there are forgotten. */
    public void setAmbientModeForOrientation(boolean portrait, String mode) {
        final SharedPreferences.Editor editor = mSharedPreferences.edit().putString(ambientOrientationKey(portrait), mode);
        for (String shape : AMBIENT_SHAPES) {
            editor.remove(ambientKey(portrait, shape));
        }
        editor.apply();
    }

    /** Whether the stored value for this orientation and shape is its own (not "as everywhere else"). */
    public boolean ambientModeIsOwn(boolean portrait, String shape) {
        final String value = mSharedPreferences.getString(ambientKey(portrait, shape), "default");
        return value != null && !"default".equals(value);
    }

    public void setAmbientModeFor(boolean portrait, String shape, String mode) {
        mSharedPreferences.edit().putString(ambientKey(portrait, shape), mode).apply();
    }

    /** One ambient light for every orientation and shape: the own ones are forgotten. */
    public void setAmbientModeEverywhere(String mode) {
        ambientMode = mode;
        final SharedPreferences.Editor editor = mSharedPreferences.edit().putString(PREF_KEY_AMBIENT, mode)
                .remove(ambientOrientationKey(false)).remove(ambientOrientationKey(true));
        for (String shape : AMBIENT_SHAPES) {
            editor.remove(ambientKey(false, shape)).remove(ambientKey(true, shape));
        }
        editor.apply();
    }

    /** Whether any orientation and shape has ambient light on (the picture's shape is then watched). */
    public boolean ambientAnywhere() {
        for (String shape : AMBIENT_SHAPES) {
            if (!"off".equals(ambientModeFor(false, shape)) || !"off".equals(ambientModeFor(true, shape))) {
                return true;
            }
        }
        return false;
    }

    public int ambientBrightnessFor(boolean bigScreen) {
        return bigScreen ? ambientBrightnessBig : ambientBrightness;
    }

    public void setAmbientBrightness(boolean bigScreen, int brightness) {
        if (bigScreen) {
            ambientBrightnessBig = brightness;
            mSharedPreferences.edit().putInt(PREF_KEY_AMBIENT_BRIGHTNESS_BIG, brightness).apply();
        } else {
            ambientBrightness = brightness;
            mSharedPreferences.edit().putInt(PREF_KEY_AMBIENT_BRIGHTNESS, brightness).apply();
        }
    }

    public void setAmbient(String mode, int brightness, int reach) {
        ambientMode = mode;
        ambientBrightness = brightness;
        ambientReach = reach;
        mSharedPreferences.edit().putString(PREF_KEY_AMBIENT, mode).putInt(PREF_KEY_AMBIENT_BRIGHTNESS, brightness)
                .putInt(PREF_KEY_AMBIENT_REACH, reach).apply();
    }

    public void setUpscale(String mode) {
        upscale = mode;
        mSharedPreferences.edit().putString(PREF_KEY_UPSCALE, mode).apply();
    }

    public void setUpscaleQuality(String quality) {
        upscaleQuality = quality;
        mSharedPreferences.edit().putString(PREF_KEY_UPSCALE_QUALITY, quality).apply();
    }

    /**
     * The picture size (width x height) at which upscaling with this network ("film", "anime") couldn't
     * keep up on this device at standard quality: videos this big aren't upscaled by themselves. 0: none.
     */
    public int upscaleSlowPixels(String model) {
        return mSharedPreferences.getInt(PREF_KEY_UPSCALE_SLOW + model, 0);
    }

    public void setUpscaleSlowPixels(String model, int pixels) {
        mSharedPreferences.edit().putInt(PREF_KEY_UPSCALE_SLOW + model, pixels).apply();
    }

    public void forgetUpscaleSlow() {
        mSharedPreferences.edit().remove(PREF_KEY_UPSCALE_SLOW + "film").remove(PREF_KEY_UPSCALE_SLOW + "anime").apply();
    }

}
