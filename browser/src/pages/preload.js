'use strict';
// Preload for web pages (every http/https frame in a tab). It exposes nothing
// to the page: it asks the main process for this frame's filters, inserts the
// element-hiding CSS as a user stylesheet the page can't see or remove, and
// runs the uBO-compatible scriptlets in the page's world before page scripts.
// At start-up main.js appends the extension's scriptlet library and farbling
// implementation; both functions run in the page world only when enabled.
/* global __nullrouteScriptlets, __nullrouteFarble, __nullrouteYtShield */
const { ipcRenderer, webFrame, contextBridge } = require('electron');

const f = ipcRenderer.sendSync('page:filters');
if (f && f.css) webFrame.insertCSS(f.css, { cssOrigin: 'user' });
if (f && f.scriptlets) contextBridge.executeInMainWorld({ func: __nullrouteScriptlets, args: [f.scriptlets] });
if (f && f.youtubeShield) contextBridge.executeInMainWorld({ func: __nullrouteYtShield });
if (f && f.fingerprinting) contextBridge.executeInMainWorld({ func: __nullrouteFarble });
