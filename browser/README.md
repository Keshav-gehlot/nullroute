# NullRoute Browser (desktop)

A privacy-first desktop browser built on Electron, which embeds Chromium. A full Chromium fork can't be built in this project's CI, so the browser reuses Chromium through Electron and will reuse NullRoute's compiled filter lists as its blocking engine.

**Status: milestone 1 of 6 (tabbed shell).** It does not block anything yet.

## What works

- Tabs: open (`Ctrl+T`, `+`), close (`Ctrl+W`, `×`, middle-click), switch (click, `Ctrl+Tab`, `Ctrl+Shift+Tab`). Closing the last tab leaves a blank one.
- Address bar (`Ctrl+L`): a host such as `example.com` opens over https (`localhost` and `127.x` over http); anything else searches DuckDuckGo. `file:`, `javascript:`, `data:` and `chrome:` input is refused.
- Back / forward / reload / stop (`Alt+←`, `Alt+→`, `Ctrl+R`, `F5`).
- Links with `target=_blank` and `window.open` open as new tabs. Pages can't navigate to non-web schemes.
- History (`Ctrl+H`): newest first, searchable, click to reopen, Clear history. Stored as `history.json` in the Electron profile directory (5,000 entries max).

## Security model

- Web pages run in `WebContentsView`s with `sandbox`, `contextIsolation` and no Node and no preload.
- Only the toolbar UI gets a preload, which exposes a small `window.nr` API. The main process rejects IPC from any other sender.
- The toolbar UI has a strict CSP and never navigates.

## Run and test

```bash
npm ci
npm start                    # optional: npm start -- https://example.com
npm test                     # unit + Electron end-to-end (Linux: xvfb-run -a npm test)
```

`NULLROUTE_PROFILE=/some/dir` points the profile somewhere else (the tests use a temp directory).

## Roadmap

See `../AUTOPILOT.md`: blocking engine with per-tab counter → per-site shields panel → settings and privacy defaults → electron-builder packages for Windows and Linux → wider Playwright coverage.
