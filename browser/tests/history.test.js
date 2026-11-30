'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('fs');
const os = require('os');
const path = require('path');
const { History, MAX } = require('../src/lib/history');

const tmp = () => path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'nr-hist-')), 'history.json');

test('records newest first, skips non-web URLs, dedupes reloads', () => {
  const h = new History(null);
  h.add('about:blank', '');
  h.add('https://a.com/', 'A', 1);
  h.add('https://b.com/', 'B', 2);
  h.add('https://b.com/', 'B2', 3);
  assert.deepEqual(h.list().map((e) => e.url), ['https://b.com/', 'https://a.com/']);
  assert.equal(h.list()[0].title, 'B2');
});

test('search matches url and title, case-insensitive', () => {
  const h = new History(null);
  h.add('https://a.com/', 'Alpha');
  h.add('https://b.com/', 'Beta');
  assert.deepEqual(h.list('ALP').map((e) => e.url), ['https://a.com/']);
  assert.deepEqual(h.list('b.com').map((e) => e.title), ['Beta']);
});

test('persists, reloads, clears, and survives a corrupt file', () => {
  const file = tmp();
  const h = new History(file);
  h.add('https://a.com/', 'A');
  h.setTitle('https://a.com/', 'A!');
  assert.equal(new History(file).list()[0].title, 'A!');
  h.clear();
  assert.equal(new History(file).list().length, 0);
  fs.writeFileSync(file, '{not json');
  assert.equal(new History(file).list().length, 0);
});

test('caps size', () => {
  const h = new History(null);
  for (let i = 0; i < MAX + 10; i++) h.add(`https://x.com/${i}`, '');
  assert.equal(h.entries.length, MAX);
  assert.equal(h.list('', 1)[0].url, `https://x.com/${MAX + 9}`);
});
