'use strict';
// Network blocking engine: evaluates the compiler's Chrome declarativeNetRequest
// rulesets (dist/chrome/rules_<id>.json) against Electron webRequest details.
//
// Supported: block / allow / allowAllRequests actions, redirect with
// queryTransform.removeParams (the compiler's `params` ruleset: click-ID
// stripping), priorities, urlFilter (||, |, ^, *), regexFilter, requestDomains,
// excludedRequestDomains, initiatorDomains, excludedInitiatorDomains,
// domainType, resourceTypes, excludedResourceTypes, isUrlFilterCaseSensitive.
// Other action types and redirect forms (upgradeScheme, modifyHeaders, url,
// extensionPath) are ignored: the compiler does not emit them.
const fs = require('fs');
const path = require('path');

// Copied from extension/src/lib/xsite.js (ES module, not importable from CommonJS).
const MULTI_PART_SUFFIXES = new Set([
  'co.uk', 'org.uk', 'ac.uk', 'gov.uk', 'com.au', 'net.au', 'org.au', 'co.in', 'net.in', 'org.in', 'ac.in',
  'gov.in', 'com.br', 'co.jp', 'ne.jp', 'co.kr', 'com.cn', 'com.tw', 'com.mx', 'com.ar', 'com.tr', 'co.za',
  'com.sg', 'com.my', 'co.id', 'com.vn', 'com.ph', 'com.pk', 'co.nz', 'com.hk', 'co.il', 'co.th',
  'github.io', 'herokuapp.com', 'vercel.app', 'netlify.app', 'pages.dev', 'blogspot.com', 'appspot.com',
]);
// ponytail: short suffix list, not the full Public Suffix List; swap in a PSL if third-party checks misfire.
function siteOf(host) {
  const parts = String(host || '').toLowerCase().replace(/\.$/, '').split('.');
  if (parts.length < 2) return host || null;
  const n = parts.length >= 3 && MULTI_PART_SUFFIXES.has(parts.slice(-2).join('.')) ? 3 : 2;
  return parts.slice(-n).join('.');
}

// Electron webRequest resourceType -> DNR resource type.
const TYPE = {
  mainFrame: 'main_frame', subFrame: 'sub_frame', stylesheet: 'stylesheet', script: 'script', image: 'image',
  font: 'font', object: 'object', xhr: 'xmlhttprequest', ping: 'ping', cspReport: 'csp_report', media: 'media',
  webSocket: 'websocket', other: 'other',
};
// Methods a rule can name; anything else (PROPFIND, REPORT…) is Chrome's "other".
const METHODS = new Set(['connect', 'delete', 'get', 'head', 'options', 'patch', 'post', 'put']);
const methodOf = (m) => { const k = String(m || 'GET').toLowerCase(); return METHODS.has(k) ? k : 'other'; };
const ACTION_RANK = { allow: 4, allowAllRequests: 3, block: 2, redirect: 1 }; // Chrome's order at equal priority

function hostOf(url) {
  try { return new URL(url).hostname.toLowerCase(); } catch { return ''; }
}

/**
 * Drops query parameters whose raw name is in `names` (case-sensitive, like
 * Chrome's removeParams). Other parameters keep their exact encoding and order.
 */
function stripParams(url, names) {
  const hash = url.indexOf('#');
  const frag = hash < 0 ? '' : url.slice(hash);
  const rest = hash < 0 ? url : url.slice(0, hash);
  const q = rest.indexOf('?');
  if (q < 0) return url;
  const kept = rest.slice(q + 1).split('&').filter((p) => !names.includes(p.split('=')[0]));
  return rest.slice(0, q) + (kept.length ? `?${kept.join('&')}` : '') + frag;
}

function domainIn(host, list) {
  if (!host || !list) return false;
  return list.some((d) => host === d || host.endsWith(`.${d}`));
}

// DNR urlFilter -> RegExp. "^" is a separator: anything but a letter, digit or _-.% (or the end).
function urlFilterRegex(filter, caseSensitive) {
  let f = filter;
  let prefix = '';
  let suffix = '';
  if (f.startsWith('||')) { prefix = '^[a-z][a-z0-9+.-]*:\\/\\/(?:[^/?#]*\\.)?'; f = f.slice(2); }
  else if (f.startsWith('|')) { prefix = '^'; f = f.slice(1); }
  if (f.endsWith('|')) { suffix = '$'; f = f.slice(0, -1); }
  const body = f.split('').map((c) => {
    if (c === '*') return '.*';
    if (c === '^') return '(?:[^a-zA-Z0-9_\\-.%]|$)';
    return c.replace(/[.+?${}()|[\]\\/]/g, '\\$&');
  }).join('');
  return new RegExp(prefix + body + suffix, caseSensitive ? '' : 'i');
}

class Blocker {
  constructor(rules = []) {
    this.rules = rules.filter((r) => ACTION_RANK[r.action?.type]
      && (r.action.type !== 'redirect' || r.action.redirect?.transform?.queryTransform?.removeParams)).map((r) => {
      const c = r.condition || {};
      const cs = c.isUrlFilterCaseSensitive === true;
      return {
        id: r.id, priority: r.priority || 1, action: r.action.type, c,
        removeParams: r.action.redirect?.transform?.queryTransform?.removeParams,
        re: c.regexFilter ? new RegExp(c.regexFilter, cs ? '' : 'i') : c.urlFilter ? urlFilterRegex(c.urlFilter, cs) : null,
      };
    });
    // Keep each request from scanning all 15k+ rules. Rules scoped to a
    // request/initiator host are indexed by suffix; other URL rules are put
    // in a selective trigram index. The final matcher still checks every
    // original condition, so the index can add false positives but no misses.
    this.genericRules = [];
    this.byRequestDomain = new Map();
    this.byUrlHost = new Map();
    this.byInitiatorDomain = new Map();
    this.byUrlGram = new Map();
    const add = (map, key, rule) => {
      let rows = map.get(key);
      if (!rows) map.set(key, rows = []);
      rows.push(rule);
    };
    const gramsFor = (filter) => {
      let pattern = String(filter || '');
      if (pattern.startsWith('||')) pattern = pattern.slice(2);
      else if (pattern.startsWith('|')) pattern = pattern.slice(1);
      if (pattern.endsWith('|')) pattern = pattern.slice(0, -1);
      const literal = pattern
        .split(/[*^|]/).sort((a, b) => b.length - a.length)[0] || '';
      const grams = new Set();
      for (let i = 0; i + 3 <= literal.length; i++) grams.add(literal.slice(i, i + 3).toLowerCase());
      return [...grams];
    };
    const gramRules = [];
    const gramCounts = new Map();
    for (const rule of this.rules) {
      const c = rule.c;
      if (c.requestDomains?.length) {
        for (const domain of c.requestDomains) add(this.byRequestDomain, domain.toLowerCase(), rule);
      } else if (c.urlFilter?.startsWith('||')) {
        const match = /^([^/*?#|^]+)/.exec(c.urlFilter.slice(2));
        const host = match?.[1]?.toLowerCase();
        if (host && /^[a-z0-9.-]+$/.test(host)) add(this.byUrlHost, host, rule);
        else gramRules.push([rule, gramsFor(c.urlFilter)]);
      } else if (c.urlFilter) {
        gramRules.push([rule, gramsFor(c.urlFilter)]);
      } else if (c.initiatorDomains?.length) {
        for (const domain of c.initiatorDomains) add(this.byInitiatorDomain, domain.toLowerCase(), rule);
      } else {
        this.genericRules.push(rule);
      }
    }
    for (const [, grams] of gramRules) for (const gram of grams) gramCounts.set(gram, (gramCounts.get(gram) || 0) + 1);
    for (const [rule, grams] of gramRules) {
      if (!grams.length) { this.genericRules.push(rule); continue; }
      const gram = grams.reduce((best, candidate) => !best || gramCounts.get(candidate) < gramCounts.get(best) ? candidate : best, '');
      add(this.byUrlGram, gram, rule);
    }
  }

  /** Loads every rules_*.json in dir (missing dir = no rules). */
  static fromDir(dir) {
    let files = [];
    try { files = fs.readdirSync(dir).filter((f) => /^rules_.+\.json$/.test(f)).sort(); } catch { return new Blocker(); }
    const rules = files.flatMap((f) => JSON.parse(fs.readFileSync(path.join(dir, f), 'utf8')));
    const b = new Blocker(rules);
    b.files = files;
    return b;
  }

  matches(rule, req) {
    const { c } = rule;
    if (c.requestMethods && !c.requestMethods.includes(req.method)) return false;
    if (c.excludedRequestMethods && c.excludedRequestMethods.includes(req.method)) return false;
    if (c.resourceTypes) { if (!c.resourceTypes.includes(req.type)) return false; }
    else if (c.excludedResourceTypes) { if (c.excludedResourceTypes.includes(req.type)) return false; }
    else if (req.type === 'main_frame' && rule.action !== 'allowAllRequests') return false; // Chrome's default excludes main_frame
    if (c.requestDomains && !domainIn(req.host, c.requestDomains)) return false;
    if (c.excludedRequestDomains && domainIn(req.host, c.excludedRequestDomains)) return false;
    if (c.initiatorDomains && !domainIn(req.initiator, c.initiatorDomains)) return false;
    if (c.excludedInitiatorDomains && domainIn(req.initiator, c.excludedInitiatorDomains)) return false;
    if (c.domainType) {
      const third = !!req.initiator && siteOf(req.initiator) !== siteOf(req.host);
      if ((c.domainType === 'thirdParty') !== third) return false;
    }
    if (rule.re && !rule.re.test(req.url)) return false;
    return true;
  }

  /**
   * Decides one request. `initiatorUrl` is the top document's URL (empty for a
   * main-frame load). Returns { block, rule: id|null, action: type|null },
   * plus `redirectUrl` when a removeParams redirect wins and changes the URL.
   */
  decide({ url, resourceType, initiatorUrl = '', method = 'GET' }) {
    if (!/^(https?|wss?):/i.test(url)) return { block: false, rule: null, action: null };
    const req = { url, method: methodOf(method), type: TYPE[resourceType] || resourceType || 'other', host: hostOf(url), initiator: hostOf(initiatorUrl) };
    let best = null;
    const candidates = new Set(this.genericRules);
    for (const host of [req.host, req.initiator]) {
      for (let d = host; d; ) {
        for (const r of this.byRequestDomain.get(d) || []) candidates.add(r);
        for (const r of this.byUrlHost.get(d) || []) candidates.add(r);
        for (const r of this.byInitiatorDomain.get(d) || []) candidates.add(r);
        const dot = d.indexOf('.');
        d = dot < 0 ? '' : d.slice(dot + 1);
      }
    }
    const lowerUrl = url.toLowerCase();
    const seenGrams = new Set();
    for (let i = 0; i + 3 <= lowerUrl.length; i++) {
      const gram = lowerUrl.slice(i, i + 3);
      if (seenGrams.has(gram)) continue;
      seenGrams.add(gram);
      for (const r of this.byUrlGram.get(gram) || []) candidates.add(r);
    }
    for (const r of candidates) {
      if (best && (r.priority < best.priority || (r.priority === best.priority && ACTION_RANK[r.action] <= ACTION_RANK[best.action]))) continue;
      if (this.matches(r, req)) best = r;
    }
    const out = { block: best?.action === 'block', rule: best ? best.id : null, action: best ? best.action : null };
    if (best?.action === 'redirect') {
      const to = stripParams(url, best.removeParams);
      if (to !== url) out.redirectUrl = to; // else no-op, so a scoped rule can't loop
    }
    return out;
  }
}

module.exports = { Blocker, urlFilterRegex, siteOf, stripParams, isSuffix: (host) => MULTI_PART_SUFFIXES.has(host) };
