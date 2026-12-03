package com.tgwgroup.MiRearScreenSwitcher;

import android.app.Notification;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.HashMap;
import java.util.Map;

/**
 * 拿「通知使用权」的监听器：有了它才能调用 MediaSessionManager.getActiveSessions()。
 *
 * <p>另外顺手记下媒体类通知的正文（android.text）。像小米音乐开了桌面歌词后，
 * 歌名会被当前歌词行顶掉，元数据里查不到真歌名，只有通知里还写着「歌名-歌手-专辑」。
 * 只保留媒体通知（category=transport / MediaStyle）的标题与正文，其它通知一概不读。</p>
 */
public class RearLyricListener extends NotificationListenerService {
    private static final Map<String, String[]> MEDIA = new HashMap<>();
    private static final String[] EMPTY = {"", ""};

    static synchronized void remember(String pkg, String title, String text) {
        if (pkg == null) return;
        MEDIA.put(pkg, new String[]{title == null ? "" : title, text == null ? "" : text});
    }

    /** 返回 {通知标题, 通知正文}；正文通常是「歌名-歌手-专辑」。 */
    static synchronized String[] media(String pkg) {
        String[] value = pkg == null ? null : MEDIA.get(pkg);
        return value == null ? EMPTY : value;
    }

    @Override public void onListenerConnected() {
        super.onListenerConnected();
        refreshActive();
        RearLyricService.onListenerChanged();
    }

    @Override public void onListenerDisconnected() {
        super.onListenerDisconnected();
        RearLyricService.onListenerChanged();
    }

    @Override public void onNotificationPosted(StatusBarNotification sbn) {
        record(sbn);
    }

    @Override public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn == null) return;
        synchronized (RearLyricListener.class) {
            MEDIA.remove(sbn.getPackageName());
        }
    }

    private void refreshActive() {
        try {
            StatusBarNotification[] active = getActiveNotifications();
            if (active == null) return;
            for (StatusBarNotification sbn : active) record(sbn);
        } catch (Exception ignored) {
            // 没权限时会抛，交给上层重授权提示。
        }
    }

    private void record(StatusBarNotification sbn) {
        if (sbn == null) return;
        Notification notification = sbn.getNotification();
        if (notification == null) return;
        Bundle extras = notification.extras;
        if (extras == null) return;
        boolean media = Notification.CATEGORY_TRANSPORT.equals(notification.category)
                || extras.getString(Notification.EXTRA_TEMPLATE) != null
                && extras.getString(Notification.EXTRA_TEMPLATE).contains("MediaStyle");
        if (!media) return;
        remember(sbn.getPackageName(),
                extras.getString(Notification.EXTRA_TITLE, ""),
                extras.getString(Notification.EXTRA_TEXT, ""));
    }
}
