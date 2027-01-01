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
    private static final int UPDATES_ID = 3;
    private static final int APP_UPDATE_ID = 4;
    private static final int CRASH_ID = 5;
    private static final int VPN_ID = 6;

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

    private static final String PREFS = "ple.engine.notifications";
    private static final String KEY_HIDE = "hideOngoing";

    /** User setting (engine process only): hide the ongoing "engine running" notification. Default: shown. */
    public static boolean ongoingHidden(Context context) {
        return context.getSharedPreferences(PREFS, 0).getBoolean(KEY_HIDE, false);
    }

    static void setOngoingHidden(Context context, boolean hidden) {
        context.getSharedPreferences(PREFS, 0).edit().putBoolean(KEY_HIDE, hidden).commit();
    }

    /**
     * Applies the ongoing notification of a service according to {@link #ongoingHidden}. Shown: a normal foreground
     * notification. Hidden on Android below 4.3 (API 18): still foreground, but with an icon-less notification, which
     * those versions do not display. Hidden on 4.3+: the system would replace an icon-less notification with its own
     * "app is running" one, so the service leaves the foreground instead; it keeps running (START_STICKY) but the
     * system may stop it sooner when memory is low.
     */
    @SuppressWarnings("deprecation")
    public static void applyOngoing(android.app.Service service, String text) {
        if (!ongoingHidden(service)) {
            service.startForeground(ONGOING_ID, build(service, "PLE", text, true));
        } else if (Build.VERSION.SDK_INT < 18) {
            Notification n = build(service, "PLE", text, true);
            n.icon = 0;
            service.startForeground(ONGOING_ID, n);
        } else {
            service.stopForeground(true);
        }
    }

    /**
     * "N update(s) available" with the tweak names; its tap opens the manager's Browse screen. {@code names} empty
     * removes it.
     */
    static void updates(Context context, java.util.List<String> names) {
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (names.isEmpty()) {
            nm.cancel(UPDATES_ID);
            return;
        }
        StringBuilder text = new StringBuilder();
        for (String n : names) {
            text.append(text.length() > 0 ? ", " : "").append(n);
        }
        String title = names.size() == 1 ? "1 update available" : names.size() + " updates available";
        Notification n = build(context, title, text.toString(), false);
        Intent browse = new Intent().setClassName(context, "net.ple.manager.BrowseActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        n.contentIntent = PendingIntent.getActivity(context, UPDATES_ID, browse, flags);
        n.flags |= Notification.FLAG_AUTO_CANCEL;
        nm.notify(UPDATES_ID, n);
    }

    /** Dismissible "new PLE version" notification; a tap opens {@code url} (the release APK) in the browser. */
    @SuppressWarnings("deprecation")
    static void appUpdate(Context context, String title, String text, String url) {
        Intent view = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url));
        view.addCategory(Intent.CATEGORY_BROWSABLE);
        view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        Notification n = build(context, title, text, false);
        n.contentIntent = PendingIntent.getActivity(context, APP_UPDATE_ID, view, flags);
        n.flags |= Notification.FLAG_AUTO_CANCEL;
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.notify(APP_UPDATE_ID, n);
    }

    /** Dismissible "PLE crashed" notification; a tap opens the report screen for {@code zip}. */
    public static void crashReport(Context context, java.io.File zip) {
        Intent open = new Intent().setClassName(context.getPackageName(), net.ple.engine.crash.CrashReports.ACTIVITY)
                .putExtra(net.ple.engine.crash.CrashReports.EXTRA_PATH, zip.getAbsolutePath())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        Notification n = build(context, "PLE crashed", "Tap to send the error report to the developer", false);
        n.contentIntent = PendingIntent.getActivity(context, CRASH_ID, open, flags);
        n.flags |= Notification.FLAG_AUTO_CANCEL;
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.notify(CRASH_ID, n);
    }

    /** "The VPN is off": a tap asks for Android's permission again and starts it. */
    static void allowVpn(Context context) {
        Intent open = new Intent().setClassName(context.getPackageName(), "net.ple.manager.VpnResumeActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        Notification n = build(context, "Tap to turn your tweaks on",
                "Android turned PLE's VPN off when the phone restarted", false);
        n.contentIntent = PendingIntent.getActivity(context, VPN_ID, open, flags);
        n.flags |= Notification.FLAG_AUTO_CANCEL;
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.notify(VPN_ID, n);
    }

    /** Shows a dismissible alert (e.g. watchdog disabled a tweak). */
    public static void alert(Context context, String title, String text) {
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.notify(ALERT_ID, build(context, title, text, false));
    }

    /**
     * Dismissible notification of a tweak whose tap opens {@code url} in a browser the user picks (ACTION_VIEW in
     * a chooser, ADR-0017). {@code key} keeps one notification per tweak.
     */
    @SuppressWarnings("deprecation")
    static void link(Context context, int key, String title, String text, String url) {
        Intent view = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url));
        view.addCategory(Intent.CATEGORY_BROWSABLE);
        Intent chooser = Intent.createChooser(view, title);
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent pi = PendingIntent.getActivity(context, key, chooser, flags);
        Notification n = build(context, title, text, false);
        n.contentIntent = pi;
        n.flags |= Notification.FLAG_AUTO_CANCEL;
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.notify("tweak", key, n);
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
