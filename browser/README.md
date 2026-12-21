# NullRoute Browser (desktop)

A privacy-first desktop browser built on Electron, which embeds Chromium. A full Chromium fork can't be built in this project's CI, so the browser reuses Chromium through Electron and will reuse NullRoute's compiled filter lists as its blocking engine.

**Status: tabbed shell, network blocking, click-ID stripping, CNAME uncloaking, cosmetic filtering, scriptlets and per-site shields.**

## What works

- Tabs: open (`Ctrl+T`, `+`), close (`Ctrl+W`, `×`, middle-click), switch (click, `Ctrl+Tab`, `Ctrl+Shift+Tab`). Closing the last tab leaves a blank one.
- Address bar (`Ctrl+L`): a host such as `example.com` opens over https (`localhost` and `127.x` over http); anything else searches DuckDuckGo. `file:`, `javascript:`, `data:` and `chrome:` input is refused.
- Back / forward / reload / stop (`Alt+←`, `Alt+→`, `Ctrl+R`, `F5`).
- Links with `target=_blank` and `window.open` open as new tabs. Pages can't navigate to non-web schemes.
- **Network blocking.** At start-up the browser loads every `rules_*.json` the compiler writes to `../dist/chrome/` (run `make lists` first) and blocks matching requests from tab pages. The badge next to the address bar shows how many requests were blocked on the current page; it resets when the tab loads a new page. With no compiled lists it logs a warning and blocks nothing.
- **Click-ID stripping.** The compiler's `rules_params.json` (click IDs such as `gclid` and `fbclid`, plus the lists' `$removeparam`) is applied to page and frame loads: the request is redirected to the same URL without those parameters before it is sent, so the tracked URL never reaches the server. Other parameters keep their exact encoding and order; `utm_*` tags are kept on purpose (see `compiler/nullroute_compiler/targets/params.py`). When several rules match, each pass strips one rule's parameters and the redirected request is checked again, as in Chrome.
- **CNAME uncloaking.** A subresource whose host passed the lists (and was not explicitly allowed) is blocked when its CNAME chain (up to 8 hops) points at a tracker in `../dist/dns/cname_targets.txt` (AdGuard cname-trackers, the same file the Android app uses). It counts toward the badge. Lookups use the system resolver through Node's `dns` (1.5 s timeout, results cached 5 minutes per host); the first request to each new host waits for that lookup. DNS errors let the request through. Without the file it logs a warning and uncloaking is off.
- **Cosmetic filtering.** Element-hiding rules from `../dist/chrome/cosmetic.json` are resolved per frame by the extension's own `CosmeticEngine` (`extension/src/lib/cosmetic.js`): the generic sheet (except on sites with `$generichide`, `$elemhide` or exceptions to generic selectors, as in the extension's `generic.css`), site-specific selectors for the host and its parent domains, minus `#@#` exceptions. The CSS is inserted as a *user* stylesheet at document start, so ads don't flash and the page can't see or remove it.
- **Scriptlets.** uBO-compatible scriptlets from `../dist/chrome/scriptlets.json` run in the page's own JavaScript world before any page script, using the shared extension library (`extension/src/scriptlets/library.js`); `#@#+js` exceptions are honoured. Only the entries for the frame's own host are handed to it.
- YouTube filters edit matching player, playlist and reel JSON responses through both `fetch` and XHR, and apply the current method-specific stream rules. Other video stream requests and unrelated responses are left alone.
- History (`Ctrl+H`): newest first, searchable, click to reopen, Clear history. Stored as `history.json` in the Electron profile directory (5,000 entries max).
- **Per-site shields.** The shield icon opens controls for network blocking, cosmetic filtering, scriptlets and fingerprint protection. Overrides are stored in `site-shields.json` in the Electron profile, apply to a site and its subdomains, and reload the active page when changed. Fingerprint protection reuses `extension/src/shields/farble.js` in the page's main world at document start; it changes canvas and audio readback and reports a plausible hardware concurrency value. Its random seed changes on each page load.

### How rules are matched

`src/lib/blocker.js` evaluates Chrome declarativeNetRequest rules as the compiler emits them: `block`, `allow` and `allowAllRequests`, priorities (at equal priority allow beats block, as in Chrome), `urlFilter` (`||`, `|`, `^`, `*`), `regexFilter`, request and initiator domain lists, `domainType`, resource types and case sensitivity. Rules without `resourceTypes` never block the top-level page, matching Chrome. Known limits:

- Third-party checks group hosts into sites with a short list of multi-part suffixes, not the full Public Suffix List.
- `allowAllRequests` applies to the whole tab when the top-level page matches; a match on an iframe does not yet allowlist just that frame.
- The initiator of a subresource is the tab's top-level page, not the frame that made the request.
- CNAME lookups go through the system resolver, which can differ from the resolver Chromium uses (for example with secure DNS turned on); top-level pages are not uncloaked, and only the targets file is consulted (the Android app also checks targets against its DNS blocklist).
- Every frame gets the whole generic sheet in one insert; fine for the compiled lists, but splitting it is the upgrade if frames slow down. The e2e test covers top-level pages; iframes get the same preload but are not yet tested end to end.
- Rules are checked one by one; fine for the folded compiler output (a few thousand rules), but an index by domain is the upgrade if page loads slow down.

## Security model

- Web pages run in `WebContentsView`s with `sandbox`, `contextIsolation` and no Node. Their only preload is `src/pages/preload.js` (plus the scriptlet library appended at start-up, written to `page-preload.js` in the profile): it exposes nothing to the page and makes one synchronous IPC call, `page:filters`, which the main process answers only for tab pages and only with the filters for the asking frame's own URL.
- Only the toolbar UI gets a preload, which exposes a small `window.nr` API. The main process rejects IPC from any other sender.
- The toolbar UI has a strict CSP and never navigates.

## Run and test

```bash
npm ci
npm start                    # optional: npm start -- https://example.com
npm test                     # unit + Electron end-to-end (Linux: xvfb-run -a npm test)
```

`NULLROUTE_PROFILE=/some/dir` points the profile somewhere else (the tests use a temp directory). `NULLROUTE_RULES=/some/dir` loads rulesets from another directory (the e2e test uses small stand-ins). `NULLROUTE_CNAME_TARGETS=/some/file` points at another CNAME targets file. For tests only, `NULLROUTE_CNAME_FIXTURE=/some/file.json` (`{ "host": "cname target" }`) replaces DNS lookups.

Privacy settings are available from the gear button. Third-party cookies are blocked for the browser session. Search can use DuckDuckGo, Google or Brave Search. Canvas/audio farbling can be disabled globally (site shield overrides still apply), and “Clear site data and cache on exit” waits for the profile cleanup to finish before quitting.

## Windows executable

Run `npm ci`, then `npm run package:win` from `browser/`. This compiles the current filter lists and creates a Windows installer and portable executable in `out/`. Launch either file to run the browser. The executable bundles Chromium, the extension filter engine, and the compiled lists. Builds are unsigned until a Windows code-signing certificate is configured.

## Roadmap

See `../AUTOPILOT.md`: settings and privacy defaults → electron-builder packages for Windows and Linux → wider Playwright coverage.
