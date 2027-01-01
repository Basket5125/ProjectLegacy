package net.ple.tlstest;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;

/** The same checks in an ordinary app; the result is in the log as System.out. */
public final class TestActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state == null) {
            new Thread() {
                @Override
                public void run() {
                    try {
                        TlsTest.main(new String[] {"app"});
                    } catch (Throwable e) {
                        Log.e("TlsTest", "failed", e);
                    }
                }
            }.start();
        }
    }
}
