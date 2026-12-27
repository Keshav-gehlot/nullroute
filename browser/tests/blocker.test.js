'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('fs');
const os = require('os');
const path = require('path');
const { Blocker, urlFilterRegex, siteOf } = require('../src/lib/blocker');

// Rule shapes as the compiler's chrome target emits them (compiler/nullroute_compiler/targets/chrome.py).
const RULES = [
  { id: 1, priority: 1, action: { type: 'block' }, condition: { requestDomains: ['ads.example', 'tracker.test'] } },
  { id: 2, priority: 1, action: { type: 'block' }, condition: { domainType: 'thirdParty', requestDomains: ['cdn-ads.net'] } },
  { id: 3, priority: 1, action: { type: 'block' }, condition: { resourceTypes: ['script'], requestDomains: ['scripts.test'] } },
  { id: 4, priority: 1, action: { type: 'block' }, condition: { urlFilter: '/banner/*/img^' } },
  { id: 5, priority: 2, action: { type: 'allow' }, condition: { requestDomains: ['ok.ads.example'] } },
  { id: 6, priority: 1, action: { type: 'block' }, condition: { initiatorDomains: ['news.test'], requestDomains: ['widget.test'] } },
  { id: 7, priority: 3, action: { type: 'block' }, condition: { requestDomains: ['always.test'] } },
  { id: 8, priority: 2, action: { type: 'allow' }, condition: { requestDomains: ['always.test'] } },
  { id: 9, priority: 2, action: { type: 'allowAllRequests' }, condition: { resourceTypes: ['main_frame', 'sub_frame'], requestDomains: ['trusted.test'] } },
  { id: 11, priority: 1, action: { type: 'block' }, condition: { requestDomains: ['tie.test'] } },
  { id: 12, priority: 1, action: { type: 'allow' }, condition: { requestDomains: ['tie.test'] } },
  { id: 10, priority: 1, action: { type: 'block' }, condition: { regexFilter: '^https://re\\.test/[0-9]+$' } },
];
const b = new Blocker(RULES);
const sub = (url, initiatorUrl = 'https://site.test/', resourceType = 'image') => b.decide({ url, resourceType, initiatorUrl });

test('blocks a listed domain and its subdomains, not look-alikes', () => {
  assert.equal(sub('https://ads.example/x.png').block, true);
  assert.equal(sub('https://a.b.ads.example/x.png').block, true);
  assert.equal(sub('https://badads.example/x.png').block, false);
  assert.equal(sub('https://ads.example.org/x.png').block, false);
});

test('higher-priority allow beats block; higher-priority block beats allow', () => {
  assert.deepEqual(sub('https://ok.ads.example/x.png'), { block: false, rule: 5, action: 'allow' });
  assert.deepEqual(sub('https://always.test/x'), { block: true, rule: 7, action: 'block' });
});

test('at equal priority allow beats block (Chrome order)', () => {
  assert.deepEqual(sub('https://tie.test/x'), { block: false, rule: 12, action: 'allow' });
});

test('thirdParty only matches cross-site requests', () => {
  assert.equal(sub('https://cdn-ads.net/a.js', 'https://news.test/').block, true);
  assert.equal(sub('https://cdn-ads.net/a.js', 'https://www.cdn-ads.net/').block, false);
});

test('resourceTypes restricts the match', () => {
  assert.equal(sub('https://scripts.test/a.js', undefined, 'script').block, true);
  assert.equal(sub('https://scripts.test/a.png', undefined, 'image').block, false);
});

test('rules without resourceTypes never block the top-level page', () => {
  assert.equal(b.decide({ url: 'https://ads.example/', resourceType: 'mainFrame' }).block, false);
});

test('initiatorDomains limits the rule to pages on that site', () => {
  assert.equal(sub('https://widget.test/w.js', 'https://news.test/a').block, true);
  assert.equal(sub('https://widget.test/w.js', 'https://blog.test/a').block, false);
});

test('allowAllRequests is reported for the main frame', () => {
  assert.equal(b.decide({ url: 'https://trusted.test/', resourceType: 'mainFrame' }).action, 'allowAllRequests');
});

test('urlFilter and regexFilter', () => {
  assert.equal(sub('https://x.test/banner/300/img?a=1').block, true);
  assert.equal(sub('https://x.test/banner/300/imgs').block, false); // ^ needs a separator
  assert.equal(sub('https://re.test/123').block, true);
  assert.equal(sub('https://re.test/abc').block, false);
});

test('indexes anchored host filters while preserving subdomain and path matching', () => {
  const indexed = new Blocker([
    { id: 30, priority: 1, action: { type: 'block' }, condition: { urlFilter: '||cdn.example.test/assets/ad.js' } },
  ]);
  assert.equal(indexed.decide({ url: 'https://cdn.example.test/assets/ad.js', resourceType: 'script' }).block, true);
  assert.equal(indexed.decide({ url: 'https://img.cdn.example.test/assets/ad.js', resourceType: 'script' }).block, true);
  assert.equal(indexed.decide({ url: 'https://notcdn.example.test/assets/ad.js', resourceType: 'script' }).block, false);
  assert.equal(indexed.decide({ url: 'https://cdn.example.test/assets/app.js', resourceType: 'script' }).block, false);
});

test('matches method-specific YouTube stream regexes without blocking other methods', () => {
  const filter = new Blocker([{
    id: 31, priority: 1, action: { type: 'block' }, condition: {
      regexFilter: '\\.googlevideo\\.com\\/videoplayback\\?expire=(?:[02-9]\\d+|1[1-68-9]\\d+|17[1-7]\\d+)&',
      requestMethods: ['get'], resourceTypes: ['xmlhttprequest'], domainType: 'thirdParty', initiatorDomains: ['youtube.com'],
    },
  }]);
  const url = 'https://rr3---sn-q4fl6n6y.googlevideo.com/videoplayback?expire=5005480965&itag=18';
  assert.equal(filter.decide({ url, method: 'GET', resourceType: 'xhr', initiatorUrl: 'https://www.youtube.com/watch?v=x' }).block, true);
  assert.equal(filter.decide({ url, method: 'POST', resourceType: 'xhr', initiatorUrl: 'https://www.youtube.com/watch?v=x' }).block, false);
  assert.equal(filter.decide({ url, method: 'GET', resourceType: 'xhr', initiatorUrl: 'https://news.example/' }).block, false);
});

test('non-web schemes are never touched', () => {
  assert.equal(sub('data:image/png;base64,AAAA').block, false);
  assert.equal(sub('file:///etc/hosts').block, false);
});

test('urlFilterRegex anchors', () => {
  const r = urlFilterRegex('||ads.test^', false);
  assert.ok(r.test('https://ads.test/x'));
  assert.ok(r.test('https://sub.ads.test:8080/x'));
  assert.ok(!r.test('https://notads.test/x'));
  assert.ok(!r.test('https://x.test/?u=https://ads.test/'));
  assert.ok(urlFilterRegex('|https://a.test/x|', false).test('https://a.test/x'));
  assert.ok(!urlFilterRegex('|https://a.test/x|', false).test('https://a.test/xy'));
  assert.ok(!urlFilterRegex('/AD.', true).test('https://a.test/ad.js'));
  assert.ok(urlFilterRegex('/AD.', false).test('https://a.test/ad.js'));
});

test('siteOf groups multi-part suffixes', () => {
  assert.equal(siteOf('a.b.example.co.uk'), 'example.co.uk');
  assert.equal(siteOf('www.example.com'), 'example.com');
});

test('fromDir loads rules_*.json and tolerates a missing directory', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'nr-rules-'));
  fs.writeFileSync(path.join(dir, 'rules_ads.json'), JSON.stringify(RULES.slice(0, 1)));
  fs.writeFileSync(path.join(dir, 'rulesets.json'), '{"not":"rules"}');
  const loaded = Blocker.fromDir(dir);
  assert.deepEqual(loaded.files, ['rules_ads.json']);
  assert.equal(loaded.decide({ url: 'https://ads.example/a', resourceType: 'image' }).block, true);
  const none = Blocker.fromDir(path.join(dir, 'missing'));
  assert.equal(none.files, undefined);
  assert.equal(none.decide({ url: 'https://ads.example/a', resourceType: 'image' }).block, false);
});

test('uncommon methods fall under "other", as in Chrome', () => {
  const only = new Blocker([{ id: 1, action: { type: 'block' }, condition: { urlFilter: '||dav.example^', requestMethods: ['other'] } }]);
  const except = new Blocker([{ id: 2, action: { type: 'block' }, condition: { urlFilter: '||dav.example^', excludedRequestMethods: ['other'] } }]);
  const ask = (b, method) => b.decide({ url: 'https://dav.example/x', method, resourceType: 'xhr' }).block;
  assert.deepEqual([ask(only, 'PROPFIND'), ask(only, 'GET')], [true, false]);
  assert.deepEqual([ask(except, 'PROPFIND'), ask(except, 'GET')], [false, true]);
});
