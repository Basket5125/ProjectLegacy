package net.ple.manager;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import java.util.Date;
import java.util.List;
import net.ple.engine.client.Model;

/**
 * Repositories (prompt §8.3, Phase 4): manage repositories, search the available tweaks, install them with their
 * dependencies (after showing the plan) and apply updates.
 */
public final class BrowseActivity extends BaseActivity {

    private EditText search;
    private LinearLayout results;
    private LinearLayout updates;
    private LinearLayout repoList;

    @Override
    protected int tab() {
        return R.string.nav_browse;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle(R.string.nav_browse);

        LinearLayout searchRow = Ui.horizontal(this);
        search = new EditText(this);
        search.setSingleLine(true);
        search.setHint(R.string.browse_search_hint);
        searchRow.addView(search, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        searchRow.addView(Ui.button(this, R.string.browse_search, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadResults();
            }
        }));
        content.addView(searchRow);

        updates = Ui.vertical(this);
        content.addView(updates);
        content.addView(Ui.header(this, getString(R.string.browse_available)));
        results = Ui.vertical(this);
        content.addView(results);

        content.addView(Ui.header(this, getString(R.string.browse_repos)));
        repoList = Ui.vertical(this);
        content.addView(repoList);
        LinearLayout repoButtons = Ui.horizontal(this);
        repoButtons.addView(Ui.button(this, R.string.browse_add_repo, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                addRepoDialog();
            }
        }));
        repoButtons.addView(Ui.button(this, R.string.browse_refresh, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.toast(BrowseActivity.this, getString(R.string.browse_refreshing));
                engine.refreshRepos(result(new Ok<String>() {
                    @Override
                    public void run(String m) {
                        Ui.toast(BrowseActivity.this, m);
                        reload();
                    }
                }));
            }
        }));
        content.addView(repoButtons);
        reload();
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
    }

    @Override
    protected void reload() {
        loadRepos();
        loadUpdates();
        loadResults();
    }

    private void loadRepos() {
        engine.listRepos(result(new Ok<List<Model.RepoInfo>>() {
            @Override
            public void run(List<Model.RepoInfo> repos) {
                repoList.removeAllViews();
                if (repos.isEmpty()) {
                    repoList.addView(Ui.text(BrowseActivity.this, getString(R.string.browse_no_repos)));
                }
                for (final Model.RepoInfo r : repos) {
                    StringBuilder sb = new StringBuilder();
                    sb.append(r.label).append('\n').append(r.url);
                    if (r.lastRefreshMillis > 0) {
                        sb.append('\n').append(getString(R.string.browse_repo_state, r.packageCount,
                                DateFormat.getDateFormat(BrowseActivity.this).format(new Date(r.lastRefreshMillis)),
                                r.signature != null ? r.signature : "?"));
                    } else {
                        sb.append('\n').append(getString(R.string.browse_repo_never));
                    }
                    repoList.addView(Ui.text(BrowseActivity.this, sb));
                    if (r.insecureTransport) {
                        repoList.addView(Ui.warning(BrowseActivity.this, getString(R.string.browse_repo_http)));
                    }
                    if (r.lastError != null) {
                        repoList.addView(Ui.warning(BrowseActivity.this,
                                getString(R.string.browse_repo_error, r.lastError)));
                    }
                    repoList.addView(Ui.secondaryButton(BrowseActivity.this, R.string.browse_remove_repo,
                            new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    Ui.confirm(BrowseActivity.this, getString(R.string.browse_remove_repo),
                                            r.url, new Runnable() {
                                                @Override
                                                public void run() {
                                                    engine.removeRepo(r.url, changed());
                                                }
                                            });
                                }
                            }));
                }
            }
        }));
    }

    private void loadUpdates() {
        engine.checkUpdates(result(new Ok<List<Model.AvailableTweak>>() {
            @Override
            public void run(List<Model.AvailableTweak> list) {
                updates.removeAllViews();
                if (list.isEmpty()) {
                    return;
                }
                updates.addView(Ui.header(BrowseActivity.this, getString(R.string.browse_updates)));
                for (Model.AvailableTweak t : list) {
                    updates.addView(Ui.text(BrowseActivity.this, t.name + "  " + t.installedVersion + " → " + t.version));
                }
                updates.addView(Ui.button(BrowseActivity.this, R.string.browse_update_all, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        engine.updateAll(changed());
                    }
                }));
            }
        }));
    }

    private void loadResults() {
        engine.browse(search.getText().toString(), result(new Ok<List<Model.AvailableTweak>>() {
            @Override
            public void run(List<Model.AvailableTweak> list) {
                results.removeAllViews();
                if (list.isEmpty()) {
                    results.addView(Ui.text(BrowseActivity.this, getString(R.string.browse_nothing)));
                }
                for (Model.AvailableTweak t : list) {
                    results.addView(row(t));
                }
            }
        }));
    }

    private View row(final Model.AvailableTweak t) {
        LinearLayout row = Ui.vertical(this);
        row.addView(Ui.text(this, t.name + "  " + t.version));
        StringBuilder meta = new StringBuilder(t.id);
        if (t.author != null) {
            meta.append(" · ").append(t.author);
        }
        if (t.installedVersion != null) {
            meta.append(" · ").append(getString(R.string.browse_installed, t.installedVersion));
        }
        row.addView(Ui.text(this, meta));
        if (t.description != null && t.description.length() > 0) {
            row.addView(Ui.text(this, t.description));
        }
        if (t.incompatibleReason != null) {
            row.addView(Ui.warning(this, getString(R.string.browse_incompatible, t.incompatibleReason)));
            return row;
        }
        if (t.installedVersion == null) {
            row.addView(Ui.button(this, R.string.browse_install, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    confirmInstall(t);
                }
            }));
        } else if (t.updateAvailable) {
            row.addView(Ui.button(this, R.string.browse_update, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    engine.update(t.id, changed());
                }
            }));
        }
        return row;
    }

    /** Shows the dependency plan before installing (prompt §8: say what will happen). */
    private void confirmInstall(final Model.AvailableTweak t) {
        engine.planInstall(t.id, result(new Ok<List<String>>() {
            @Override
            public void run(List<String> plan) {
                StringBuilder sb = new StringBuilder(getString(R.string.browse_plan_intro));
                for (String line : plan) {
                    sb.append("\n• ").append(line);
                }
                Ui.confirm(BrowseActivity.this, getString(R.string.browse_install_title, t.name), sb,
                        new Runnable() {
                            @Override
                            public void run() {
                                Ui.toast(BrowseActivity.this, getString(R.string.browse_installing));
                                engine.installFromRepo(t.id, changed());
                            }
                        });
            }
        }));
    }

    private void addRepoDialog() {
        LinearLayout form = Ui.vertical(this);
        int p = Ui.dp(this, 10);
        form.setPadding(p, p, p, p);
        final EditText url = new EditText(this);
        url.setHint("https://example.org/ple/");
        url.setSingleLine(true);
        final EditText label = new EditText(this);
        label.setHint(R.string.browse_repo_label);
        label.setSingleLine(true);
        form.addView(url);
        form.addView(label);
        new AlertDialog.Builder(this).setTitle(R.string.browse_add_repo).setView(form)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.ok, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        engine.addRepo(url.getText().toString(), label.getText().toString(), changed());
                    }
                }).show();
    }

    private net.ple.engine.client.EngineClient.Result<String> changed() {
        return result(new Ok<String>() {
            @Override
            public void run(String m) {
                Ui.toast(BrowseActivity.this, m);
                reload();
            }
        });
    }
}
