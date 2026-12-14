'use strict';
// Preload for web pages (every http/https frame in a tab). It exposes nothing
// to the page: it asks the main process for this frame's filters, inserts the
// element-hiding CSS as a user stylesheet the page can't see or remove, and
// runs the uBO-compatible scriptlets in the page's world before page scripts.
// At start-up main.js appends extension/src/scriptlets/library.js, which
// defines __nullrouteScriptlets.
/* global __nullrouteScriptlets */
const { ipcRenderer, webFrame, contextBridge } = require('electron');

const f = ipcRenderer.sendSync('page:filters');
if (f && f.css) webFrame.insertCSS(f.css, { cssOrigin: 'user' });
if (f && f.scriptlets) contextBridge.executeInMainWorld({ func: __nullrouteScriptlets, args: [f.scriptlets] });
