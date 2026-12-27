'use strict';
// Persistent user-defined domain block/allow rules (synced with Android NullRoute).
const fs = require('fs');
const path = require('path');

function normalizeDomain(raw) {
  const s = String(raw || '').trim().toLowerCase()
    .replace(/^https?:\/\//, '')
    .split(/[/?#]/)[0]
    .replace(/\.$/, '');
  if (!/^(?=.{1,253}$)(?!-)[a-z0-9-]{1,63}(?:\.(?!-)[a-z0-9-]{1,63})+$/.test(s)) return null;
  if (/^[\d.]+$/.test(s)) return null;
  return s;
}

function matchesDomain(host, set) {
  const h = String(host || '').toLowerCase().replace(/\.$/, '');
  if (!h || !set.size) return false;
  let d = h;
  while (d) {
    if (set.has(d)) return true;
    const dot = d.indexOf('.');
    d = dot < 0 ? '' : d.slice(dot + 1);
  }
  return false;
}

class UserRules {
  constructor(file) {
    this.file = file;
    this.blocked = new Set();
    this.allowed = new Set();
    if (file) {
      try {
        const raw = JSON.parse(fs.readFileSync(file, 'utf8'));
        this.replace(raw?.blocked || [], raw?.allowed || [], false);
      } catch { /* start empty */ }
    }
  }

  get() {
    return { blocked: [...this.blocked].sort(), allowed: [...this.allowed].sort() };
  }

  setRule(rawDomain, kind) {
    const d = normalizeDomain(rawDomain);
    if (!d) throw new Error('Invalid domain');
    this.blocked.delete(d);
    this.allowed.delete(d);
    if (kind === 'block') this.blocked.add(d);
    else if (kind === 'allow') this.allowed.add(d);
    else if (kind !== null && kind !== undefined && kind !== 'remove') throw new Error('Invalid rule kind');
    this.save();
    return this.get();
  }

  replace(blockedArr, allowedArr, save = true) {
    this.blocked = new Set((blockedArr || []).map(normalizeDomain).filter(Boolean));
    this.allowed = new Set((allowedArr || []).map(normalizeDomain).filter(Boolean));
    for (const d of this.allowed) this.blocked.delete(d);
    if (save) this.save();
    return this.get();
  }

  /** Returns 'allow', 'block', or null if no user rule covers host. */
  decide(host) {
    if (matchesDomain(host, this.allowed)) return 'allow';
    if (matchesDomain(host, this.blocked)) return 'block';
    return null;
  }

  save() {
    if (!this.file) return;
    try {
      fs.mkdirSync(path.dirname(this.file), { recursive: true });
      fs.writeFileSync(this.file, JSON.stringify(this.get(), null, 2));
    } catch { /* retain in memory */ }
  }
}

module.exports = { UserRules, normalizeDomain, matchesDomain };
