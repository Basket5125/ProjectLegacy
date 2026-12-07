package net.ple.manager;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import net.ple.engine.client.EngineClient;
import net.ple.engine.client.Model;

/**
 * Log of one tweak (opened from its details page): history plus live entries, time and colour-coded level, newest at
 * the bottom with auto-scroll, filter by level, refresh, clear (hides older entries on this screen; the engine keeps
 * its log) and copy/share as text.
 */
public final class LogActivity extends BaseActivity {

    static final String EXTRA_ID = "id";
    static final String EXTRA_NAME = "name";
    private static final int HISTORY = 300;
    private static final int MAX_KEPT = 500;
    private static final int AMBER = 0xFFB26A00;

    private final List<Model.LogEntry> entries = new ArrayList<Model.LogEntry>();
    private final SimpleDateFormat time = new SimpleDateFormat("HH:mm:ss", Locale.US);
    private String id;
    private Spinner level;
    private TextView view;
    private final EngineClient.LogListener listener = new EngineClient.LogListener() {
        @Override
        public void onEntry(Model.LogEntry e) {
            if (id.equals(e.source)) {
                add(e);
                render();
            }
        }
    };

    @Override
    protected int tab() {
        return 0;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (view == null) {
            id = getIntent().getStringExtra(EXTRA_ID);
            String name = getIntent().getStringExtra(EXTRA_NAME);
            setTitle(getString(R.string.log_title, name != null ? name : id));
            build();
        }
        reload();
        engine.subscribeLog(listener);
    }

    @Override
    protected void onPause() {
        engine.unsubscribeLog(listener);
        super.onPause();
    }

    private void build() {
        level = new Spinner(this);
        ArrayAdapter<CharSequence> adapter = ArrayAdapter.createFromResource(this, R.array.log_levels,
                android.R.layout.simple_spinner_item);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        level.setAdapter(adapter);
        level.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View v, int position, long rowId) {
                render();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
                render();
            }
        });
        content.addView(level);
        content.addView(Ui.buttonRow(this,
                Ui.secondaryButton(this, R.string.log_refresh, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        reload();
                    }
                }),
                Ui.secondaryButton(this, R.string.log_clear, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        long last = entries.isEmpty() ? System.currentTimeMillis()
                                : entries.get(entries.size() - 1).timeMillis;
                        prefs().edit().putLong("cleared." + id, last).commit();
                        entries.clear();
                        render();
                    }
                }),
                Ui.secondaryButton(this, R.string.log_copy, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        copy();
                    }
                }),
                Ui.secondaryButton(this, R.string.log_share, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Intent share = new Intent(Intent.ACTION_SEND).setType("text/plain")
                                .putExtra(Intent.EXTRA_SUBJECT, getTitle().toString())
                                .putExtra(Intent.EXTRA_TEXT, render().toString());
                        startActivity(Intent.createChooser(share, getString(R.string.logs_share)));
                    }
                })));
        view = new TextView(this);
        view.setTypeface(Typeface.MONOSPACE);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        view.setTextColor(Ui.TEXT);
        view.setLineSpacing(0, 1.1f);
        view.setBackgroundDrawable(Ui.rounded(this, Ui.CARD, Ui.BORDER, 0));
        int p = Ui.dp(this, 8);
        view.setPadding(p, p, p, p);
        view.setText(R.string.loading);
        view.setTag(Ui.FREE);
        content.addView(Ui.header(this, getString(R.string.log_entries)));
        content.addView(view);
    }

    private SharedPreferences prefs() {
        return getSharedPreferences("log_view", Context.MODE_PRIVATE);
    }

    @Override
    protected void reload() {
        engine.logHistory(id, HISTORY, result(new Ok<List<Model.LogEntry>>() {
            @Override
            public void run(List<Model.LogEntry> history) {
                entries.clear();
                for (Model.LogEntry e : history) {
                    add(e);
                }
                render();
            }
        }));
    }

    private void add(Model.LogEntry e) {
        if (e.timeMillis <= prefs().getLong("cleared." + id, 0)) {
            return;
        }
        entries.add(e);
        while (entries.size() > MAX_KEPT) {
            entries.remove(0);
        }
    }

    /** 0 = all, 1 = info and above, 2 = warnings and errors, 3 = errors only. */
    private static int rank(String level) {
        if ("ERROR".equals(level)) {
            return 3;
        }
        if ("WARN".equals(level)) {
            return 2;
        }
        return "INFO".equals(level) ? 1 : 0;
    }

    /** Renders the filtered entries into the view, scrolls to the newest and returns the text. */
    private CharSequence render() {
        int min = level.getSelectedItemPosition();
        SpannableStringBuilder sb = new SpannableStringBuilder();
        for (Model.LogEntry e : entries) {
            int r = rank(e.level);
            if (r < min) {
                continue;
            }
            int start = sb.length();
            sb.append(time.format(new Date(e.timeMillis)));
            sb.setSpan(new ForegroundColorSpan(Ui.TEXT2), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(' ');
            int lv = sb.length();
            sb.append(e.level.length() > 0 ? e.level.substring(0, 1) : "?").append(' ');
            int color = r == 3 ? Ui.RED : r == 2 ? AMBER : r == 0 ? Ui.TEXT2 : Ui.TEXT;
            sb.setSpan(new StyleSpan(Typeface.BOLD), lv, lv + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(e.message);
            sb.setSpan(new ForegroundColorSpan(color), lv, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append('\n');
        }
        if (sb.length() == 0) {
            view.setText(R.string.log_empty);
            return "";
        }
        view.setText(sb);
        if (content.getParent() instanceof ScrollView) {
            final ScrollView scroll = (ScrollView) content.getParent();
            scroll.post(new Runnable() {
                @Override
                public void run() {
                    scroll.fullScroll(View.FOCUS_DOWN);
                }
            });
        }
        return sb;
    }

    @SuppressWarnings("deprecation")
    private void copy() {
        // android.text.ClipboardManager exists on API 9; on API 11+ the service is its subclass.
        android.text.ClipboardManager cm = (android.text.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        cm.setText(render().toString());
        Ui.toast(this, getString(R.string.log_copied));
    }
}
