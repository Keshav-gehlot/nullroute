'use strict';
// Profile-backed per-site switches. Shape follows extension/src/lib/shields.js
// siteOverrides, while keeping browser-only switches explicit.
const fs = require('fs');
const { siteOf, isSuffix } = require('./blocker');

const KEYS = ['blocking', 'cosmetic', 'scriptlets', 'fingerprinting', 'youtubeShield', 'httpsOnly', 'stripTrackingParams'];
function validSite(site) {
  return typeof site === 'string' && !isSuffix(site) && /^(?=.{1,253}$)(?!-)[a-z0-9-]{1,63}(?:\.(?!-)[a-z0-9-]{1,63})+$/.test(site) && !/^[\d.]+$/.test(site);
}
function clean(data) {
  const out = {};
  if (!data || typeof data !== 'object' || Array.isArray(data)) return out;
  for (const [site, values] of Object.entries(data)) {
    if (!validSite(site) || !values || typeof values !== 'object') continue;
    const row = {};
    for (const key of KEYS) if (typeof values[key] === 'boolean') row[key] = values[key];
    if (Object.keys(row).length) out[site] = row;
  }
  return out;
}
class SiteShields {
  constructor(file) { this.file = file; try { this.overrides = clean(JSON.parse(fs.readFileSync(file, 'utf8'))); } catch { this.overrides = {}; } }
  forHost(host) {
    const parts = String(host || '').toLowerCase().split('.');
    for (let i = 0; i < parts.length - 1; i++) {
      const site = parts.slice(i).join('.');
      if (this.overrides[site]) return { site, ...this.overrides[site] };
    }
    return { site: siteOf(parts.join('.')) || '' }; // never a suffix such as co.uk, which would cover strangers' sites
  }
  set(site, key, value) {
    site = String(site || '').toLowerCase();
    if (!validSite(site) || !KEYS.includes(key) || typeof value !== 'boolean') throw new Error('Invalid site shield');
    this.overrides[site] = { ...(this.overrides[site] || {}), [key]: value };
    try { fs.writeFileSync(this.file, JSON.stringify(this.overrides)); } catch { /* retain in memory */ }
    return this.forHost(site);
  }
}
module.exports = { SiteShields, KEYS, clean, validSite };
