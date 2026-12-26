package com.brouken.player.picture;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Region;
import android.graphics.RenderEffect;
import android.graphics.BitmapShader;
import android.graphics.Shader;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.brouken.player.GlassBackdrop;

/**
 * Ambient light around a picture that doesn't fill the screen (Just+ Player has the same): <b>Glow</b>
 * continues the picture's colours out from its edges, <b>Cinema</b> puts the whole scene, softened,
 * around it, <b>Echo</b> ripples it out in fading rings, <b>Mirror</b> reflects it as on glass.
 * Brightness and reach (how far out) are set. The light is the picture's frame by frame: each video
 * frame is copied once it's on screen (the player says when each is shown), and its light is drawn
 * from it alone, with nothing carried over from earlier frames, so the light changes with the picture.
 *
 * <p>The light starts exactly at the picture's edge, wherever that is: the screen's bars around the
 * video, and also black bars that are part of the video itself (a 2.39:1 film in a 16:9 file). Those
 * are found in the frames (rows and columns from the edges that are truly black, the same at both
 * sides): the picture growing into a bar is taken at once, a bar growing only once it has held for a
 * moment, so a dark scene isn't taken for one. Colours are sampled from the picture only.
 *
 * <p>Drawn as "Ambient light for YouTube" (WesselKroos/youtube-ambilight, MIT) does it: a small, soft
 * copy of the picture projected out past it, at full strength at its edge and easing out, a little
 * richer than the picture, so it reads as light.
 *
 * <p>It's over the video (to cover bars inside it) and under the subtitles, and never draws on the
 * picture itself: the light is drawn by a layer inside this one (under the picture too, so it's
 * continuous up to its edge), softened there by a real blur (Android 12 and later; a larger softened
 * copy before), then this view cuts the picture out of it. A faint dither keeps dark gradients from
 * banding. Frames come from {@link GlassBackdrop}'s copies (the same ones the Liquid Glass uses), asked
 * for by this view's own loop (about 15 a second while there are bars, rarely otherwise).
 */
public final class AmbientLightView extends FrameLayout {

    public static final String OFF = "off";
    public static final String GLOW = "glow";
    public static final String CINEMA = "cinema";
    public static final String ECHO = "echo";
    public static final String MIRROR = "mirror";

    private static final int SMALL_W = 96;
    private static final int SMALL_H = 54;
    /** Before Android 12 (no real blur): a larger softened copy, so the light isn't blocky. */
    private static final int MID_W = SMALL_W * 3;
    private static final int MID_H = SMALL_H * 3;

    /** The fade from the outer edge of the light (0) to the picture (1): a gentle ease, full near the picture. */
    private static final float[] FADE_POSITION = {0f, 0.25f, 0.5f, 0.7f, 0.85f, 1f};
    private static final float[] FADE_ALPHA = {0f, 0.1f, 0.32f, 0.6f, 0.88f, 1f};

    /** Bars inside the video up to this much of its height (or width) a side: 2.76:1 in 16:9 is 18 %. */
    private static final float MAX_BAR = 0.22f;
    /** Thinner than this isn't a bar (a few black lines left by the encoder). */
    private static final float MIN_BAR = 0.006f;

    private String mode = OFF;
    /** 0..1 */
    private float brightness = 0.8f;
    /** 0..1: how far out. */
    private float reach = 0.7f;

    /** The light's picture: small, richer, softened. */
    private final Bitmap soft = Bitmap.createBitmap(SMALL_W, SMALL_H, Bitmap.Config.ARGB_8888);
    private final Bitmap sample = Bitmap.createBitmap(SMALL_W, SMALL_H, Bitmap.Config.ARGB_8888);
    private final Canvas sampleCanvas = new Canvas(sample);
    private final int[] pixels = new int[SMALL_W * SMALL_H];
    private final int[] work = new int[SMALL_W * SMALL_H];
    @Nullable
    private Bitmap mid;
    @Nullable
    private Canvas midCanvas;
    private int[] midPixels;
    private int[] midWork;
    private boolean haveSmooth;
    /** The latest copy as it is (for the reflection, which should follow the picture exactly). */
    @Nullable
    private Bitmap sharp;
    /** The picture's part of {@link #sharp} (without the video's own bars). */
    private final Rect sharpPicture = new Rect();

    /**
     * The video's own black bars at each side (top, bottom, left, right), as a part of its height or
     * width. Each side has its own: many encodes put a few more black rows at the top than at the bottom.
     */
    private static final int TOP = 0;
    private static final int BOTTOM = 1;
    private static final int LEFT = 2;
    private static final int RIGHT = 3;
    private final float[] bar = new float[4];
    private final float[] pendingBar = {-1f, -1f, -1f, -1f};
    private final int[] pendingCount = new int[4];
    /**
     * The largest bars this video has shown in a bright picture with a crisp edge: a bar may always grow
     * back to that, in a dark scene too (a film's bars don't change; before, a bar that shrank for a
     * moment stayed short through every dark scene after, leaving a black band between light and picture).
     */
    private final float[] knownBar = new float[4];
    /** How much larger one side's bar may be than the other's (a dark sky above isn't a bar). */
    private static final float BAR_UNEVEN = 0.03f;
    /** The picture just inside a bar is this bright at least (of 255, on average) for the bar to grow to it. */
    private static final float CRISP = 16f;
    /**
     * In a dark scene: the picture just inside both bars at least this lit, right after pure black, and
     * the two the same size: a film's own bars (a black ceiling and floor of the same height with light
     * right after both is very rare).
     */
    private static final float CRISP_DARK = 10f;
    private boolean barsSeen;
    private long lastDetect;
    private int[] line = new int[0];
    /** The size of the frames the bars were read from (a row of them is a few pixels on screen). */
    private int frameWidth;
    private int frameHeight;
    /** Where the picture's edge may be off by a row of the frame: how far the light goes over it. */
    private float insetX = 1f;
    private float insetY = 1f;

    @Nullable
    private View videoView;
    /** Told when the video's own black bars change: the picture's shape on screen is then different. */
    public interface BarsListener {
        void onBars(float vertical, float horizontal);
    }

    @Nullable
    private BarsListener barsListener;
    /** Watch for bars inside the video even with the light off: the light for another shape may be on. */
    private boolean watchShape;
    private final Paint filter = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint mask = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect src = new Rect();
    private final Rect sampleRect = new Rect(0, 0, SMALL_W, SMALL_H);
    private final RectF dst = new RectF();
    /** The picture on screen (this view's coordinates), without any bars. */
    private final RectF video = new RectF();
    private final RectF clip = new RectF();
    private final int[] location = new int[2];
    private final int[] videoLocation = new int[2];
    private long lastVersion = -1;
    /** When the player last said a video frame was being shown (uptime ms). */
    private volatile long lastVideoFrame;
    private final Runnable copyNow = this::copyNow;
    private boolean bars;
    private boolean looping;
    private final Runnable onFrame = this::onFrame;
    private final Runnable loop = this::loop;
    /** Draws the light (softened by its blur); this view cuts the picture out of it. */
    private final View light;
    private final Paint dither = new Paint();
    private final boolean gpuBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;

    public AmbientLightView(Context context) {
        super(context);
        mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        light = new View(context) {
            @Override
            protected void onDraw(@NonNull Canvas canvas) {
                drawLight(canvas);
            }
        };
        light.setWillNotDraw(false);
        addView(light, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        // A faint noise over the light (only where there's light): breaks up banding in dark gradients
        final Bitmap noise = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        final int[] grain = new int[64 * 64];
        final java.util.Random random = new java.util.Random(7);
        for (int i = 0; i < grain.length; i++) {
            final int g = random.nextInt(256);
            grain[i] = 0xFF000000 | (g << 16) | (g << 8) | g;
        }
        noise.setPixels(grain, 0, 64, 0, 0, 64, 64);
        dither.setShader(new BitmapShader(noise, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
        dither.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
        dither.setAlpha(5);
    }

    /**
     * Another video: the last one's bars are forgotten (kept, they'd put the light over the new picture
     * until its edges brightened, and in a dark film that can be a long while).
     */
    public void resetBars() {
        final boolean had = bar[TOP] + bar[BOTTOM] + bar[LEFT] + bar[RIGHT] > 0;
        for (int side = 0; side < 4; side++) {
            bar[side] = 0f;
            knownBar[side] = 0f;
            pendingBar[side] = -1f;
            pendingCount[side] = 0;
        }
        barsSeen = false;
        if (had && barsListener != null) {
            barsListener.onBars(0f, 0f);
        }
        invalidate();
    }

    public void setBarsListener(@Nullable BarsListener listener) {
        barsListener = listener;
    }

    /** The video's own black bars at the top and bottom, as a part of its height. */
    public float barsVertical() {
        return (bar[TOP] + bar[BOTTOM]) / 2f;
    }

    /** The video's own black bars at the sides, as a part of its width. */
    public float barsHorizontal() {
        return (bar[LEFT] + bar[RIGHT]) / 2f;
    }

    /** The video's surface: where the picture (with any bars it has) is on screen. */
    public void setVideoView(@Nullable View view) {
        videoView = view;
    }

    public void configure(String mode, int brightnessPercent, int reachPercent, boolean watchShape) {
        this.watchShape = watchShape;
        this.mode = mode == null ? OFF : mode;
        // (a perceptual curve: 60 % is clearly there, 100 % is the colours at full strength)
        this.brightness = (float) Math.pow(Math.max(0.05f, Math.min(1f, brightnessPercent / 100f)), 0.6);
        // Over 100 % (up to 200 %): the colours themselves made brighter, for a projector or a TV, where
        // the light falls on a screen that's never black and a dark scene's glow is lost otherwise
        final float gain = Math.max(1f, Math.min(2f, brightnessPercent / 100f));
        filter.setColorFilter(gain > 1.001f ? new android.graphics.ColorMatrixColorFilter(new float[]{
                gain, 0, 0, 0, 0,
                0, gain, 0, 0, 0,
                0, 0, gain, 0, 0,
                0, 0, 0, 1, 0}) : null);
        this.reach = Math.max(0.1f, Math.min(1f, reachPercent / 100f));
        if (OFF.equals(this.mode)) {
            haveSmooth = false;
            sharp = null;
        }
        updateBlur();
        light.invalidate();
        invalidate();
        startLoop();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateBlur();
    }

    /**
     * A real blur over the light: wider than a pixel of the small copy is on screen, so the light is
     * smooth rather than blocky (a little only for the reflection, which should stay a reflection).
     */
    private void updateBlur() {
        if (!gpuBlur) {
            return;
        }
        if (OFF.equals(mode) || getWidth() <= 0) {
            light.setRenderEffect(null);
            return;
        }
        // (the reflection is of a copy at a third of the size: softened enough to hide its jagged edges)
        final float radius = MIRROR.equals(mode) ? getResources().getDisplayMetrics().density * 6f
                : 1.3f * Math.max(getWidth() / (float) SMALL_W, getHeight() / (float) SMALL_H);
        light.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP));
    }

    public boolean isOn() {
        return !OFF.equals(mode);
    }

    /** Light on, or only watching the picture's shape. */
    private boolean active() {
        return isOn() || watchShape;
    }

    // ---- Frames: this view's own loop asks for them, whatever else is on screen

    private void startLoop() {
        if (!looping && active() && isAttachedToWindow()) {
            looping = true;
            postOnAnimation(loop);
        }
    }

    private void loop() {
        if (!active() || !isAttachedToWindow() || getWindowVisibility() != VISIBLE) {
            looping = false;
            return;
        }
        if (!isOn()) {
            // Dark, only watching for bars inside the video: a copy now and then is plenty
            final GlassBackdrop backdrop = GlassBackdrop.current();
            if (backdrop != null) {
                backdrop.addListener(onFrame);
                backdrop.request();
            }
            postOnAnimationDelayed(loop, 500);
            return;
        }
        // While the player reports frames, they drive the copies; otherwise (paused, a seek while
        // paused, tunneled playback, which reports none) copies are asked for here
        final boolean framesReported = SystemClock.uptimeMillis() - lastVideoFrame < 300;
        final GlassBackdrop backdrop = GlassBackdrop.current();
        if (backdrop != null && !framesReported) {
            backdrop.addListener(onFrame);
            backdrop.request();
        }
        postOnAnimationDelayed(loop, framesReported ? 250 : bars || !haveSmooth ? 33 : 500);
    }

    /**
     * From the player, for each video frame about to be shown (on its thread): that frame is copied
     * just after it's on screen, so the light is of the very picture that's showing.
     */
    public void onVideoFrame(long releaseTimeNs) {
        if (!isOn()) {
            return;
        }
        lastVideoFrame = SystemClock.uptimeMillis();
        final long untilShown = (releaseTimeNs - System.nanoTime()) / 1_000_000L;
        postDelayed(copyNow, Math.max(0, Math.min(100, untilShown)) + 2);
    }

    private void copyNow() {
        final GlassBackdrop backdrop = GlassBackdrop.current();
        if (backdrop != null && isOn()) {
            backdrop.addListener(onFrame);
            backdrop.requestFrame();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startLoop();
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(loop);
        removeCallbacks(copyNow);
        looping = false;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE) {
            startLoop();
        }
    }

    private void onFrame() {
        if (!active()) {
            return;
        }
        final GlassBackdrop backdrop = GlassBackdrop.current();
        // (a still standing in for the video, the loading screen, isn't the picture)
        if (backdrop == null || backdrop.isHeld()) {
            return;
        }
        final Bitmap frame = backdrop.frame();
        final long now = SystemClock.uptimeMillis();
        if (frame != null && backdrop.version() != lastVersion) {
            lastVersion = backdrop.version();
            if (now - lastDetect >= 250) {
                lastDetect = now;
                final float oldV = barsVertical();
                final float oldH = barsHorizontal();
                detectBars(frame);
                if ((oldV != barsVertical() || oldH != barsHorizontal()) && barsListener != null) {
                    barsListener.onBars(barsVertical(), barsHorizontal());
                }
            }
            if (!isOn()) {
                return;
            }
            sharp = frame;
            final int w = frame.getWidth();
            final int h = frame.getHeight();
            sharpPicture.set(Math.round(w * bar[LEFT]), Math.round(h * bar[TOP]), w - Math.round(w * bar[RIGHT]),
                    h - Math.round(h * bar[BOTTOM]));
            takeFrame(frame, sharpPicture);
            light.invalidate();
            invalidate();
        }
    }

    // ---- The video's own black bars

    /** Looks for black bars in the frame (rows and columns from its edges that are truly black). */
    private void detectBars(Bitmap frame) {
        final int w = frame.getWidth();
        final int h = frame.getHeight();
        if (w < 32 || h < 32) {
            return;
        }
        frameWidth = w;
        frameHeight = h;
        if (line.length < Math.max(w, h)) {
            line = new int[Math.max(w, h)];
        }
        final int maxRows = (int) (h * MAX_BAR);
        final int maxCols = (int) (w * MAX_BAR);
        int top = 0;
        while (top < maxRows && blackRow(frame, top, w)) {
            top++;
        }
        int bottom = 0;
        while (bottom < maxRows && blackRow(frame, h - 1 - bottom, w)) {
            bottom++;
        }
        int left = 0;
        while (left < maxCols && blackColumn(frame, left, h)) {
            left++;
        }
        int right = 0;
        while (right < maxCols && blackColumn(frame, w - 1 - right, h)) {
            right++;
        }
        // Bars come in pairs, each side its own (encodes often have a few more black rows at the top),
        // but one may be only a little larger than the other: more is a dark sky, not a bar. Black on
        // one side only is no bar at all (a dark sky or floor), and black from both sides as far as bars
        // go says nothing (a dark scene, a fade). Bars only grow in a picture that isn't dark: in a dark
        // scene, black edges are the scene's, and the light would cover it.
        final boolean bright = brightPicture(frame, left, top, w - right, h - bottom);
        // A bar grows only up to a crisp edge: the picture just inside it is clearly lit. A dark ceiling or
        // sky next to a film's bar reads as more bar, and the light would cover it for as long as it
        // stays dark, then jump back: the picture's top would seem to change shape now and then.
        if (top < maxRows || bottom < maxRows) {
            // (to a part of a row: the copy is smaller than the screen, and its first row of picture is
            // partly bar; read as a whole row either way, the light would cover the picture's edge or
            // leave a dark line)
            final float topInside = top + 2 < h ? rowMean(frame, top + 2, w) : 0f;
            final float bottomInside = bottom + 2 < h ? rowMean(frame, h - 3 - bottom, w) : 0f;
            final float topEdge = top < maxRows && top + 2 < h ? top + barPart(rowMean(frame, top, w), topInside) : top;
            final float bottomEdge = bottom < maxRows && bottom + 2 < h
                    ? bottom + barPart(rowMean(frame, h - 1 - bottom, w), bottomInside) : bottom;
            final float pair = Math.min(topEdge, bottomEdge);
            if (pair < h * MIN_BAR) {
                settle(TOP, 0f, bright, false, false, false);
                settle(BOTTOM, 0f, bright, false, false, false);
            } else {
                // (one side a little larger than the other only up to a crisp edge, and only for real bars)
                final float uneven = Math.min(h * BAR_UNEVEN, pair * 0.2f);
                final boolean paired = Math.abs(topEdge - bottomEdge) <= 1f && topInside >= CRISP_DARK && bottomInside >= CRISP_DARK;
                settle(TOP, Math.min(topEdge, pair + uneven) / h, bright && topInside >= CRISP, topEdge > pair + 0.5f,
                        paired, topInside >= CRISP_DARK);
                settle(BOTTOM, Math.min(bottomEdge, pair + uneven) / h, bright && bottomInside >= CRISP, bottomEdge > pair + 0.5f,
                        paired, bottomInside >= CRISP_DARK);
            }
        }
        if (left < maxCols || right < maxCols) {
            final float leftInside = left + 2 < w ? columnMean(frame, left + 2, h) : 0f;
            final float rightInside = right + 2 < w ? columnMean(frame, w - 3 - right, h) : 0f;
            final float leftEdge = left < maxCols && left + 2 < w ? left + barPart(columnMean(frame, left, h), leftInside) : left;
            final float rightEdge = right < maxCols && right + 2 < w
                    ? right + barPart(columnMean(frame, w - 1 - right, h), rightInside) : right;
            final float pair = Math.min(leftEdge, rightEdge);
            if (pair < w * MIN_BAR) {
                settle(LEFT, 0f, bright, false, false, false);
                settle(RIGHT, 0f, bright, false, false, false);
            } else {
                final float uneven = Math.min(w * BAR_UNEVEN, pair * 0.2f);
                final boolean paired = Math.abs(leftEdge - rightEdge) <= 1f && leftInside >= CRISP_DARK && rightInside >= CRISP_DARK;
                settle(LEFT, Math.min(leftEdge, pair + uneven) / w, bright && leftInside >= CRISP, leftEdge > pair + 0.5f,
                        paired, leftInside >= CRISP_DARK);
                settle(RIGHT, Math.min(rightEdge, pair + uneven) / w, bright && rightInside >= CRISP, rightEdge > pair + 0.5f,
                        paired, rightInside >= CRISP_DARK);
            }
        }
        barsSeen = true;
    }

    /**
     * The bar from a new reading: smaller at once (the picture reaches there: never light over it),
     * larger once it has held for about a second (or for the first reading of a video, sooner).
     */
    /**
     * @param uneven the reading is larger than the other side's: a real bar is like that through the
     *               whole film, a black ceiling only for a shot, so it has to hold far longer (~10 s)
     */
    private void settle(int side, float reading, boolean mayGrow, boolean uneven, boolean pairedDark, boolean edge) {
        final float current = bar[side];
        final float value = reading < MIN_BAR ? 0f : reading;
        if (value <= current + 0.004f) {
            pendingBar[side] = -1f;
            if (value < current - 0.004f) {
                bar[side] = value;
            }
            return;
        }
        // In a dark scene, only back to a size this video's bars have had, or to two even bars with
        // light right after both (see CRISP_DARK); otherwise its black edges are no reason for a larger bar
        final boolean known = mayGrow || (edge && value <= knownBar[side] + 0.006f) || (pairedDark && !uneven);
        if (!known) {
            return;
        }
        float pending = pendingBar[side];
        int count = pendingCount[side];
        if (pending >= 0 && Math.abs(value - pending) < 0.008f) {
            count++;
            pending = Math.min(pending, value);
        } else {
            pending = value;
            count = 1;
        }
        // (about 2 s once a video's bars are known, so a passing shot can't move them; 10 s for one side
        // larger than the other)
        final boolean accept = count >= (uneven ? 40 : barsSeen ? 8 : 2);
        pendingBar[side] = accept ? -1f : pending;
        pendingCount[side] = count;
        if (accept) {
            bar[side] = pending;
            if (mayGrow) {
                knownBar[side] = Math.max(knownBar[side], pending);
            }
        }
    }

    /**
     * Whether the picture between the bars found is bright enough to tell bars from a dark scene: its
     * average brightness (on a sparse grid) at least about 5 % of white.
     */
    private static boolean brightPicture(Bitmap frame, int left, int top, int right, int bottom) {
        if (right - left < 8 || bottom - top < 8) {
            return false;
        }
        long sum = 0;
        int count = 0;
        for (int gy = 0; gy < 12; gy++) {
            final int y = top + (bottom - top) * (2 * gy + 1) / 24;
            for (int gx = 0; gx < 16; gx++) {
                final int x = left + (right - left) * (2 * gx + 1) / 32;
                final int c = frame.getPixel(x, y);
                sum += ((c >> 16 & 0xFF) * 54 + (c >> 8 & 0xFF) * 183 + (c & 0xFF) * 19) >> 8;
                count++;
            }
        }
        return sum >= 14L * count;
    }

    /**
     * How much of the first row (or column) of picture is still bar: from how much darker it is than the
     * picture just inside it. 0 when the picture is too dark to tell.
     */
    private static float barPart(float edge, float inside) {
        if (inside < 6f) {
            return 0f;
        }
        return Math.max(0f, Math.min(0.95f, 1f - edge / inside));
    }

    private float rowMean(Bitmap frame, int y, int w) {
        frame.getPixels(line, 0, w, 0, y, w, 1);
        return meanLuma(w);
    }

    private float columnMean(Bitmap frame, int x, int h) {
        frame.getPixels(line, 0, 1, x, 0, 1, h);
        return meanLuma(h);
    }

    private float meanLuma(int count) {
        long sum = 0;
        for (int i = 0; i < count; i++) {
            final int p = line[i];
            sum += (((p >> 16) & 0xFF) * 2 + ((p >> 8) & 0xFF) * 5 + (p & 0xFF)) >> 3;
        }
        return count > 0 ? sum / (float) count : 0f;
    }

    private boolean blackRow(Bitmap frame, int y, int w) {
        frame.getPixels(line, 0, w, 0, y, w, 1);
        return black(w);
    }

    private boolean blackColumn(Bitmap frame, int x, int h) {
        frame.getPixels(line, 0, 1, x, 0, 1, h);
        return black(h);
    }

    /**
     * Video black: no pixel above a trace, and black on average. Bars are encoded pure black (0 with a
     * little noise); the darkest parts of a dark scene still average a few steps above it.
     */
    private boolean black(int count) {
        int sum = 0;
        int n = 0;
        for (int i = 0; i < count; i += 2) {
            final int p = line[i];
            final int luma = (((p >> 16) & 0xFF) * 2 + ((p >> 8) & 0xFF) * 5 + (p & 0xFF)) >> 3;
            if (luma > 16) {
                return false;
            }
            sum += luma;
            n++;
        }
        return n > 0 && sum <= n * 2;
    }

    // ---- The light's colours

    /** The light's picture from this frame alone (nothing kept from earlier ones: no lag). */
    private void takeFrame(Bitmap frame, Rect picture) {
        if (picture.width() <= 0 || picture.height() <= 0) {
            return;
        }
        sampleCanvas.drawBitmap(frame, picture, sampleRect, filter);
        sample.getPixels(pixels, 0, SMALL_W, 0, 0, SMALL_W, SMALL_H);
        for (int i = 0; i < pixels.length; i++) {
            final int p = pixels[i];
            // A little richer than the picture: light reads paler than the picture beside it
            final float r = (p >> 16) & 0xFF;
            final float g = (p >> 8) & 0xFF;
            final float b = p & 0xFF;
            final float l = 0.2126f * r + 0.7152f * g + 0.0722f * b;
            pixels[i] = 0xFF000000 | (clamp(l + (r - l) * 1.3f) << 16) | (clamp(l + (g - l) * 1.3f) << 8)
                    | clamp(l + (b - l) * 1.3f);
        }
        haveSmooth = true;
        // Softened (the real blur does the rest; before Android 12, a larger softened copy does)
        boxBlur(pixels, work, SMALL_W, SMALL_H, 2);
        boxBlur(pixels, work, SMALL_W, SMALL_H, 1);
        soft.setPixels(pixels, 0, SMALL_W, 0, 0, SMALL_W, SMALL_H);
        if (!gpuBlur) {
            if (mid == null) {
                mid = Bitmap.createBitmap(MID_W, MID_H, Bitmap.Config.ARGB_8888);
                midCanvas = new Canvas(mid);
                midPixels = new int[MID_W * MID_H];
                midWork = new int[MID_W * MID_H];
            }
            src.set(0, 0, SMALL_W, SMALL_H);
            midCanvas.drawBitmap(soft, src, new Rect(0, 0, MID_W, MID_H), filter);
            mid.getPixels(midPixels, 0, MID_W, 0, 0, MID_W, MID_H);
            boxBlur(midPixels, midWork, MID_W, MID_H, 3);
            boxBlur(midPixels, midWork, MID_W, MID_H, 3);
            mid.setPixels(midPixels, 0, MID_W, 0, 0, MID_W, MID_H);
        }
    }

    /** The light's picture to draw: the small copy (blurred on screen), or the larger softened one. */
    private Bitmap lightPicture() {
        return !gpuBlur && mid != null ? mid : soft;
    }

    private static int clamp(float value) {
        return value <= 0 ? 0 : value >= 255 ? 255 : (int) value;
    }

    /** A box blur of {@code radius} across and then down, in place (edges repeated). */
    private static void boxBlur(int[] image, int[] temp, int width, int height, int radius) {
        final int span = radius * 2 + 1;
        for (int y = 0; y < height; y++) {
            final int row = y * width;
            for (int x = 0; x < width; x++) {
                int r = 0;
                int g = 0;
                int b = 0;
                for (int d = -radius; d <= radius; d++) {
                    final int p = image[row + Math.max(0, Math.min(width - 1, x + d))];
                    r += (p >> 16) & 0xFF;
                    g += (p >> 8) & 0xFF;
                    b += p & 0xFF;
                }
                temp[row + x] = 0xFF000000 | ((r / span) << 16) | ((g / span) << 8) | (b / span);
            }
        }
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                int r = 0;
                int g = 0;
                int b = 0;
                for (int d = -radius; d <= radius; d++) {
                    final int p = temp[Math.max(0, Math.min(height - 1, y + d)) * width + x];
                    r += (p >> 16) & 0xFF;
                    g += (p >> 8) & 0xFF;
                    b += p & 0xFF;
                }
                image[y * width + x] = 0xFF000000 | ((r / span) << 16) | ((g / span) << 8) | (b / span);
            }
        }
    }

    // ---- Drawing

    /** Where the picture is in this view, without bars; false when there's no video to light around. */
    private boolean findPicture() {
        final View view = videoView;
        if (view != null && view.isAttachedToWindow() && view.getWidth() > 0 && view.getHeight() > 0) {
            // (the zoom scales the surface: its corner moves, and its size is scaled)
            view.getLocationOnScreen(videoLocation);
            getLocationOnScreen(location);
            final float width = view.getWidth() * view.getScaleX();
            final float height = view.getHeight() * view.getScaleY();
            final float left = videoLocation[0] - location[0];
            final float top = videoLocation[1] - location[1];
            video.set(left + width * bar[LEFT], top + height * bar[TOP], left + width * (1 - bar[RIGHT]),
                    top + height * (1 - bar[BOTTOM]));
            setInsets(width, height);
            return video.width() > 0 && video.height() > 0;
        }
        final GlassBackdrop backdrop = GlassBackdrop.current();
        if (backdrop == null || backdrop.surfaceWidth() <= 0) {
            return false;
        }
        getLocationOnScreen(location);
        final float left = backdrop.surfaceLeft() - location[0];
        final float top = backdrop.surfaceTop() - location[1];
        final float width = backdrop.surfaceWidth();
        final float height = backdrop.surfaceHeight();
        video.set(left + width * bar[LEFT], top + height * bar[TOP], left + width * (1 - bar[RIGHT]),
                top + height * (1 - bar[BOTTOM]));
        setInsets(width, height);
        return true;
    }

    /**
     * Bars inside the video are read to a part of a row of the smaller copy (see barPart), so the light
     * meets the picture's edge: it goes over it by a pixel only, to close the seam, not over a band of it.
     */
    private void setInsets(float surfaceWidth, float surfaceHeight) {
        insetX = 1f;
        insetY = 1f;
    }

    /** The light layer, with the picture cut out of it (after its blur, so none spills onto the picture). */
    @Override
    protected void dispatchDraw(@NonNull Canvas canvas) {
        bars = false;
        if (!isOn() || !haveSmooth || !findPicture()) {
            return;
        }
        barLeft = Math.max(0, video.left);
        barTop = Math.max(0, video.top);
        barRight = Math.max(0, getWidth() - video.right);
        barBottom = Math.max(0, getHeight() - video.bottom);
        bars = barLeft > 2 || barTop > 2 || barRight > 2 || barBottom > 2;
        if (!bars) {
            return;
        }
        if (!video.equals(drawnVideo)) {
            // (the picture moved or changed size: the light follows it)
            drawnVideo.set(video);
            light.invalidate();
        }
        // Never on the picture: from its very edge outwards (a little over it, so no dark seam shows)
        final int save = canvas.save();
        clip.set(video.left + insetX, video.top + insetY, video.right - insetX, video.bottom - insetY);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            canvas.clipOutRect(clip);
        } else {
            canvas.clipRect(clip, Region.Op.DIFFERENCE);
        }
        final int layer = canvas.saveLayer(0, 0, getWidth(), getHeight(), null);
        super.dispatchDraw(canvas);
        canvas.drawRect(0, 0, getWidth(), getHeight(), dither);
        canvas.restoreToCount(layer);
        canvas.restoreToCount(save);
    }

    private final RectF drawnVideo = new RectF();
    private float barLeft;
    private float barTop;
    private float barRight;
    private float barBottom;

    /** In the light layer: the light, under the picture too (so the blur meets its edge in its colours). */
    private void drawLight(Canvas canvas) {
        if (!isOn() || !haveSmooth || !bars) {
            return;
        }
        final float left = barLeft;
        final float top = barTop;
        final float right = barRight;
        final float bottom = barBottom;
        final int save = canvas.save();
        switch (mode) {
            case CINEMA:
                drawCinema(canvas);
                break;
            case ECHO:
                drawEcho(canvas);
                break;
            case MIRROR:
                drawMirror(canvas, left, top, right, bottom);
                break;
            default:
                drawGlow(canvas, left, top, right, bottom);
                break;
        }
        canvas.restoreToCount(save);
        filter.setAlpha(255);
    }

    /**
     * The picture's colours carried out from its edges: the soft copy stretched over the picture and
     * out as far as the reach, so each side gets the colours of the edge beside it, fading out.
     */
    private void drawGlow(Canvas canvas, float left, float top, float right, float bottom) {
        dst.set(video.left - (left > 2 ? left * reach : 0), video.top - (top > 2 ? top * reach : 0),
                video.right + (right > 2 ? right * reach : 0), video.bottom + (bottom > 2 ? bottom * reach : 0));
        final int save = canvas.saveLayer(dst, null);
        filter.setAlpha(Math.round(255 * brightness));
        final Bitmap picture = lightPicture();
        src.set(0, 0, picture.getWidth(), picture.getHeight());
        canvas.drawBitmap(picture, src, dst, filter);
        fadeOutside(canvas, dst, video);
        canvas.restoreToCount(save);
    }

    /** The whole scene, softened and larger, around the picture, fading out towards its edges. */
    private void drawCinema(Canvas canvas) {
        final float scale = 1.15f + 0.45f * reach;
        dst.set(video.centerX() - video.width() * scale / 2, video.centerY() - video.height() * scale / 2,
                video.centerX() + video.width() * scale / 2, video.centerY() + video.height() * scale / 2);
        final int save = canvas.saveLayer(dst, null);
        filter.setAlpha(Math.round(255 * brightness * 0.85f));
        final Bitmap picture = lightPicture();
        src.set(0, 0, picture.getWidth(), picture.getHeight());
        canvas.drawBitmap(picture, src, dst, filter);
        fadeOutside(canvas, dst, video);
        canvas.restoreToCount(save);
    }

    /** The picture rippling outwards: larger copies, each fainter. */
    private void drawEcho(Canvas canvas) {
        final Bitmap picture = lightPicture();
        src.set(0, 0, picture.getWidth(), picture.getHeight());
        final int rings = 4;
        final int base = Math.round(255 * brightness);
        for (int i = rings; i >= 1; i--) {
            final float s = 1f + i * 0.14f * (0.4f + reach);
            dst.set(video.centerX() - video.width() * s / 2, video.centerY() - video.height() * s / 2,
                    video.centerX() + video.width() * s / 2, video.centerY() + video.height() * s / 2);
            filter.setAlpha(Math.round(base * (1f - (i - 1) / (float) rings) * 0.8f));
            canvas.drawBitmap(picture, src, dst, filter);
        }
    }

    /** The picture reflected out from its edges, as on glass: mirrored at each edge, darker, fading away. */
    private void drawMirror(Canvas canvas, float left, float top, float right, float bottom) {
        final Bitmap frame = sharp;
        final boolean useSharp = frame != null && !frame.isRecycled() && sharpPicture.width() > 0 && sharpPicture.height() > 0;
        final Bitmap picture = useSharp ? frame : soft;
        if (useSharp) {
            src.set(sharpPicture);
        } else {
            src.set(0, 0, SMALL_W, SMALL_H);
        }
        // The picture itself under the picture (cut out after the blur): the reflection's softening
        // meets the edge in the picture's colours, not in nothing (which showed as a dark line)
        filter.setAlpha(255);
        canvas.drawBitmap(picture, src, video, filter);
        filter.setAlpha(Math.round(255 * brightness * 0.8f));
        // side: 0 left, 1 top, 2 right, 3 bottom
        for (int side = 0; side < 4; side++) {
            final float space = side == 0 ? left : side == 1 ? top : side == 2 ? right : bottom;
            if (space <= 2) {
                continue;
            }
            final float reachPx = space * reach;
            final float l = side == 0 ? video.left - reachPx : side == 2 ? video.right : video.left;
            final float t = side == 1 ? video.top - reachPx : side == 3 ? video.bottom : video.top;
            final float r = side == 0 ? video.left : side == 2 ? video.right + reachPx : video.right;
            final float b = side == 1 ? video.top : side == 3 ? video.bottom + reachPx : video.bottom;
            final int save = canvas.saveLayer(l, t, r, b, null);
            canvas.save();
            // Flipped about the edge, so the picture's edge meets its reflection
            if (side == 0) {
                canvas.scale(-1f, 1f, video.left, 0);
            } else if (side == 2) {
                canvas.scale(-1f, 1f, video.right, 0);
            } else if (side == 1) {
                canvas.scale(1f, -1f, 0, video.top);
            } else {
                canvas.scale(1f, -1f, 0, video.bottom);
            }
            canvas.drawBitmap(picture, src, video, filter);
            canvas.restore();
            fadeAway(canvas, l, t, r, b, side);
            canvas.restoreToCount(save);
        }
    }

    /**
     * Fades what's drawn in {@code outer} out from {@code inner} (the picture) to {@code outer}'s
     * edges, across and down (the two multiply, so the corners fade both ways).
     */
    private void fadeOutside(Canvas canvas, RectF outer, RectF inner) {
        final float width = outer.width();
        final float height = outer.height();
        if (width <= 0 || height <= 0) {
            return;
        }
        final float leftBand = Math.max(0, inner.left - outer.left);
        final float rightBand = Math.max(0, outer.right - inner.right);
        if (leftBand > 1 || rightBand > 1) {
            mask.setShader(fadeGradient(outer.left, outer.top, outer.right, outer.top, width, leftBand, rightBand));
            canvas.drawRect(outer, mask);
        }
        final float topBand = Math.max(0, inner.top - outer.top);
        final float bottomBand = Math.max(0, outer.bottom - inner.bottom);
        if (topBand > 1 || bottomBand > 1) {
            mask.setShader(fadeGradient(outer.left, outer.top, outer.left, outer.bottom, height, topBand, bottomBand));
            canvas.drawRect(outer, mask);
        }
        mask.setShader(null);
    }

    /** Clear at both ends, solid between the bands, easing in over {@code startBand} and out over {@code endBand}. */
    private static LinearGradient fadeGradient(float x0, float y0, float x1, float y1, float length,
                                               float startBand, float endBand) {
        final int n = FADE_POSITION.length;
        final int[] colors = new int[n * 2];
        final float[] positions = new float[n * 2];
        for (int i = 0; i < n; i++) {
            positions[i] = startBand > 1 ? FADE_POSITION[i] * startBand / length : 0f;
            colors[i] = startBand > 1 ? alphaBlack(FADE_ALPHA[i]) : Color.BLACK;
            final int k = n - 1 - i;
            positions[n + i] = endBand > 1 ? 1f - FADE_POSITION[k] * endBand / length : 1f;
            colors[n + i] = endBand > 1 ? alphaBlack(FADE_ALPHA[k]) : Color.BLACK;
        }
        // (kept in order where the bands meet)
        for (int i = 1; i < positions.length; i++) {
            positions[i] = Math.max(positions[i], positions[i - 1]);
        }
        return new LinearGradient(x0, y0, x1, y1, colors, positions, Shader.TileMode.CLAMP);
    }

    private static int alphaBlack(float alpha) {
        return Math.round(alpha * 255) << 24;
    }

    /** A reflection's fade: strongest at the picture's edge (0 left, 1 top, 2 right, 3 bottom), gone at the reach. */
    private void fadeAway(Canvas canvas, float l, float t, float r, float b, int side) {
        final float x0 = side == 0 ? r : l;
        final float y0 = side == 1 ? b : t;
        final float x1 = side == 0 ? l : side == 2 ? r : l;
        final float y1 = side == 1 ? t : side == 3 ? b : t;
        mask.setShader(new LinearGradient(x0, y0, x1, y1, new int[]{Color.BLACK, 0x66000000, Color.TRANSPARENT},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(l, t, r, b, mask);
        mask.setShader(null);
    }

    @Nullable
    public static String normalise(@Nullable String mode) {
        if (GLOW.equals(mode) || CINEMA.equals(mode) || ECHO.equals(mode) || MIRROR.equals(mode)) {
            return mode;
        }
        return OFF;
    }
}
