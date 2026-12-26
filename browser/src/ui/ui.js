'use strict';
// Toolbar UI. Talks to the main process only through window.nr (see preload.js).
const $ = (id) => document.getElementById(id);
const address = $('address');
let tabs = [];
let bookmarks = [];
let editing = false;
let currentPanel = null; // null | 'history' | 'shields' | 'settings' | 'sync' | 'downloads'
let bookmarksBarOpen = false;
let findOpen = false;

const QUICK_SITES = [
  ['YouTube', 'https://www.youtube.com'],
  ['DuckDuckGo', 'https://duckduckgo.com'],
  ['Wikipedia', 'https://www.wikipedia.org'],
  ['GitHub', 'https://github.com'],
  ['EFF', 'https://www.eff.org'],
];

function el(tag, props = {}, ...kids) {
  const n = Object.assign(document.createElement(tag), props);
  n.append(...kids);
  return n;
}

function monogramFor(tab) {
  if (!tab.host) return 'N';
  return tab.host.replace(/^www\./, '')[0]?.toUpperCase() || '•';
}

function syncChromeOffsets() {
  const top = 82 + (bookmarksBarOpen ? 30 : 0) + (findOpen ? 40 : 0);
  $('newtab').style.top = `${top}px`;
  $('failure').style.top = `${top}px`;
  for (const p of document.querySelectorAll('.panel')) p.style.top = `${top}px`;
}

function render(state) {
  tabs = state;
  const list = $('tabs');
  list.replaceChildren(...state.map((t) => {
    const close = el('button', { className: 'close', title: 'Close tab (Ctrl+W)', textContent: '×' });
    close.setAttribute('aria-label', `Close ${t.title}`);
    close.addEventListener('click', (e) => { e.stopPropagation(); window.nr.closeTab(t.id); });
    const tab = el(
      'div',
      { className: 'tab' + (t.loading ? ' loading' : ''), title: t.title, tabIndex: 0 },
      el('span', { className: 'mono', textContent: monogramFor(t) }),
      el('span', { className: 'title', textContent: t.title }),
      close,
    );
    tab.setAttribute('role', 'tab');
    tab.setAttribute('aria-selected', String(t.active));
    tab.dataset.id = t.id;
    tab.addEventListener('click', () => window.nr.activate(t.id));
    tab.addEventListener('auxclick', (e) => { if (e.button === 1) window.nr.closeTab(t.id); });
    tab.addEventListener('keydown', (e) => { if (e.key === 'Enter' || e.key === ' ') window.nr.activate(t.id); });
    return tab;
  }));

  const cur = state.find((t) => t.active);
  if (!cur) return;
  $('back').disabled = !cur.canBack;
  $('forward').disabled = !cur.canForward;
  $('reload').textContent = cur.loading ? '×' : '↻';
  $('reload').title = cur.loading ? 'Stop' : 'Reload (Ctrl+R)';

  const badge = $('security-badge');
  badge.className = cur.secure ? 'secure' : (cur.url.startsWith('http://') ? 'insecure' : '');
  badge.textContent = cur.secure ? '🔒' : (cur.url.startsWith('http://') ? '⚠' : '🛡');
  badge.title = cur.secure ? 'Encrypted (HTTPS)' : (cur.url.startsWith('http://') ? 'Unencrypted HTTP' : 'NullRoute internal page');

  const bmBtn = $('bookmark-btn');
  bmBtn.textContent = cur.bookmarked ? '★' : '☆';
  bmBtn.setAttribute('aria-pressed', String(!!cur.bookmarked));
  bmBtn.disabled = !cur.url || cur.url === 'about:blank';

  const blocked = $('blocked');
  const totalSaved = cur.blocked + (cur.stripped || 0);
  blocked.textContent = String(totalSaved);
  blocked.setAttribute('aria-label', `${cur.blocked} request${cur.blocked === 1 ? '' : 's'} blocked`
    + (cur.stripped ? `, ${cur.stripped} tracking parameter${cur.stripped === 1 ? '' : 's'} removed` : ''));
  const sBtn = $('shields-btn');
  sBtn.classList.toggle('some', totalSaved > 0);
  sBtn.classList.toggle('off', cur.shields?.blocking === false);

  const isBlank = !cur.url || cur.url === 'about:blank';
  const f = cur.failed;
  $('newtab').hidden = !isBlank || !!currentPanel || !!f;
  $('failure').hidden = !f || !!currentPanel;
  if (f) showFailure(f);
  if (!editing) address.value = isBlank ? '' : cur.url;
  document.title = `${cur.title} — NullRoute Browser`;
}

function showFailure(f) {
  let host = '';
  try { host = new URL(f.url).hostname.replace(/^www\./, ''); } catch { /* no address */ }
  const why = {
    '-105': 'No site was found at that address. Check the spelling.', '-106': 'You are offline. Check your connection, then try again.',
    '-118': 'It took too long to answer. It may be busy or down.', '-102': 'The site refused the connection. It may be down.',
  }[f.code] || (f.code <= -200 && f.code > -300 ? "Its certificate can't be trusted. Someone could be pretending to be this site, so it wasn't opened." : null);
  $('failure-title').textContent = f.hung ? "This page isn't responding" : f.crashed ? 'This page stopped working' : `${host || 'The page'} didn't load`;
  $('failure-text').textContent = f.hung ? 'You can wait for it, or start it again.' : f.crashed ? f.description : why || `Something went wrong on the way (${f.description}).`;
  $('failure-retry').textContent = f.hung ? 'Start again' : 'Try again';
}

function renderBookmarks(list) {
  bookmarks = list || [];
  const bar = $('bookmarks-bar');
  bar.replaceChildren(...bookmarks.slice(0, 12).map((b) => {
    const chip = el('button', { type: 'button', className: 'bm-chip', title: b.url, textContent: b.title || b.url });
    chip.addEventListener('click', () => { openPanel(null); window.nr.go(b.url); });
    return chip;
  }));
  const wrap = $('nt-bookmarks-wrap');
  wrap.hidden = bookmarks.length === 0;
  $('nt-bookmarks').replaceChildren(...bookmarks.slice(0, 10).map((b) => {
    const chip = el('button', { type: 'button', className: 'nt-chip', title: b.url, textContent: b.title || b.url });
    chip.addEventListener('click', () => window.nr.go(b.url));
    return chip;
  }));
}

function renderDownloads(list) {
  const btn = $('downloads-btn');
  btn.hidden = !list || list.length === 0;
  $('downloads-list').replaceChildren(...(list || []).map((d) => {
    const pct = d.totalBytes > 0 ? `${Math.round((d.receivedBytes / d.totalBytes) * 100)}%` : d.state;
    const row = el('div', { className: 'dl-row' },
      el('span', { className: 'name', textContent: d.filename, title: d.savePath || d.filename }),
      el('span', { className: 'state-tag ' + (d.state === 'completed' ? 'on' : ''), textContent: d.state === 'completed' ? 'Done' : pct }),
    );
    if (d.state === 'completed' && d.savePath) {
      const show = el('button', { type: 'button', className: 'btn-chip', textContent: 'Show' });
      show.addEventListener('click', () => window.nr.showDownload(d.savePath));
      row.append(show);
    }
    return row;
  }));
}

function renderSyncStatus(st) {
  if (!st) return;
  $('sync-state-label').textContent = st.running ? 'Listening on LAN' : 'Stopped';
  $('sync-url').textContent = st.url || '—';
  $('sync-token').textContent = st.token || '—';
  $('sync-toggle').textContent = st.running ? 'Stop LAN Sync' : 'Start LAN Sync';
  $('nt-sync-pill').textContent = st.running
    ? `LAN Sync: On (${st.url})`
    : (st.lastSyncAt ? `Last synced: ${new Date(st.lastSyncAt).toLocaleString()}` : 'LAN Sync: Click ⇄ to pair');
  if (st.error) {
    $('sync-meta').textContent = `Sync server error: ${st.error}`;
  } else if (st.lastSyncAt) {
    $('sync-meta').textContent = `Last synced ${new Date(st.lastSyncAt).toLocaleString()}${st.lastPeer ? ` with ${st.lastPeer}` : ''}.`;
  } else {
    $('sync-meta').textContent = 'Start the server, then enter the URL and token in NullRoute Android › Settings › Desktop Sync.';
  }
}

const PANELS = {
  history: ['history', 'history-btn'],
  shields: ['shields-panel', 'shields-btn'],
  settings: ['settings-panel', 'settings-btn'],
  sync: ['sync-panel', 'sync-btn'],
  downloads: ['downloads-panel', 'downloads-btn'],
};

async function openPanel(name) {
  currentPanel = name || null;
  for (const [key, [panelId, btnId]] of Object.entries(PANELS)) {
    const active = key === currentPanel;
    $(panelId).hidden = !active;
    $(btnId)?.setAttribute('aria-pressed', String(active));
  }
  await window.nr.panel(!!currentPanel);
  const cur = tabs.find((t) => t.active);
  $('newtab').hidden = !cur || (cur.url && cur.url !== 'about:blank') || !!currentPanel || !!cur.failed;
  $('failure').hidden = !cur?.failed || !!currentPanel;
  if (currentPanel === 'history') { await fillHistory(); $('history-q').focus(); }
  if (currentPanel === 'shields') await fillShields();
  if (currentPanel === 'settings') await fillSettings();
  if (currentPanel === 'sync') { renderSyncStatus(await window.nr.syncStatus()); await fillRules(); }
}

async function fillHistory() {
  const items = await window.nr.historyList($('history-q').value);
  $('history-empty').hidden = items.length > 0;
  $('history-list').replaceChildren(...items.map((h) => {
    const b = el('button', { title: h.url },
      el('span', { className: 'time', textContent: new Date(h.time).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }) }),
      el('span', { className: 't', textContent: h.title }),
      el('span', { className: 'u', textContent: h.url }));
    b.addEventListener('click', async () => { await window.nr.go(h.url); openPanel(null); });
    return el('li', {}, b);
  }));
}

const SHIELD_NAMES = [
  ['blocking', 'Network blocking'],
  ['cosmetic', 'Cosmetic element hiding'],
  ['scriptlets', 'Anti-adblock scriptlets'],
  ['youtubeShield', 'YouTube Shield (player + feed)'],
  ['fingerprinting', 'Fingerprint protection (farbling)'],
  ['httpsOnly', 'HTTPS-Only upgrade'],
  ['stripTrackingParams', 'Strip tracking parameters'],
];

async function fillShields() {
  const s = await window.nr.shieldsGet();
  $('shields-site').textContent = s?.site || 'Open a website to configure shields';
  $('shields-stats').replaceChildren(...[
    ['Blocked', s?.blocked || 0],
    ['Params', s?.stripped || 0],
    ['HTTPS+', s?.upgraded || 0],
  ].map(([label, val]) => el('div', { className: 'stat-card' }, el('b', { textContent: String(val) }), el('span', { textContent: label }))));

  $('shield-controls').replaceChildren(...(s?.site ? SHIELD_NAMES.map(([key, label]) => {
    const on = s[key] !== false;
    const b = el('button', { type: 'button', className: 'toggle-row' },
      el('span', { textContent: label }),
      el('span', { className: 'state-tag' + (on ? ' on' : ''), textContent: on ? 'ON' : 'OFF' }),
    );
    b.addEventListener('click', async () => { await window.nr.shieldsSet(s.site, key, !on); await fillShields(); });
    return b;
  }) : []));
}

async function fillSettings() {
  const s = await window.nr.settingsGet();
  const engine = el('select', { 'aria-label': 'Search engine' });
  for (const [value, label] of [['duckduckgo', 'DuckDuckGo'], ['google', 'Google'], ['brave', 'Brave Search']]) {
    const option = el('option', { value, textContent: label });
    option.selected = s.searchEngine === value;
    engine.append(option);
  }
  engine.addEventListener('change', async () => { await window.nr.settingsSet('searchEngine', engine.value); });

  const controls = [el('label', {}, 'Default search engine', engine)];
  const toggles = [
    ['youtubeShield', 'YouTube Shield (prune + skip fallback)'],
    ['httpsOnly', 'HTTPS-Only Mode (with LAN/fallback)'],
    ['stripTrackingParams', 'Strip tracking params & trim Referer'],
    ['farbling', 'Canvas & audio fingerprint protection'],
    ['clearOnExit', 'Clear site data & cache on exit'],
    ['autoUpdate', 'Update filter lists automatically'],
  ];
  for (const [key, label] of toggles) {
    const on = !!s[key];
    const b = el('button', { type: 'button', className: 'toggle-row' },
      el('span', { textContent: label }),
      el('span', { className: 'state-tag' + (on ? ' on' : ''), textContent: on ? 'ON' : 'OFF' }),
    );
    b.addEventListener('click', async () => { await window.nr.settingsSet(key, !on); await fillSettings(); });
    controls.push(b);
  }
  const cookies = el('button', { type: 'button', className: 'toggle-row', disabled: true },
    el('span', { textContent: 'Third-party cookies' }),
    el('span', { className: 'state-tag on', textContent: 'BLOCKED' }),
  );
  controls.push(cookies);
  $('settings-controls').replaceChildren(...controls);
  const info = await window.nr.listsInfo();
  $('lists-info').textContent = info.note || (info.builtAt ? `Filter lists from ${new Date(info.builtAt).toLocaleDateString()}` : 'Filter lists that came with the app');
}

async function fillRules() {
  const r = await window.nr.rulesGet();
  const rows = [
    ...(r.blocked || []).map((d) => [d, 'block']),
    ...(r.allowed || []).map((d) => [d, 'allow']),
  ].sort((a, b) => a[0].localeCompare(b[0]));
  $('rules-list').replaceChildren(...rows.map(([domain, kind]) => {
    const rm = el('button', { type: 'button', className: 'icon small', textContent: '×', title: `Remove ${domain}` });
    rm.addEventListener('click', async () => { await window.nr.rulesSet(domain, 'remove'); await fillRules(); });
    return el('li', {},
      el('span', { className: kind === 'block' ? 'tag-block' : 'tag-allow', textContent: kind.toUpperCase() }),
      el('span', { className: 'rule-domain', textContent: domain }),
      rm,
    );
  }));
}

async function setFindOpen(open) {
  findOpen = !!open;
  $('find-bar').hidden = !findOpen;
  syncChromeOffsets();
  await window.nr.setFindBar(findOpen);
  if (findOpen) { $('find-q').focus(); $('find-q').select(); }
  else $('find-count').textContent = '';
}

// Wire initial state & events
$('failure-retry').addEventListener('click', () => window.nr.reload());
$('lists-update').addEventListener('click', async () => { $('lists-info').textContent = 'Checking…'; $('lists-info').textContent = await window.nr.listsUpdate(); });
$('nt-chips').replaceChildren(...QUICK_SITES.map(([label, url]) => {
  const b = el('button', { type: 'button', className: 'nt-chip', textContent: label });
  b.addEventListener('click', () => window.nr.go(url));
  return b;
}));
$('nt-search-form').addEventListener('submit', async (e) => {
  e.preventDefault();
  const val = $('nt-search').value.trim();
  if (!val) return;
  await window.nr.go(val);
  $('nt-search').value = '';
});

window.nr.onTabs(render);
window.nr.onBookmarks(renderBookmarks);
window.nr.onDownloads(renderDownloads);
window.nr.onSyncStatus(renderSyncStatus);
window.nr.onFindResult((r) => {
  $('find-count').textContent = r.matches ? `${r.activeMatchOrdinal} / ${r.matches}` : 'No matches';
});
window.nr.onFocusAddress(() => address.focus());
window.nr.onToggleHistory(() => openPanel(currentPanel === 'history' ? null : 'history'));
window.nr.onToggleSync(() => openPanel(currentPanel === 'sync' ? null : 'sync'));
window.nr.onToggleFind(() => setFindOpen(!findOpen));
window.nr.onBookmarksBar((open) => {
  bookmarksBarOpen = !!open;
  $('bookmarks-bar').hidden = !bookmarksBarOpen;
  syncChromeOffsets();
});

window.nr.getTabs().then(render);
window.nr.bookmarksList().then(renderBookmarks);
window.nr.syncStatus().then(renderSyncStatus);

$('toolbar').addEventListener('submit', async (e) => {
  e.preventDefault();
  const url = await window.nr.go(address.value);
  if (url) { editing = false; address.blur(); openPanel(null); }
});
address.addEventListener('focus', () => { editing = true; address.select(); });
address.addEventListener('blur', () => { editing = false; });
address.addEventListener('keydown', (e) => {
  if (e.key === 'Escape') { editing = false; render(tabs); address.blur(); }
});
$('back').addEventListener('click', () => window.nr.back());
$('forward').addEventListener('click', () => window.nr.forward());
$('reload').addEventListener('click', () => (tabs.find((t) => t.active)?.loading ? window.nr.stop() : window.nr.reload()));
$('new-tab').addEventListener('click', async () => { openPanel(null); await window.nr.newTab(); address.focus(); });
$('bookmark-btn').addEventListener('click', () => window.nr.bookmarkToggle());
$('history-btn').addEventListener('click', () => openPanel(currentPanel === 'history' ? null : 'history'));
$('shields-btn').addEventListener('click', () => openPanel(currentPanel === 'shields' ? null : 'shields'));
$('settings-btn').addEventListener('click', () => openPanel(currentPanel === 'settings' ? null : 'settings'));
$('sync-btn').addEventListener('click', () => openPanel(currentPanel === 'sync' ? null : 'sync'));
$('downloads-btn').addEventListener('click', () => openPanel(currentPanel === 'downloads' ? null : 'downloads'));

for (const btn of document.querySelectorAll('[data-close]')) {
  btn.addEventListener('click', () => openPanel(null));
}

$('history-q').addEventListener('input', fillHistory);
$('history-clear').addEventListener('click', async () => { await window.nr.historyClear(); fillHistory(); });

$('find-q').addEventListener('input', () => window.nr.findStart($('find-q').value, { findNext: false }));
$('find-q').addEventListener('keydown', (e) => {
  if (e.key === 'Enter') { e.preventDefault(); window.nr.findStart($('find-q').value, { findNext: true, forward: !e.shiftKey }); }
  if (e.key === 'Escape') setFindOpen(false);
});
$('find-next').addEventListener('click', () => window.nr.findStart($('find-q').value, { findNext: true, forward: true }));
$('find-prev').addEventListener('click', () => window.nr.findStart($('find-q').value, { findNext: true, forward: false }));
$('find-close').addEventListener('click', () => setFindOpen(false));

$('sync-toggle').addEventListener('click', async () => {
  const st = await window.nr.syncStatus();
  renderSyncStatus(st.running ? await window.nr.syncStop() : await window.nr.syncStart());
});
$('sync-regen').addEventListener('click', async () => renderSyncStatus(await window.nr.syncRegen()));
$('sync-copy-url').addEventListener('click', () => window.nr.syncCopy($('sync-url').textContent));
$('sync-copy-token').addEventListener('click', () => window.nr.syncCopy($('sync-token').textContent));
$('sync-export').addEventListener('click', async () => {
  const res = await window.nr.syncExport();
  if (res.ok) $('sync-meta').textContent = `Exported to ${res.filePath}`;
});
$('sync-import').addEventListener('click', async () => {
  const res = await window.nr.syncImport();
  if (res.ok) {
    $('sync-meta').textContent = `Imported ${res.bookmarks} bookmarks and ${res.rules} rules.`;
    await fillRules();
  } else if (res.error) {
    $('sync-meta').textContent = `Import failed: ${res.error}`;
  }
});
$('rule-form').addEventListener('submit', async (e) => {
  e.preventDefault();
  try {
    await window.nr.rulesSet($('rule-domain').value, $('rule-kind').value);
    $('rule-domain').value = '';
    await fillRules();
  } catch { /* invalid domain */ }
});

document.addEventListener('keydown', (e) => {
  if (e.key === 'Escape') {
    if (findOpen) setFindOpen(false);
    else if (currentPanel) openPanel(null);
  }
});
