// NullRoute YouTube Shield — shared by Desktop Electron Browser and Android WebView.
// Runs in the page's MAIN world at document_start only on YouTube hosts when Shields +
// Scriptlets are enabled. Multi-layer defense inspired by uBlock Origin & Brave Shields:
//   1. Strips ad payloads from ytInitialPlayerResponse, ytInitialData, and JSON.parse.
//   2. Injects cosmetic CSS hiding ad slots, promoted cards, masthead ads, and nags.
//   3. Fast-forwards/skips server-side or POST-stream video ads when the player enters
//      `.ad-showing` / `.ad-interrupting`, restoring user mute & playbackRate afterwards.
//   4. Dismisses anti-adblock enforcement dialogs and resumes paused playback.
(() => {
  'use strict';
  const host = (location.hostname || '').toLowerCase();
  if (!/(^|\.)(youtube\.com|youtube-nocookie\.com|youtu\.be)$/.test(host)) return;
  if (window.__nullrouteYtShield) return;
  window.__nullrouteYtShield = true;

  const AD_KEYS = [
    'adPlacements',
    'playerAds',
    'adSlots',
    'adBreakHeartbeatParams',
    'adBreakParams',
  ];

  function pruneObject(obj) {
    if (!obj || typeof obj !== 'object') return obj;
    for (const k of AD_KEYS) {
      if (k in obj) {
        try { delete obj[k]; } catch { try { obj[k] = undefined; } catch { /* ignore */ } }
      }
    }
    if (obj.playerResponse && typeof obj.playerResponse === 'object') {
      pruneObject(obj.playerResponse);
    }
    if (obj.auxiliaryUi && obj.auxiliaryUi.messageRenderers && obj.auxiliaryUi.messageRenderers.upsellDialogRenderer) {
      try { delete obj.auxiliaryUi.messageRenderers.upsellDialogRenderer; } catch { /* ignore */ }
    }
    if (obj.responseContext && Array.isArray(obj.onResponseReceivedEndpoints)) {
      obj.onResponseReceivedEndpoints = obj.onResponseReceivedEndpoints.filter((ep) => {
        const s = ep && ep.openPopupAction && ep.openPopupAction.popup;
        return !(s && (s.enforcementMessageViewModel || s.mealbarPromoRenderer));
      });
    }
    if (Array.isArray(obj.entries)) {
      obj.entries = obj.entries.filter((entry) => {
        const p = entry && entry.command && entry.command.reelWatchEndpoint && entry.command.reelWatchEndpoint.adClientParams;
        return !(p && p.isAd);
      });
    }
    if (obj.reelWatchSequenceResponse && Array.isArray(obj.reelWatchSequenceResponse.entries)) {
      obj.reelWatchSequenceResponse.entries = obj.reelWatchSequenceResponse.entries.filter((entry) => {
        const p = entry && entry.command && entry.command.reelWatchEndpoint && entry.command.reelWatchEndpoint.adClientParams;
        return !(p && p.isAd);
      });
    }
    // Feed ad cards (Home / Search / Up Next).
    if (Array.isArray(obj.contents)) {
      obj.contents = obj.contents.filter((item) => !isAdNode(item));
    }
    return obj;
  }

  function isAdNode(node) {
    if (!node || typeof node !== 'object') return false;
    return !!(
      node.adSlotRenderer ||
      node.promotedSparklesWebRenderer ||
      node.promotedVideoRenderer ||
      node.bannerPromoRenderer ||
      node.statementBannerRenderer ||
      node.inFeedAdLayoutRenderer ||
      (node.richItemRenderer && node.richItemRenderer.content && node.richItemRenderer.content.adSlotRenderer)
    );
  }

  // 1. Trap initial globals created by inline <script> tags.
  for (const globalName of ['ytInitialPlayerResponse', 'ytInitialData']) {
    try {
      let current = pruneObject(window[globalName]);
      Object.defineProperty(window, globalName, {
        configurable: true,
        enumerable: true,
        get() { return current; },
        set(val) { current = pruneObject(val); },
      });
    } catch { /* non-configurable */ }
  }

  // 2. Wrap JSON.parse and Response.prototype.json so player/reel/browse payloads are pruned.
  const origParse = JSON.parse;
  JSON.parse = new Proxy(origParse, {
    apply(target, thisArg, args) {
      const parsed = Reflect.apply(target, thisArg, args);
      if (parsed && typeof parsed === 'object') {
        if ('adPlacements' in parsed || 'playerAds' in parsed || 'adSlots' in parsed ||
            'playerResponse' in parsed || 'reelWatchSequenceResponse' in parsed ||
            'onResponseReceivedEndpoints' in parsed) {
          pruneObject(parsed);
        }
      }
      return parsed;
    },
  });

  if (typeof Response === 'function' && Response.prototype && typeof Response.prototype.json === 'function') {
    const origRespJson = Response.prototype.json;
    Response.prototype.json = new Proxy(origRespJson, {
      apply(target, thisArg, args) {
        const url = (thisArg && typeof thisArg.url === 'string') ? thisArg.url : '';
        const maybeYtApi = !url || /\/youtubei\/v1\/(player|next|browse|search|reel\/)/i.test(url);
        return Reflect.apply(target, thisArg, args).then((parsed) => {
          if (maybeYtApi && parsed && typeof parsed === 'object') {
            if ('adPlacements' in parsed || 'playerAds' in parsed || 'adSlots' in parsed ||
                'playerResponse' in parsed || 'reelWatchSequenceResponse' in parsed ||
                'onResponseReceivedEndpoints' in parsed) {
              pruneObject(parsed);
            }
          }
          return parsed;
        });
      },
    });
  }

  // 3. Inject YouTube-specific CSS as soon as a root exists.
  const YT_CSS = `
    #player-ads,
    #masthead-ad,
    ytd-ad-slot-renderer,
    ytd-in-feed-ad-layout-renderer,
    ytd-banner-promo-renderer,
    ytd-statement-banner-renderer,
    ytd-promoted-sparkles-web-renderer,
    ytd-promoted-video-renderer,
    ytd-companion-slot-renderer,
    ytd-action-companion-ad-renderer,
    ytd-display-ad-renderer,
    ytd-merch-shelf-renderer,
    ytd-brand-video-shelf-renderer,
    ytd-brand-video-singleton-renderer,
    ytd-rich-item-renderer:has(ytd-ad-slot-renderer),
    ytd-rich-section-renderer:has(ytd-statement-banner-renderer),
    ytd-reel-video-renderer:has(.ytd-ad-slot-renderer),
    ytm-promoted-sparkles-web-renderer,
    ytm-promoted-video-renderer,
    ytm-companion-ad-renderer,
    ytm-slot-renderer,
    .video-ads,
    .ytp-ad-module,
    .ytp-ad-overlay-container,
    .ytp-ad-message-container,
    .ytp-ad-text-overlay,
    .ytp-ad-action-interstitial,
    tp-yt-paper-dialog:has(ytd-enforcement-message-view-model),
    ytd-enforcement-message-view-model,
    ytd-popup-container:has(ytd-enforcement-message-view-model) {
      display: none !important;
      visibility: hidden !important;
      height: 0 !important;
      max-height: 0 !important;
      overflow: hidden !important;
      pointer-events: none !important;
    }
  `;

  function ensureStyle() {
    if (document.getElementById('__nullroute-yt-css')) return;
    const parent = document.head || document.documentElement;
    if (!parent) return;
    const style = document.createElement('style');
    style.id = '__nullroute-yt-css';
    style.textContent = YT_CSS;
    parent.appendChild(style);
  }

  // 4. Fallback skip/fast-forward for SSAI / POST-stream video ads.
  let savedMute = null;
  let savedRate = null;
  const SKIP_SELECTORS = [
    '.ytp-skip-ad-button',
    '.ytp-ad-skip-button',
    '.ytp-ad-skip-button-modern',
    '.ytp-ad-skip-button-slot button',
    'button.ytp-ad-skip-button-text',
  ];

  function handlePlayerAds() {
    ensureStyle();

    // Remove anti-adblock enforcement popup and restore scroll.
    const enforcement = document.querySelector('ytd-enforcement-message-view-model');
    if (enforcement) {
      const dialog = enforcement.closest('tp-yt-paper-dialog') || enforcement;
      try { dialog.remove(); } catch { /* ignore */ }
      if (document.body) document.body.style.overflow = '';
      const v = document.querySelector('video.html5-main-video');
      if (v && v.paused) v.play().catch(() => {});
    }

    // Remove in-DOM ad slot cards that slipped into feed updates.
    for (const sel of ['ytd-ad-slot-renderer', 'ytd-in-feed-ad-layout-renderer', 'ytm-promoted-sparkles-web-renderer']) {
      document.querySelectorAll(sel).forEach((el) => {
        const container = el.closest('ytd-rich-item-renderer') || el;
        try { container.style.display = 'none'; } catch { /* ignore */ }
      });
    }

    const player = document.querySelector('#movie_player, .html5-video-player');
    const video = document.querySelector('video.html5-main-video') || document.querySelector('video');
    if (!player || !video) return;

    const adActive = player.classList.contains('ad-showing') ||
      player.classList.contains('ad-interrupting') ||
      !!player.querySelector('.ytp-ad-player-overlay, .ytp-ad-preview-container, .ytp-ad-player-overlay-layout');

    if (adActive) {
      if (savedMute === null) savedMute = video.muted;
      if (savedRate === null) savedRate = video.playbackRate || 1;
      video.muted = true;
      for (const sel of SKIP_SELECTORS) {
        const btn = player.querySelector(sel);
        if (btn && typeof btn.click === 'function') {
          try { btn.click(); } catch { /* ignore */ }
        }
      }
      if (Number.isFinite(video.duration) && video.duration > 0.4) {
        const target = Math.max(0, video.duration - 0.05);
        if (video.currentTime < target) {
          try { video.currentTime = target; } catch { /* ignore */ }
        }
      }
      if (video.playbackRate < 8) {
        try { video.playbackRate = 16; } catch { /* ignore */ }
      }
      if (video.paused) {
        video.play().catch(() => {});
      }
    } else if (savedMute !== null || savedRate !== null) {
      if (savedMute !== null) {
        try { video.muted = savedMute; } catch { /* ignore */ }
        savedMute = null;
      }
      if (savedRate !== null) {
        try { video.playbackRate = savedRate; } catch { /* ignore */ }
        savedRate = null;
      }
    }
  }

  let scheduled = false;
  function scheduleTick() {
    if (scheduled) return;
    scheduled = true;
    setTimeout(() => {
      scheduled = false;
      try { handlePlayerAds(); } catch { /* ignore */ }
    }, 60);
  }

  const startObserver = () => {
    ensureStyle();
    handlePlayerAds();
    const obs = new MutationObserver(scheduleTick);
    obs.observe(document.documentElement, {
      childList: true,
      subtree: true,
      attributes: true,
      attributeFilter: ['class'],
    });
    document.addEventListener('yt-navigate-finish', scheduleTick, true);
    document.addEventListener('yt-player-updated', scheduleTick, true);
    setInterval(handlePlayerAds, 450);
  };

  if (document.documentElement) startObserver();
  else document.addEventListener('DOMContentLoaded', startObserver, { once: true });
})();
