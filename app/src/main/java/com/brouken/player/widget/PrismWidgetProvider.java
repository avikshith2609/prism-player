package com.brouken.player.widget;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;

/** Draws a kind of Prism Player widget when the home screen asks (added, resized, the device turned). */
abstract class PrismWidgetProvider extends AppWidgetProvider {

    private final int kind;

    PrismWidgetProvider(int kind) {
        this.kind = kind;
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] widgetIds) {
        update(context, widgetIds);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int widgetId, Bundle newOptions) {
        update(context, new int[]{widgetId});
    }

    @Override
    public void onEnabled(Context context) {
        // (following what's playing again, if Android stopped the listener while there was no widget)
        if (MediaSessions.hasAccess(context)) {
            try {
                NotificationListenerService.requestRebind(MediaSessions.listener(context));
            } catch (RuntimeException ignored) {
            }
        }
    }

    @Override
    public void onDeleted(Context context, int[] widgetIds) {
        WidgetLook.forget(context, widgetIds);
    }

    private void update(Context context, int[] widgetIds) {
        final PendingResult pending = goAsync();
        PrismWidgets.update(context, kind, widgetIds, pending::finish);
    }
}
