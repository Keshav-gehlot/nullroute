// Runs in every frame before the page's own scripts. Shields.kt fills in __BRIDGE__ (a fresh random
// name each launch) and puts the shared page scripts in place of the slot comments below.
(() => {
  'use strict';
  const app = window.__BRIDGE__;
  if (!app) return;
  try { delete window.__BRIDGE__; } catch { /* stays, under a name no page can guess */ }

  const web = /^https?:/.test(document.baseURI);
  if (!web) return;
  const here = document.baseURI; // about:blank and srcdoc frames answer with their parent's address
  let cfg;
  try { cfg = JSON.parse(app.rules(here)); } catch { return; }
  if (!cfg) return;

  try { Object.defineProperty(Navigator.prototype, 'globalPrivacyControl', { get: () => true, configurable: true }); } catch { /* ignore */ }

  /* __LIBRARY__ */
  if (cfg.calls.length) __nullrouteScriptlets({ calls: cfg.calls });
  if (cfg.farble) { /* __FARBLE__ */ }
  if (cfg.youtube) { /* __YOUTUBE__ */ }

  // ---- hiding ----------------------------------------------------------------------------------
  // A constructed sheet isn't subject to the page's Content-Security-Policy, unlike a <style> tag.
  const doc = document;
  const sheet = new CSSStyleSheet();
  const attach = () => {
    if (!doc.adoptedStyleSheets.includes(sheet)) doc.adoptedStyleSheets = [...doc.adoptedStyleSheets, sheet];
  };
  const add = (css) => {
    for (const rule of css.split('\n')) if (rule) try { sheet.insertRule(rule, sheet.cssRules.length); } catch { /* one odd selector */ }
    if (sheet.cssRules.length) attach();
  };
  if (cfg.css) add(cfg.css);

  // Most generic rules name one class or id. Rather than give every frame all 13,000 of them, ask
  // for the ones whose class or id is really on the page, as it appears.
  const seen = new Set();
  let fresh = [];
  const note = (t) => { if (!seen.has(t)) { seen.add(t); fresh.push(t); } };
  const survey = (el) => {
    if (el.id && typeof el.id === 'string') note('#' + el.id);
    const c = el.classList;
    if (c) for (let i = 0; i < c.length; i++) note('.' + c[i]);
  };
  const ask = () => {
    if (!fresh.length) return;
    const list = fresh; fresh = [];
    for (let i = 0; i < list.length; i += 2000) {
      const css = app.hide(here, list.slice(i, i + 2000).filter((t) => !t.includes(' ')).join(' '));
      if (css) add(css);
    }
  };

  // Blocked pictures and frames leave a hole; close it.
  const collapse = (el) => {
    const src = el.src || el.data;
    if (src && /^https?:/.test(src) && app.blocks(here, src, el.localName === 'img' ? 2 : 32)) el.style.setProperty('display', 'none', 'important');
  };
  addEventListener('error', (e) => { const t = e.target; if (t && t.localName === 'img') collapse(t); }, true);

  let queued = false;
  let roots = [];
  const work = () => {
    queued = false;
    const list = roots; roots = [];
    for (const el of list) {
      // Added and taken away again at once: a bait, put there to see whether it gets hidden.
      if (!el.isConnected) continue;
      if (cfg.generic) { survey(el); for (const x of el.querySelectorAll('[id],[class]')) survey(x); }
      if (el.localName === 'iframe') collapse(el); else for (const x of el.getElementsByTagName('iframe')) collapse(x);
    }
    ask();
    if (sheet.cssRules.length) attach(); // a page that replaces its sheets drops ours too
  };
  const later = () => { if (!queued) { queued = true; setTimeout(work, 30); } };

  // Some pop-under networks paste their loader straight into the page and hop to a fresh domain
  // whenever one is blocked, so there is no address to go by. The loader stays the same: PopAds has
  // its settings in it, Propeller and one that makes up a new domain every few hours their code tables.
  // An observer hears of an inline script just before it runs, in time to turn it into plain text.
  const LOADER = /popundersPerIP|wd%60andp%5E|BCEFGHIJKLMNOPQRTUVWXYZ123456789/;
  const defuse = (s) => {
    if (s.src || s.textContent.length > 200_000 || !LOADER.test(s.textContent)) return;
    s.type = 'text/plain';
    app.count('https://pop-under/');
  };
  new MutationObserver((records) => {
    for (const r of records) {
      if (r.type === 'attributes') { if (cfg.generic && r.target.isConnected) survey(r.target); continue; }
      for (const n of r.addedNodes) if (n.nodeType === 1) { roots.push(n); if (cfg.noPopups && n.localName === 'script') defuse(n); }
    }
    if (roots.length || fresh.length) later();
  }).observe(doc, { subtree: true, childList: true, attributes: true, attributeFilter: ['class', 'id'] });

  // ---- WebSocket -------------------------------------------------------------------------------
  // The only traffic a WebView doesn't show the app, and a known way around ad blockers.
  const Socket = window.WebSocket;
  if (Socket) window.WebSocket = new Proxy(Socket, {
    construct(target, args, self) {
      let url = '';
      try { url = new URL(args[0], here).href.replace(/^ws/, 'http'); } catch { /* let it fail as usual */ }
      if (url && app.blocks(here, url, 512)) { app.count(url); args = ['wss://0.0.0.0/']; }
      return Reflect.construct(target, args, self);
    },
  });

  // ---- invisible click traps -------------------------------------------------------------------
  // The usual trick on streaming sites: a transparent layer over the player whose only job is to
  // open an ad. The app stops the window; here the layer that asked for it is taken out of the way,
  // so the next tap reaches the button underneath.
  const covers = (el) => {
    const r = el.getBoundingClientRect();
    return r.width * r.height > innerWidth * innerHeight * 0.3 || (r.width > innerWidth * 0.8 && r.height > 120);
  };
  const empty = (el) => {
    const s = getComputedStyle(el);
    if (s.position !== 'fixed' && s.position !== 'absolute') return false;
    if (parseFloat(s.opacity) < 0.05) return true;
    if (el.innerText && el.innerText.trim()) return false;
    if (s.backgroundImage !== 'none' || !/^rgba\(.*, 0(\.0\d*)?\)$|^transparent$/.test(s.backgroundColor)) return false;
    return !el.querySelector('img,video,canvas,svg,iframe,button,input,select,textarea');
  };
  addEventListener('click', (e) => {
    if (!e.isTrusted || !(e.target instanceof Element)) return;
    let trap = e.target;
    while (trap && trap !== doc.body && trap !== doc.documentElement && !(empty(trap) && covers(trap))) trap = trap.parentElement;
    if (!trap || trap === doc.body || trap === doc.documentElement) return;
    const link = trap.closest('a[href]');
    if (link && link.target === '_blank') { e.preventDefault(); e.stopImmediatePropagation(); trap.style.setProperty('display', 'none', 'important'); return; }
    const before = app.popups();
    setTimeout(() => { if (app.popups() > before) trap.style.setProperty('display', 'none', 'important'); }, 400);
  }, true);

  if (cfg.nags) { /* __ANTINAG__ */ }
})();
