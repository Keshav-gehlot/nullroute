'use strict';
// NullRoute Browser — Electron main process: window, tabs, shields, YouTube defense,
// bookmarks, find-in-page, downloads, HTTPS-Only, tracking-param stripping, and LAN sync.
const fs = require('fs');
const os = require('os');
const path = require('path');
const { app, BrowserWindow, WebContentsView, ipcMain, session, shell, dialog, clipboard } = require('electron');
const { toUrl, isNavigable } = require('./lib/omnibox');
const { History } = require('./lib/history');
const { Bookmarks } = require('./lib/bookmarks');
const { UserRules } = require('./lib/user-rules');
const { Blocker, siteOf } = require('./lib/blocker');
const { Uncloaker, loadTargets } = require('./lib/cname');
const { PageFilters, buildPreload } = require('./lib/filters');
const { SiteShields } = require('./lib/site-shields');
const { Settings } = require('./lib/settings');
const { stripTrackingParams, upgradeToHttps } = require('./lib/privacy-params');
const { ListUpdater, readReport } = require('./lib/list-update');
const { SyncServer, SCHEMA, DEFAULT_PORT, generateToken, mergeSyncPayload } = require('./lib/sync');

// Compiled rulesets: `make lists` writes them to dist/chrome; tests point NULLROUTE_RULES elsewhere.
const APP_RESOURCES = app.isPackaged ? process.resourcesPath : path.join(__dirname, '..', '..');
const TEST_RULES = process.env.NULLROUTE_RULES;
const BUNDLED_LISTS = path.join(APP_RESOURCES, 'dist');
const CNAME_FIXTURE = process.env.NULLROUTE_CNAME_FIXTURE;

if (process.env.NULLROUTE_PROFILE) app.setPath('userData', process.env.NULLROUTE_PROFILE);
app.commandLine.appendSwitch('disable-third-party-cookies');

const BASE_CHROME_HEIGHT = 82; // #strip (38) + #toolbar (44), must match ui.css
const BOOKMARKS_BAR_HEIGHT = 30;
const FIND_BAR_HEIGHT = 40;
const HOME = 'about:blank';

let win;
let history;
let bookmarks;
let userRules;
let syncServer;
let syncConfigFile;
let syncConfig = { token: '', port: DEFAULT_PORT, lastSyncAt: 0, lastPeer: null };
const tabs = new Map(); // id -> WebContentsView
let order = [];
let activeId = null;
let nextId = 1;
let panelOpen = false;
let bookmarksBarOpen = false;
let findOpen = false;
let blocker;
let uncloaker;
let pageFilters;
let lists;
let listsNote = '';
let shields;
let settings;
const byWc = new Map(); // webContents id -> { id, blocked, upgraded, stripped, top, topSite, allowAll, failed }
const httpsUpgradedHosts = new Set(); // hosts we attempted to upgrade from http -> https
const httpsFallbackHosts = new Set(); // hosts that failed HTTPS and fell back to http for this session
const downloads = new Map(); // id -> { id, filename, state, receivedBytes, totalBytes, savePath }
let downloadSeq = 1;

function hostOfUrl(url) {
  try { return new URL(url || '').hostname.toLowerCase(); } catch { return ''; }
}

function isNewTabUrl(url) {
  return !url || url === HOME;
}

function chromeHeight() {
  return BASE_CHROME_HEIGHT + (bookmarksBarOpen ? BOOKMARKS_BAR_HEIGHT : 0) + (findOpen ? FIND_BAR_HEIGHT : 0);
}

function loadSyncConfig() {
  try {
    const raw = JSON.parse(fs.readFileSync(syncConfigFile, 'utf8'));
    if (raw && typeof raw === 'object') {
      syncConfig = {
        token: typeof raw.token === 'string' && raw.token.length >= 16 ? raw.token : generateToken(),
        port: Number.isInteger(raw.port) && raw.port > 1024 && raw.port < 65535 ? raw.port : DEFAULT_PORT,
        lastSyncAt: Number(raw.lastSyncAt) || 0,
        lastPeer: raw.lastPeer || null,
      };
      return;
    }
  } catch { /* create fresh */ }
  syncConfig = { token: generateToken(), port: DEFAULT_PORT, lastSyncAt: 0, lastPeer: null };
  saveSyncConfig();
}

function saveSyncConfig() {
  try {
    fs.mkdirSync(path.dirname(syncConfigFile), { recursive: true });
    fs.writeFileSync(syncConfigFile, JSON.stringify(syncConfig, null, 2));
  } catch { /* retain in memory */ }
}

function buildSyncPayload() {
  const s = settings.get();
  return {
    schema: SCHEMA,
    updatedAt: Date.now(),
    deviceName: `${os.hostname()} (Desktop)`,
    userBlocked: userRules.get().blocked,
    userAllowed: userRules.get().allowed,
    bookmarks: bookmarks.allWithTombstones(),
    siteShields: { ...shields.overrides },
    settings: {
      farbling: s.farbling,
      httpsOnly: s.httpsOnly,
      stripTrackingParams: s.stripTrackingParams,
      youtubeShield: s.youtubeShield,
    },
  };
}

function applySyncPayload(merged) {
  userRules.replace(merged.userBlocked || [], merged.userAllowed || []);
  bookmarks.merge(merged.bookmarks || []);
  if (merged.siteShields && typeof merged.siteShields === 'object') {
    for (const [site, flags] of Object.entries(merged.siteShields)) {
      if (!flags || typeof flags !== 'object') continue;
      for (const [key, value] of Object.entries(flags)) {
        try { shields.set(site, key, value); } catch { /* ignore unknown key */ }
      }
    }
  }
  for (const key of ['farbling', 'httpsOnly', 'stripTrackingParams', 'youtubeShield']) {
    if (typeof merged.settings?.[key] === 'boolean') {
      try { settings.set(key, merged.settings[key]); } catch { /* ignore */ }
    }
  }
  syncConfig.lastSyncAt = Date.now();
  if (merged.deviceName && !merged.deviceName.includes('(Desktop)')) syncConfig.lastPeer = String(merged.deviceName).slice(0, 64);
  saveSyncConfig();
  pushBookmarks();
  pushSyncStatus();
  pushState();
}

function tabState() {
  return order.map((id) => {
    const wc = tabs.get(id).webContents;
    const url = wc.getURL() || HOME;
    const meta = byWc.get(wc.id);
    const host = hostOfUrl(url);
    return {
      id,
      title: isNewTabUrl(url) ? 'New tab' : wc.getTitle() || url,
      url,
      host,
      loading: wc.isLoading(),
      canBack: wc.navigationHistory.canGoBack(),
      canForward: wc.navigationHistory.canGoForward(),
      active: id === activeId,
      blocked: meta?.blocked || 0,
      upgraded: meta?.upgraded || 0,
      stripped: meta?.stripped || 0,
      failed: meta?.failed || null,
      bookmarked: !isNewTabUrl(url) && bookmarks ? bookmarks.has(url) : false,
      shields: host && shields ? shields.forHost(host) : null,
      secure: url.startsWith('https://'),
    };
  });
}

function pushState() {
  if (win && !win.isDestroyed()) win.webContents.send('tabs', tabState());
}

function pushBookmarks() {
  if (win && !win.isDestroyed() && bookmarks) win.webContents.send('bookmarks', bookmarks.list());
}

function pushDownloads() {
  if (win && !win.isDestroyed()) win.webContents.send('downloads', [...downloads.values()].slice(-8).reverse());
}

function pushSyncStatus() {
  if (win && !win.isDestroyed() && syncServer) {
    win.webContents.send('sync-status', {
      ...syncServer.status(),
      lastSyncAt: syncServer.lastSyncAt || syncConfig.lastSyncAt,
      lastPeer: syncServer.lastPeer || syncConfig.lastPeer,
    });
  }
}

let statePushQueued = false;
function pushStateSoon() {
  if (statePushQueued) return;
  statePushQueued = true;
  setTimeout(() => { statePushQueued = false; pushState(); }, 80);
}

function layout() {
  if (!win || win.isDestroyed()) return;
  const [w, h] = win.getContentSize();
  const top = chromeHeight();
  for (const [id, view] of tabs) {
    const url = view.webContents.getURL() || HOME;
    const hideForNewTab = isNewTabUrl(url) && !view.webContents.isLoading();
    view.setBounds({ x: 0, y: top, width: w, height: Math.max(0, h - top) });
    view.setVisible(id === activeId && !panelOpen && !hideForNewTab && !byWc.get(view.webContents.id)?.failed);
  }
}

function createTab(url = HOME, activate = true) {
  const view = new WebContentsView({
    webPreferences: { contextIsolation: true, sandbox: true, nodeIntegration: false, webviewTag: false },
  });
  const id = nextId++;
  const wc = view.webContents;
  tabs.set(id, view);
  byWc.set(wc.id, { id, blocked: 0, upgraded: 0, stripped: 0, top: '', topSite: '', allowAll: false, failed: null });
  order.push(id);
  win.contentView.addChildView(view);

  // A click may open one page. A second one in the same moment is a pop-under, and an address the
  // lists would block inside a page isn't welcome in a tab either.
  let openedAt = 0;
  wc.setWindowOpenHandler(({ url: target }) => {
    if (!isNavigable(target)) return { action: 'deny' };
    const from = wc.getURL();
    const guarded = shields.forHost(hostOfUrl(from)).blocking !== false && userRules.decide(hostOfUrl(target)) !== 'allow';
    const unwanted = Date.now() - openedAt < 1000 || userRules.decide(hostOfUrl(target)) === 'block'
      || blocker.decide({ url: target, resourceType: 'subFrame', initiatorUrl: from }).block;
    if (guarded && unwanted) {
      const meta = byWc.get(wc.id);
      if (meta) meta.blocked++;
      pushStateSoon();
      return { action: 'deny' };
    }
    openedAt = Date.now();
    createTab(target);
    return { action: 'deny' };
  });
  wc.on('render-process-gone', (_e, { reason }) => {
    const meta = byWc.get(wc.id);
    if (!meta || reason === 'clean-exit') return;
    meta.failed = { crashed: true, description: reason === 'oom' ? 'The page ran out of memory.' : 'The page crashed.', url: meta.top };
    layout(); pushState();
  });
  wc.on('unresponsive', () => { const meta = byWc.get(wc.id); if (meta) { meta.failed = { hung: true, url: meta.top }; layout(); pushState(); } });
  wc.on('responsive', () => { const meta = byWc.get(wc.id); if (meta?.failed?.hung) { meta.failed = null; layout(); pushState(); } });
  const guard = (e, target) => { if (!isNavigable(target)) e.preventDefault(); };
  wc.on('will-navigate', guard);
  wc.on('will-redirect', guard);
  wc.on('before-input-event', (e, input) => { if (shortcut(input)) e.preventDefault(); });
  wc.on('did-navigate', (_e, u) => {
    const meta = byWc.get(wc.id);
    if (meta) meta.failed = null;
    history.add(u, wc.getTitle());
    layout();
    pushState();
  });
  wc.on('did-navigate-in-page', (_e, u, isMainFrame) => {
    if (isMainFrame) history.add(u, wc.getTitle());
    layout();
    pushState();
  });
  wc.on('did-start-loading', () => { layout(); pushState(); });
  wc.on('did-stop-loading', () => { layout(); pushState(); });
  wc.on('page-title-updated', (_e, title) => { history.setTitle(wc.getURL(), title); pushState(); });
  wc.on('found-in-page', (_e, result) => {
    if (win && !win.isDestroyed() && id === activeId) {
      win.webContents.send('find-result', {
        activeMatchOrdinal: result.activeMatchOrdinal,
        matches: result.matches,
      });
    }
  });
  wc.on('did-fail-load', (_e, errorCode, errorDescription, validatedURL, isMainFrame) => {
    if (!isMainFrame || errorCode === -3) return; // -3 = aborted (normal during redirects)
    const host = hostOfUrl(validatedURL);
    // Firefox-style HTTPS-Only fallback: if our automatic upgrade fails TLS/connection, allow HTTP once for this session.
    if (validatedURL.startsWith('https://') && host && httpsUpgradedHosts.has(host) && !httpsFallbackHosts.has(host)) {
      httpsUpgradedHosts.delete(host);
      httpsFallbackHosts.add(host);
      wc.loadURL(validatedURL.replace(/^https:/i, 'http:')).catch(() => {});
      return;
    }
    const meta = byWc.get(wc.id);
    if (meta) meta.failed = { code: errorCode, description: errorDescription, url: validatedURL };
    layout();
    pushState();
  });

  if (activate) activeId = id;
  layout();
  wc.loadURL(isNavigable(url) ? url : HOME).catch(() => {});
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
  if (findOpen) active()?.stopFindInPage('clearSelection');
  layout();
  pushState();
}

const active = () => tabs.get(activeId)?.webContents;

function toggleBookmarkActive() {
  const wc = active();
  if (!wc) return false;
  const url = wc.getURL();
  if (isNewTabUrl(url)) return false;
  const added = bookmarks.toggle(url, wc.getTitle() || url);
  pushBookmarks();
  pushState();
  return added;
}

function shortcut(input) {
  if (input.type !== 'keyDown') return false;
  const mod = input.control || input.meta;
  const k = input.key.toLowerCase();
  if (mod && k === 't') { createTab(); win.webContents.send('focus-address'); return true; }
  if (mod && k === 'w') { closeTab(activeId); return true; }
  if (mod && k === 'l') { win.webContents.focus(); win.webContents.send('focus-address'); return true; }
  if (mod && k === 'h') { win.webContents.send('toggle-history'); return true; }
  if (mod && k === 'f') { win.webContents.focus(); win.webContents.send('toggle-find'); return true; }
  if (mod && k === 'd') { toggleBookmarkActive(); return true; }
  if (mod && input.shift && k === 'b') { bookmarksBarOpen = !bookmarksBarOpen; win.webContents.send('bookmarks-bar', bookmarksBarOpen); layout(); return true; }
  if (mod && input.shift && k === 's') { win.webContents.send('toggle-sync'); return true; }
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

function handle(channel, fn) {
  ipcMain.handle(channel, (event, ...args) => {
    if (!win || event.sender !== win.webContents) throw new Error('forbidden');
    return fn(...args);
  });
}

handle('tab:new', (url) => createTab(url ? toUrl(url, (q) => settings.searchUrl(q)) || HOME : HOME));
handle('tab:close', (id) => closeTab(id));
handle('tab:activate', (id) => activate(id));
handle('tabs:get', () => tabState());
handle('nav:go', (input) => {
  let url = toUrl(input, (q) => settings.searchUrl(q));
  if (!url) return false;
  if (settings.get().stripTrackingParams) url = stripTrackingParams(url);
  if (panelOpen) { panelOpen = false; }
  const wc = active();
  if (wc) {
    const meta = byWc.get(wc.id);
    if (meta) meta.failed = null;
    wc.loadURL(url).catch(() => {});
  }
  layout();
  return url;
});
handle('nav:back', () => active()?.navigationHistory.goBack());
handle('nav:forward', () => active()?.navigationHistory.goForward());
handle('nav:reload', () => {
  const wc = active();
  const failed = wc && byWc.get(wc.id)?.failed;
  if (!failed) return wc?.reload();
  byWc.get(wc.id).failed = null;
  if (failed.hung) wc.forcefullyCrashRenderer();
  layout();
  wc.loadURL(failed.url || wc.getURL()).catch(() => {});
});
handle('lists:info', () => ({ builtAt: readReport(TEST_RULES || lists.current())?.generatedAt || null, note: listsNote }));
handle('lists:update', () => updateLists());
handle('nav:stop', () => active()?.stop());
handle('history:list', (q) => history.list(q));
handle('history:clear', () => history.clear());
handle('bookmarks:list', () => bookmarks.list());
handle('bookmarks:toggle', (url, title) => {
  if (!url) return toggleBookmarkActive();
  const added = bookmarks.toggle(url, title || url);
  pushBookmarks();
  pushState();
  return added;
});
handle('ui:bookmarks-bar', (open) => { bookmarksBarOpen = !!open; layout(); return bookmarksBarOpen; });
handle('ui:find-bar', (open) => {
  findOpen = !!open;
  if (!findOpen) active()?.stopFindInPage('clearSelection');
  layout();
  return findOpen;
});
handle('find:start', (query, options = {}) => {
  const q = String(query || '');
  if (!q) { active()?.stopFindInPage('clearSelection'); return false; }
  active()?.findInPage(q, { forward: options.forward !== false, findNext: !!options.findNext });
  return true;
});
handle('find:stop', () => { active()?.stopFindInPage('clearSelection'); return true; });
handle('downloads:show', (savePath) => { if (savePath && fs.existsSync(savePath)) shell.showItemInFolder(savePath); });
handle('shields:get', () => {
  const host = hostOfUrl(active()?.getURL());
  if (!host) return null;
  const meta = byWc.get(active()?.id);
  return { ...shields.forHost(host), blocked: meta?.blocked || 0, upgraded: meta?.upgraded || 0, stripped: meta?.stripped || 0 };
});
handle('shields:set', (site, key, value) => {
  const result = shields.set(site, key, value);
  active()?.reload();
  pushState();
  return result;
});
handle('settings:get', () => settings.get());
handle('settings:set', (key, value) => {
  const next = settings.set(key, value);
  // These are applied when a page starts, so every open one has to start again.
  if (key === 'farbling' || key === 'youtubeShield') for (const view of tabs.values()) if (!view.webContents.isDestroyed()) view.webContents.reload();
  pushState();
  return next;
});
handle('rules:get', () => userRules.get());
handle('rules:set', (domain, kind) => {
  const next = userRules.setRule(domain, kind);
  pushState();
  return next;
});
handle('sync:status', () => ({
  ...syncServer.status(),
  lastSyncAt: syncServer.lastSyncAt || syncConfig.lastSyncAt,
  lastPeer: syncServer.lastPeer || syncConfig.lastPeer,
}));
handle('sync:start', async () => {
  try {
    const st = await syncServer.start();
    pushSyncStatus();
    return st;
  } catch (err) {
    return { ...syncServer.status(), error: err.message };
  }
});
handle('sync:stop', async () => {
  const st = await syncServer.stop();
  pushSyncStatus();
  return st;
});
handle('sync:regen', () => {
  const st = syncServer.regenerateToken();
  syncConfig.token = st.token;
  saveSyncConfig();
  pushSyncStatus();
  return st;
});
handle('sync:copy', (text) => { clipboard.writeText(String(text || '')); return true; });
handle('sync:export', async () => {
  const res = await dialog.showSaveDialog(win, {
    title: 'Export NullRoute Sync Snapshot',
    defaultPath: 'nullroute-sync.json',
    filters: [{ name: 'JSON', extensions: ['json'] }],
  });
  if (res.canceled || !res.filePath) return { ok: false, canceled: true };
  fs.writeFileSync(res.filePath, JSON.stringify(buildSyncPayload(), null, 2));
  return { ok: true, filePath: res.filePath };
});
handle('sync:import', async () => {
  const res = await dialog.showOpenDialog(win, {
    title: 'Import NullRoute Sync Snapshot',
    properties: ['openFile'],
    filters: [{ name: 'JSON', extensions: ['json'] }],
  });
  if (res.canceled || !res.filePaths?.[0]) return { ok: false, canceled: true };
  const remote = JSON.parse(fs.readFileSync(res.filePaths[0], 'utf8'));
  if (remote?.schema !== SCHEMA) return { ok: false, error: 'Unsupported sync file schema' };
  const merged = mergeSyncPayload(buildSyncPayload(), remote);
  applySyncPayload(merged);
  return { ok: true, bookmarks: merged.bookmarks.filter((b) => !b.deleted).length, rules: merged.userBlocked.length + merged.userAllowed.length };
});
handle('blocker:info', () => ({
  files: blocker?.files || [],
  rules: blocker?.rules.length || 0,
  cnameTargets: uncloaker?.size || 0,
  cosmetic: !!pageFilters?.cosmetic,
  scriptletSites: Object.keys(pageFilters?.scriptlets.byDomain || {}).length,
}));
handle('ui:panel', (open) => { panelOpen = !!open; layout(); });

/** (Re)reads the compiled lists: at start-up, and again when newer ones have arrived. */
async function loadLists() {
  const rules = TEST_RULES || path.join(lists.current(), 'chrome');
  const targets = process.env.NULLROUTE_CNAME_TARGETS || path.join(lists.current(), 'dns', 'cname_targets.txt');
  const next = Blocker.fromDir(rules);
  const fixture = CNAME_FIXTURE && JSON.parse(fs.readFileSync(CNAME_FIXTURE, 'utf8'));
  uncloaker = new Uncloaker(loadTargets(targets), fixture ? async (h) => (fixture[h] ? [fixture[h]] : []) : undefined);
  pageFilters = await PageFilters.fromDir(rules);
  blocker = next;
  if (!blocker.files) console.warn(`NullRoute: no compiled rulesets in ${rules}; run \`make lists\`. Blocking is off.`);
  if (!uncloaker.size) console.warn(`NullRoute: no CNAME targets in ${targets}; CNAME uncloaking is off.`);
  if (!pageFilters.cosmetic) console.warn(`NullRoute: no cosmetic.json in ${rules}; element hiding is off.`);
}

/** Resolves to what happened, in words for the settings panel. */
async function updateLists() {
  try {
    const changed = await lists.update();
    if (changed) await loadLists();
    listsNote = changed ? 'Updated just now.' : 'You have the latest lists.';
  } catch (e) {
    listsNote = `The update didn't work (${e.message}). The current lists stay in use.`;
  }
  return listsNote;
}

function startBlocking() {
  shields = new SiteShields(path.join(app.getPath('userData'), 'site-shields.json'));
  userRules = new UserRules(path.join(app.getPath('userData'), 'user-rules.json'));

  session.defaultSession.webRequest.onBeforeRequest((details, cb) => {
    const t = byWc.get(details.webContentsId);
    if (!t) return cb({});
    const curSettings = settings.get();
    const reqHost = hostOfUrl(details.url);

    if (details.resourceType === 'mainFrame') {
      t.topSite = reqHost ? siteOf(reqHost) : '';
      const siteFlags = reqHost ? shields.forHost(reqHost) : {};
      if (siteFlags.blocking === false) {
        t.blocked = 0; t.upgraded = 0; t.stripped = 0; t.top = details.url; t.allowAll = true;
        pushState();
        return cb({});
      }
      // Firefox-inspired HTTPS-Only upgrade (skipping LAN/localhost and hosts that failed HTTPS once).
      if (curSettings.httpsOnly && siteFlags.httpsOnly !== false && reqHost && !httpsFallbackHosts.has(reqHost)) {
        const upgraded = upgradeToHttps(details.url);
        if (upgraded !== details.url) {
          httpsUpgradedHosts.add(reqHost);
          t.upgraded++;
          return cb({ redirectURL: upgraded });
        }
      }
      // Built-in query-param tracking stripper (supplements rules_params.json).
      if (curSettings.stripTrackingParams && siteFlags.stripTrackingParams !== false) {
        const cleaned = stripTrackingParams(details.url);
        if (cleaned !== details.url) {
          t.stripped++;
          return cb({ redirectURL: cleaned });
        }
      }
      const d = blocker.decide({ url: details.url, resourceType: 'mainFrame', method: details.method });
      if (d.redirectUrl) { t.stripped++; return cb({ redirectURL: d.redirectUrl }); }
      t.blocked = d.block ? 1 : 0;
      t.top = details.url;
      t.allowAll = d.action === 'allowAllRequests';
      pushState();
      return cb({ cancel: d.block });
    }

    if (t.allowAll) return cb({});
    const topHost = hostOfUrl(t.top);
    const topFlags = topHost ? shields.forHost(topHost) : {};
    if (topFlags.blocking === false) return cb({});

    // Check synced user-defined block/allow rules first.
    const userDecision = reqHost ? userRules.decide(reqHost) : null;
    if (userDecision === 'allow') return cb({});
    if (userDecision === 'block') { t.blocked++; pushStateSoon(); return cb({ cancel: true }); }

    if (details.resourceType === 'subFrame' && curSettings.stripTrackingParams && topFlags.stripTrackingParams !== false) {
      const cleaned = stripTrackingParams(details.url);
      if (cleaned !== details.url) { t.stripped++; return cb({ redirectURL: cleaned }); }
    }

    const d = blocker.decide({ url: details.url, resourceType: details.resourceType, initiatorUrl: t.top, method: details.method });
    if (d.redirectUrl) { t.stripped++; return cb({ redirectURL: d.redirectUrl }); }
    if (d.block) { t.blocked++; pushStateSoon(); return cb({ cancel: true }); }
    if (d.action === 'allow') return cb({});
    if (!reqHost || !t.topSite || siteOf(reqHost) !== t.topSite) return cb({});
    uncloaker.check(reqHost).then((target) => {
      if (target && byWc.get(details.webContentsId) === t) { t.blocked++; pushStateSoon(); }
      cb({ cancel: !!target });
    }).catch(() => cb({}));
  });

  // Strict referrer policy (inspired by Firefox ETP): downgrade cross-site Referer to origin only.
  session.defaultSession.webRequest.onBeforeSendHeaders((details, cb) => {
    const requestHeaders = { ...details.requestHeaders };
    if (settings.get().stripTrackingParams) {
      const refKey = Object.keys(requestHeaders).find((k) => k.toLowerCase() === 'referer');
      if (refKey) {
        const refVal = requestHeaders[refKey];
        try {
          const refUrl = new URL(refVal);
          const reqUrl = new URL(details.url);
          if (refUrl.protocol === 'https:' && reqUrl.protocol === 'http:') {
            delete requestHeaders[refKey];
          } else if (siteOf(refUrl.hostname) !== siteOf(reqUrl.hostname)) {
            requestHeaders[refKey] = `${refUrl.origin}/`;
          }
        } catch { /* keep header */ }
      }
    }
    cb({ requestHeaders });
  });

  // Track downloads and push compact progress toast to toolbar UI.
  session.defaultSession.on('will-download', (_event, item) => {
    const id = downloadSeq++;
    const entry = {
      id,
      filename: item.getFilename(),
      state: 'progressing',
      receivedBytes: 0,
      totalBytes: item.getTotalBytes(),
      savePath: '',
    };
    downloads.set(id, entry);
    pushDownloads();
    item.on('updated', (_e, state) => {
      entry.state = state;
      entry.receivedBytes = item.getReceivedBytes();
      entry.totalBytes = item.getTotalBytes();
      entry.savePath = item.getSavePath();
      pushDownloads();
    });
    item.once('done', (_e, state) => {
      entry.state = state;
      entry.receivedBytes = item.getReceivedBytes();
      entry.totalBytes = item.getTotalBytes();
      entry.savePath = item.getSavePath();
      pushDownloads();
    });
  });
}

function startPageFilters() {
  const file = path.join(app.getPath('userData'), 'page-preload.js');
  fs.writeFileSync(file, buildPreload());
  session.defaultSession.registerPreloadScript({ type: 'frame', filePath: file, matches: ['http://*/*', 'https://*/*'] });
  ipcMain.on('page:filters', (event) => {
    const frameUrl = event.senderFrame?.url || '';
    const f = byWc.has(event.sender.id) && frameUrl ? pageFilters.forUrl(frameUrl) : null;
    if (!f) { event.returnValue = null; return; }
    const host = hostOfUrl(frameUrl);
    if (!host) { event.returnValue = null; return; }
    const flags = shields.forHost(host);
    const cur = settings.get();
    if (flags.blocking === false) {
      event.returnValue = { css: '', scriptlets: null, youtubeShield: false, fingerprinting: false };
      return;
    }
    if (flags.cosmetic === false) f.css = '';
    if (flags.scriptlets === false) f.scriptlets = null;
    f.youtubeShield = !!(f.youtubeShield && cur.youtubeShield && flags.youtubeShield !== false && flags.scriptlets !== false);
    f.fingerprinting = !!(cur.farbling && flags.fingerprinting !== false);
    event.returnValue = f;
  });
}

app.whenReady().then(async () => {
  const userData = app.getPath('userData');
  settings = new Settings(path.join(userData, 'settings.json'));
  history = new History(path.join(userData, 'history.json'));
  bookmarks = new Bookmarks(path.join(userData, 'bookmarks.json'));
  syncConfigFile = path.join(userData, 'sync-config.json');
  loadSyncConfig();
  lists = new ListUpdater({ bundled: BUNDLED_LISTS, dir: path.join(userData, 'lists') });
  await loadLists();
  startBlocking();
  startPageFilters();
  if (!TEST_RULES) {
    const daily = () => { if (settings.get().autoUpdate) updateLists(); };
    setTimeout(daily, 20_000);
    setInterval(daily, 12 * 3600_000);
  }
  syncServer = new SyncServer({
    token: syncConfig.token,
    port: syncConfig.port,
    getLocalPayload: buildSyncPayload,
    applyMerged: applySyncPayload,
  });

  win = new BrowserWindow({
    width: 1320,
    height: 860,
    title: 'NullRoute Browser',
    backgroundColor: '#0c0f16',
    webPreferences: {
      preload: path.join(__dirname, 'ui', 'preload.js'),
      contextIsolation: true,
      sandbox: true,
      nodeIntegration: false,
    },
  });
  win.webContents.on('before-input-event', (e, input) => { if (shortcut(input)) e.preventDefault(); });
  win.webContents.on('will-navigate', (e) => e.preventDefault());
  win.webContents.setWindowOpenHandler(({ url }) => { if (/^https?:/.test(url)) shell.openExternal(url); return { action: 'deny' }; });
  win.on('resize', layout);
  win.on('closed', () => { win = null; });
  win.loadFile(path.join(__dirname, 'ui', 'index.html'));
  win.webContents.once('did-finish-load', () => {
    const start = process.argv.slice(1).find((a) => /^https?:\/\//.test(a));
    createTab(start || HOME);
    pushBookmarks();
    pushSyncStatus();
  });
});

app.on('window-all-closed', () => {
  syncServer?.stop().catch(() => {});
  app.quit();
});

let clearedBeforeQuit = false;
app.on('before-quit', (event) => {
  if (!settings?.get().clearOnExit || clearedBeforeQuit) return;
  event.preventDefault();
  Promise.all([
    session.defaultSession.clearStorageData({ storages: ['cookies', 'filesystem', 'indexdb', 'localstorage', 'shadercache', 'websql', 'serviceworkers', 'cachestorage'] }),
    session.defaultSession.clearCache(),
  ]).catch((error) => console.warn('NullRoute: could not fully clear profile data on exit:', error.message))
    .finally(() => { clearedBeforeQuit = true; app.quit(); });
});

module.exports = { tabState };
