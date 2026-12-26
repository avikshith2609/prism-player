package com.brouken.player.widget;

import android.service.notification.NotificationListenerService;

/**
 * Only there so that Android lets Prism Player see the media sessions of other apps, for the widgets
 * (Notification access). It reads no notification.
 */
public class MediaListener extends NotificationListenerService {

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        MediaSessions.start(this);
        PrismWidgets.refreshMediaSoon(this);
    }

    @Override
    public void onListenerDisconnected() {
        MediaSessions.stop(this);
        PrismWidgets.refreshMediaSoon(this);
        super.onListenerDisconnected();
    }
}
