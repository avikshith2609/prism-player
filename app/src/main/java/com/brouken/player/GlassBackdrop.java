package com.brouken.player;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.PixelCopy;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;

/**
 * What the glass sees: the video, copied from its SurfaceView (PixelCopy) at a third of its size, so
 * that the glass controls can bend and blur the picture behind them like Apple's Liquid Glass. The
 * player's own views can't see the video (it's drawn on a surface of its own), hence the copy.
 * <p>
 * Copies are made only while some glass is being drawn (each draw asks for the next frame), at most
 * about 30 a second: when the controls hide, the copying stops by itself.
 */
public final class GlassBackdrop {

    private static long intervalMs = 33;
    private static int scale = 3;

    /** TV boxes: smaller copies, 20 a second (their GPUs are slower, and the screen is far away). */
    public static void setLowPower(boolean lowPower) {
        intervalMs = lowPower ? 50 : 33;
        scale = lowPower ? 4 : 3;
    }

    @Nullable
    private static GlassBackdrop current;

    /** The backdrop of the visible player, or null. */
    @Nullable
    public static GlassBackdrop current() {
        return current;
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayList<WeakReference<Runnable>> listeners = new ArrayList<>();
    private final Bitmap[] buffers = new Bitmap[3];
    @Nullable
    private SurfaceView surface;
    @Nullable
    private Bitmap frame;
    private int next;
    private boolean pending;
    private long lastCopy;
    /**
     * The video has drawn a frame on its surface since the surface was made (or the app came back): until
     * then a copy is black (the surface is cleared as the player sets it up), so none is made and the
     * glass keeps the picture it has.
     */
    private volatile boolean videoShown;
    /** When glass last asked for a copy: a copy that fails is tried again only while glass is asking. */
    private long lastAsked;
    private long version;
    /** Bumped when the copies go out of date, so that a copy made before can't come back. */
    private int generation;
    /**
     * What a picture standing in for the video belongs to (the frame it was left on while it starts
     * again, the loading screen), or null.
     */
    @Nullable
    private Object holder;
    private boolean held;
    /** Where the copied surface was on screen, and its size, when the frame was copied. */
    private final int[] surfaceOnScreen = new int[2];
    private int surfaceWidth;
    private int surfaceHeight;

    public static GlassBackdrop attach(@Nullable View surfaceView) {
        final GlassBackdrop backdrop = current != null ? current : new GlassBackdrop();
        backdrop.surface = surfaceView instanceof SurfaceView ? (SurfaceView) surfaceView : null;
        if (backdrop.surface != null) {
            // When the video's surface goes (the app leaves the screen), its last copy is out of date:
            // the glass is drawn without it until the video shows again
            backdrop.surface.getHolder().addCallback(new SurfaceHolder.Callback() {
                @Override
                public void surfaceCreated(SurfaceHolder holder) {
                }

                @Override
                public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
                }

                @Override
                public void surfaceDestroyed(SurfaceHolder holder) {
                    backdrop.retire();
                }
            });
        }
        current = backdrop;
        return backdrop;
    }

    /**
     * The video's surface is going (the app leaves the screen): copies being made are dropped, but the
     * last picture stays, as it's the frame the video was left on and comes back on. Before, it was
     * forgotten, and coming back the glass was black until the video was playing again.
     */
    public void retire() {
        videoShown = false;
        generation++;
        held = false;
        holder = null;
        pending = false;
        handler.removeCallbacksAndMessages(null);
        version++;
        notifyListeners();
    }

    /** Whether the video has drawn on its surface yet (see {@link #videoFrameShown()}); any thread. */
    public boolean isVideoShown() {
        return videoShown;
    }

    /** (main thread) A frame of the video is on screen: copies can be made from here. */
    public void videoFrameShown() {
        if (videoShown) {
            return;
        }
        videoShown = true;
        request();
    }

    /** Forgets the last copy (the video is gone or about to change); the glass is drawn without it. */
    public void clear() {
        generation++;
        held = false;
        holder = null;
        frame = null;
        version++;
        notifyListeners();
    }

    /**
     * Shows {@code still} (a copy of the whole video surface) to the glass instead of the video, which
     * isn't drawing yet: the glass then matches the picture on screen. {@link #release(Object)} goes back.
     */
    public void hold(Object owner, Bitmap still) {
        final SurfaceView view = surface;
        if (view != null && view.getWidth() > 0 && view.getHeight() > 0) {
            final int[] location = new int[2];
            view.getLocationOnScreen(location);
            hold(owner, still, location[0], location[1], view.getWidth(), view.getHeight());
        } else {
            // (not laid out again yet, coming back: where the video was)
            hold(owner, still, surfaceOnScreen[0], surfaceOnScreen[1], surfaceWidth, surfaceHeight);
        }
    }

    /** Like {@link #hold(Object, Bitmap)}, for a picture of what's on screen in the given rectangle. */
    public void hold(Object owner, Bitmap still, int left, int top, int width, int height) {
        if (width <= 0 || height <= 0) {
            return;
        }
        generation++;
        held = true;
        holder = owner;
        surfaceOnScreen[0] = left;
        surfaceOnScreen[1] = top;
        surfaceWidth = width;
        surfaceHeight = height;
        frame = still;
        version++;
        notifyListeners();
    }

    /** The picture of {@code owner} is no longer on screen: copy the video again. */
    public void release(Object owner) {
        if (!held || holder != owner) {
            return;
        }
        held = false;
        holder = null;
        request();
    }

    /** A still stands in for the video (the loading screen, a reload): not the video's own picture. */
    public boolean isHeld() {
        return held;
    }

    public boolean isHeldBy(Object owner) {
        return held && holder == owner;
    }

    private void notifyListeners() {
        final Iterator<WeakReference<Runnable>> it = listeners.iterator();
        while (it.hasNext()) {
            final Runnable listener = it.next().get();
            if (listener == null) {
                it.remove();
            } else {
                listener.run();
            }
        }
    }

    public static void detach() {
        if (current != null) {
            current.surface = null;
            current.frame = null;
            for (int i = 0; i < current.buffers.length; i++) {
                current.buffers[i] = null;
            }
        }
        current = null;
    }

    /** The video is on a SurfaceView that can be copied (not a TextureView). */
    public boolean hasSurface() {
        return surface != null;
    }

    /** The latest copy, or null when there's none (no video yet, or copying isn't possible). */
    @Nullable
    public Bitmap frame() {
        return frame;
    }

    public long version() {
        return version;
    }

    public int surfaceLeft() {
        return surfaceOnScreen[0];
    }

    public int surfaceTop() {
        return surfaceOnScreen[1];
    }

    public int surfaceWidth() {
        return surfaceWidth;
    }

    public int surfaceHeight() {
        return surfaceHeight;
    }

    /** Called back (main thread) with each new frame. */
    public void addListener(Runnable listener) {
        for (WeakReference<Runnable> reference : listeners) {
            if (reference.get() == listener) {
                return;
            }
        }
        listeners.add(new WeakReference<>(listener));
    }

    /** Asks for a fresh copy soon: glass is being drawn. */
    /**
     * A copy as soon as can be, without the usual pacing (for each new video frame, for the ambient
     * light); still one at a time, and no more than about 30 a second on a low-power device.
     */
    public void requestFrame() {
        if (pending || held || (intervalMs > 33 && SystemClock.uptimeMillis() - lastCopy < 30)) {
            return;
        }
        pending = true;
        handler.post(this::copy);
    }

    public void request() {
        lastAsked = SystemClock.uptimeMillis();
        if (pending || held) {
            return;
        }
        final long wait = intervalMs - (SystemClock.uptimeMillis() - lastCopy);
        pending = true;
        if (wait > 0) {
            handler.postDelayed(this::copy, wait);
        } else {
            handler.post(this::copy);
        }
    }

    private void copy() {
        final SurfaceView view = surface;
        if (held || !videoShown) {
            // (the video frame to come asks again)
            pending = false;
            return;
        }
        if (view == null || !view.isAttachedToWindow() || view.getWidth() <= 0 || view.getHeight() <= 0
                || view.getHolder().getSurface() == null || !view.getHolder().getSurface().isValid()) {
            pending = false;
            retryIfAsked();
            return;
        }
        final int width = Math.max(16, view.getWidth() / scale);
        final int height = Math.max(16, view.getHeight() / scale);
        Bitmap target = buffers[next];
        if (target == null || target.getWidth() != width || target.getHeight() != height) {
            try {
                target = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            } catch (OutOfMemoryError e) {
                pending = false;
                return;
            }
            buffers[next] = target;
        }
        final Bitmap destination = target;
        final int[] location = new int[2];
        view.getLocationOnScreen(location);
        final int viewWidth = view.getWidth();
        final int viewHeight = view.getHeight();
        final int copyGeneration = generation;
        try {
            PixelCopy.request(view, destination, result -> {
                pending = false;
                lastCopy = SystemClock.uptimeMillis();
                if (result != PixelCopy.SUCCESS || surface == null || held || copyGeneration != generation) {
                    if (result != PixelCopy.SUCCESS) {
                        retryIfAsked();
                    }
                    return;
                }
                frame = destination;
                next = (next + 1) % buffers.length;
                surfaceOnScreen[0] = location[0];
                surfaceOnScreen[1] = location[1];
                surfaceWidth = viewWidth;
                surfaceHeight = viewHeight;
                version++;
                notifyListeners();
            }, handler);
        } catch (IllegalArgumentException e) {
            pending = false;
            retryIfAsked();
        }
    }

    /**
     * A copy that couldn't be made (the surface not there yet, or nothing drawn on it yet, coming back
     * to the app) is tried again shortly while glass is on screen and asking: the glass is only drawn
     * again when something changes, so otherwise it kept its old (or no) picture until the controls
     * changed by chance.
     */
    private void retryIfAsked() {
        if (!held && SystemClock.uptimeMillis() - lastAsked < 1500) {
            handler.postDelayed(this::request, 100);
        }
    }
}
