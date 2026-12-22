package com.hingehome.launcher;

import android.service.notification.NotificationListenerService;

/**
 * Android only lets an app see what is playing if it is on the notification access list, so this has to exist.
 * It does nothing with notifications: every kind is switched off for it in the manifest.
 */
public class MediaAccess extends NotificationListenerService {
    @Override public void onListenerConnected() { Hub.ui.post(Media::check); }
    @Override public void onListenerDisconnected() { Hub.ui.post(Media::check); }
}
