package com.brouken.player.widget;

import android.graphics.Bitmap;

import androidx.annotation.Nullable;

/**
 * A recent frame of the video playing in Prism Player (its own media session has no picture), for the video
 * widget, as for YouTube's thumbnail.
 */
public final class LiveFrame {

    @Nullable
    private static volatile Bitmap frame;

    private LiveFrame() {
    }

    public static void set(@Nullable Bitmap bitmap) {
        frame = bitmap;
    }

    @Nullable
    public static Bitmap get() {
        final Bitmap bitmap = frame;
        return bitmap != null && !bitmap.isRecycled() ? bitmap : null;
    }
}
