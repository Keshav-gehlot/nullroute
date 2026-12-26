'use strict';
// Cosmetic filtering and scriptlets for tab pages. Reuses the extension's
// CosmeticEngine (extension/src/lib/cosmetic.js) and scriptlet library
// (extension/src/scriptlets/library.js) on the compiler's dist/chrome/cosmetic.json
// and dist/chrome/scriptlets.json. The tab preload (src/pages/preload.js) asks
// for one frame's filters at document start; see main.js.
const fs = require('fs');
const path = require('path');
const { pathToFileURL } = require('url');

const EXT = process.resourcesPath && require('electron').app.isPackaged
  ? path.join(process.resourcesPath, 'extension', 'src')
  : path.join(__dirname, '..', '..', '..', 'extension', 'src');
const SCRIPTLET_LIBRARY = path.join(EXT, 'scriptlets', 'library.js');
const UBO_LIBRARY = path.join(EXT, 'scriptlets', 'ubo.js');
const FARBLE_SCRIPT = path.join(EXT, 'shields', 'farble.js');
const YT_SHIELD_SCRIPT = path.join(EXT, 'shields', 'youtube-shield.js');

function isYouTubeHost(host) {
  return /(^|\.)(youtube\.com|youtube-nocookie\.com|youtu\.be)$/.test(String(host || '').toLowerCase());
}

function unwrapIife(filePath, label) {
  const source = fs.readFileSync(filePath, 'utf8').trim();
  const start = source.indexOf('(() => {');
  const end = source.lastIndexOf('})();');
  if (start < 0 || end <= start) throw new Error(`Unexpected ${label} wrapper`);
  return source.slice(start + '(() => {'.length, end);
}

const readJson = (f) => { try { return JSON.parse(fs.readFileSync(f, 'utf8')); } catch { return null; } };

function chainOf(host) {
  const parts = host.split('.');
  return parts.map((_, i) => parts.slice(i).join('.'));
}

/** chainOf() plus the "name.*" keys, as in the scriptlet library's own dispatcher. */
function ruleKeysOf(host) {
  const out = chainOf(host);
  for (const d of [...out]) {
    const p = d.split('.');
    if (p.length > 1) out.push(`${p.slice(0, -1).join('.')}.*`);
    if (p.length > 2 && p[p.length - 2].length <= 3) out.push(`${p.slice(0, -2).join('.')}.*`);
  }
  return out;
}

class PageFilters {
  /**
   * @param CosmeticEngine the extension's class
   * @param cosmetic cosmetic.json contents, or null
   * @param scriptlets scriptlets.json contents ({ byDomain, disabled }), or null
   */
  constructor(CosmeticEngine, cosmetic, scriptlets) {
    this.cosmetic = !!cosmetic;
    this.scriptlets = scriptlets || { byDomain: {}, disabled: {} };
    // Sites the extension's static generic.css skips (same rule as extension/scripts/build.mjs).
    const c = cosmetic || { generic: [] };
    const generic = new Set(c.generic);
    this.excluded = new Set([...(c.generichide || []), ...(c.elemhide || [])]);
    for (const [d, sels] of Object.entries(c.exceptions || {})) if (sels.some((s) => generic.has(s))) this.excluded.add(d);
    this.engine = new CosmeticEngine(c, [...this.excluded]);
    this.toCss = CosmeticEngine.toCss;
    // ponytail: one prebuilt generic sheet inserted per frame; split by domain if large lists slow frames down.
    this.genericCss = CosmeticEngine.toCss(c.generic || []);
  }

  /** Loads the compiled files from dir (dist/chrome). Missing files = nothing to apply. */
  static async fromDir(dir) {
    const { CosmeticEngine } = await import(pathToFileURL(path.join(EXT, 'lib', 'cosmetic.js')).href);
    return new PageFilters(CosmeticEngine, readJson(path.join(dir, 'cosmetic.json')), readJson(path.join(dir, 'scriptlets.json')));
  }

  /**
   * Filters for one frame: { css, scriptlets } where css is a user-origin
   * stylesheet ('' for none) and scriptlets is the { byDomain, disabled } subset
   * for this host, or null. Non-web URLs get null.
   */
  forUrl(url) {
    let host;
    try {
      const u = new URL(url);
      if (u.protocol !== 'http:' && u.protocol !== 'https:') return null;
      host = u.hostname.toLowerCase();
    } catch { return null; }
    const chain = chainOf(host);
    let css = '';
    if (this.cosmetic) {
      const staticSheet = !chain.some((d) => this.excluded.has(d));
      css = [staticSheet ? this.genericCss : '', this.toCss(this.engine.selectorsFor(host))].filter(Boolean).join('\n');
    }
    const byDomain = {};
    const disabled = {};
    for (const d of ruleKeysOf(host)) {
      if (this.scriptlets.byDomain[d]) byDomain[d] = this.scriptlets.byDomain[d];
      if (this.scriptlets.disabled[d]) disabled[d] = this.scriptlets.disabled[d];
    }
    return {
      css,
      scriptlets: Object.keys(byDomain).length ? { byDomain, disabled } : null,
      youtubeShield: isYouTubeHost(host),
    };
  }
}

/** The tab preload: src/pages/preload.js with the scriptlet library, farbling, and YouTube Shield appended. */
function buildPreload() {
  const farbleBody = unwrapIife(FARBLE_SCRIPT, 'farble.js');
  const ytBody = unwrapIife(YT_SHIELD_SCRIPT, 'youtube-shield.js');
  return [
    fs.readFileSync(path.join(__dirname, '..', 'pages', 'preload.js'), 'utf8'),
    fs.readFileSync(SCRIPTLET_LIBRARY, 'utf8').replace('/* __UBO__ */', () => fs.readFileSync(UBO_LIBRARY, 'utf8')),
    `function __nullrouteFarble() {${farbleBody}\n}`,
    `function __nullrouteYtShield() {${ytBody}\n}`,
  ].join('\n') + '\n';
}

module.exports = { PageFilters, buildPreload, isYouTubeHost };
