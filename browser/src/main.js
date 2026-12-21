'use strict';
// NullRoute Browser — Electron main process: window, tabs, navigation, history.
const path = require('path');
const { app, BrowserWindow, WebContentsView, ipcMain, session, shell } = require('electron');
const { toUrl, isNavigable } = require('./lib/omnibox');
const { History } = require('./lib/history');
const { Blocker, siteOf } = require('./lib/blocker');
const { Uncloaker, loadTargets } = require('./lib/cname');
const { PageFilters, buildPreload } = require('./lib/filters');
const { SiteShields } = require('./lib/site-shields');
const { Settings } = require('./lib/settings');

// Compiled rulesets: `make lists` writes them to dist/chrome; tests point NULLROUTE_RULES elsewhere.
const APP_RESOURCES = app.isPackaged ? process.resourcesPath : path.join(__dirname, '..', '..');
const RULES_DIR = process.env.NULLROUTE_RULES || path.join(APP_RESOURCES, 'dist', 'chrome');
// CNAME-uncloaking targets, written by `make lists` next to the DNS lists.
const CNAME_TARGETS = process.env.NULLROUTE_CNAME_TARGETS || path.join(APP_RESOURCES, 'dist', 'dns', 'cname_targets.txt');
// Testing only: a JSON file { host: cnameTarget } used instead of DNS.
const CNAME_FIXTURE = process.env.NULLROUTE_CNAME_FIXTURE;

// Tests point the profile at a temp directory so runs never share state.
if (process.env.NULLROUTE_PROFILE) app.setPath('userData', process.env.NULLROUTE_PROFILE);
app.commandLine.appendSwitch('disable-third-party-cookies');

const CHROME_HEIGHT = 80; // tab strip + toolbar, must match ui.css
const HOME = 'about:blank';

let win;
let history;
const tabs = new Map(); // id -> WebContentsView
let order = [];
let activeId = null;
let nextId = 1;
let panelOpen = false;
let blocker;
let uncloaker;
let pageFilters;
let shields;
let settings;
const byWc = new Map(); // webContents id -> { tab id, blocked count, top URL, allowAll }

function tabState() {
  return order.map((id) => {
    const wc = tabs.get(id).webContents;
    return {
      id,
      title: (wc.getURL() || HOME) === HOME ? 'New tab' : wc.getTitle() || wc.getURL(),
      url: wc.getURL(),
      loading: wc.isLoading(),
      canBack: wc.navigationHistory.canGoBack(),
      canForward: wc.navigationHistory.canGoForward(),
      active: id === activeId,
      blocked: byWc.get(wc.id)?.blocked || 0,
      shields: (() => { try { return shields?.forHost(new URL(wc.getURL()).hostname) || null; } catch { return null; } })(),
    };
  });
}

function pushState() {
  if (win && !win.isDestroyed()) win.webContents.send('tabs', tabState());
}

let statePushQueued = false;
function pushStateSoon() {
  if (statePushQueued) return;
  statePushQueued = true;
  setTimeout(() => { statePushQueued = false; pushState(); }, 80);
}

function layout() {
  if (!win) return;
  const [w, h] = win.getContentSize();
  for (const [id, view] of tabs) {
    view.setBounds({ x: 0, y: CHROME_HEIGHT, width: w, height: Math.max(0, h - CHROME_HEIGHT) });
    view.setVisible(id === activeId && !panelOpen);
  }
}

function createTab(url = HOME, activate = true) {
  const view = new WebContentsView({
    webPreferences: { contextIsolation: true, sandbox: true, nodeIntegration: false, webviewTag: false },
  });
  const id = nextId++;
  const wc = view.webContents;
  tabs.set(id, view);
  byWc.set(wc.id, { id, blocked: 0, top: '', topSite: '', allowAll: false });
  order.push(id);
  win.contentView.addChildView(view);

  // Pop-ups open as new tabs; non-web schemes are refused.
  wc.setWindowOpenHandler(({ url: target }) => {
    if (isNavigable(target)) createTab(target);
    return { action: 'deny' };
  });
  const guard = (e, target) => { if (!isNavigable(target)) e.preventDefault(); };
  wc.on('will-navigate', guard);
  wc.on('will-redirect', guard);
  wc.on('before-input-event', (e, input) => { if (shortcut(input)) e.preventDefault(); });
  wc.on('did-navigate', (_e, u) => history.add(u, wc.getTitle()));
  wc.on('did-navigate-in-page', (_e, u, isMainFrame) => { if (isMainFrame) history.add(u, wc.getTitle()); });
  wc.on('page-title-updated', (_e, title) => { history.setTitle(wc.getURL(), title); pushState(); });
  for (const ev of ['did-start-loading', 'did-stop-loading', 'did-navigate', 'did-navigate-in-page']) wc.on(ev, pushState);

  if (activate) activeId = id;
  layout();
  wc.loadURL(isNavigable(url) ? url : HOME).catch(() => {}); // load errors show as an error page
  pushState();
  return id;
}

function closeTab(id) {
  const view = tabs.get(id);
  if (!view) return;
  const idx = order.indexOf(id);
  win.contentView.removeChildView(view);
  byWc.delete(view.webContents.id);
  view.webContents.close();
  tabs.delete(id);
  order.splice(idx, 1);
  if (order.length === 0) return createTab();
  if (activeId === id) activeId = order[Math.min(idx, order.length - 1)];
  layout();
  pushState();
}

function activate(id) {
  if (!tabs.has(id)) return;
  activeId = id;
  layout();
  pushState();
}

const active = () => tabs.get(activeId)?.webContents;

// Keyboard shortcuts work whether the toolbar or the page has focus.
function shortcut(input) {
  if (input.type !== 'keyDown') return false;
  const mod = input.control || input.meta;
  const k = input.key.toLowerCase();
  if (mod && k === 't') { createTab(); win.webContents.send('focus-address'); return true; }
  if (mod && k === 'w') { closeTab(activeId); return true; }
  if (mod && k === 'l') { win.webContents.focus(); win.webContents.send('focus-address'); return true; }
  if (mod && k === 'h') { win.webContents.send('toggle-history'); return true; }
  if ((mod && k === 'r') || input.key === 'F5') { active()?.reload(); return true; }
  if (input.alt && input.key === 'ArrowLeft') { active()?.navigationHistory.goBack(); return true; }
  if (input.alt && input.key === 'ArrowRight') { active()?.navigationHistory.goForward(); return true; }
  if (input.control && input.key === 'Tab') {
    const i = order.indexOf(activeId);
    activate(order[(i + (input.shift ? order.length - 1 : 1)) % order.length]);
    return true;
  }
  return false;
}

// Only the browser's own UI may call these.
function handle(channel, fn) {
  ipcMain.handle(channel, (event, ...args) => {
    if (!win || event.sender !== win.webContents) throw new Error('forbidden');
    return fn(...args);
  });
}

handle('tab:new', (url) => createTab(url ? toUrl(url) || HOME : HOME));
handle('tab:close', (id) => closeTab(id));
handle('tab:activate', (id) => activate(id));
handle('tabs:get', () => tabState());
handle('nav:go', (input) => {
  const url = toUrl(input, (q) => settings.searchUrl(q));
  if (!url) return false;
  active()?.loadURL(url).catch(() => {});
  return url;
});
handle('nav:back', () => active()?.navigationHistory.goBack());
handle('nav:forward', () => active()?.navigationHistory.goForward());
handle('nav:reload', () => active()?.reload());
handle('nav:stop', () => active()?.stop());
handle('history:list', (q) => history.list(q));
handle('history:clear', () => history.clear());
handle('shields:get', () => { try { return shields.forHost(new URL(active()?.getURL() || '').hostname); } catch { return null; } });
handle('shields:set', (site, key, value) => {
  const result = shields.set(site, key, value);
  // Reload applies cosmetic/scriptlet changes at document start.
  active()?.reload();
  pushState();
  return result;
});
handle('settings:get', () => settings.get());
handle('settings:set', (key, value) => {
  const next = settings.set(key, value);
  if (key === 'farbling') active()?.reload();
  return next;
});
handle('blocker:info', () => ({
  files: blocker?.files || [], rules: blocker?.rules.length || 0, cnameTargets: uncloaker?.size || 0,
  cosmetic: !!pageFilters?.cosmetic, scriptletSites: Object.keys(pageFilters?.scriptlets.byDomain || {}).length,
}));
handle('ui:panel', (open) => { panelOpen = !!open; layout(); });

// Blocks matching requests from tab pages and counts them per tab. The counter
// resets when the tab starts loading a new top-level page. Click IDs are
// stripped from page and frame URLs by redirect, and subresources whose host
// is a CNAME alias of a known tracker are blocked (first lookup per host waits
// for DNS; results are cached).
function startBlocking() {
  blocker = Blocker.fromDir(RULES_DIR);
  shields = new SiteShields(path.join(app.getPath('userData'), 'site-shields.json'));
  if (!blocker.files) console.warn(`NullRoute: no compiled rulesets in ${RULES_DIR}; run \`make lists\`. Blocking is off.`);
  const fixture = CNAME_FIXTURE && JSON.parse(require('fs').readFileSync(CNAME_FIXTURE, 'utf8'));
  uncloaker = new Uncloaker(loadTargets(CNAME_TARGETS), fixture ? async (h) => (fixture[h] ? [fixture[h]] : []) : undefined);
  if (!uncloaker.size) console.warn(`NullRoute: no CNAME targets in ${CNAME_TARGETS}; CNAME uncloaking is off.`);
  session.defaultSession.webRequest.onBeforeRequest((details, cb) => {
    const t = byWc.get(details.webContentsId);
    if (!t) return cb({}); // the browser's own UI, or a closed tab
    if (details.resourceType === 'mainFrame') {
      let site = '';
      try {
        const host = new URL(details.url).hostname;
        site = shields.forHost(host).site;
        t.topSite = siteOf(host);
      } catch { t.topSite = ''; /* non-web */ }
      const siteFlags = shields.forHost(site);
      if (siteFlags.blocking === false) { t.blocked = 0; t.top = details.url; t.allowAll = true; pushState(); return cb({}); }
      const d = blocker.decide({ url: details.url, resourceType: 'mainFrame', method: details.method });
      if (d.redirectUrl) return cb({ redirectURL: d.redirectUrl }); // comes back here without the click IDs
      t.blocked = d.block ? 1 : 0;
      t.top = details.url;
      t.allowAll = d.action === 'allowAllRequests';
      pushState();
      return cb({ cancel: d.block });
    }
    if (t.allowAll) return cb({});
    if (shields.forHost(new URL(t.top || '').hostname).blocking === false) return cb({});
    const d = blocker.decide({ url: details.url, resourceType: details.resourceType, initiatorUrl: t.top, method: details.method });
    if (d.redirectUrl) return cb({ redirectURL: d.redirectUrl });
    if (d.block) { t.blocked++; pushStateSoon(); return cb({ cancel: true }); }
    if (d.action === 'allow') return cb({}); // an explicit allow is not second-guessed by the CNAME chain
    let host = '';
    try { host = new URL(details.url).hostname; } catch { /* not a URL */ }
    // CNAME cloaking is a first-party alias technique. Direct third-party
    // trackers have already gone through the filter rules, so skip DNS for
    // their hosts and keep normal subresource loads from waiting on DNS.
    if (!host || !t.topSite || siteOf(host) !== t.topSite) return cb({});
    uncloaker.check(host).then((target) => {
      if (target && byWc.get(details.webContentsId) === t) { t.blocked++; pushStateSoon(); }
      cb({ cancel: !!target });
    });
  });
}

// Cosmetic CSS and scriptlets: a preload in every web frame of a tab asks for
// its own frame's filters (synchronously, so they apply before page scripts).
async function startPageFilters() {
  pageFilters = await PageFilters.fromDir(RULES_DIR);
  if (!pageFilters.cosmetic) console.warn(`NullRoute: no cosmetic.json in ${RULES_DIR}; element hiding is off.`);
  const file = path.join(app.getPath('userData'), 'page-preload.js');
  require('fs').writeFileSync(file, buildPreload());
  session.defaultSession.registerPreloadScript({ type: 'frame', filePath: file, matches: ['http://*/*', 'https://*/*'] });
  ipcMain.on('page:filters', (event) => {
    // Only tab pages get filters, and only for the frame that asks.
    const f = byWc.has(event.sender.id) && event.senderFrame ? pageFilters.forUrl(event.senderFrame.url) : null;
    if (!f) { event.returnValue = null; return; }
    const host = new URL(event.senderFrame.url).hostname;
    const flags = shields.forHost(host);
    if (flags.cosmetic === false) f.css = '';
    if (flags.scriptlets === false) f.scriptlets = null;
    f.fingerprinting = settings.get().farbling && flags.fingerprinting !== false;
    event.returnValue = f;
  });
}

app.whenReady().then(async () => {
  settings = new Settings(path.join(app.getPath('userData'), 'settings.json'));
  startBlocking();
  await startPageFilters();
  history = new History(path.join(app.getPath('userData'), 'history.json'));
  win = new BrowserWindow({
    width: 1280,
    height: 820,
    title: 'NullRoute Browser',
    backgroundColor: '#15171c',
    webPreferences: {
      preload: path.join(__dirname, 'ui', 'preload.js'),
      contextIsolation: true,
      sandbox: true,
      nodeIntegration: false,
    },
  });
  win.webContents.on('before-input-event', (e, input) => { if (shortcut(input)) e.preventDefault(); });
  // The UI never navigates; anything it tries to open goes to the system browser only if it is a web link.
  win.webContents.on('will-navigate', (e) => e.preventDefault());
  win.webContents.setWindowOpenHandler(({ url }) => { if (/^https?:/.test(url)) shell.openExternal(url); return { action: 'deny' }; });
  win.on('resize', layout);
  win.on('closed', () => { win = null; });
  win.loadFile(path.join(__dirname, 'ui', 'index.html'));
  win.webContents.once('did-finish-load', () => {
    const start = process.argv.slice(1).find((a) => /^https?:\/\//.test(a));
    createTab(start || HOME);
  });
});

app.on('window-all-closed', () => app.quit());
let clearedBeforeQuit = false;
app.on('before-quit', (event) => {
  if (!settings?.get().clearOnExit || clearedBeforeQuit) return;
  // Electron does not wait for async before-quit listeners. Cancel once, clear,
  // then quit again so the setting actually finishes before the app exits.
  event.preventDefault();
  Promise.all([
    session.defaultSession.clearStorageData({ storages: ['cookies', 'filesystem', 'indexdb', 'localstorage', 'shadercache', 'websql', 'serviceworkers', 'cachestorage'] }),
    session.defaultSession.clearCache(),
  ]).catch((error) => console.warn('NullRoute: could not fully clear profile data on exit:', error.message))
    .finally(() => { clearedBeforeQuit = true; app.quit(); });
});

module.exports = { tabState }; // for tests via electronApp.evaluate
