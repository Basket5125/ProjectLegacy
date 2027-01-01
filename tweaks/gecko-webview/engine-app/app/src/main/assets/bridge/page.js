"use strict";
// Runs in each page before the page's own scripts: objects of the app, scripts from the app, size of the page.
(() => {
  const page = window.wrappedJSObject;
  let sameOrigin = true;
  try {
    void window.top.document;
    sameOrigin = window.top === window || !!window.top.document;
  } catch (e) {
    sameOrigin = false;
  }
  if (!sameOrigin) {
    return;
  }

  // The engine answers this instead of showing a dialog. It is the only way to get an answer without leaving the script.
  const ask = o => {
    try {
      return JSON.parse(window.prompt("ple-webview:" + JSON.stringify(o)));
    } catch (e) {
      return null;
    }
  };

  // Chromium writes them like this, and some apps take the text apart themselves.
  const ascii = s => s.replace(/[<\u007f-\uffff]/g, c => "\\u" + c.charCodeAt(0).toString(16).toUpperCase().padStart(4, "0"));

  const plain = v => v === undefined || typeof v === "function" || typeof v === "symbol" ? null
    : typeof v === "object" && v !== null ? String(v) : v;

  const define = (name, methods) => {
    const o = new page.Object();
    for (const method of methods) {
      exportFunction((...args) => {
        const r = ask({op: "java", name, method, args: args.map(plain)});
        if (!r || r.error) {
          throw new page.Error(r ? r.error : "Java is not there");
        }
        return r.result === undefined ? undefined : JSON.parse(r.result);
      }, o, {defineAs: method});
    }
    page[name] = o;
  };

  const start = ask({op: "hello"}) || {java: {}, flags: {wide: true, zoom: 100}};
  let flags = start.flags;
  for (const name of Object.keys(start.java)) {
    define(name, start.java[name]);
  }
  if (window.top !== window) {
    return;
  }

  // Like a WebView without setUseWideViewPort: as wide as the screen unless the page says otherwise further down.
  if (!flags.wide) {
    const add = () => {
      const meta = document.createElement("meta");
      meta.name = "viewport";
      meta.content = "width=device-width";
      (document.head || document.documentElement).prepend(meta);
    };
    if (document.documentElement) {
      add();
    } else {
      new MutationObserver((list, observer) => {
        if (document.documentElement) {
          observer.disconnect();
          add();
        }
      }).observe(document, {childList: true});
    }
  }

  const port = browser.runtime.connectNative("ple");

  // console.log and errors, for onConsoleMessage.
  if (flags.console) {
    const tell = (level, text, source, line) => port.postMessage({op: "console", level, text, source, line});
    for (const level of ["debug", "log", "info", "warn", "error"]) {
      const old = page.console[level];
      exportFunction((...args) => {
        const at = /@(.*):(\d+):\d+$/m.exec((new page.Error().stack || "").split("\n").filter(l => !l.includes("moz-extension:")).join("\n"));
        tell(level, args.map(a => {
          try {
            return String(a);
          } catch (e) {
            return "";
          }
        }).join(" "), at ? at[1] : location.href, at ? Number(at[2]) : 0);
        old.call(page.console, ...args);
      }, page.console, {defineAs: level});
    }
    window.addEventListener("error", e => {
      if (e.message) {
        tell("error", "Uncaught " + e.message.replace(/^uncaught (exception: )?/i, ""), e.filename, e.lineno);
      }
    });
  }

  // setTextZoom: Gecko knows one only for all pages together, so the sizes are changed here.
  const sizes = new WeakMap();
  const zoom = root => {
    const list = [root, ...root.querySelectorAll("*")].filter(e => e.style);
    const now = list.map(e => sizes.has(e) ? sizes.get(e) : parseFloat(getComputedStyle(e).fontSize));
    list.forEach((e, i) => {
      if (now[i]) {
        sizes.set(e, now[i]);
        e.style.setProperty("font-size", now[i] * flags.zoom / 100 + "px", "important");
      }
    });
  };
  let zoomed = false;
  const textZoom = () => {
    if (!document.body || !zoomed && flags.zoom === 100) {
      return;
    }
    if (!zoomed) {
      zoomed = true;
      new MutationObserver(list => {
        for (const m of list) {
          for (const n of m.addedNodes) {
            if (n.nodeType === 1 && n.isConnected && !sizes.has(n)) {
              // Its size comes from a parent that is already changed.
              const before = sizes.get(n.parentElement);
              const own = parseFloat(getComputedStyle(n).fontSize);
              if (before && Math.abs(own - before * flags.zoom / 100) < 0.01) {
                sizes.set(n, before);
              }
              zoom(n);
            }
          }
        }
      }).observe(document.body, {childList: true, subtree: true});
    }
    zoom(document.body);
  };

  /** Images that were kept away, once they may come. */
  const images = () => {
    for (const i of document.images) {
      if (i.complete && !i.naturalWidth && i.src) {
        i.src = i.src;
      }
    }
    for (const l of document.querySelectorAll("link[rel~=stylesheet]")) {
      l.href = l.href;
    }
  };

  browser.runtime.sendMessage(flags).catch(() => {});
  port.onMessage.addListener(m => {
    if (m.op === "flags") {
      const old = flags;
      flags = m.flags;
      const known = browser.runtime.sendMessage(flags).catch(() => {});
      if (old.zoom !== flags.zoom) {
        textZoom();
      }
      if (old.noImages && !flags.noImages) {
        known.then(images);
      }
      return;
    }
    if (m.op === "java") {
      define(m.name, m.methods);
      return;
    }
    let result;
    try {
      result = page.eval(m.code);
    } catch (e) {
      if (e && e.name === "EvalError") { // The page forbids eval. Here it is allowed, with a view of the same page.
        try {
          result = (0, eval)(m.code);
        } catch (e2) {
          console.error(e2);
        }
      } else {
        console.error(e);
      }
    }
    let text;
    try {
      text = JSON.stringify(result);
    } catch (e) {
      text = undefined;
    }
    port.postMessage({op: "script", script: m.script, result: text === undefined ? "null" : ascii(text)});
  });

  const cookies = () => {
    try {
      if (document.cookie) {
        port.postMessage({op: "cookies", url: location.href, value: document.cookie});
      }
    } catch (e) {
      // A page without an address has none.
    }
  };
  let height = 0;
  const size = () => {
    const root = document.documentElement;
    const h = Math.ceil(Math.max(root.getBoundingClientRect().height, document.body ? document.body.scrollHeight : 0)
      * window.devicePixelRatio);
    if (h !== height) {
      height = h;
      port.postMessage({op: "size", h});
    }
  };
  document.addEventListener("DOMContentLoaded", () => {
    textZoom();
    size();
    new ResizeObserver(size).observe(document.documentElement);
    if (document.body) {
      new ResizeObserver(size).observe(document.body);
    }
  });
  window.addEventListener("load", () => {
    size();
    cookies();
  });
  window.addEventListener("pagehide", cookies);
})();
