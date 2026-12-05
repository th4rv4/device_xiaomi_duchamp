/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.turbocharging;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

import com.xiaomi.settings.PartsActivity;
import com.xiaomi.settings.R;
import com.xiaomi.settings.utils.ChangeToast;

/**
 * Ongoing notification while bypass charging is on, like the touch boost one. Shown and
 * cleared from ChargeController.setBypass, so the page, the tile, per-app bypass and the
 * unplug handler all keep it in sync.
 */
public final class BypassNotification {
    private static final String CHANNEL_ID = "bypass_charging_channel";
    private static final int NOTIFICATION_ID = 4;

    private BypassNotification() {}

    /** Shows the notification, naming the app when per-app bypass turned it on. */
    public static void show(Context context, String forPackage) {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null) return;
        nm.createNotificationChannel(new NotificationChannel(CHANNEL_ID,
                context.getString(R.string.bypass_notification_channel),
                NotificationManager.IMPORTANCE_LOW));

        String text = forPackage != null
                ? context.getString(R.string.bypass_notification_text_app, appLabel(context, forPackage))
                : context.getString(R.string.bypass_notification_text);

        PendingIntent open = PendingIntent.getActivity(context, 0,
                new Intent(context, PartsActivity.class)
                        .putExtra(PartsActivity.EXTRA_OPEN_TAB, PartsActivity.TAB_CHARGING)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent turnOff = PendingIntent.getBroadcast(context, 0,
                new Intent(context, OffReceiver.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Notification notification = new Notification.Builder(context, CHANNEL_ID)
                .setContentTitle(context.getString(R.string.bypass_notification_title))
                .setContentText(text)
                .setSmallIcon(R.drawable.ic_bypass_charging_tile)
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null,
                        context.getString(R.string.bypass_notification_turn_off), turnOff).build())
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setFlag(Notification.FLAG_NO_CLEAR, true)
                .build();
        nm.notify(NOTIFICATION_ID, notification);
    }

    public static void cancel(Context context) {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(NOTIFICATION_ID);
    }

    private static CharSequence appLabel(Context context, String packageName) {
        try {
            PackageManager pm = context.getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0));
        } catch (PackageManager.NameNotFoundException e) {
            return packageName;
        }
    }

    /**
     * "Turn Off" action. Per-app bypass sees this as a manual turn-off and keeps bypass off
     * for that app until the charger is unplugged.
     */
    public static class OffReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            ChargeController.setBypass(context, false);
            ChangeToast.bypass(context, false);
        }
    }
}
