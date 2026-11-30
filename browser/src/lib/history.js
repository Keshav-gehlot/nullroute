'use strict';
// Browsing history, newest first, persisted as a JSON file in the profile directory.
const fs = require('fs');

const MAX = 5000; // ponytail: flat JSON array; move to SQLite if history search gets slow

class History {
  constructor(file) {
    this.file = file;
    this.entries = [];
    if (file) {
      try {
        const data = JSON.parse(fs.readFileSync(file, 'utf8'));
        if (Array.isArray(data)) this.entries = data.filter((e) => e && typeof e.url === 'string');
      } catch { /* missing or corrupt file: start empty */ }
    }
  }

  add(url, title, time = Date.now()) {
    if (!/^https?:/i.test(url)) return;
    const last = this.entries[0];
    if (last && last.url === url) {
      last.title = title || last.title;
      last.time = time;
    } else {
      this.entries.unshift({ url, title: title || url, time });
      if (this.entries.length > MAX) this.entries.length = MAX;
    }
    this.save();
  }

  // Updates the title of the newest entry for url (titles arrive after navigation).
  setTitle(url, title) {
    const e = this.entries.find((x) => x.url === url);
    if (e && title) { e.title = title; this.save(); }
  }

  list(query = '', limit = 200) {
    const q = String(query).toLowerCase();
    const hits = q ? this.entries.filter((e) => e.url.toLowerCase().includes(q) || e.title.toLowerCase().includes(q)) : this.entries;
    return hits.slice(0, limit);
  }

  clear() {
    this.entries = [];
    this.save();
  }

  save() {
    if (!this.file) return;
    try {
      fs.writeFileSync(this.file, JSON.stringify(this.entries));
    } catch { /* read-only profile: keep in memory */ }
  }
}

module.exports = { History, MAX };
