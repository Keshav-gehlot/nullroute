'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { Settings, clean } = require('../src/lib/settings');

test('settings use safe defaults and ignore malformed values', () => {
  assert.deepEqual(
    clean({ searchEngine: 'file', farbling: 'no', clearOnExit: 1, httpsOnly: 'yes', stripTrackingParams: 0, youtubeShield: null }),
    { searchEngine: 'duckduckgo', farbling: true, clearOnExit: false, httpsOnly: true, stripTrackingParams: true, youtubeShield: true, autoUpdate: true },
  );
});

test('preferences persist and drive the selected search URL', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'nr-settings-'));
  const file = path.join(dir, 'settings.json');
  const s = new Settings(file);
  s.set('searchEngine', 'brave');
  s.set('farbling', false);
  s.set('clearOnExit', true);
  s.set('httpsOnly', false);
  s.set('stripTrackingParams', false);
  s.set('youtubeShield', false);
  assert.equal(s.searchUrl('hello world'), 'https://search.brave.com/search?q=hello%20world');
  assert.deepEqual(new Settings(file).get(), {
    searchEngine: 'brave',
    farbling: false,
    clearOnExit: true,
    httpsOnly: false,
    stripTrackingParams: false,
    youtubeShield: false,
    autoUpdate: true,
    thirdPartyCookies: true,
  });
});

test('third-party cookies cannot be turned off and invalid settings are rejected', () => {
  const s = new Settings(path.join(os.tmpdir(), 'nr-settings-test', 'settings.json'));
  assert.throws(() => s.set('thirdPartyCookies', false), /always blocked/);
  assert.throws(() => s.set('searchEngine', 'unknown'), /Invalid privacy setting/);
});
