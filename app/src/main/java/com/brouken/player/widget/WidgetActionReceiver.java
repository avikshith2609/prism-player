package com.brouken.player.widget;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** A widget's button: previous, play/pause, next, or back and forward 10 seconds. */
public class WidgetActionReceiver extends BroadcastReceiver {

    static final String ACTION_PREFIX = "com.brouken.player.widget.";
    static final String EXTRA_PACKAGE = "package";

    @Override
    public void onReceive(Context context, Intent intent) {
        final String action = intent.getAction();
        if (action == null || !action.startsWith(ACTION_PREFIX)) {
            return;
        }
        final PendingResult pending = goAsync();
        final Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                MediaSessions.control(app, intent.getStringExtra(EXTRA_PACKAGE), action.substring(ACTION_PREFIX.length()));
            } catch (RuntimeException ignored) {
            } finally {
                // (the app tells its new state, and the widgets follow; this is in case it doesn't)
                PrismWidgets.refreshMediaSoon(app);
                pending.finish();
            }
        }, "WidgetAction").start();
    }
}
