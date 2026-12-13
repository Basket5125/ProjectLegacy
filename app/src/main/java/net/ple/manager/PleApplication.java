package net.ple.manager;

import android.app.Application;
import net.ple.engine.crash.CrashReports;

/** Runs in every PLE process (UI, :engine, :probe): records uncaught Java exceptions for crash reports. */
public final class PleApplication extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        CrashReports.installJavaHandler(this);
    }
}
