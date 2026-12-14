'use strict';
// Privacy layer: click-ID stripping (compiler `params` ruleset) and CNAME uncloaking.
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('fs');
const os = require('os');
const path = require('path');
const { Blocker, stripParams } = require('../src/lib/blocker');
const { Uncloaker, loadTargets, inSet } = require('../src/lib/cname');

// Same shape as compiler/nullroute_compiler/targets/params.py output.
const strip = (id, names, condition, priority = 1) => ({
  id, priority, action: { type: 'redirect', redirect: { transform: { queryTransform: { removeParams: names } } } }, condition,
});
const params = new Blocker([
  strip(1, ['fbclid', 'gclid'], { regexFilter: '^[^#]*[?&](?:fbclid|gclid)=', resourceTypes: ['main_frame', 'sub_frame'] }),
  strip(2, ['ref_id'], { urlFilter: '||shop.example^', resourceTypes: ['main_frame', 'sub_frame'] }),
  { id: 3, priority: 2, action: { type: 'allow' }, condition: { urlFilter: '||keep.example^', resourceTypes: ['main_frame'] } },
  { id: 4, priority: 1, action: { type: 'block' }, condition: { urlFilter: '||ads.example^', resourceTypes: ['sub_frame'] } },
]);

test('stripParams drops only the named parameters and keeps the rest byte for byte', () => {
  assert.equal(stripParams('https://a.example/p?x=1&gclid=abc&y=a%20b+c#f?gclid=1', ['gclid']), 'https://a.example/p?x=1&y=a%20b+c#f?gclid=1');
  assert.equal(stripParams('https://a.example/p?gclid=abc', ['gclid']), 'https://a.example/p');
  assert.equal(stripParams('https://a.example/p?gclid', ['gclid']), 'https://a.example/p');
  assert.equal(stripParams('https://a.example/p?GCLID=abc', ['gclid']), 'https://a.example/p?GCLID=abc'); // case-sensitive, like Chrome
  assert.equal(stripParams('https://a.example/p', ['gclid']), 'https://a.example/p');
  assert.equal(stripParams('https://a.example/p?xgclid=1&gclidx=2', ['gclid']), 'https://a.example/p?xgclid=1&gclidx=2');
});

test('params rules redirect pages and frames to the URL without click IDs', () => {
  const d = params.decide({ url: 'https://news.example/a?id=7&fbclid=XYZ&gclid=1', resourceType: 'mainFrame' });
  assert.equal(d.action, 'redirect');
  assert.equal(d.block, false);
  assert.equal(d.redirectUrl, 'https://news.example/a?id=7');
  assert.equal(params.decide({ url: 'https://w.example/?fbclid=1', resourceType: 'subFrame', initiatorUrl: 'https://news.example/' }).redirectUrl, 'https://w.example/');
});

test('no redirect when nothing would change, or for other resource types', () => {
  assert.equal(params.decide({ url: 'https://news.example/a?id=7', resourceType: 'mainFrame' }).redirectUrl, undefined);
  // scoped rule matches the URL but the param is absent: no self-redirect loop
  const d = params.decide({ url: 'https://shop.example/item?x=1', resourceType: 'mainFrame' });
  assert.equal(d.action, 'redirect');
  assert.equal(d.redirectUrl, undefined);
  assert.equal(params.decide({ url: 'https://shop.example/item?ref_id=9&x=1', resourceType: 'mainFrame' }).redirectUrl, 'https://shop.example/item?x=1');
  assert.equal(params.decide({ url: 'https://cdn.example/x.js?gclid=1', resourceType: 'script', initiatorUrl: 'https://news.example/' }).action, null);
});

test('$removeparam exceptions (allow, higher priority) and blocks win over stripping', () => {
  const d = params.decide({ url: 'https://keep.example/?gclid=1', resourceType: 'mainFrame' });
  assert.equal(d.action, 'allow');
  assert.equal(d.redirectUrl, undefined);
  const b = params.decide({ url: 'https://ads.example/f?gclid=1', resourceType: 'subFrame', initiatorUrl: 'https://news.example/' });
  assert.equal(b.block, true); // equal priority: block beats redirect, as in Chrome
  assert.equal(b.redirectUrl, undefined);
});

test('redirect rules without removeParams are ignored', () => {
  const b = new Blocker([{ id: 1, action: { type: 'redirect', redirect: { url: 'https://x.example/' } }, condition: { urlFilter: 'a' } }]);
  assert.equal(b.rules.length, 0);
});

// ---- CNAME uncloaking --------------------------------------------------------
const fakeDns = (map) => {
  const calls = [];
  const fn = async (h) => { calls.push(h); if (map[h] === 'fail') throw new Error('ETIMEOUT'); return map[h] ? [map[h]] : []; };
  fn.calls = calls;
  return fn;
};

test('loadTargets reads the compiler file; missing file is empty', () => {
  const f = path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'nr-cname-')), 'cname_targets.txt');
  fs.writeFileSync(f, '# CNAME targets\n# source\nTracker.net\n\nadobe-sink.example  # note\n');
  assert.deepEqual([...loadTargets(f)], ['tracker.net', 'adobe-sink.example']);
  assert.equal(loadTargets(f + '.missing').size, 0);
});

test('inSet matches the domain and its subdomains only', () => {
  const s = new Set(['tracker.net']);
  assert.ok(inSet('tracker.net', s));
  assert.ok(inSet('a.b.tracker.net', s));
  assert.ok(!inSet('nottracker.net', s));
  assert.ok(!inSet('net', s));
});

test('blocks a host whose CNAME chain reaches a tracker, following several hops', async () => {
  const dns = fakeDns({ 'metrics.shop.example': 'shop.edge.cdn.example.', 'shop.edge.cdn.example': 'shop.tracker.net', 'www.shop.example': 'cdn.example' });
  const u = new Uncloaker(new Set(['tracker.net']), dns);
  assert.equal(await u.check('Metrics.Shop.Example'), 'shop.tracker.net');
  assert.equal(await u.check('www.shop.example'), null);
  assert.equal(await u.check('plain.example'), null);
});

test('fails open on DNS errors and loops; skips IPs and single labels', async () => {
  const dns = fakeDns({ 'a.example': 'fail', 'l1.example': 'l2.example', 'l2.example': 'l1.example' });
  const u = new Uncloaker(new Set(['tracker.net']), dns);
  assert.equal(await u.check('a.example'), null);
  assert.equal(await u.check('l1.example'), null);
  for (const h of ['127.0.0.1', 'localhost', '[::1]', '']) assert.equal(await u.check(h), null);
  assert.deepEqual(dns.calls, ['a.example', 'l1.example', 'l2.example']);
});

test('caches per host, shares an in-flight lookup, and is off with no targets', async () => {
  const dns = fakeDns({ 'm.shop.example': 'x.tracker.net' });
  const u = new Uncloaker(new Set(['tracker.net']), dns);
  const [a, b] = await Promise.all([u.check('m.shop.example'), u.check('m.shop.example')]);
  assert.equal(a, 'x.tracker.net');
  assert.equal(b, 'x.tracker.net');
  await u.check('m.shop.example');
  assert.equal(dns.calls.length, 1);
  const off = new Uncloaker(new Set(), dns);
  assert.equal(await off.check('m.shop.example'), null);
  assert.equal(dns.calls.length, 1);
});
