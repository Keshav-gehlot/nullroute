'use strict';
// NullRoute Browser — Electron main process: window, tabs, navigation, history.
const path = require('path');
const { app, BrowserWindow, WebContentsView, ipcMain, shell } = require('electron');
const { toUrl, isNavigable } = require('./lib/omnibox');
const { History } = require('./lib/history');

// Tests point the profile at a temp directory so runs never share state.
if (process.env.NULLROUTE_PROFILE) app.setPath('userData', process.env.NULLROUTE_PROFILE);

const CHROME_HEIGHT = 80; // tab strip + toolbar, must match ui.css
const HOME = 'about:blank';

let win;
let history;
const tabs = new Map(); // id -> WebContentsView
let order = [];
let activeId = null;
let nextId = 1;
let panelOpen = false;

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
    };
  });
}

function pushState() {
  if (win && !win.isDestroyed()) win.webContents.send('tabs', tabState());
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
  const url = toUrl(input);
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
handle('ui:panel', (open) => { panelOpen = !!open; layout(); });

app.whenReady().then(() => {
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

module.exports = { tabState }; // for tests via electronApp.evaluate
