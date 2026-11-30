# AUTOPILOT — NullRoute

Nightly build-agent queue. One task per run, top to bottom. Each task should take 1–3 hours and ship with tests and docs.

Direction: turn NullRoute into a desktop browser on Electron (Chromium) in `browser/`, reusing the compiled filter lists, CNAME uncloaking, click-ID stripping, scriptlets and per-site shields. The extension, Android and iOS parts must keep working.

## Queue

- [x] 1. Browser shell: Electron app in `browser/` with tabs, address bar (URL or DuckDuckGo search), back/forward/reload/stop, keyboard shortcuts, searchable persisted history. Unit tests + Electron e2e (Playwright) in CI.
- [ ] 2. Merge `feature/reputation` into main if it merges cleanly and all tests pass; otherwise record the conflicts here.
- [ ] 3. Blocking engine, network layer: load the compiled Chrome rulesets from `dist/` and block matching requests in each tab's session (`webRequest.onBeforeRequest`), with a per-tab blocked counter shown in the toolbar. Tests with a local server serving a known-blocked resource.
- [ ] 4. Blocking engine, privacy layer: click-ID / tracking-parameter stripping (compiler `params` target) and CNAME uncloaking (reuse the extension's logic in `extension/src/lib`). Tests.
- [ ] 5. Cosmetic filtering and scriptlets: inject the compiled cosmetic CSS and uBO-compatible scriptlets from `extension/src/scriptlets` per site. Tests.
- [ ] 6. Per-site shields panel: toggle blocking, cosmetic, scriptlets and fingerprint protection per site (reuse `extension/src/lib/shields`), persisted in the profile. Tests.
- [ ] 7. Settings page and privacy defaults: third-party cookie blocking, canvas/audio farbling (reuse `extension/src/shields/farble.js`), search engine choice, clear-on-exit. Tests.
- [ ] 8. Packaging: electron-builder config for Windows (NSIS) and Linux (AppImage + deb), built in CI as artifacts. Code signing is BLOCKED: needs Keshav (certificates).
- [ ] 9. Wider e2e coverage: shields, settings, downloads, crash/unresponsive-tab handling; screenshots as CI artifacts.
- [ ] 10. Filter-list updates in the browser: fetch the `lists` branch on a schedule with integrity checks, fall back to bundled lists.

## Run log

- 2026-12-01 — Slot 2 (Segue) and every other app's repo were not attached to this run (only `nullroute` is), so the rotation wrapped to NullRoute. Created this queue. Did task 1: `browser/` Electron 33 shell (tabs via `WebContentsView`, sandboxed pages with no preload, IPC accepted only from the toolbar UI, `file:`/`javascript:`/`data:` refused in the address bar and in page navigations, popups become tabs, history in the profile with search and clear). 16 tests (10 unit + 6 Electron e2e under Xvfb) pass, run twice; new `browser` CI job; README, `browser/README.md` and Makefile targets updated. Compiler (67 passed) and extension/Android web unit tests (17 passed) still green. Skills: anthropic-skills:ponytail, engineering:testing-strategy. Next: task 2 (merge `feature/reputation`). Blockers for Keshav: add the other eight repos to the scheduled task (see summary); Windows code signing later needs a certificate.
