'use strict';
// Cosmetic filtering and scriptlets: which CSS and scriptlets a frame gets.
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('fs');
const os = require('os');
const path = require('path');
const { PageFilters, buildPreload } = require('../src/lib/filters');

// Same shapes as compiler targets/cosmetic.py and targets/scriptlets.py.
const cosmetic = {
  generic: ['.ad-banner', '.sponsored'],
  genericExcept: { '.promo': ['shop.example'] },
  specific: { 'news.example': ['#top-ad'], 'm.news.example': ['.mobile-ad'] },
  exceptions: { 'blog.example': ['.sponsored'], 'news.example': ['.mobile-ad'] },
  elemhide: ['bank.example'],
  generichide: ['docs.example'],
};
const scriptlets = {
  byDomain: { 'news.example': [['set-constant', 'adsEnabled', 'false']], 'video.example': [['abort-on-property-read', 'adblockCheck']] },
  disabled: { 'live.news.example': ['set-constant|adsEnabled|false'], 'other.example': ['*'] },
};
let pf;
test.before(async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'nr-filters-'));
  fs.writeFileSync(path.join(dir, 'cosmetic.json'), JSON.stringify(cosmetic));
  fs.writeFileSync(path.join(dir, 'scriptlets.json'), JSON.stringify(scriptlets));
  pf = await PageFilters.fromDir(dir);
});
const sels = (css) => new Set(css.split(/[,\n]/).map((s) => s.replace(/\{display:none!important\}$/, '').trim()).filter(Boolean));

test('ordinary site: generic sheet plus generic-with-exceptions selectors', () => {
  const { css, scriptlets: sc } = pf.forUrl('https://plain.example/page');
  assert.deepEqual(sels(css), new Set(['.ad-banner', '.sponsored', '.promo']));
  assert.match(css, /\{display:none!important\}/);
  assert.equal(sc, null);
});

test('site-specific selectors apply to the domain and its subdomains, minus its exceptions', () => {
  assert.deepEqual(sels(pf.forUrl('https://news.example/').css), new Set(['.ad-banner', '.sponsored', '.promo', '#top-ad']));
  assert.deepEqual(sels(pf.forUrl('https://m.news.example/').css), new Set(['.ad-banner', '.sponsored', '.promo', '#top-ad']));
});

test('exceptions to generic selectors: generic sheet replaced by a filtered copy', () => {
  assert.deepEqual(sels(pf.forUrl('https://blog.example/').css), new Set(['.ad-banner', '.promo']));
  assert.deepEqual(sels(pf.forUrl('https://shop.example/').css), new Set(['.ad-banner', '.sponsored']));
});

test('$elemhide turns cosmetic filtering off; $generichide keeps only specific selectors', () => {
  assert.equal(pf.forUrl('https://www.bank.example/').css, '');
  assert.equal(pf.forUrl('https://docs.example/').css, '');
});

test('scriptlets: only the host chain subset is handed to the page', () => {
  assert.deepEqual(pf.forUrl('https://live.news.example/').scriptlets, {
    byDomain: { 'news.example': [['set-constant', 'adsEnabled', 'false']] },
    disabled: { 'live.news.example': ['set-constant|adsEnabled|false'] },
  });
  assert.deepEqual(pf.forUrl('http://video.example/').scriptlets.byDomain, { 'video.example': [['abort-on-property-read', 'adblockCheck']] });
});

test('non-web URLs get nothing; missing files mean no CSS and no scriptlets', async () => {
  for (const u of ['about:blank', 'file:///etc/passwd', 'not a url', undefined]) assert.equal(pf.forUrl(u), null);
  const none = await PageFilters.fromDir(path.join(os.tmpdir(), 'nr-missing-dir'));
  assert.equal(none.cosmetic, false);
  assert.deepEqual(none.forUrl('https://news.example/'), { css: '', scriptlets: null, youtubeShield: false });
  assert.deepEqual(none.forUrl('https://www.youtube.com/watch?v=7Wi38uVsW98'), { css: '', scriptlets: null, youtubeShield: true });
});

test('the tab preload carries the extension scriptlet library and YouTube shield', () => {
  const src = buildPreload();
  assert.match(src, /ipcRenderer\.sendSync\('page:filters'\)/);
  assert.match(src, /function __nullrouteScriptlets\(DATA\)/);
  assert.match(src, /function __nullrouteFarble\(\)/);
  assert.match(src, /function __nullrouteYtShield\(\)/);
  assert.match(src, /contextBridge\.executeInMainWorld\(\{ func: __nullrouteFarble \}\)/);
  assert.match(src, /contextBridge\.executeInMainWorld\(\{ func: __nullrouteYtShield \}\)/);
  assert.match(src, /wrap\(HTMLCanvasElement\.prototype, 'toDataURL'/);
  assert.match(src, /AudioBuffer\?\.prototype/);
  assert.match(src, /ytInitialPlayerResponse/);
  assert.match(src, /Response\.prototype\.json/);
  new Function(src); // eslint-disable-line no-new-func -- parses as one script
});
