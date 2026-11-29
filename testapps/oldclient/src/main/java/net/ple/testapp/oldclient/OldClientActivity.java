package net.ple.testapp.oldclient;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import org.apache.http.HttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.DefaultHttpClient;
import org.apache.http.util.EntityUtils;

/**
 * Behaves like an unmodified legacy app: requests the (non-existent) old API with the platform HTTP stacks and the
 * SYSTEM trust store. scripts/e2e.sh greps logcat for lines:
 *
 * <pre>
 * PLE_E2E client=urlconnection status=200 body={"message":...}
 * PLE_E2E client=apache error=java.net.UnknownHostException: api.legacy-demo.invalid
 * PLE_E2E done
 * </pre>
 */
public final class OldClientActivity extends Activity {

    static final String TAG = "PLE_E2E";
    static final String DEFAULT_URL = "https://api.legacy-demo.invalid/v1/hello?name=e2e";
    private static final int TIMEOUT_MS = 15000;
    private static final int MAX_BODY_CHARS = 200;

    private TextView view;
    private final Handler ui = new Handler();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        view = new TextView(this);
        view.setPadding(16, 16, 16, 16);
        setContentView(view);
        String extra = getIntent().getStringExtra("url");
        final String url = extra != null ? extra : DEFAULT_URL;
        view.setText("Requesting " + url + "\n");
        new Thread(new Runnable() {
            @Override
            public void run() {
                report(urlConnection(url));
                report(apache(url));
                report("done");
            }
        }, "oldclient").start();
    }

    private void report(final String line) {
        Log.i(TAG, "PLE_E2E " + line);
        ui.post(new Runnable() {
            @Override
            public void run() {
                view.append(line + "\n");
            }
        });
    }

    static String urlConnection(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            int status = c.getResponseCode();
            InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
            return "client=urlconnection status=" + status + " body=" + clip(in == null ? "" : readAll(in));
        } catch (Exception e) {
            return "client=urlconnection error=" + describe(e);
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
    }

    @SuppressWarnings("deprecation") // The point is to use the legacy Apache client exactly as old apps did.
    static String apache(String url) {
        DefaultHttpClient client = new DefaultHttpClient();
        try {
            org.apache.http.params.HttpConnectionParams.setConnectionTimeout(client.getParams(), TIMEOUT_MS);
            org.apache.http.params.HttpConnectionParams.setSoTimeout(client.getParams(), TIMEOUT_MS);
            HttpResponse response = client.execute(new HttpGet(url));
            String body = response.getEntity() == null ? "" : EntityUtils.toString(response.getEntity(), "UTF-8");
            return "client=apache status=" + response.getStatusLine().getStatusCode() + " body=" + clip(body);
        } catch (Exception e) {
            return "client=apache error=" + describe(e);
        } finally {
            client.getConnectionManager().shutdown();
        }
    }

    private static String readAll(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0 && out.size() < 64 * 1024) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), "UTF-8");
        } finally {
            in.close();
        }
    }

    private static String clip(String s) {
        String oneLine = s.replace('\n', ' ').replace('\r', ' ');
        return oneLine.length() > MAX_BODY_CHARS ? oneLine.substring(0, MAX_BODY_CHARS) : oneLine;
    }

    private static String describe(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String msg = e.getClass().getName() + ": " + e.getMessage();
        if (root != e) {
            msg += " (cause " + root.getClass().getName() + ": " + root.getMessage() + ")";
        }
        return clip(msg);
    }
}
