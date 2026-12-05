package net.ple.manager;

import android.annotation.TargetApi;
import android.app.Activity;

/** API 21+ calls, isolated so Dalvik on older versions never has to resolve them. */
@TargetApi(21)
final class Lollipop {

    private Lollipop() {
    }

    static void statusBar(Activity a, int color) {
        // Holo (non-Material) themes don't draw system bar backgrounds unless asked to.
        a.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        a.getWindow().setStatusBarColor(color);
    }
}
