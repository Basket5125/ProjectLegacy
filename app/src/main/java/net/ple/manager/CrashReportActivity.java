package net.ple.manager;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import java.io.File;
import net.ple.engine.crash.CrashReports;

/**
 * Shown from the "PLE crashed" notification and from Logs → Create bug report: explains the report ZIP and lets the
 * user send it. PLE never uploads it by itself.
 */
public final class CrashReportActivity extends Activity {

    static final String ISSUES_URL = "https://github.com/Basket5125/ProjectLegacy/issues";

    private File report;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String path = getIntent().getStringExtra(CrashReports.EXTRA_PATH);
        report = path != null ? new File(path) : null;
        boolean crashed = !getIntent().getBooleanExtra(EXTRA_MANUAL, false);
        setTitle(crashed ? R.string.crash_title : R.string.report_title);

        LinearLayout box = Ui.vertical(this);
        int pad = Ui.dp(this, 16);
        box.setPadding(pad, pad, pad, pad);
        box.addView(Ui.text(this, getString(crashed ? R.string.crash_body : R.string.report_body)));
        box.addView(Ui.secondary(this, getString(R.string.crash_contents)));
        box.addView(Ui.mono(this, report != null ? report.getAbsolutePath() : "?"));
        box.addView(Ui.button(this, R.string.crash_send, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                send();
            }
        }));
        box.addView(Ui.secondaryButton(this, R.string.crash_open_issues, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(ISSUES_URL)));
                } catch (Exception e) {
                    Ui.error(CrashReportActivity.this, ISSUES_URL);
                }
            }
        }));
        box.addView(Ui.secondaryButton(this, R.string.crash_close, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        }));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        setContentView(scroll);
    }

    static final String EXTRA_MANUAL = "net.ple.crash.MANUAL";

    private void send() {
        if (report == null || !report.isFile()) {
            Ui.error(this, getString(R.string.crash_missing));
            return;
        }
        Intent share = new Intent(Intent.ACTION_SEND).setType("application/zip")
                .putExtra(Intent.EXTRA_STREAM, Uri.fromFile(report))
                .putExtra(Intent.EXTRA_SUBJECT, "PLE bug report " + report.getName())
                .putExtra(Intent.EXTRA_TEXT, getString(R.string.crash_mail_text, ISSUES_URL))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(share, getString(R.string.crash_send)));
    }
}
