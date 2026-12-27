'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { ListUpdater } = require('../src/lib/list-update');

const sha = (s) => crypto.createHash('sha256').update(s).digest('hex');
function world(files, { at = '2026-12-27T00:00:00+00:00', wrong = '' } = {}) {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'nr-lists-'));
  const bundled = path.join(root, 'bundled');
  fs.mkdirSync(bundled);
  fs.writeFileSync(path.join(bundled, 'report.json'), JSON.stringify({ generatedAt: '2026-12-01T00:00:00+00:00', files: {} }));
  const net = { ...files, 'report.json': JSON.stringify({ generatedAt: at, files: Object.fromEntries(Object.entries(files).map(([f, b]) => [f, f === wrong ? sha('other') : sha(b)])) }) };
  const asked = [];
  const fetch = async (url) => {
    const f = url.replace('https://lists.test/', ''); asked.push(f);
    return f in net ? new Response(net[f]) : new Response('', { status: 404 });
  };
  return { up: new ListUpdater({ bundled, dir: path.join(root, 'lists'), base: 'https://lists.test/', fetch }), bundled, asked, net, root };
}
const good = { 'chrome/rules_ads.json': '[]', 'chrome/cosmetic.json': '{}', 'dns/cname_targets.txt': 't.example', 'safari/ads.json': '[]', 'web/engine.bin': 'x' };

test('a newer set is checked, installed and used; asking again changes nothing', async () => {
  const w = world(good);
  assert.equal(w.up.current(), w.bundled);
  assert.equal(await w.up.update(), true);
  const now = w.up.current();
  assert.notEqual(now, w.bundled);
  assert.equal(fs.readFileSync(path.join(now, 'dns/cname_targets.txt'), 'utf8'), 't.example');
  assert.ok(!w.asked.some((f) => f.startsWith('safari/') || f.startsWith('web/')), 'only what this browser uses');
  assert.equal(await w.up.update(), false);
  w.net['report.json'] = w.net['report.json'].replace('2026-12-27', '2026-12-28');
  assert.equal(await w.up.update(), true);
  assert.deepEqual(fs.readdirSync(path.join(w.root, 'lists')).filter((f) => f.startsWith('set-')).length, 1, 'the old set is gone');
});

test('damaged, missing or empty updates leave the current lists in place', async () => {
  for (const w of [world(good, { wrong: 'chrome/cosmetic.json' }), world({ 'dns/cname_targets.txt': 'x' }), world({ ...good, 'chrome/rules_ads.json': 'not json' })]) {
    await assert.rejects(w.up.update());
    assert.equal(w.up.current(), w.bundled);
  }
  const w = world(good); delete w.net['chrome/cosmetic.json'];
  await assert.rejects(w.up.update(), /404/);
  assert.equal(w.up.current(), w.bundled);
});

test('older sets and paths outside the folder are ignored', async () => {
  const w = world(good, { at: '2026-11-01T00:00:00+00:00' });
  assert.equal(await w.up.update(), false);
  const x = world({ ...good, '../../evil.json': '{}', 'chrome/../../evil.json': '{}' });
  assert.equal(await x.up.update(), true);
  assert.ok(!x.asked.some((f) => f.includes('..')));
});

test('an app update with newer lists wins over an old download', async () => {
  const w = world(good);
  await w.up.update();
  fs.writeFileSync(path.join(w.bundled, 'report.json'), JSON.stringify({ generatedAt: '2027-01-15T00:00:00+00:00' }));
  assert.equal(w.up.current(), w.bundled);
});
