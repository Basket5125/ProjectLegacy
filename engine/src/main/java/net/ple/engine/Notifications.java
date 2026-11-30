package net.ple.engine;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import java.lang.reflect.Method;

/** Notification construction that works from API 9 (no Support Library, ADR-0001). */
public final class Notifications {

    public static final int ONGOING_ID = 1;
    private static final int ALERT_ID = 2;

    private Notifications() {
    }

    @SuppressWarnings("deprecation")
    public static Notification build(Context context, String title, String text, boolean ongoing) {
        Intent launch = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
        if (launch == null) {
            launch = new Intent();
        }
        // FLAG_IMMUTABLE exists from API 23; older systems have only implicitly mutable PendingIntents.
        int flags = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
        PendingIntent pi = PendingIntent.getActivity(context, 0, launch, flags);
        int icon = context.getApplicationInfo().icon != 0 ? context.getApplicationInfo().icon
                : android.R.drawable.stat_sys_warning;
        if (Build.VERSION.SDK_INT >= 11) {
            return Api11.build(context, icon, title, text, pi, ongoing);
        }
        Notification n = new Notification(icon, title, System.currentTimeMillis());
        if (ongoing) {
            n.flags |= Notification.FLAG_ONGOING_EVENT | Notification.FLAG_NO_CLEAR;
        }
        try {
            // Removed from the SDK in API 23 but present on API 9-10 devices, where it is the only option.
            Method m = Notification.class.getMethod("setLatestEventInfo", Context.class, CharSequence.class,
                    CharSequence.class, PendingIntent.class);
            m.invoke(n, context, title, text, pi);
        } catch (Exception e) {
            n.contentIntent = pi;
        }
        return n;
    }

    /** Shows a dismissible alert (e.g. watchdog disabled a tweak). */
    public static void alert(Context context, String title, String text) {
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.notify(ALERT_ID, build(context, title, text, false));
    }

    @android.annotation.TargetApi(11)
    private static final class Api11 {
        @SuppressWarnings("deprecation")
        static Notification build(Context c, int icon, String title, String text, PendingIntent pi, boolean ongoing) {
            Notification.Builder b = new Notification.Builder(c).setSmallIcon(icon).setContentTitle(title)
                    .setContentText(text).setContentIntent(pi).setOngoing(ongoing);
            return b.getNotification();
        }
    }
}
