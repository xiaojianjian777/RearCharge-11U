package com.tgwgroup.MiRearScreenSwitcher;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

final class TemperatureNotifications {
    static final String CHANNEL = "battery_temperature";
    private static final int ALERT_ID = 1002, TEST_ID = 1003;
    static void createChannel(Context context) {
        if (android.os.Build.VERSION.SDK_INT < 26) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL,
                context.getString(R.string.temperature_channel), NotificationManager.IMPORTANCE_HIGH);
        channel.enableVibration(true);
        context.getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }
    static boolean allowed(Context context) {
        createChannel(context);
        if (android.os.Build.VERSION.SDK_INT < 26) return NotificationManagerCompat.from(context).areNotificationsEnabled();
        NotificationChannel channel = context.getSystemService(NotificationManager.class).getNotificationChannel(CHANNEL);
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
                && channel != null && channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }
    static boolean post(Context context, double temperature, boolean test) {
        if (!allowed(context)) return false;
        PendingIntent open = PendingIntent.getActivity(context, 2, new Intent(context, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_charge_monochrome).setContentIntent(open)
                .setContentTitle(context.getString(test ? R.string.temperature_test_title : R.string.temperature_alert_title))
                .setPriority(NotificationCompat.PRIORITY_HIGH).setDefaults(android.app.Notification.DEFAULT_ALL)
                .setContentText(test ? context.getString(R.string.temperature_test_body)
                        : context.getString(R.string.temperature_alert_body, temperature))
                .setCategory(NotificationCompat.CATEGORY_STATUS).setAutoCancel(true).setOnlyAlertOnce(!test);
        if (test) builder.setTimeoutAfter(10000);
        try { NotificationManagerCompat.from(context).notify(test ? TEST_ID : ALERT_ID, builder.build()); return true; }
        catch (SecurityException denied) { return false; }
    }
    static void cancel(Context context) { NotificationManagerCompat.from(context).cancel(ALERT_ID); }
}
