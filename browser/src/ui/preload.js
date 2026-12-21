'use strict';
// Bridge for the browser's own toolbar UI only (web pages get no preload).
const { contextBridge, ipcRenderer } = require('electron');

const call = (ch) => (...a) => ipcRenderer.invoke(ch, ...a);

contextBridge.exposeInMainWorld('nr', {
  newTab: call('tab:new'),
  closeTab: call('tab:close'),
  activate: call('tab:activate'),
  getTabs: call('tabs:get'),
  go: call('nav:go'),
  back: call('nav:back'),
  forward: call('nav:forward'),
  reload: call('nav:reload'),
  stop: call('nav:stop'),
  historyList: call('history:list'),
  historyClear: call('history:clear'),
  panel: call('ui:panel'),
  blockerInfo: call('blocker:info'),
  shieldsGet: call('shields:get'),
  shieldsSet: call('shields:set'),
  settingsGet: call('settings:get'),
  settingsSet: call('settings:set'),
  onTabs: (fn) => ipcRenderer.on('tabs', (_e, s) => fn(s)),
  onFocusAddress: (fn) => ipcRenderer.on('focus-address', () => fn()),
  onToggleHistory: (fn) => ipcRenderer.on('toggle-history', () => fn()),
});
