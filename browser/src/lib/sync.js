'use strict';
// Zero-cloud encrypted/authenticated Desktop <-> Android LAN Sync server.
// Uses pure Node.js stdlib (`http`, `crypto`, `os`) with HMAC-SHA256 request
// signing + replay-window check (|now - timestamp| <= 60s).
const http = require('http');
const https = require('https');
const fs = require('fs');
const crypto = require('crypto');
const os = require('os');

const SCHEMA = 'nullroute-sync/1';
const DEFAULT_PORT = 8788;
const MAX_CLOCK_SKEW_MS = 60_000;

function generateToken() {
  return crypto.randomBytes(16).toString('hex');
}

function localIpv4() {
  const ifaces = os.networkInterfaces();
  for (const list of Object.values(ifaces)) {
    for (const iface of list || []) {
      if (iface.family === 'IPv4' && !iface.internal) return iface.address;
    }
  }
  return '127.0.0.1';
}

function signPayload(token, timestamp, body) {
  return crypto.createHmac('sha256', String(token))
    .update(`${timestamp}.${body}`)
    .digest('hex');
}

function verifySignature(token, timestamp, body, providedHex) {
  if (!token || !providedHex || !/^[0-9a-f]{64}$/i.test(providedHex)) return false;
  const ts = Number(timestamp);
  if (!Number.isFinite(ts) || Math.abs(Date.now() - ts) > MAX_CLOCK_SKEW_MS) return false;
  const expected = Buffer.from(signPayload(token, timestamp, body), 'hex');
  const provided = Buffer.from(providedHex, 'hex');
  return expected.length === provided.length && crypto.timingSafeEqual(expected, provided);
}

function mergeDomainSets(localArr = [], remoteArr = []) {
  return [...new Set([...localArr, ...remoteArr].map((d) => String(d).trim().toLowerCase()).filter(Boolean))].sort();
}

function mergeSyncPayload(local, remote) {
  const merged = {
    schema: SCHEMA,
    updatedAt: Math.max(Number(local.updatedAt) || 0, Number(remote.updatedAt) || 0, Date.now()),
    deviceName: local.deviceName || 'NullRoute Desktop',
    userBlocked: mergeDomainSets(local.userBlocked, remote.userBlocked),
    userAllowed: mergeDomainSets(local.userAllowed, remote.userAllowed),
    bookmarks: [],
    siteShields: { ...(local.siteShields || {}) },
    settings: { ...(local.settings || {}) },
  };
  // User allow wins over conflict only if newer? Keep explicit disjoint union: remove from blocked if in remote allow when remote is newer.
  const remoteNewer = (Number(remote.updatedAt) || 0) >= (Number(local.updatedAt) || 0);
  if (remoteNewer) {
    const allowedSet = new Set(merged.userAllowed);
    merged.userBlocked = merged.userBlocked.filter((d) => !allowedSet.has(d));
    Object.assign(merged.siteShields, remote.siteShields || {});
    for (const k of ['farbling', 'httpsOnly', 'stripTrackingParams', 'youtubeShield']) {
      if (typeof remote.settings?.[k] === 'boolean') merged.settings[k] = remote.settings[k];
    }
  } else {
    merged.siteShields = { ...(remote.siteShields || {}), ...(local.siteShields || {}) };
    const blockedSet = new Set(merged.userBlocked);
    merged.userAllowed = merged.userAllowed.filter((d) => !blockedSet.has(d));
  }

  const byUrl = new Map();
  for (const b of [...(local.bookmarks || []), ...(remote.bookmarks || [])]) {
    if (!b || typeof b.url !== 'string') continue;
    const prev = byUrl.get(b.url);
    if (!prev || (Number(b.updatedAt) || 0) > (Number(prev.updatedAt) || 0)) {
      byUrl.set(b.url, b);
    }
  }
  merged.bookmarks = [...byUrl.values()];
  return merged;
}

class SyncServer {
  constructor({ token, port = DEFAULT_PORT, getLocalPayload, applyMerged, tlsCert = null, tlsKey = null }) {
    this.token = token || generateToken();
    this.port = port;
    this.getLocalPayload = getLocalPayload;
    this.applyMerged = applyMerged;
    this.tlsCert = tlsCert;
    this.tlsKey = tlsKey;
    this.useTls = !!(tlsCert && tlsKey);
    this.server = null;
    this.lastSyncAt = 0;
    this.lastPeer = null;
  }

  status() {
    const scheme = this.useTls ? 'https' : 'http';
    return {
      running: !!this.server,
      tls: this.useTls,
      url: `${scheme}://${localIpv4()}:${this.port}`,
      port: this.port,
      token: this.token,
      lastSyncAt: this.lastSyncAt,
      lastPeer: this.lastPeer,
    };
  }

  regenerateToken() {
    this.token = generateToken();
    return this.status();
  }

  start() {
    if (this.server) return Promise.resolve(this.status());
    return new Promise((resolve, reject) => {
      const requestHandler = (req, res) => {
        res.setHeader('Content-Type', 'application/json');
        if (req.method === 'GET' && req.url === '/v1/health') {
          res.writeHead(200);
          res.end(JSON.stringify({ ok: true, schema: SCHEMA }));
          return;
        }
        if (req.method === 'POST' && req.url === '/v1/sync') {
          let body = '';
          req.on('data', (chunk) => {
            body += chunk;
            if (body.length > 2_000_000) req.destroy();
          });
          req.on('end', () => {
            const ts = req.headers['x-nullroute-timestamp'];
            const sig = req.headers['x-nullroute-signature'];
            if (!verifySignature(this.token, ts, body, sig)) {
              res.writeHead(401);
              res.end(JSON.stringify({ error: 'unauthorized' }));
              return;
            }
            let remote;
            try { remote = JSON.parse(body); } catch {
              res.writeHead(400);
              res.end(JSON.stringify({ error: 'invalid_json' }));
              return;
            }
            if (remote?.schema !== SCHEMA) {
              res.writeHead(400);
              res.end(JSON.stringify({ error: 'schema_mismatch' }));
              return;
            }
            const merged = mergeSyncPayload(this.getLocalPayload(), remote);
            this.applyMerged(merged);
            this.lastSyncAt = Date.now();
            this.lastPeer = String(remote.deviceName || 'Android device').slice(0, 64);
            const respTs = String(Date.now());
            const respBody = JSON.stringify(merged);
            res.setHeader('X-NullRoute-Timestamp', respTs);
            res.setHeader('X-NullRoute-Signature', signPayload(this.token, respTs, respBody));
            res.writeHead(200);
            res.end(respBody);
          });
          return;
        }
        res.writeHead(404);
        res.end(JSON.stringify({ error: 'not_found' }));
      };
      const srv = this.useTls
        ? https.createServer({
            cert: fs.readFileSync(this.tlsCert),
            key: fs.readFileSync(this.tlsKey),
            minVersion: 'TLSv1.2',
          }, requestHandler)
        : http.createServer(requestHandler);
      srv.once('error', reject);
      srv.listen(this.port, '0.0.0.0', () => {
        this.server = srv;
        resolve(this.status());
      });
    });
  }

  stop() {
    if (!this.server) return Promise.resolve(this.status());
    return new Promise((resolve) => {
      const s = this.server;
      this.server = null;
      s.close(() => resolve(this.status()));
    });
  }
}

module.exports = {
  SCHEMA,
  DEFAULT_PORT,
  generateToken,
  localIpv4,
  signPayload,
  verifySignature,
  mergeSyncPayload,
  SyncServer,
};
