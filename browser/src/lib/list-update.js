'use strict';
// Keeps the filter lists fresh. CI recompiles them every day and publishes them, with a SHA-256 for
// every file in report.json, on the repo's `lists` branch. A new set is downloaded next to the old
// one and only takes over once every file has arrived intact; anything else leaves things as they are.
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');

const BASE = 'https://raw.githubusercontent.com/Keshav-gehlot/nullroute/lists/';
const WANTED = /^(chrome\/[\w.-]+\.json|dns\/cname_targets\.txt)$/; // never a path that climbs out of the folder
const MAX_BYTES = 40 * 1024 * 1024;

const readReport = (dir) => { try { return JSON.parse(fs.readFileSync(path.join(dir, 'report.json'), 'utf8')); } catch { return null; } };
const builtAt = (report) => Date.parse(report?.generatedAt) || 0;

class ListUpdater {
  /** bundled: the lists that came with the app. dir: where downloaded sets live. */
  constructor({ bundled, dir, base = BASE, fetch = globalThis.fetch }) {
    this.bundled = bundled; this.dir = dir; this.base = base; this.fetch = fetch;
  }

  /** The newest complete set: a downloaded one, unless an app update brought something newer. */
  current() {
    let name = '';
    try { name = fs.readFileSync(path.join(this.dir, 'current'), 'utf8').trim(); } catch { /* none yet */ }
    const own = /^[\w-]+$/.test(name) ? path.join(this.dir, name) : '';
    return own && builtAt(readReport(own)) > builtAt(readReport(this.bundled)) ? own : this.bundled;
  }

  async get(file) {
    const res = await this.fetch(this.base + file, { signal: AbortSignal.timeout(60_000), cache: 'no-store' });
    if (!res.ok) throw new Error(`${file}: HTTP ${res.status}`);
    const body = Buffer.from(await res.arrayBuffer());
    if (body.length > MAX_BYTES) throw new Error(`${file} is too large`);
    return body;
  }

  /** Resolves to true if a newer set is now in place. Throws, and changes nothing, if any file is missing or damaged. */
  async update() {
    const raw = await this.get('report.json');
    const report = JSON.parse(raw.toString('utf8'));
    if (builtAt(report) <= builtAt(readReport(this.current()))) return false;
    const files = Object.entries(report.files || {}).filter(([f]) => WANTED.test(f));
    if (!files.some(([f]) => f.startsWith('chrome/rules_'))) throw new Error('the update has no rules in it');
    const name = `set-${builtAt(report)}`;
    const folder = path.join(this.dir, name);
    const old = fs.existsSync(this.dir) ? fs.readdirSync(this.dir).filter((f) => f.startsWith('set-')) : [];
    try {
      for (const [file, sha] of files) {
        const body = await this.get(file);
        if (crypto.createHash('sha256').update(body).digest('hex') !== sha) throw new Error(`${file} doesn't match its checksum`);
        if (file.endsWith('.json')) JSON.parse(body.toString('utf8'));
        const to = path.join(folder, file);
        fs.mkdirSync(path.dirname(to), { recursive: true });
        fs.writeFileSync(to, body);
      }
      fs.writeFileSync(path.join(folder, 'report.json'), raw);
      fs.writeFileSync(path.join(this.dir, 'current.tmp'), name);
      fs.renameSync(path.join(this.dir, 'current.tmp'), path.join(this.dir, 'current'));
    } catch (e) {
      fs.rmSync(folder, { recursive: true, force: true });
      throw e;
    }
    for (const f of old) if (f !== name) fs.rmSync(path.join(this.dir, f), { recursive: true, force: true });
    return true;
  }
}
module.exports = { ListUpdater, readReport, builtAt };
