'use strict';
// Persistent Chrome-style bookmarks with LWW timestamp & tombstone support for LAN sync.
const fs = require('fs');
const path = require('path');

function normalizeBookmark(entry) {
  if (!entry || typeof entry.url !== 'string') return null;
  let u;
  try { u = new URL(entry.url.trim()); } catch { return null; }
  if (u.protocol !== 'http:' && u.protocol !== 'https:') return null;
  return {
    url: u.toString(),
    title: String(entry.title || u.hostname).trim().slice(0, 160),
    updatedAt: Number.isFinite(entry.updatedAt) ? Number(entry.updatedAt) : Date.now(),
    deleted: entry.deleted === true,
  };
}

class Bookmarks {
  constructor(file) {
    this.file = file;
    this.map = new Map();
    if (file) {
      try {
        const raw = JSON.parse(fs.readFileSync(file, 'utf8'));
        if (Array.isArray(raw)) {
          for (const item of raw) {
            const b = normalizeBookmark(item);
            if (b) this.map.set(b.url, b);
          }
        }
      } catch { /* start empty */ }
    }
  }

  list() {
    return [...this.map.values()]
      .filter((b) => !b.deleted)
      .sort((a, b) => b.updatedAt - a.updatedAt);
  }

  allWithTombstones() {
    return [...this.map.values()];
  }

  has(url) {
    const b = this.map.get(url);
    return !!(b && !b.deleted);
  }

  toggle(url, title) {
    const existing = this.map.get(url);
    if (existing && !existing.deleted) {
      this.map.set(url, { ...existing, deleted: true, updatedAt: Date.now() });
      this.save();
      return false;
    }
    const b = normalizeBookmark({ url, title, updatedAt: Date.now(), deleted: false });
    if (!b) return false;
    this.map.set(b.url, b);
    this.save();
    return true;
  }

  merge(remoteList) {
    if (!Array.isArray(remoteList)) return false;
    let changed = false;
    for (const item of remoteList) {
      const b = normalizeBookmark(item);
      if (!b) continue;
      const cur = this.map.get(b.url);
      if (!cur || b.updatedAt > cur.updatedAt) {
        this.map.set(b.url, b);
        changed = true;
      }
    }
    if (changed) this.save();
    return changed;
  }

  save() {
    if (!this.file) return;
    try {
      fs.mkdirSync(path.dirname(this.file), { recursive: true });
      fs.writeFileSync(this.file, JSON.stringify([...this.map.values()], null, 2));
    } catch { /* retain in memory */ }
  }
}

module.exports = { Bookmarks, normalizeBookmark };
