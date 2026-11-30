'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const { toUrl, isNavigable, SEARCH } = require('../src/lib/omnibox');

test('hosts become https URLs', () => {
  assert.equal(toUrl('example.com'), 'https://example.com/');
  assert.equal(toUrl('  news.ycombinator.com/item?id=1 '), 'https://news.ycombinator.com/item?id=1');
  assert.equal(toUrl('sub.example.co.uk:8443/x'), 'https://sub.example.co.uk:8443/x');
});

test('local addresses use http', () => {
  assert.equal(toUrl('localhost:3000'), 'http://localhost:3000/');
  assert.equal(toUrl('127.0.0.1:8080/a'), 'http://127.0.0.1:8080/a');
});

test('explicit web URLs pass through', () => {
  assert.equal(toUrl('http://example.com/a b'), 'http://example.com/a%20b');
  assert.equal(toUrl('HTTPS://Example.com'), 'https://example.com/');
  assert.equal(toUrl('about:blank'), 'about:blank');
});

test('dangerous schemes are refused', () => {
  for (const s of ['javascript:alert(1)', 'file:///etc/passwd', 'data:text/html,hi', 'chrome://settings', 'vbscript:x']) {
    assert.equal(toUrl(s), null, s);
  }
});

test('everything else is a search', () => {
  assert.equal(toUrl('cname uncloaking'), SEARCH + 'cname%20uncloaking');
  assert.equal(toUrl('what is 2+2?'), SEARCH + encodeURIComponent('what is 2+2?'));
  assert.equal(toUrl('nullroute'), SEARCH + 'nullroute');
  assert.equal(toUrl('   '), null);
});

test('isNavigable allows only web schemes', () => {
  assert.ok(isNavigable('https://a.com'));
  assert.ok(isNavigable('about:blank'));
  assert.ok(!isNavigable('file:///x'));
  assert.ok(!isNavigable('javascript:1'));
  assert.ok(!isNavigable('not a url'));
});
