package net.ple.manager;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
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
        results = Ui.vertical(this);
        content.addView(results);

        content.addView(Ui.header(this, getString(R.string.browse_repos)));
        repoList = Ui.vertical(this);
        content.addView(repoList);
        LinearLayout repoButtons = Ui.buttonRow(this, Ui.button(this, R.string.browse_add_repo, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                addRepoDialog();
            }
        }), Ui.secondaryButton(this, R.string.browse_refresh, new View.OnClickListener() {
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
                    // One block per repository: name (and badge), address, state, then its Remove button.
                    LinearLayout card = Ui.vertical(BrowseActivity.this);
                    card.setPadding(0, Ui.dp(BrowseActivity.this, 8), 0, Ui.dp(BrowseActivity.this, 4));
                    android.widget.TextView name = Ui.text(BrowseActivity.this,
                            r.official ? Ui.withOfficialBadge(r.label) : r.label);
                    name.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16);
                    name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                    card.addView(name);
                    card.addView(Ui.caption(BrowseActivity.this, r.url));
                    card.addView(Ui.secondary(BrowseActivity.this, r.lastRefreshMillis > 0
                            ? getString(R.string.browse_repo_state, r.packageCount,
                                    DateFormat.getDateFormat(BrowseActivity.this).format(new Date(r.lastRefreshMillis)),
                                    r.signature != null ? r.signature : "?")
                            : getString(R.string.browse_repo_never)));
                    repoList.addView(card);
                    if (r.insecureTransport) {
                        repoList.addView(Ui.warning(BrowseActivity.this, getString(R.string.browse_repo_http)));
                    }
                    if (r.lastError != null) {
                        repoList.addView(Ui.warning(BrowseActivity.this,
                                getString(R.string.browse_repo_error, r.lastError)));
                    }
                    LinearLayout.LayoutParams removeLp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.FILL_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    removeLp.topMargin = Ui.dp(BrowseActivity.this, 4);
                    removeLp.bottomMargin = Ui.dp(BrowseActivity.this, 16);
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
                            }), removeLp);
                }
            }
        }));
    }

    private void loadUpdates() {
        engine.checkUpdates(result(new Ok<List<Model.AvailableTweak>>() {
            @Override
            public void run(final List<Model.AvailableTweak> list) {
                updates.removeAllViews();
                if (list.isEmpty()) {
                    return;
                }
                updates.addView(Ui.header(BrowseActivity.this, getString(R.string.browse_updates)));
                for (final Model.AvailableTweak t : list) {
                    updates.addView(Ui.listRow(BrowseActivity.this, t.iconPath, t.name,
                            t.installedVersion + " → " + t.version + (t.author != null ? " · " + t.author : ""), 0,
                            status(R.string.browse_update, Ui.TEAL), new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    if (t.allTraffic) {
                                        confirmAllTraffic(t.name, new Runnable() {
                                            @Override
                                            public void run() {
                                                engine.update(t.id, true, changed());
                                            }
                                        });
                                    } else {
                                        engine.update(t.id, false, changed());
                                    }
                                }
                            }));
                }
                updates.addView(Ui.button(BrowseActivity.this, R.string.browse_update_all, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        String allTraffic = null;
                        for (Model.AvailableTweak u : list) {
                            if (u.allTraffic) {
                                allTraffic = allTraffic == null ? u.name : allTraffic + ", " + u.name;
                            }
                        }
                        if (allTraffic == null) {
                            engine.updateAll(false, changed());
                        } else {
                            confirmAllTraffic(allTraffic, new Runnable() {
                                @Override
                                public void run() {
                                    engine.updateAll(true, changed());
                                }
                            });
                        }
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
                    results.addView(Ui.header(BrowseActivity.this, getString(R.string.browse_available)));
                    results.addView(Ui.text(BrowseActivity.this, getString(R.string.browse_nothing)));
                }
                // Not installed: one section per repository (by index name); then what is already installed.
                java.util.Set<String> officialRepos = new java.util.HashSet<String>();
                java.util.Map<String, List<Model.AvailableTweak>> byRepo =
                        new java.util.TreeMap<String, List<Model.AvailableTweak>>(String.CASE_INSENSITIVE_ORDER);
                List<Model.AvailableTweak> installed = new java.util.ArrayList<Model.AvailableTweak>();
                for (Model.AvailableTweak t : list) {
                    if (t.installedVersion != null) {
                        if (!t.updateAvailable) {
                            installed.add(t);
                        }
                        continue;
                    }
                    String repo = t.repoName != null ? t.repoName : t.repoUrl != null ? t.repoUrl : "?";
                    if (t.repoOfficial) {
                        officialRepos.add(repo);
                    }
                    if (!byRepo.containsKey(repo)) {
                        byRepo.put(repo, new java.util.ArrayList<Model.AvailableTweak>());
                    }
                    byRepo.get(repo).add(t);
                }
                for (java.util.Map.Entry<String, List<Model.AvailableTweak>> e : byRepo.entrySet()) {
                    android.widget.TextView header = Ui.header(BrowseActivity.this, e.getKey());
                    if (officialRepos.contains(e.getKey())) {
                        header.setText(Ui.withOfficialBadge(header.getText()));
                    }
                    results.addView(header);
                    for (Model.AvailableTweak t : e.getValue()) {
                        results.addView(row(t));
                    }
                }
                if (!installed.isEmpty()) {
                    results.addView(Ui.header(BrowseActivity.this, getString(R.string.browse_section_installed)));
                    for (Model.AvailableTweak t : installed) {
                        results.addView(row(t));
                    }
                }
            }
        }));
    }

    /** One row: icon, name, "version · author", status or chevron on the right; tap for details / install. */
    private View row(final Model.AvailableTweak t) {
        StringBuilder line = new StringBuilder(t.version);
        if (t.author != null) {
            line.append(" · ").append(t.author);
        }
        View right;
        int lineColor = 0;
        if (t.incompatibleReason != null) {
            right = status(R.string.browse_status_incompatible, Ui.RED);
            line.append(" · ").append(t.incompatibleReason);
            lineColor = Ui.RED;
        } else if (t.installedVersion != null) {
            right = status(R.string.browse_status_installed, Ui.TEXT2);
        } else {
            right = Ui.chevron(this);
        }
        return Ui.listRow(this, t.iconPath, t.name, line, lineColor, right, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (t.installedVersion != null && !t.updateAvailable) {
                    startActivity(new Intent(BrowseActivity.this, TweakDetailsActivity.class)
                            .putExtra(TweakDetailsActivity.EXTRA_ID, t.id));
                } else if (t.incompatibleReason != null) {
                    Ui.error(BrowseActivity.this, t.name + "\n\n" + (t.description != null ? t.description + "\n\n" : "")
                            + getString(R.string.browse_incompatible, t.incompatibleReason));
                } else {
                    confirmInstall(t);
                }
            }
        });
    }

    private TextView status(int label, int color) {
        TextView s = new TextView(this);
        s.setText(label);
        s.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13);
        s.setTextColor(color);
        return s;
    }

    /** Shows the dependency plan before installing (prompt §8: say what will happen). */
    private void confirmInstall(final Model.AvailableTweak t) {
        engine.planInstall(t.id, result(new Ok<List<String>>() {
            @Override
            public void run(List<String> plan) {
                StringBuilder sb = new StringBuilder();
                if (t.description != null && t.description.length() > 0) {
                    sb.append(t.description).append("\n\n");
                }
                sb.append(getString(R.string.browse_plan_intro));
                for (String line : plan) {
                    sb.append("\n• ").append(line);
                }
                Ui.confirm(BrowseActivity.this, getString(R.string.browse_install_title, t.name), sb,
                        new Runnable() {
                            @Override
                            public void run() {
                                final Runnable go = new Runnable() {
                                    @Override
                                    public void run() {
                                        Ui.toast(BrowseActivity.this, getString(R.string.browse_installing));
                                        engine.installFromRepo(t.id, t.allTraffic, changed());
                                    }
                                };
                                if (t.allTraffic) {
                                    confirmAllTraffic(t.name, go);
                                } else {
                                    go.run();
                                }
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
