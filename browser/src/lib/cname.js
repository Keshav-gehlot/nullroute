'use strict';
// CNAME uncloaking: metrics.shop.com may be a CNAME alias of shop.tracker.net,
// which no first-party-blind list can see. Like the Android app
// (DnsPacketProcessor / DomainMatcher.blocksCnameTarget), a request whose host
// passed the lists is blocked when its CNAME chain points at a known tracker
// from dist/dns/cname_targets.txt (AdGuard cname-trackers "original trackers").
// That list is never used for direct blocks: it includes vendors' own sites.
// ponytail: targets list only; Android also blocks targets on the normal DNS lists.
const fs = require('fs');
const dns = require('dns');

const MAX_DEPTH = 8; // CNAME chain hops followed
const TTL_MS = 5 * 60 * 1000;
const MAX_CACHE = 5000;

/** Reads cname_targets.txt (one domain per line, # comments). Missing file = empty set. */
function loadTargets(file) {
  try {
    return new Set(fs.readFileSync(file, 'utf8').split('\n').map((l) => l.split('#')[0].trim().toLowerCase()).filter(Boolean));
  } catch { return new Set(); }
}

function inSet(name, set) {
  for (let n = name; n; n = n.slice(n.indexOf('.') + 1 || n.length)) if (set.has(n)) return true;
  return false;
}

// System resolver; short timeout so a slow DNS server can't stall page loads for long.
function systemResolver() {
  const r = new dns.promises.Resolver({ timeout: 1500, tries: 1 });
  return (host) => r.resolveCname(host);
}

class Uncloaker {
  /**
   * @param targets Set of tracker domains (matched with subdomains)
   * @param resolveCname async (host) => string[]; rejects or returns [] when there is no CNAME
   */
  constructor(targets, resolveCname = systemResolver()) {
    this.targets = targets;
    this.resolveCname = resolveCname;
    this.cache = new Map(); // host -> { at, target: string|null | Promise }
  }

  get size() { return this.targets.size; }

  /** Resolves the tracker the host's CNAME chain points at, or null. Never rejects. */
  async check(host) {
    host = String(host || '').toLowerCase();
    if (!this.targets.size || !host.includes('.') || /^[\d.]+$/.test(host) || host.includes(':')) return null;
    const hit = this.cache.get(host);
    if (hit && Date.now() - hit.at < TTL_MS) return hit.target;
    const target = this.walk(host);
    if (this.cache.size >= MAX_CACHE) this.cache.delete(this.cache.keys().next().value); // ponytail: FIFO eviction, LRU if hit rates matter
    this.cache.set(host, { at: Date.now(), target });
    return target;
  }

  async walk(host) {
    const seen = new Set([host]);
    let name = host;
    for (let i = 0; i < MAX_DEPTH; i++) {
      let next;
      try { next = (await this.resolveCname(name))?.[0]?.toLowerCase().replace(/\.$/, ''); } catch { next = null; }
      if (!next || seen.has(next)) return null;
      if (inSet(next, this.targets)) return next;
      seen.add(next);
      name = next;
    }
    return null;
  }
}

module.exports = { Uncloaker, loadTargets, inSet };
