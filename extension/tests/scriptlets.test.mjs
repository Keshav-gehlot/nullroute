import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const source = fs.readFileSync(path.join(root, 'src/scriptlets/library.js'), 'utf8');

class FakeResponse {
  constructor(body, url) { this.body = body; this.url = url; this.status = 200; this.statusText = 'OK'; this.headers = new Map(); }
  async json() { return JSON.parse(this.body); }
  async text() { return this.body; }
  clone() { return new FakeResponse(this.body, this.url); }
}

function scriptletsFor(host, rules, fetch) {
  const window = { location: { hostname: host }, addEventListener() {}, fetch };
  const run = vm.runInNewContext(`${source}\n__nullrouteScriptlets`, { window, location: window.location, Response: FakeResponse });
  run({ byDomain: { [host]: rules }, disabled: {} });
  return window;
}

class FakeXHR {
  constructor() { this.responseURL = ''; this._text = ''; }
  open(_method, url) { this.responseURL = url; }
  get responseText() { return this._text; }
  get response() { return this._text; }
}

test('json-prune-fetch-response removes matched ad metadata and keeps playback fields', async () => {
  const url = 'https://www.youtube.com/youtubei/v1/player?video=abc';
  const original = { playerResponse: { adPlacements: [{ ad: true }], playerAds: [{ ad: true }], videoDetails: { title: 'Example' } } };
  const window = scriptletsFor('www.youtube.com', [
    ['json-prune-fetch-response', 'playerResponse.adPlacements playerResponse.playerAds', '', 'propsToMatch', '/player\\?|get_watch/'],
  ], async (request) => new FakeResponse(JSON.stringify(original), String(request)));
  const data = await (await window.fetch(url)).json();
  assert.deepEqual(JSON.parse(JSON.stringify(data)), { playerResponse: { videoDetails: { title: 'Example' } } });
});

test('json-prune-fetch-response leaves unrelated responses untouched', async () => {
  const url = 'https://www.youtube.com/youtubei/v1/next';
  const original = { playerResponse: { adPlacements: ['leave this alone'] } };
  const window = scriptletsFor('www.youtube.com', [
    ['json-prune-fetch-response', 'playerResponse.adPlacements', '', 'propsToMatch', '/player\\?|get_watch/'],
  ], async (request) => new FakeResponse(JSON.stringify(original), String(request)));
  const data = await (await window.fetch(url)).json();
  assert.deepEqual(JSON.parse(JSON.stringify(data)), original);
});

test('json-prune-fetch-response supports text consumers', async () => {
  const url = 'https://www.youtube.com/youtubei/v1/player';
  const window = scriptletsFor('www.youtube.com', [
    ['json-prune-fetch-response', 'playerResponse.adSlots', '', 'propsToMatch', '/player/'],
  ], async (request) => new FakeResponse(JSON.stringify({ playerResponse: { adSlots: [1], ok: true } }), String(request)));
  assert.deepEqual(JSON.parse(await (await window.fetch(url)).text()), { playerResponse: { ok: true } });
});

test('json-prune-fetch-response handles URL prefixes and last-array paths', async () => {
  const url = 'https://www.youtube.com/youtubei/v1/reel/reel_watch_sequence?key=1';
  const value = { entries: [{ keep: true }, { command: { reelWatchEndpoint: { adClientParams: { isAd: true }, videoId: 'abc' } } }] };
  const window = scriptletsFor('www.youtube.com', [
    ['json-prune-fetch-response', 'entries.[-].command.reelWatchEndpoint.adClientParams.isAd', '', 'propsToMatch', 'url:/reel_watch_sequence?'],
  ], async (request) => new FakeResponse(JSON.stringify(value), String(request)));
  const data = await (await window.fetch(url)).json();
  assert.deepEqual(JSON.parse(JSON.stringify(data)), { entries: [{ keep: true }, { command: { reelWatchEndpoint: { adClientParams: {}, videoId: 'abc' } } }] });
});

test('json-prune-xhr-response removes matched YouTube player ad metadata', () => {
  const window = { location: { hostname: 'www.youtube.com' }, addEventListener() {} };
  const run = vm.runInNewContext(`${source}\n__nullrouteScriptlets`, {
    window, location: window.location, Response: FakeResponse, XMLHttpRequest: FakeXHR,
  });
  run({ byDomain: { 'www.youtube.com': [
    ['json-prune-xhr-response', 'adPlacements adSlots playerResponse.adPlacements playerResponse.adSlots', '', 'propsToMatch', '/\\/player(?:\\?.+)?$/'],
  ] }, disabled: {} });
  const xhr = new FakeXHR();
  xhr.open('POST', 'https://www.youtube.com/youtubei/v1/player?key=test');
  xhr._text = JSON.stringify({ adPlacements: [1], adSlots: [2], playerResponse: { adPlacements: [3], videoDetails: { title: 'Video' } } });
  assert.deepEqual(JSON.parse(xhr.responseText), { playerResponse: { videoDetails: { title: 'Video' } } });
  const other = new FakeXHR();
  other.open('POST', 'https://www.youtube.com/youtubei/v1/next');
  other._text = JSON.stringify({ adPlacements: [1] });
  assert.deepEqual(JSON.parse(other.responseText), { adPlacements: [1] });
});
