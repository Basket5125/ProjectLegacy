"use strict";
// Cookies for CookieManager. Gecko has no way to read or set those of one app, so they are read from the traffic,
// and the app's own are added to it. The page an app opens carries the header X-Ple-View, taken out again here.
const port = browser.runtime.connectNative("ple.back");
const apps = new Map(); // tab: app
const pending = new Map(); // app: [{url, value}] cookies that the app set and that Gecko does not have yet
const views = new Map(); // tab: {key, root, intercept, noImages}, what the app wants of each request
const asked = new Map(); // number: what to do with the answer
let last = 0;
const types = ["main_frame", "sub_frame", "xmlhttprequest"];
const all = {urls: ["http://*/*", "https://*/*"]};

const matches = (c, url) => {
  const a = new URL(c.url), b = new URL(url);
  const domain = /;\s*domain=\.?([^;\s]+)/i.exec(c.value);
  const path = /;\s*path=([^;\s]+)/i.exec(c.value);
  const host = domain ? domain[1].toLowerCase() : a.hostname;
  return (b.hostname === host || (domain && b.hostname.endsWith("." + host))) && b.pathname.startsWith(path ? path[1] : "/")
    && (b.protocol === "https:" || !/;\s*secure/i.test(c.value));
};
const gone = c => /;\s*max-age=(0|-)/i.test(c.value) || (d => d && Date.parse(d[1]) < Date.now())(/;\s*expires=([^;]+)/i.exec(c.value));
const own = (app, url) => (pending.get(app) || []).filter(c => matches(c, url));

const add = (app, list) => {
  const now = pending.get(app) || [];
  for (const c of list) {
    const name = c.value.split("=")[0].trim();
    const at = now.findIndex(o => o.url === c.url && o.value.split("=")[0].trim() === name);
    if (at >= 0) {
      now.splice(at, 1);
    }
    now.push(c);
  }
  pending.set(app, now);
};

port.onMessage.addListener(m => {
  if (m.op === "set") {
    add(m.app, [{url: m.url, value: m.value}]);
  } else if (m.op === "clear") {
    pending.delete(m.app);
  } else if (m.op === "trust") {
    trust(m);
  } else if (m.op === "left") {
    trusted.forEach(t => t.apps.delete(m.app));
  } else if (m.op === "answer") {
    asked.get(m.id)(m.url);
    asked.delete(m.id);
  }
});

// The app's shouldInterceptRequest. What it gives is then loaded from the engine app's own little server.
const ask = (view, d) => new Promise(done => {
  asked.set(++last, done);
  port.postMessage({op: "ask", id: last, view: view.key, url: d.url, main: d.type === "main_frame"});
});

const watch = d => {
  const view = views.get(d.tabId);
  if (!view || d.type === "main_frame" || d.url.startsWith(view.root)) {
    return {};
  }
  if (view.noImages && (d.type === "image" || d.type === "imageset")) {
    return {cancel: true};
  }
  return view.intercept ? ask(view, d).then(url => url ? {redirectUrl: url} : {}) : {};
};

// Most apps want none of this, and then the requests do not come here at all.
const view = (tab, v) => {
  views.set(tab, v);
  if ((v.intercept || v.noImages) && !browser.webRequest.onBeforeSendHeaders.hasListener(watch)) {
    browser.webRequest.onBeforeSendHeaders.addListener(watch, all, ["blocking"]);
  }
};

// From page.js, when the app changes its settings, and for pages that were not loaded with a header.
browser.runtime.onMessage.addListener((m, sender) => {
  if (sender.tab) {
    apps.set(sender.tab.id, m.app);
    view(sender.tab.id, m);
  }
});

// Gecko lets a bad certificate through for everybody once anybody said yes. Here each app answers for itself.
const trusted = new Map(); // host:port: {cert, apps}
const place = url => (u => u.hostname + ":" + (u.port || 443))(new URL(url));
const guard = d => {
  const t = trusted.get(place(d.url));
  const app = apps.get(d.tabId);
  if (!t || (app && t.apps.has(app))) {
    return {};
  }
  const v = views.get(d.tabId);
  if (!app || !v || d.type !== "main_frame") {
    return {cancel: true};
  }
  return new Promise(done => {
    asked.set(++last, yes => {
      if (yes) {
        t.apps.add(app);
      }
      done({cancel: !yes});
    });
    port.postMessage({op: "certificate", id: last, view: v.key, url: d.url, cert: t.cert});
  });
};
const trust = m => {
  const t = trusted.get(place(m.url));
  trusted.set(place(m.url), {cert: m.value, apps: new Set([...t ? t.apps : [], m.app])});
  if (!browser.webRequest.onBeforeSendHeaders.hasListener(guard)) {
    browser.webRequest.onBeforeSendHeaders.addListener(guard, {urls: ["https://*/*", "wss://*/*"]}, ["blocking"]);
  }
  port.postMessage({op: "trusted", app: m.app, url: m.url});
};

const main = (d, result) => {
  const v = views.get(d.tabId);
  return d.type === "main_frame" && v && v.intercept && !d.url.startsWith(v.root)
    ? ask(v, d).then(url => url ? {redirectUrl: url} : result) : result;
};

browser.webRequest.onBeforeSendHeaders.addListener(d => {
  let headers = d.requestHeaders;
  const mark = headers.find(h => h.name.toLowerCase() === "x-ple-view");
  if (mark) {
    const m = JSON.parse(decodeURIComponent(mark.value));
    apps.set(d.tabId, m.app);
    view(d.tabId, m.view);
    add(m.app, m.cookies);
    headers = headers.filter(h => h !== mark);
  }
  const mine = own(apps.get(d.tabId), d.url);
  if (!mark && !mine.length) {
    return main(d, {});
  }
  if (mine.length) {
    const old = headers.find(h => h.name.toLowerCase() === "cookie");
    const jar = new Map();
    for (const c of old ? old.value.split(/;\s*/) : []) {
      jar.set(c.split("=")[0], c);
    }
    for (const c of mine) {
      const pair = c.value.split(";")[0].trim();
      if (gone(c)) {
        jar.delete(pair.split("=")[0]);
      } else {
        jar.set(pair.split("=")[0], pair);
      }
    }
    headers = headers.filter(h => h !== old);
    if (jar.size) {
      headers.push({name: "Cookie", value: [...jar.values()].join("; ")});
    }
  }
  return main(d, {requestHeaders: headers});
}, {...all, types}, ["blocking", "requestHeaders"]);

browser.webRequest.onHeadersReceived.addListener(d => {
  const app = apps.get(d.tabId);
  if (!app) {
    return {};
  }
  const set = d.responseHeaders.filter(h => h.name.toLowerCase() === "set-cookie").flatMap(h => h.value.split("\n"));
  if (set.length) {
    port.postMessage({op: "set", app, url: d.url, values: set});
  }
  const mine = own(app, d.url);
  if (!mine.length) {
    return {};
  }
  pending.set(app, pending.get(app).filter(c => !mine.includes(c)));
  // In one header, as Gecko keeps them itself. Those of the site come last and win.
  const value = [...mine.map(c => c.value), ...set].join("\n");
  return {responseHeaders: [...d.responseHeaders.filter(h => h.name.toLowerCase() !== "set-cookie"), {name: "Set-Cookie", value}]};
}, {...all, types}, ["blocking", "responseHeaders"]);
