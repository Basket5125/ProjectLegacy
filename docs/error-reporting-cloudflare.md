# Anonymous error reports on Cloudflare (no server of our own)

A plan for "Share anonymous error logs to improve this app": PLE sends crash and tweak-error reports to a Cloudflare
Worker, which stores them in a D1 database. You read them with a small authenticated endpoint or the Cloudflare
dashboard. Everything fits in Cloudflare's free plan (Workers: 100 000 requests/day; D1: 5 GB, 5 M reads/day).

## 1. What the phone sends

Only if the user ticked the box in the first-run wizard (off by default, can be turned off in Settings).

```json
{
  "v": 1,
  "kind": "crash | tweak_error | engine_error",
  "app_version": "0.1.5",
  "sdk_int": 19,
  "device": "GT-I9505",
  "tweak": "net.ple.youtube-gdata",
  "tweak_version": "0.5.6",
  "target_version": "5.18.5",
  "error": "java.io.IOException: mux check failed: ...",
  "stack": "at net.ple...\n...",
  "log": "last 200 PLe lines, scrubbed",
  "install_id": "random UUID made on first run, not tied to the device"
}
```

Scrub on the phone, before sending. Use an allow-list: keep only the fields above and only `PLe` log lines.

- Replace with `<redacted>`: e-mail addresses, phone numbers, `Authorization`/`Bearer`/`Cookie` values, `token=`,
  `key=`, `sig=`, `pot=`, `visitorData`, query strings of every URL (keep scheme, host and path), IP addresses,
  WhatsApp JIDs (`\d+@s.whatsapp.net`), account names.
- Cap the size: `log` at 64 KB, the whole report at 128 KB.
- No IMEI, Android ID, serial number, account list or location.
- Queue reports in a file and send them when on Wi-Fi or at the next start, at most 20 a day. Old phones send
  over the engine's own TLS (Conscrypt), as for every other request.

## 2. Cloudflare setup (one time, about 15 minutes)

Requirements: a free Cloudflare account and Node.js 18+ on the computer.

```sh
npm install -g wrangler
wrangler login                                  # opens the browser once
wrangler init ple-reports --type javascript     # or: mkdir ple-reports && cd ple-reports
cd ple-reports
wrangler d1 create ple-reports                  # prints a database_id
```

`wrangler.toml`:

```toml
name = "ple-reports"
main = "src/index.js"
compatibility_date = "2026-12-01"

[[d1_databases]]
binding = "DB"
database_name = "ple-reports"
database_id = "<the id printed by wrangler d1 create>"
```

`schema.sql`:

```sql
CREATE TABLE IF NOT EXISTS reports (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  received_at TEXT NOT NULL DEFAULT (datetime('now')),
  kind TEXT, app_version TEXT, sdk_int INTEGER, device TEXT,
  tweak TEXT, tweak_version TEXT, target_version TEXT,
  error TEXT, stack TEXT, log TEXT, install_id TEXT,
  signature TEXT  -- error + first stack frame, groups identical problems
);
CREATE INDEX IF NOT EXISTS reports_sig ON reports(signature);
CREATE INDEX IF NOT EXISTS reports_tweak ON reports(tweak, received_at);
```

```sh
wrangler d1 execute ple-reports --remote --file=schema.sql
wrangler secret put READ_TOKEN        # a long random string; needed to read reports
```

`src/index.js`:

```js
const MAX_BODY = 128 * 1024;
const FIELDS = ["kind", "app_version", "sdk_int", "device", "tweak", "tweak_version",
                "target_version", "error", "stack", "log", "install_id"];

export default {
  async fetch(request, env) {
    const url = new URL(request.url);

    if (request.method === "POST" && url.pathname === "/v1/report") {
      const length = Number(request.headers.get("content-length") || 0);
      if (length > MAX_BODY) return new Response("too large", { status: 413 });
      let body;
      try { body = JSON.parse(await request.text()); } catch { return new Response("bad json", { status: 400 }); }
      if (body.v !== 1) return new Response("bad version", { status: 400 });

      // At most 50 reports per install per day.
      const today = await env.DB.prepare(
        "SELECT COUNT(*) AS n FROM reports WHERE install_id = ? AND received_at > datetime('now', '-1 day')"
      ).bind(String(body.install_id || "")).first();
      if (today && today.n >= 50) return new Response("rate limited", { status: 429 });

      const values = FIELDS.map((f) => (body[f] == null ? null : String(body[f]).slice(0, 65536)));
      const firstFrame = String(body.stack || "").split("\n").find((l) => l.includes("at ")) || "";
      const signature = (String(body.error || "").split(":")[0] + " " + firstFrame.trim()).slice(0, 300);
      await env.DB.prepare(
        `INSERT INTO reports (${FIELDS.join(",")}, signature) VALUES (${FIELDS.map(() => "?").join(",")}, ?)`
      ).bind(...values, signature).run();
      return new Response("ok");
    }

    // Reading: GET /v1/top?days=7 or /v1/reports?tweak=net.ple.youtube-gdata&limit=50
    if (request.method === "GET") {
      if (request.headers.get("authorization") !== `Bearer ${env.READ_TOKEN}`) {
        return new Response("unauthorized", { status: 401 });
      }
      if (url.pathname === "/v1/top") {
        const days = Math.min(90, Number(url.searchParams.get("days") || 7));
        const { results } = await env.DB.prepare(
          `SELECT signature, tweak, COUNT(*) AS count, COUNT(DISTINCT install_id) AS phones,
                  MAX(received_at) AS last_seen
           FROM reports WHERE received_at > datetime('now', ?)
           GROUP BY signature, tweak ORDER BY phones DESC, count DESC LIMIT 100`
        ).bind(`-${days} days`).all();
        return Response.json(results);
      }
      if (url.pathname === "/v1/reports") {
        const tweak = url.searchParams.get("tweak");
        const limit = Math.min(200, Number(url.searchParams.get("limit") || 50));
        const stmt = tweak
          ? env.DB.prepare("SELECT * FROM reports WHERE tweak = ? ORDER BY id DESC LIMIT ?").bind(tweak, limit)
          : env.DB.prepare("SELECT * FROM reports ORDER BY id DESC LIMIT ?").bind(limit);
        return Response.json((await stmt.all()).results);
      }
    }
    return new Response("not found", { status: 404 });
  },

  // Daily clean-up: keep 90 days.
  async scheduled(event, env) {
    await env.DB.prepare("DELETE FROM reports WHERE received_at < datetime('now', '-90 days')").run();
  },
};
```

Add the clean-up schedule to `wrangler.toml`:

```toml
[triggers]
crons = ["0 3 * * *"]
```

Deploy and try it:

```sh
wrangler deploy        # prints https://ple-reports.<your-subdomain>.workers.dev
curl -X POST https://ple-reports.<sub>.workers.dev/v1/report \
  -H 'content-type: application/json' \
  -d '{"v":1,"kind":"tweak_error","tweak":"net.ple.test","error":"java.lang.Exception: test","install_id":"x"}'
curl -H "authorization: Bearer <READ_TOKEN>" https://ple-reports.<sub>.workers.dev/v1/top
```

Optional:

- Own domain: in the dashboard, Workers & Pages, then `ple-reports`, then Settings, then Domains & Routes, e.g.
  `reports.example.org`.
- Abuse protection: Security, then WAF, then Rate limiting rules (free plan: one rule), e.g. 10 requests per
  10 seconds per IP on `/v1/report`.

## 3. In PLE

1. First-run wizard: a checkbox "Share anonymous error logs to improve this app", unchecked, plus a line on what is
   sent. Settings get the same switch and "Show what would be sent".
2. The engine catches tweak exceptions (`onLoad`, handlers, uncaught in tweak threads) and app crashes
   (`Thread.setDefaultUncaughtExceptionHandler` in the manager). It writes a scrubbed report to
   `files/ple/reports/` and sends it later.
3. The URL goes in the app's config (so it can change without a new tweak), not hard-coded in tweaks.
4. Privacy note in README and the app: what is collected, 90 days kept, how to turn it off.

## 4. Reading reports

- `GET /v1/top?days=7`: the most common problems, counted by distinct phones.
- `GET /v1/reports?tweak=net.ple.youtube-gdata`: the newest reports of one tweak, with logs.
- Dashboard: D1, then `ple-reports`, then Console, for any SQL query.

An alternative to D1 is GitHub Issues: the Worker opens an issue per new `signature`, using a fine-grained token
with only Issues: write on one repository. That suits few reports; D1 is better once there are many.
