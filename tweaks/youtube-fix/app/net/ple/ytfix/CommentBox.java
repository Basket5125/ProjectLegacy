package net.ple.ytfix;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.IBinder;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;

/** The app writes comments in the Google+ share box of Play services, which is gone; this box opens in its place. */
public final class CommentBox extends Instrumentation {
    private static final String PLUS = "com.google.android.gms.plus.";
    private static final String API = "https://www.googleapis.com/plus/v1whitelisted/";

    private final Instrumentation own;
    private final Method start;

    private CommentBox(Instrumentation own) throws Exception {
        this.own = own;
        start = Instrumentation.class.getDeclaredMethod("execStartActivity", Context.class, IBinder.class, IBinder.class,
                Activity.class, Intent.class, int.class, Bundle.class);
        start.setAccessible(true);
    }

    /** Every activity opened from now on asks here before it starts another one. */
    static void install() throws Exception {
        Class<?> c = Class.forName("android.app.ActivityThread");
        Method current = c.getDeclaredMethod("currentActivityThread");
        current.setAccessible(true);
        Object thread = current.invoke(null);
        Field f = c.getDeclaredField("mInstrumentation");
        f.setAccessible(true);
        f.set(thread, new CommentBox((Instrumentation) f.get(thread)));
    }

    /** Hidden in the SDK, and what Activity.startActivityForResult calls. */
    public ActivityResult execStartActivity(Context who, IBinder contextThread, IBinder token, Activity target,
            Intent intent, int requestCode, Bundle options) throws Throwable {
        String action = intent.getAction();
        String video = intent.getStringExtra("com.google.android.apps.plus.CONTENT_URL");
        if (target != null && (PLUS + "action.SHARE_INTERNAL_GOOGLE").equals(action) && video != null) {
            open(target, API + "streams/" + Uri.encode(video) + "/activities/filtered");
            return null;
        }
        String thread = intent.getStringExtra(PLUS + "intent.extra.INTERNAL_REPLY_ACTIVITY_ID");
        if (target != null && (PLUS + "action.REPLY_INTERNAL_GOOGLE").equals(action) && thread != null) {
            open(target, API + "activities/" + Uri.encode(thread) + "/comments");
            return null;
        }
        try {
            return (ActivityResult) start.invoke(own, who, contextThread, token, target, intent, requestCode, options);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private static void open(final Activity a, final String address) {
        final EditText box = new EditText(a);
        box.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        box.setMinLines(3);
        box.setHint(words(a, "comment_hint", "Comment"));
        final AlertDialog d = new AlertDialog.Builder(a).setView(box)
                .setPositiveButton(words(a, "comment_post_button", "Post"), null)
                .setNegativeButton(android.R.string.cancel, null).create();
        d.setCanceledOnTouchOutside(false); // what was typed would be lost
        d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.show();
        final Button post = d.getButton(AlertDialog.BUTTON_POSITIVE);
        post.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String comment = box.getText().toString().trim();
                if (comment.isEmpty()) {
                    return;
                }
                post.setEnabled(false);
                new Thread("comment") {
                    @Override
                    public void run() {
                        final boolean sent = send(address, comment);
                        a.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (!sent) {
                                    post.setEnabled(true);
                                    box.setError("YouTube did not take the comment");
                                } else if (d.isShowing() && !a.isFinishing()) {
                                    d.dismiss();
                                }
                            }
                        });
                    }
                }.start();
            }
        });
    }

    private static CharSequence words(Activity a, String name, String otherwise) {
        int id = a.getResources().getIdentifier(name, "string", a.getPackageName());
        return id == 0 ? otherwise : a.getText(id);
    }

    private static boolean send(String address, String comment) {
        try {
            byte[] body = comment.getBytes("UTF-8");
            HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
            c.setFixedLengthStreamingMode(body.length);
            OutputStream out = c.getOutputStream();
            out.write(body);
            out.close();
            int status = c.getResponseCode();
            InApp.LOG.info("comment -> " + status);
            return status == 200;
        } catch (Exception e) {
            InApp.LOG.warn("comment not sent: " + e);
            return false;
        }
    }
}
