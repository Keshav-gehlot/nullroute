'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const http = require('node:http');
const { stripTrackingParams, upgradeToHttps } = require('../src/lib/privacy-params');
const { Bookmarks } = require('../src/lib/bookmarks');
const { UserRules } = require('../src/lib/user-rules');
const { SyncServer, SCHEMA, signPayload, verifySignature, mergeSyncPayload } = require('../src/lib/sync');

test('stripTrackingParams removes trackers while preserving functional params', () => {
  assert.equal(
    stripTrackingParams('https://www.youtube.com/watch?v=7Wi38uVsW98&si=abc123&utm_source=share&t=42'),
    'https://www.youtube.com/watch?v=7Wi38uVsW98&t=42',
  );
  assert.equal(
    stripTrackingParams('https://example.org/post?id=7&fbclid=XYZ&igsh=foo'),
    'https://example.org/post?id=7',
  );
  assert.equal(stripTrackingParams('https://example.org/clean?q=test'), 'https://example.org/clean?q=test');
  assert.equal(stripTrackingParams('about:blank'), 'about:blank');
});

test('upgradeToHttps upgrades public HTTP and skips localhost/LAN/private IPs', () => {
  assert.equal(upgradeToHttps('http://example.com/path?a=1'), 'https://example.com/path?a=1');
  assert.equal(upgradeToHttps('http://localhost:8788/v1/health'), 'http://localhost:8788/v1/health');
  assert.equal(upgradeToHttps('http://127.0.0.1:8080/'), 'http://127.0.0.1:8080/');
  assert.equal(upgradeToHttps('http://192.168.1.42:8788/v1/sync'), 'http://192.168.1.42:8788/v1/sync');
  assert.equal(upgradeToHttps('http://10.0.0.5/admin'), 'http://10.0.0.5/admin');
  assert.equal(upgradeToHttps('http://172.16.0.9/'), 'http://172.16.0.9/');
  assert.equal(upgradeToHttps('http://printer.local/'), 'http://printer.local/');
});

test('Bookmarks persist and merge with LWW timestamps and tombstones', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'nr-bm-'));
  const file = path.join(dir, 'bookmarks.json');
  const bm = new Bookmarks(file);
  assert.equal(bm.toggle('https://www.eff.org/', 'EFF'), true);
  assert.equal(bm.has('https://www.eff.org/'), true);
  assert.equal(bm.toggle('https://www.eff.org/', 'EFF'), false);
  assert.equal(bm.list().length, 0);
  const tomb = bm.allWithTombstones()[0];
  assert.equal(tomb.deleted, true);

  // Older remote bookmark must NOT resurrect the deleted one.
  assert.equal(bm.merge([{ url: 'https://www.eff.org/', title: 'EFF', updatedAt: tomb.updatedAt - 1000, deleted: false }]), false);
  assert.equal(bm.list().length, 0);

  // Newer remote bookmark wins.
  assert.equal(bm.merge([{ url: 'https://www.eff.org/', title: 'EFF', updatedAt: tomb.updatedAt + 1000, deleted: false }]), true);
  assert.equal(new Bookmarks(file).list().length, 1);
});

test('UserRules enforce allow-over-block precedence and subdomain matching', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'nr-rules-'));
  const r = new UserRules(path.join(dir, 'rules.json'));
  r.setRule('tracker.example', 'block');
  assert.equal(r.decide('sub.tracker.example'), 'block');
  r.setRule('safe.tracker.example', 'allow');
  assert.equal(r.decide('safe.tracker.example'), 'allow');
  assert.equal(r.decide('other.tracker.example'), 'block');
  assert.equal(r.decide('clean.example'), null);
});

test('Sync HMAC verification rejects bad signatures and stale timestamps', () => {
  const token = '0123456789abcdef0123456789abcdef';
  const now = String(Date.now());
  const body = JSON.stringify({ schema: SCHEMA });
  const sig = signPayload(token, now, body);
  assert.equal(verifySignature(token, now, body, sig), true);
  assert.equal(verifySignature(token, now, body + ' ', sig), false);
  assert.equal(verifySignature(token, String(Date.now() - 120_000), body, signPayload(token, String(Date.now() - 120_000), body)), false);
  assert.equal(verifySignature(token, now, body, 'deadbeef'), false);
});

function postJson(port, urlPath, headers, body) {
  return new Promise((resolve, reject) => {
    const req = http.request({ host: '127.0.0.1', port, path: urlPath, method: 'POST', headers: { 'Content-Type': 'application/json', ...headers } }, (res) => {
      let data = '';
      res.on('data', (c) => { data += c; });
      res.on('end', () => resolve({ status: res.statusCode, json: JSON.parse(data) }));
    });
    req.on('error', reject);
    req.write(body);
    req.end();
  });
}

test('SyncServer authenticates, merges rules/bookmarks/settings, and updates state', async () => {
  let state = {
    schema: SCHEMA,
    updatedAt: 1000,
    deviceName: 'Desktop',
    userBlocked: ['ads.example'],
    userAllowed: ['keep.example'],
    bookmarks: [{ url: 'https://www.wikipedia.org/', title: 'Wikipedia', updatedAt: 1000, deleted: false }],
    siteShields: { 'news.example': { cosmetic: false } },
    settings: { farbling: true, httpsOnly: true, stripTrackingParams: true, youtubeShield: true },
  };
  const server = new SyncServer({
    token: 'abcdef0123456789abcdef0123456789',
    port: 0,
    getLocalPayload: () => state,
    applyMerged: (m) => { state = m; },
  });
  await server.start();
  const { port } = server.server.address();
  try {
    const remote = {
      schema: SCHEMA,
      updatedAt: 2000,
      deviceName: 'Pixel 9',
      userBlocked: ['telemetry.example'],
      userAllowed: ['ads.example'],
      bookmarks: [{ url: 'https://www.eff.org/', title: 'EFF', updatedAt: 2000, deleted: false }],
      siteShields: { 'video.example': { youtubeShield: true } },
      settings: { farbling: false, httpsOnly: true, stripTrackingParams: true, youtubeShield: true },
    };
    const body = JSON.stringify(remote);
    const bad = await postJson(port, '/v1/sync', { 'X-NullRoute-Timestamp': String(Date.now()), 'X-NullRoute-Signature': '0'.repeat(64) }, body);
    assert.equal(bad.status, 401);

    const ts = String(Date.now());
    const ok = await postJson(port, '/v1/sync', { 'X-NullRoute-Timestamp': ts, 'X-NullRoute-Signature': signPayload(server.token, ts, body) }, body);
    assert.equal(ok.status, 200);
    assert.deepEqual(ok.json.userBlocked, ['telemetry.example']); // remote allow overrode older block
    assert.deepEqual(ok.json.userAllowed, ['ads.example', 'keep.example']);
    assert.equal(ok.json.bookmarks.length, 2);
    assert.equal(ok.json.settings.farbling, false);
    assert.equal(server.lastPeer, 'Pixel 9');
  } finally {
    await server.stop();
  }
});

test('mergeSyncPayload keeps local rules when local is newer', () => {
  const merged = mergeSyncPayload(
    { updatedAt: 5000, userBlocked: ['a.example'], userAllowed: [], bookmarks: [], siteShields: {}, settings: { httpsOnly: true } },
    { updatedAt: 1000, userBlocked: [], userAllowed: ['a.example'], bookmarks: [], siteShields: {}, settings: { httpsOnly: false } },
  );
  assert.deepEqual(merged.userBlocked, ['a.example']);
  assert.deepEqual(merged.userAllowed, []);
  assert.equal(merged.settings.httpsOnly, true);
});
