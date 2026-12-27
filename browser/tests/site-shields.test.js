'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { SiteShields, clean } = require('../src/lib/site-shields');

test('site overrides validate, persist and apply to subdomains', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'nr-shields-'));
  const file = path.join(dir, 'site-shields.json');
  const s = new SiteShields(file);
  s.set('example.com', 'cosmetic', false);
  s.set('example.com', 'blocking', false);
  assert.equal(s.forHost('shop.example.com').cosmetic, false);
  assert.equal(s.forHost('example.org').cosmetic, undefined);
  assert.deepEqual(new SiteShields(file).forHost('shop.example.com'), { site: 'example.com', cosmetic: false, blocking: false });
});

test('invalid persisted entries are discarded and invalid writes throw', () => {
  assert.deepEqual(clean({ 'localhost': { blocking: false }, 'site.example': { blocking: false, typo: true }, 'site2.example': null }), { 'site.example': { blocking: false } });
  const s = new SiteShields(path.join(os.tmpdir(), `nr-shields-${process.pid}.json`));
  assert.throws(() => s.set('localhost', 'blocking', false));
  assert.throws(() => s.set('site.example', 'typo', false));
});

test('a switch never covers a public suffix', () => {
  const s = new SiteShields(path.join(os.tmpdir(), `nr-shields-suffix-${process.pid}.json`));
  assert.equal(s.forHost('shop.example.co.uk').site, 'example.co.uk');
  assert.equal(s.forHost('www.example.com').site, 'example.com');
  assert.throws(() => s.set('co.uk', 'blocking', false));
  assert.deepEqual(clean({ 'co.uk': { blocking: false } }), {});
});
