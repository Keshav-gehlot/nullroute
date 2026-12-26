'use strict';
const fs = require('fs');
const path = require('path');
const DEFAULTS = Object.freeze({
  searchEngine: 'duckduckgo',
  clearOnExit: false,
  farbling: true,
  httpsOnly: true,
  stripTrackingParams: true,
  youtubeShield: true,
  autoUpdate: true,
});
const BOOL_KEYS = ['clearOnExit', 'farbling', 'httpsOnly', 'stripTrackingParams', 'youtubeShield', 'autoUpdate'];
const ENGINES = Object.freeze({ duckduckgo: q => `https://duckduckgo.com/?q=${encodeURIComponent(q)}`, google: q => `https://www.google.com/search?q=${encodeURIComponent(q)}`, brave: q => `https://search.brave.com/search?q=${encodeURIComponent(q)}` });
function clean(v) {
  const o = { ...DEFAULTS };
  if (v && typeof v === 'object' && !Array.isArray(v)) {
    if (Object.hasOwn(ENGINES, v.searchEngine)) o.searchEngine = v.searchEngine;
    for (const k of BOOL_KEYS) if (typeof v[k] === 'boolean') o[k] = v[k];
  }
  return o;
}
class Settings {
  constructor(file) { this.file = file; try { this.value = clean(JSON.parse(fs.readFileSync(file, 'utf8'))); } catch { this.value = clean(); } }
  get() { return { ...this.value, thirdPartyCookies: true }; }
  set(k, v) {
    if (k === 'thirdPartyCookies') {
      if (v === true) return this.get();
      throw new Error('Third-party cookies are always blocked');
    }
    if (k === 'searchEngine' && Object.hasOwn(ENGINES, v)) this.value.searchEngine = v;
    else if (BOOL_KEYS.includes(k) && typeof v === 'boolean') this.value[k] = v;
    else throw new Error('Invalid privacy setting');
    fs.mkdirSync(path.dirname(this.file), { recursive: true }); fs.writeFileSync(this.file, JSON.stringify(this.value, null, 2));
    return this.get();
  }
  searchUrl(q) { return ENGINES[this.value.searchEngine](q); }
}
module.exports = { Settings, DEFAULTS, ENGINES, BOOL_KEYS, clean };
