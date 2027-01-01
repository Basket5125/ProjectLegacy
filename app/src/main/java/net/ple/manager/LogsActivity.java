package net.ple.manager;

import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import net.ple.engine.client.EngineClient;
import net.ple.engine.client.Model;

/** Logs screen (prompt §8.5): history plus live entries, filter by source, export to a file and share. */
public final class LogsActivity extends BaseActivity {

    private static final int HISTORY = 300;
    private static final int MAX_KEPT = 500;

    private final List<Model.LogEntry> entries = new ArrayList<Model.LogEntry>();
    private final TreeSet<String> sources = new TreeSet<String>();
    private Spinner filter;
    private ArrayAdapter<String> filterAdapter;
    private TextView view;
    private final EngineClient.LogListener listener = new EngineClient.LogListener() {
        @Override
        public void onEntry(Model.LogEntry e) {
            add(e);
            render();
        }
    };

    @Override
    protected int tab() {
        return R.string.nav_logs;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (view == null) {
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
        filter = new Spinner(this);
        filterAdapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, new ArrayList<String>());
        filterAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        filter.setAdapter(filterAdapter);
        filter.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View v, int position, long id) {
                render();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
                render();
            }
        });
        content.addView(filter);
        content.addView(Ui.button(this, R.string.logs_export, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                export();
            }
        }));
        content.addView(Ui.secondaryButton(this, R.string.logs_report, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                report();
            }
        }));
        view = Ui.mono(this, getString(R.string.loading));
        content.addView(view);
    }

    @Override
    protected void reload() {
        engine.logHistory(null, HISTORY, result(new Ok<List<Model.LogEntry>>() {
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
        entries.add(e);
        while (entries.size() > MAX_KEPT) {
            entries.remove(0);
        }
        if (sources.add(e.source)) {
            String selected = selectedSource();
            filterAdapter.clear();
            filterAdapter.add(getString(R.string.logs_all));
            for (String s : sources) {
                filterAdapter.add(s);
            }
            filterAdapter.notifyDataSetChanged();
            if (selected != null) {
                filter.setSelection(filterAdapter.getPosition(selected));
            }
        }
    }

    /** Selected source, or null for "all". */
    private String selectedSource() {
        int pos = filter.getSelectedItemPosition();
        return pos > 0 ? filterAdapter.getItem(pos) : null;
    }

    private String text() {
        String source = selectedSource();
        StringBuilder sb = new StringBuilder();
        for (Model.LogEntry e : entries) {
            if (source == null || source.equals(e.source)) {
                sb.append(format(e)).append('\n');
            }
        }
        return sb.toString();
    }

    private void render() {
        view.setText(text());
    }

    static String format(Model.LogEntry e) {
        return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(e.timeMillis)) + " " + e.level.charAt(0)
                + " [" + e.source + "] " + e.message;
    }

    private void export() {
        File dir = getExternalFilesDir(null);
        if (dir == null) {
            Ui.error(this, "external storage unavailable");
            return;
        }
        File out = new File(dir, "ple-log-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date())
                + ".txt");
        OutputStream os = null;
        try {
            os = new FileOutputStream(out);
            os.write(text().getBytes("UTF-8"));
        } catch (IOException e) {
            Ui.error(this, e.toString());
            return;
        } finally {
            if (os != null) {
                try {
                    os.close();
                } catch (IOException ignored) {
                    // the write above already reported a real failure
                }
            }
        }
        Ui.toast(this, getString(R.string.logs_exported, out.getAbsolutePath()));
        Intent share = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, Uri.fromFile(out))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(share, getString(R.string.logs_share)));
    }

    /** Writes a bug report ZIP (device info, PLE's logcat, the log shown here) and opens the send screen. */
    private void report() {
        final String log = text();
        engine.systemInfo(new EngineClient.Result<Model.SystemInfo>() {
            @Override
            public void ok(Model.SystemInfo s) {
                report(log, "root".equals(s.mode));
            }

            @Override
            public void error(String message) {
                report(log, false);
            }
        });
    }

    /** @param rooted PLE has root already, so the log of the apps can be read, too */
    private void report(final String log, final boolean rooted) {
        final android.app.Activity self = this;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final File zip = net.ple.engine.crash.CrashReports.buildReport(self, log, rooted);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            startActivity(new Intent(self, CrashReportActivity.class)
                                    .putExtra(net.ple.engine.crash.CrashReports.EXTRA_PATH, zip.getAbsolutePath())
                                    .putExtra(CrashReportActivity.EXTRA_MANUAL, true));
                        }
                    });
                } catch (final IOException e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Ui.error(self, e.toString());
                        }
                    });
                }
            }
        }, "ple-report").start();
    }
}
