'use strict';
// Firefox ETP / Brave-inspired built-in tracking query parameter stripper.
// Supplements dist/chrome/rules_params.json so tracking params are removed even
// offline or on Android WebView without waiting for list updates.
// Preserves functional parameters like v, t, list, q, index, page, etc.

const TRACKING_PARAMS = new Set([
  'utm_source', 'utm_medium', 'utm_campaign', 'utm_term', 'utm_content', 'utm_id', 'utm_name',
  'fbclid', 'gclid', 'gbraid', 'wbraid', 'dclid', 'gclsrc', 'msclkid', 'yclid', 'ysclid',
  'twclid', 'ttclid', 'igshid', 'igsh', 'mc_eid', 'mc_cid', 'mkt_tok', 'oly_anon_id',
  'oly_enc_id', '_hsenc', '_hsmi', '__hstc', '__hssc', '__hsfp', 'vero_id', 'vero_conv',
  'wickedid', 'rb_clickid', 'bsft_clkid', 'bsft_uid', 'spm', 'si',
]);

function stripTrackingParams(rawUrl) {
  let u;
  try { u = new URL(rawUrl); } catch { return rawUrl; }
  if (u.protocol !== 'http:' && u.protocol !== 'https:') return rawUrl;
  let changed = false;
  for (const key of [...u.searchParams.keys()]) {
    if (TRACKING_PARAMS.has(key.toLowerCase())) {
      u.searchParams.delete(key);
      changed = true;
    }
  }
  return changed ? u.toString() : rawUrl;
}

function upgradeToHttps(rawUrl) {
  let u;
  try { u = new URL(rawUrl); } catch { return rawUrl; }
  if (u.protocol !== 'http:') return rawUrl;
  const h = u.hostname.toLowerCase();
  if (h === 'localhost' || h === '127.0.0.1' || h === '[::1]' || h.endsWith('.local') || /^192\.168\./.test(h) || /^10\./.test(h) || /^172\.(1[6-9]|2\d|3[01])\./.test(h)) {
    return rawUrl;
  }
  u.protocol = 'https:';
  return u.toString();
}

module.exports = { TRACKING_PARAMS, stripTrackingParams, upgradeToHttps };
