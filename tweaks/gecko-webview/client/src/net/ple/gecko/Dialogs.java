package net.ple.gecko;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Bundle;
import android.util.Log;
import android.widget.EditText;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/** The dialogs of a page: alert, confirm, prompt and the list of a select element. */
final class Dialogs {
    interface Answer {
        void answer(boolean ok, String value);
    }

    private Dialogs() {
    }

    /** What an app's WebChromeClient gets: a real JsResult or JsPromptResult that reports to {@code answer}. */
    static Object result(String kind, Answer answer) throws Exception {
        boolean prompt = "prompt".equals(kind);
        Class<?> receiver = Class.forName("android.webkit.JsResult$ResultReceiver");
        Class<?> type = Class.forName(prompt ? "android.webkit.JsPromptResult" : "android.webkit.JsResult");
        Constructor<?> c = type.getDeclaredConstructor(receiver);
        c.setAccessible(true);
        return c.newInstance(ByName.as("android.webkit.JsResult$ResultReceiver", new Receiver(answer)));
    }

    /** {@code JsResult.ResultReceiver}. */
    public static final class Receiver {
        private final Answer answer;

        Receiver(Answer answer) {
            this.answer = answer;
        }

        public void onJsResultComplete(Object result) throws Exception {
            String value = null;
            if (result instanceof android.webkit.JsPromptResult) {
                value = (String) get(android.webkit.JsPromptResult.class, "getStringResult", result);
            }
            answer.answer((Boolean) get(android.webkit.JsResult.class, "getResult", result), value);
        }

        private static Object get(Class<?> c, String name, Object o) throws Exception {
            Method m = c.getDeclaredMethod(name);
            m.setAccessible(true);
            return m.invoke(o);
        }
    }

    static void show(Context context, String kind, String text, final Bundle b, final Answer answer) {
        if ("date".equals(kind)) {
            Dates.show(context, b.getInt("type"), b.getString("default"), answer);
            return;
        }
        AlertDialog.Builder d = new AlertDialog.Builder(context);
        final EditText edit = "prompt".equals(kind) ? new EditText(context) : null;
        d.setOnCancelListener(new DialogInterface.OnCancelListener() {
            @Override
            public void onCancel(DialogInterface dialog) {
                answer.answer(false, null);
            }
        });
        if ("choice".equals(kind)) {
            choices(d, text, b, answer);
        } else {
            d.setMessage(text);
            if (edit != null) {
                edit.setText(b.getString("default"));
                d.setView(edit);
            }
            d.setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    answer.answer(true, edit == null ? null : edit.getText().toString());
                }
            });
            if (!"alert".equals(kind)) {
                d.setNegativeButton(android.R.string.cancel, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        answer.answer(false, null);
                    }
                });
            }
        }
        try {
            if (context instanceof Activity && ((Activity) context).isFinishing()) {
                answer.answer(false, null);
            } else {
                d.show();
            }
        } catch (RuntimeException e) { // A WebView made with the application's context has no window for dialogs.
            Log.w(Factory.TAG, "no dialog", e);
            answer.answer(false, null);
        }
    }

    /** The answer is the numbers of the chosen entries, with commas. */
    private static void choices(AlertDialog.Builder d, String title, Bundle b, final Answer answer) {
        String[] labels = b.getStringArray("labels");
        final boolean[] chosen = b.getBooleanArray("chosen");
        if (title != null && title.length() > 0) {
            d.setTitle(title);
        }
        if (b.getBoolean("many")) {
            d.setMultiChoiceItems(labels, chosen, new DialogInterface.OnMultiChoiceClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which, boolean on) {
                    chosen[which] = on;
                }
            });
            d.setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    StringBuilder s = new StringBuilder();
                    for (int i = 0; i < chosen.length; i++) {
                        if (chosen[i]) {
                            s.append(s.length() == 0 ? "" : ",").append(i);
                        }
                    }
                    answer.answer(true, s.toString());
                }
            });
            return;
        }
        int now = -1;
        for (int i = 0; i < chosen.length; i++) {
            if (chosen[i]) {
                now = i;
            }
        }
        d.setSingleChoiceItems(labels, now, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                answer.answer(true, String.valueOf(which));
                dialog.dismiss();
            }
        });
    }
}
