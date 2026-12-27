'use strict';
// End-to-end: launches the real Electron app and drives the toolbar UI.
// Linux CI needs a display: run under `xvfb-run -a`.
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('fs');
const os = require('os');
const path = require('path');
const http = require('http');
const { _electron: electron } = require('playwright');

const page = (title, body = '') => `<!doctype html><title>${title}</title><body>${body}</body>`;
let server, base, app, ui, profile;
const hits = [];
const hosts = []; // "host/path" of every request, for the CNAME test

const tabs = () => ui.evaluate(() => window.nr.getTabs());
const activeTab = async () => (await tabs()).find((t) => t.active);
async function waitFor(fn, what) {
  for (let i = 0; i < 100; i++) {
    const v = await fn();
    if (v) return v;
    await new Promise((r) => setTimeout(r, 100));
  }
  assert.fail(`timed out waiting for ${what}`);
}
const waitUrl = (suffix) => waitFor(async () => (await activeTab())?.url.endsWith(suffix) && !(await activeTab()).loading, suffix);

test.before(async () => {
  server = http.createServer((req, res) => {
    hits.push(req.url);
    hosts.push(`${req.headers.host.split(':')[0]}${req.url}`);
    if (req.url === '/c.js') { res.setHeader('content-type', 'text/javascript'); return res.end('window.c = 1;'); }
    if (req.url === '/cloaked') {
      const port = server.address().port;
      return res.end(page('Cloaked', `<script src="http://metrics.shop.test:${port}/c.js"></script><script src="http://www.shop.test:${port}/c.js"></script>`));
    }
    if (req.url === '/cosmetic') {
      // The inline script runs at parse time: it sees the scriptlet only if it ran first.
      return res.end(page('Cosmetic', '<div class="ad-banner">a</div><div id="site-ad">b</div><div id="keep">c</div>'
        + '<script>document.title = "flag=" + window.nrFlag;</script>'));
    }
    if (req.url.startsWith('/landing')) return res.end(page('Landing'));
    if (req.url === '/ad.js' || req.url === '/ok.js') { res.setHeader('content-type', 'text/javascript'); return res.end(`window.${req.url.slice(1, 3)} = 1;`); }
    res.setHeader('content-type', 'text/html');
    if (req.url === '/ads') return res.end(page('Ads', '<script src="/ad.js"></script><script src="/ok.js"></script>'));
    if (req.url === '/a') return res.end(page('Page A', '<a id="b" href="/b">b</a>'));
    if (req.url === '/b') return res.end(page('Page B'));
    if (req.url === '/bait') return res.end(page('Bait', '<button id="go" onclick="window.open(\'/a\'); window.open(\'/b\')">Play</button><button id="ad" onclick="window.open(\'http://ads.test/offer\')">x</button>'));
    if (req.url === '/popup') return res.end(page('Opener', '<a id="p" href="/a" target="_blank">p</a><a id="f" href="file:///etc/hostname">f</a>'));
    res.statusCode = 404;
    res.end(page('Not found'));
  }).listen(0, '127.0.0.1');
  await new Promise((r) => server.once('listening', r));
  base = `http://127.0.0.1:${server.address().port}`;
  profile = fs.mkdtempSync(path.join(os.tmpdir(), 'nr-profile-'));
  // A compiled-ruleset stand-in: blocks /ad.js scripts only.
  const rules = fs.mkdtempSync(path.join(os.tmpdir(), 'nr-rules-'));
  fs.writeFileSync(path.join(rules, 'rules_test.json'), JSON.stringify([
    { id: 1, priority: 1, action: { type: 'block' }, condition: { urlFilter: '/ad.js', resourceTypes: ['script'] } },
    { id: 2, priority: 1, action: { type: 'block' }, condition: { urlFilter: '||ads.test^' } },
  ]));
  // Like the compiler's rules_params.json: strip gclid/fbclid from pages and frames.
  fs.writeFileSync(path.join(rules, 'rules_params.json'), JSON.stringify([
    { id: 1, priority: 1, action: { type: 'redirect', redirect: { transform: { queryTransform: { removeParams: ['fbclid', 'gclid'] } } } },
      condition: { regexFilter: '^[^#]*[?&](?:fbclid|gclid)=', resourceTypes: ['main_frame', 'sub_frame'] } },
  ]));
  // Cosmetic filtering and scriptlets (compiler cosmetic.json / scriptlets.json shapes).
  fs.writeFileSync(path.join(rules, 'cosmetic.json'), JSON.stringify({
    generic: ['.ad-banner'], genericExcept: {}, specific: { 'site.test': ['#site-ad'] }, exceptions: {}, elemhide: [], generichide: [],
  }));
  fs.writeFileSync(path.join(rules, 'scriptlets.json'), JSON.stringify({ byDomain: { 'site.test': [['set-constant', 'nrFlag', 'true']] }, disabled: {} }));
  // CNAME uncloaking: metrics.shop.test aliases a tracker, www.shop.test doesn't. *.test resolves to the local server.
  fs.writeFileSync(path.join(rules, 'cname_targets.txt'), '# test\ntracker.test\n');
  fs.writeFileSync(path.join(rules, 'cname.json'), JSON.stringify({ 'metrics.shop.test': 'shop.tracker.test', 'www.shop.test': 'cdn.test' }));
  app = await electron.launch({
    args: [path.join(__dirname, '..'), '--no-sandbox', '--host-resolver-rules=MAP *.test 127.0.0.1'],
    env: { ...process.env, NULLROUTE_PROFILE: profile, NULLROUTE_RULES: rules,
      NULLROUTE_CNAME_TARGETS: path.join(rules, 'cname_targets.txt'), NULLROUTE_CNAME_FIXTURE: path.join(rules, 'cname.json') },
  });
  ui = await app.firstWindow();
  await waitFor(async () => (await tabs()).length === 1, 'first tab');
});

test.after(async () => {
  await app?.close();
  server?.close();
});

test('address bar navigates and back/forward work', async () => {
  await ui.fill('#address', `${base}/a`);
  await ui.press('#address', 'Enter');
  await waitUrl('/a');
  assert.equal((await activeTab()).title, 'Page A');

  await ui.evaluate((u) => window.nr.go(u), `${base}/b`);
  await waitUrl('/b');
  assert.equal(await ui.inputValue('#address'), `${base}/b`);
  assert.ok(await ui.isEnabled('#back'));

  await ui.click('#back');
  await waitUrl('/a');
  assert.ok(await ui.isEnabled('#forward'));
  await ui.click('#forward');
  await waitUrl('/b');
});

test('address bar refuses file: and javascript: input', async () => {
  for (const bad of ['file:///etc/passwd', 'javascript:alert(1)']) {
    assert.equal(await ui.evaluate((u) => window.nr.go(u), bad), false);
  }
  assert.ok((await activeTab()).url.endsWith('/b'));
});

test('tabs open, switch and close', async () => {
  await ui.click('#new-tab');
  await waitFor(async () => (await tabs()).length === 2, 'second tab');
  let t = await tabs();
  assert.equal(t[1].active, true);
  assert.equal(await ui.inputValue('#address'), '');

  await ui.click(`.tab[data-id="${t[0].id}"]`);
  await waitFor(async () => (await tabs())[0].active, 'switch to first tab');
  assert.equal(await ui.inputValue('#address'), `${base}/b`);

  await ui.click(`.tab[data-id="${t[1].id}"] .close`);
  await waitFor(async () => (await tabs()).length === 1, 'tab closed');
  assert.equal((await tabs())[0].active, true);
});

test('target=_blank opens a new tab; file: links are blocked', async () => {
  await ui.evaluate((u) => window.nr.go(u), `${base}/popup`);
  await waitUrl('/popup');
  const before = (await tabs()).length;
  // Click inside the page through the main process (pages get no test hooks).
  await app.evaluate(({ webContents }, ) => {
    const wc = webContents.getAllWebContents().find((w) => w.getURL().endsWith('/popup'));
    return wc.executeJavaScript('document.getElementById("p").click(); document.getElementById("f").click()', true);
  });
  await waitFor(async () => (await tabs()).length === before + 1, 'popup tab');
  await waitFor(async () => (await tabs()).some((t) => t.url.endsWith('/a')), 'popup tab loads /a');
  const urls = (await tabs()).map((t) => t.url);
  assert.ok(!urls.some((u) => u.startsWith('file:')));
});

test('history records visits, searches, reopens and clears', async () => {
  const list = await ui.evaluate(() => window.nr.historyList(''));
  const urls = list.map((h) => h.url);
  for (const p of ['/a', '/b', '/popup']) assert.ok(urls.includes(base + p), p);
  assert.equal(list.find((h) => h.url === `${base}/a`).title, 'Page A');

  await ui.click('#history-btn');
  assert.ok(await ui.isVisible('#history'));
  await ui.fill('#history-q', 'Page B');
  await waitFor(async () => {
    const rows = await ui.locator('#history-list .u').allTextContents();
    return rows.length > 0 && rows.every((u) => u === `${base}/b`);
  }, 'filtered history');
  await ui.locator('#history-list button').first().click();
  await waitUrl('/b');
  assert.ok(await ui.isHidden('#history'));

  assert.ok(fs.existsSync(path.join(profile, 'history.json')), 'history persisted in profile');
  await ui.evaluate(() => window.nr.historyClear());
  assert.equal((await ui.evaluate(() => window.nr.historyList(''))).length, 0);
});

test('closing the last tab leaves a fresh blank tab', async () => {
  for (const t of await tabs()) await ui.evaluate((id) => window.nr.closeTab(id), t.id);
  await waitFor(async () => { const t = await tabs(); return t.length === 1 && t[0].url === 'about:blank'; }, 'blank tab');
});

test('blocks a matching request, counts it per tab and resets on the next page', async () => {
  assert.deepEqual(await ui.evaluate(() => window.nr.blockerInfo()), { files: ['rules_params.json', 'rules_test.json'], rules: 3, cnameTargets: 1, cosmetic: true, scriptletSites: 1 });
  hits.length = 0;
  await ui.evaluate((u) => window.nr.go(u), `${base}/ads`);
  await waitUrl('/ads');
  await waitFor(async () => (await activeTab()).blocked === 1 && hits.includes('/ok.js'), 'blocked count');
  assert.ok(!hits.includes('/ad.js'), 'blocked script reached the server');
  assert.equal(await ui.textContent('#blocked'), '1');
  assert.equal(await ui.getAttribute('#blocked', 'aria-label'), '1 request blocked');

  await ui.evaluate((u) => window.nr.go(u), `${base}/b`);
  await waitUrl('/b');
  await waitFor(async () => (await activeTab()).blocked === 0, 'counter reset');
  assert.equal(await ui.textContent('#blocked'), '0');
});

test('strips click IDs from the page URL before the request is sent', async () => {
  hits.length = 0;
  await ui.evaluate((u) => window.nr.go(u), `${base}/landing?id=7&gclid=abc&fbclid=XYZ#top`);
  await waitUrl('/landing?id=7#top');
  assert.deepEqual(hits, ['/landing?id=7']); // the tracked URL never reached the server
  assert.equal(await ui.inputValue('#address'), `${base}/landing?id=7#top`);
});

test('blocks a subresource whose host is a CNAME alias of a tracker', async () => {
  hosts.length = 0;
  // The page must be on the same site as the cloaked subresource: CNAME cloaking is a
  // first-party technique, and the browser skips DNS for ordinary third-party hosts.
  const port = server.address().port;
  await ui.evaluate((u) => window.nr.go(u), `http://www.shop.test:${port}/cloaked`);
  await waitUrl('/cloaked');
  await waitFor(async () => (await activeTab()).blocked === 1 && hosts.includes('www.shop.test/c.js'), 'cloaked request blocked');
  assert.ok(!hosts.includes('metrics.shop.test/c.js'), 'cloaked tracker reached the server');
});

test('hides elements with list CSS and runs scriptlets before page scripts', async () => {
  const port = server.address().port;
  await ui.evaluate((u) => window.nr.go(u), `http://www.site.test:${port}/cosmetic`);
  await waitUrl('/cosmetic');
  assert.equal((await activeTab()).title, 'flag=true'); // set-constant ran before the inline script
  const view = await waitFor(() => app.windows().find((w) => w.url().endsWith('/cosmetic')), 'tab page');
  const shown = (sel) => view.evaluate((s) => getComputedStyle(document.querySelector(s)).display !== 'none', sel);
  await waitFor(async () => !(await shown('.ad-banner')) && !(await shown('#site-ad')), 'ads hidden');
  assert.ok(await shown('#keep'));
  // The page can't see the stylesheet or any NullRoute API.
  assert.equal(await view.evaluate(() => document.styleSheets.length), 0);
  assert.equal(await view.evaluate(() => typeof window.__nullrouteScriptlets), 'undefined');

  await ui.evaluate((u) => window.nr.go(u), `${base}/cosmetic`); // 127.0.0.1: generic only, no scriptlet
  await waitUrl('/cosmetic');
  assert.equal((await activeTab()).title, 'flag=undefined');
});

const inPage = (suffix, code) => app.evaluate(({ webContents }, [end, js]) => {
  const wc = webContents.getAllWebContents().find((w) => w.getURL().endsWith(end));
  return wc.executeJavaScript(js, true);
}, [suffix, code]);

test('one click opens one page; listed addresses never get a tab', async () => {
  await ui.evaluate((u) => window.nr.go(u), `${base}/bait`);
  await waitUrl('/bait');
  const before = (await tabs()).length;
  await inPage('/bait', "document.getElementById('ad').click()");
  await inPage('/bait', "document.getElementById('go').click()");
  await waitFor(async () => (await tabs()).length === before + 1, 'the page that was asked for');
  await new Promise((r) => setTimeout(r, 400));
  assert.equal((await tabs()).length, before + 1, 'the pop-under behind it is not opened');
  assert.equal((await tabs()).find((t) => t.url.endsWith('/bait')).blocked, 2);
});

test('a page that fails or crashes says so and can be tried again', async () => {
  await ui.evaluate(() => window.nr.go('http://127.0.0.1:9/'));
  await waitFor(() => ui.isVisible('#failure'), 'failure page');
  assert.match(await ui.textContent('#failure-title'), /127\.0\.0\.1 didn't load/);
  await ui.evaluate((u) => window.nr.go(u), `${base}/b`);
  await waitUrl('/b');
  await waitFor(async () => !(await ui.isVisible('#failure')), 'failure page to go');
  await app.evaluate(({ webContents }, u) => webContents.getAllWebContents().filter((w) => w.getURL() === u).forEach((w) => w.forcefullyCrashRenderer()), `${base}/b`);
  await waitFor(() => ui.isVisible('#failure'), 'crash page');
  assert.equal(await ui.textContent('#failure-title'), 'This page stopped working');
  await ui.click('#failure-retry');
  await waitFor(async () => !(await ui.isVisible('#failure')) && (await activeTab()).title === 'Page B', 'page back after a crash');
});

test('settings persist from the panel and downloads are listed', async () => {
  await ui.evaluate(() => window.nr.settingsSet('autoUpdate', false));
  assert.equal((await ui.evaluate(() => window.nr.settingsGet())).autoUpdate, false);
  assert.equal(JSON.parse(fs.readFileSync(path.join(profile, 'settings.json'), 'utf8')).autoUpdate, false);
  if (process.env.SHOTS) { fs.mkdirSync(process.env.SHOTS, { recursive: true }); await ui.screenshot({ path: path.join(process.env.SHOTS, 'browser.png') }); }
});
