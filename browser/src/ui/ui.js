'use strict';
// Toolbar UI. Talks to the main process only through window.nr (see preload.js).
const $ = (id) => document.getElementById(id);
const address = $('address');
let tabs = [];
let editing = false;

function el(tag, props = {}, ...kids) {
  const n = Object.assign(document.createElement(tag), props);
  n.append(...kids);
  return n;
}

function render(state) {
  tabs = state;
  const list = $('tabs');
  list.replaceChildren(...state.map((t) => {
    const close = el('button', { className: 'close', title: 'Close tab (Ctrl+W)', textContent: '×' });
    close.setAttribute('aria-label', `Close ${t.title}`);
    close.addEventListener('click', (e) => { e.stopPropagation(); window.nr.closeTab(t.id); });
    const tab = el('div', { className: 'tab' + (t.loading ? ' loading' : ''), title: t.title, tabIndex: 0 },
      el('span', { className: 'title', textContent: t.title }), close);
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
  const blocked = $('blocked');
  blocked.textContent = String(cur.blocked);
  blocked.setAttribute('aria-label', `${cur.blocked} request${cur.blocked === 1 ? '' : 's'} blocked`);
  blocked.classList.toggle('some', cur.blocked > 0);
  if (!editing) address.value = cur.url === 'about:blank' ? '' : cur.url;
  document.title = `${cur.title} — NullRoute Browser`;
}

window.nr.onTabs(render);
window.nr.getTabs().then(render);

$('toolbar').addEventListener('submit', async (e) => {
  e.preventDefault();
  const url = await window.nr.go(address.value);
  if (url) { editing = false; address.blur(); showHistory(false); }
});
address.addEventListener('focus', () => { editing = true; address.select(); });
address.addEventListener('blur', () => { editing = false; });
address.addEventListener('keydown', (e) => {
  if (e.key === 'Escape') { editing = false; render(tabs); address.blur(); }
});
$('back').addEventListener('click', () => window.nr.back());
$('forward').addEventListener('click', () => window.nr.forward());
$('reload').addEventListener('click', () => (tabs.find((t) => t.active)?.loading ? window.nr.stop() : window.nr.reload()));
$('new-tab').addEventListener('click', async () => { await window.nr.newTab(); address.focus(); });
window.nr.onFocusAddress(() => address.focus());

// History panel: hides the page view while open so the panel is visible.
const panel = $('history');
async function showHistory(open) {
  panel.hidden = !open;
  $('history-btn').setAttribute('aria-pressed', String(open));
  await window.nr.panel(open);
  if (open) { await fillHistory(); $('history-q').focus(); }
}
async function fillHistory() {
  const items = await window.nr.historyList($('history-q').value);
  $('history-empty').hidden = items.length > 0;
  $('history-list').replaceChildren(...items.map((h) => {
    const b = el('button', { title: h.url },
      el('span', { className: 'time', textContent: new Date(h.time).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }) }),
      el('span', { className: 't', textContent: h.title }),
      el('span', { className: 'u', textContent: h.url }));
    b.addEventListener('click', async () => { await window.nr.go(h.url); showHistory(false); });
    return el('li', {}, b);
  }));
}
$('history-btn').addEventListener('click', () => showHistory(panel.hidden));
window.nr.onToggleHistory(() => showHistory(panel.hidden));
$('history-q').addEventListener('input', fillHistory);
$('history-clear').addEventListener('click', async () => { await window.nr.historyClear(); fillHistory(); });
document.addEventListener('keydown', (e) => { if (e.key === 'Escape' && !panel.hidden) showHistory(false); });

const shieldPanel = $('shields-panel');
const shieldNames = [['blocking', 'Network blocking'], ['cosmetic', 'Cosmetic filtering'], ['scriptlets', 'Scriptlets'], ['fingerprinting', 'Fingerprint protection']];
async function showShields(open) {
  shieldPanel.hidden = !open;
  $('shields-btn').setAttribute('aria-pressed', String(open));
  panel.hidden = true;
  await window.nr.panel(open);
  if (!open) return;
  const s = await window.nr.shieldsGet();
  $('shields-site').textContent = s?.site || 'Open a website to configure shields';
  $('shield-controls').replaceChildren(...(s?.site ? shieldNames.map(([key, label]) => {
    const b = el('button', { type: 'button', textContent: `${label}: ${s[key] === false ? 'Off' : 'On'}` });
    b.addEventListener('click', async () => { await window.nr.shieldsSet(s.site, key, s[key] === false); showShields(true); });
    return b;
  }) : []));
}
$('shields-btn').addEventListener('click', () => showShields(shieldPanel.hidden));

const settingsPanel = $('settings-panel');
async function showSettings(open) {
  settingsPanel.hidden = !open;
  $('settings-btn').setAttribute('aria-pressed', String(open));
  panel.hidden = true;
  shieldPanel.hidden = true;
  $('shields-btn').setAttribute('aria-pressed', 'false');
  await window.nr.panel(open);
  if (!open) return;
  const s = await window.nr.settingsGet();
  const engine = el('select', { 'aria-label': 'Search engine' });
  for (const [value, label] of [['duckduckgo', 'DuckDuckGo'], ['google', 'Google'], ['brave', 'Brave Search']]) {
    const option = el('option', { value, textContent: label });
    option.selected = s.searchEngine === value;
    engine.append(option);
  }
  engine.addEventListener('change', async () => { await window.nr.settingsSet('searchEngine', engine.value); });
  const controls = [el('label', {}, 'Search engine', engine)];
  for (const [key, label] of [['farbling', 'Canvas and audio fingerprint protection'], ['clearOnExit', 'Clear site data and cache on exit']]) {
    const button = el('button', { type: 'button', textContent: `${label}: ${s[key] ? 'On' : 'Off'}` });
    button.addEventListener('click', async () => { await window.nr.settingsSet(key, !s[key]); showSettings(true); });
    controls.push(button);
  }
  const cookies = el('button', { type: 'button', textContent: 'Third-party cookies: Blocked', disabled: true });
  controls.push(cookies);
  $('settings-controls').replaceChildren(...controls);
}
$('settings-btn').addEventListener('click', () => showSettings(settingsPanel.hidden));
document.addEventListener('keydown', (e) => { if (e.key === 'Escape' && !settingsPanel.hidden) showSettings(false); });
