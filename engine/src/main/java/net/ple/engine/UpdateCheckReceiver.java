package net.ple.engine;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * Wakes the engine for the update checks (repositories and new PLE versions). An alarm on the wall clock fires every
 * few hours; the UI sends {@link #ACTION_SOON} when it opens. The engine then checks only if the last check is old
 * enough ({@link Engine#checkUpdatesIfDue}).
 *
 * <p>A timer inside the process is not enough: its delays are counted in awake time only, so on a phone that spends
 * most of the day asleep "every 12 hours" became every few days.
 */
public final class UpdateCheckReceiver extends BroadcastReceiver {

    static final String ACTION_ALARM = "net.ple.engine.UPDATE_CHECK";
    public static final String ACTION_SOON = "net.ple.engine.UPDATE_CHECK_SOON";

    static final long ALARM_INTERVAL_MS = 3 * AlarmManager.INTERVAL_HOUR;
    static final long DUE_AFTER_MS = 6 * AlarmManager.INTERVAL_HOUR;
    static final long DUE_AFTER_OPEN_MS = AlarmManager.INTERVAL_HOUR;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!new java.io.File(context.getFilesDir(), "ple/state.json").isFile()) {
            return; // PLE never set up: no engine to wake
        }
        boolean opened = ACTION_SOON.equals(intent.getAction());
        Engine.get(context).checkUpdatesIfDue(opened ? DUE_AFTER_OPEN_MS : DUE_AFTER_MS);
    }

    /** Sets the repeating alarm (idempotent: the same PendingIntent replaces the previous alarm). */
    static void schedule(Context context) {
        Intent i = new Intent(context, UpdateCheckReceiver.class).setAction(ACTION_ALARM);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent pi = PendingIntent.getBroadcast(context, 0, i, flags);
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        // RTC (not RTC_WAKEUP): delivered when the phone is next awake, so it never wakes it just for this.
        am.setInexactRepeating(AlarmManager.RTC, System.currentTimeMillis() + 10 * 60 * 1000L, ALARM_INTERVAL_MS, pi);
    }

    /** Asks the engine to check now if the last check is over an hour old (called when the UI opens). */
    public static void soon(Context context) {
        context.sendBroadcast(new Intent(context, UpdateCheckReceiver.class).setAction(ACTION_SOON));
    }
}
