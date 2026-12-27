'use strict';
// Turns what the user typed in the address bar into a URL to load.

const SEARCH = 'https://duckduckgo.com/?q=';
const ALLOWED = new Set(['http:', 'https:', 'about:']);

function toUrl(input, search = (q) => SEARCH + encodeURIComponent(q)) {
  const text = String(input ?? '').trim();
  if (!text) return null;

  // Explicit scheme: only web schemes are allowed (no file:, javascript:, data:, chrome:).
  if (/^[a-z][a-z0-9+.-]*:\/\//i.test(text) || /^about:/i.test(text)) {
    try {
      const u = new URL(text);
      return ALLOWED.has(u.protocol) ? u.href : null;
    } catch {
      return null;
    }
  }
  if (/^(javascript|data|file|vbscript):/i.test(text)) return null;

  // Looks like a host (no spaces, has a dot, or localhost / IPv4, optional port and path).
  if (!/\s/.test(text) && /^(localhost|\d{1,3}(\.\d{1,3}){3}|[^/:?#]+\.[a-z]{2,}|\[[0-9a-f:]+\])(:\d+)?([/?#].*)?$/i.test(text)) {
    const local = /^(localhost|127\.|\[::1\])/i.test(text);
    try {
      return new URL((local ? 'http://' : 'https://') + text).href;
    } catch { /* fall through to search */ }
  }
  return search(text);
}

// Only these may be loaded in a tab (navigation, window.open, redirects).
function isNavigable(url) {
  try {
    return ALLOWED.has(new URL(url).protocol);
  } catch {
    return false;
  }
}

module.exports = { toUrl, isNavigable, SEARCH };
