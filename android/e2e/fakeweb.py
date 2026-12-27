"""The web, as far as the emulator is concerned: a local server that plays both the sites a
person visits and the ad networks they embed, and writes down who was really contacted.

WebView is told (webview_flags) to send every *.test name and the listed ad hosts here.
"""
from __future__ import annotations

import base64
import hashlib
import http.server
import re
import ssl
import subprocess
import threading
from pathlib import Path

HTTP, HTTPS, BAD_HTTPS = 8080, 8443, 8444

# Real names from the filter lists. If a request to one of them gets here, it wasn't blocked.
AD_HOSTS = ["pagead2.googlesyndication.com", "securepubads.g.doubleclick.net", "googleads.g.doubleclick.net", "www.googletagmanager.com",
            "www.google-analytics.com", "connect.facebook.net", "static.criteo.net", "c.amazon-adsystem.com", "imasdk.googleapis.com"]
SIGN_IN = "accounts.google.com"

STYLE = "<meta name=viewport content='width=device-width'><style>body{font:18px/1.5 sans-serif;margin:16px}h1{font-size:26px}</style>"
STORY = "<p>" + "The quick brown fox jumps over the lazy dog. " * 12 + "</p>"

ARTICLE = f"""<!doctype html><title>Morning briefing - News</title><meta name=theme-color content='#123456'>{STYLE}
<h1>Morning briefing</h1><p id=links><a id=next href='https://news.test/two'>Next story</a> ·
<a id=other target=_blank href='https://other.test/page'>Other site</a> · <a id=file href='https://news.test/report.pdf'>Report</a> ·
<a id=filetab target=_blank href='https://news.test/report.pdf'>in a new tab</a></p>
<ins class='adsbygoogle' id=slot data-ad-client='ca-pub-1' data-ad-slot='1' style='display:block;height:250px;background:#fc0'>advert</ins>
<script src='https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js'></script>
<script src='https://securepubads.g.doubleclick.net/tag/js/gpt.js'></script>
<script src='https://www.googletagmanager.com/gtag/js?id=G-1'></script>
<script src='https://www.google-analytics.com/analytics.js'></script>
<script src='https://connect.facebook.net/en_US/fbevents.js'></script>
<img src='https://googleads.g.doubleclick.net/pagead/viewthroughconversion/1/?x=1' width=1 height=1>
<iframe id=adframe src='https://googleads.g.doubleclick.net/pagead/ads?client=x' width=300 height=250></iframe>
<script src='/app.js'></script>{STORY * 8}"""

# What free streaming sites do: a see-through layer over the player, a pop-under on the first
# click anywhere, and a page that wanders off to an advertiser on its own.
MOVIES = f"""<!doctype html><title>Watch free</title>{STYLE}<h1>Watch free</h1>
<div style='position:relative;height:260px;background:#222'>
  <button id=play style='position:absolute;left:120px;top:100px;width:120px;height:60px;font-size:20px'
    onclick="document.title = 'playing'">Play</button>
  <div id=layer style='position:absolute;inset:0;z-index:5' onclick="window.open('https://landing.test/offer?aff=9')"></div>
</div>
<script>
  let once = true;
  document.addEventListener('click', () => {{ if (once) {{ once = false; setTimeout(() => window.open('https://spin.test/win'), 50); }} }});
  if (location.search === '?wander') document.addEventListener('click', () => setTimeout(() => {{ location.href = 'https://spin.test/win'; }}, 2500));
</script>{STORY}"""

# How sites check for ad blockers: does the loader exist, does a bait element have a height, does a request fail?
WALL = f"""<!doctype html><title>Checking</title>{STYLE}<h1 id=story>The story</h1>
<div id=bait class='ad ads adsbox ad-banner' style='position:absolute;left:-999px;height:10px;width:10px'>x</div>
<script>window.failed = 0;</script>
<script src='https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js' onerror='failed++'></script>
<script src='https://imasdk.googleapis.com/js/sdkloader/ima3.js' onerror='failed++'></script>
<script src='https://securepubads.g.doubleclick.net/tag/js/gpt.js' onerror='failed++'></script>
<script>
  addEventListener('load', () => {{
    (window.adsbygoogle = window.adsbygoogle || []).push({{}});
    const seen = {{ failed, loader: !!(window.adsbygoogle && window.adsbygoogle.loaded), ima: !!(window.google && google.ima && google.ima.AdsLoader), gpt: !!(window.googletag && googletag.pubads) }};
    window.seen = seen;
    if (failed || !seen.loader || !seen.ima) document.body.insertAdjacentHTML('beforeend', "<div id=wall style='position:fixed;inset:0;background:#fff'><h2>Please disable your ad blocker</h2></div>");
    document.title = 'checked';
  }});
</script>{STORY}"""

# Pop-under networks have sites paste their loader into the page itself. Below it, a frame with no address of its own.
PASTED = f"""<!doctype html><title>Pasted</title>{STYLE}<h1>Pasted</h1>
<script>window.loader = ['siteId', 1, 'popundersPerIP', '0'];</script><script>window.after = true;</script>
<script>addEventListener('message', (e) => {{ window.heard = e.data; }});</script>
<iframe src="data:text/html,<p>inside</p><script>parent.postMessage('hello', '*')</script>" width=300 height=80></iframe>"""

# A site with copy protection. The answer to the question only comes once somebody has answered it.
FILM = f"""<!doctype html><title>waiting</title>{STYLE}<h1>Film</h1>
<script>navigator.requestMediaKeySystemAccess('com.widevine.alpha', [{{ initDataTypes: ['cenc'], videoCapabilities: [{{ contentType: 'video/mp4; codecs="avc1.42E01E"' }}] }}])
  .then(() => {{ document.title = 'allowed'; }}, (e) => {{ document.title = 'refused: ' + e.name; }});</script>"""

LOGIN = "Basic " + base64.b64encode(b"admin:letmein").decode()

PAGES = {
    "news.test": {"/": ARTICLE, "/two": f"<!doctype html><title>Second story</title>{STYLE}<h1>Second story</h1>{STORY}"},
    "other.test": {"/page": f"<!doctype html><title>Other site</title>{STYLE}<h1>Other site</h1>{STORY}"},
    "movies.test": {"/": MOVIES},
    "wall.test": {"/": WALL},
    "landing.test": {"/offer": "<!doctype html><title>Offer</title><h1>Offer</h1>"},
    "spin.test": {"/win": "<!doctype html><title>Win</title><h1>You won</h1>"},
    "plain.test": {"/": f"<!doctype html><title>Plain</title>{STYLE}<h1>Plain page</h1>"},
    "badcert.test": {"/": f"<!doctype html><title>Bad cert</title>{STYLE}<h1>Behind a bad certificate</h1>"},
    "mixed.test": {"/": f"<!doctype html><title>Mixed</title>{STYLE}<h1>Fine page</h1><iframe src='https://badcert.test/' width=200 height=80></iframe><img src='https://badcert.test/x.gif'>"},
    "login.test": {"/": f"<!doctype html><title>Sign in</title>{STYLE}<h1>Sign in</h1><button id=go style='font-size:22px;padding:16px' onclick=\"window.open('https://{SIGN_IN}/o/oauth2/auth?x=1','_blank','width=500')\">Sign in with Google</button>"},
    "ask.test": {"/": f"<!doctype html><title>Ask</title>{STYLE}<h1>Ask</h1><button id=go style='font-size:22px;padding:16px' onclick=\"document.title = 'said ' + confirm('Delete the draft?')\">Ask me</button>"},
    "video.test": {"/": f"<!doctype html><title>Video</title>{STYLE}<h1>Video</h1><div id=player style='background:#135;height:220px'><button id=go style='font-size:22px;padding:16px' onclick='player.requestFullscreen()'>Full screen</button></div>"},
    "pasted.test": {"/": PASTED},
    "film.test": {"/": FILM},
    "router.test": {"/": f"<!doctype html><title>Router</title>{STYLE}<h1>Router</h1>"},
    "store.test": {"/": f"<!doctype html><title>Store</title>{STYLE}<h1>Store</h1>"},
    SIGN_IN: {"/o/oauth2/auth": f"<!doctype html><title>Google sign-in</title>{STYLE}<h1>Choose an account</h1>"},
}


class Site:
    def __init__(self, folder: Path):
        self.folder = folder
        self.hits: list[str] = []
        self.headers: dict[str, dict[str, str]] = {}
        site = self

        class Handler(http.server.BaseHTTPRequestHandler):
            protocol_version = "HTTP/1.1"

            def do_GET(self):  # noqa: N802
                host = self.headers.get("Host", "").split(":")[0]
                path = self.path.split("?")[0]
                site.hits.append(host + path)
                site.headers[host + path] = {k.lower(): v for k, v in self.headers.items()}
                kind, body, extra = "text/html; charset=utf-8", PAGES.get(host, {}).get(path), {}
                if path == "/app.js":
                    kind, body = "application/javascript", "window.app = 'ran';"
                elif path.endswith(".pdf"):
                    kind, body, extra = "application/pdf", "%PDF-1.4 test", {"Content-Disposition": "attachment; filename=report.pdf"}
                elif path.endswith(".js"):
                    kind, body = "application/javascript", "window.adNetworkRan = true;"
                elif path.endswith((".gif", ".ico", ".png")):
                    kind, body = "image/gif", None
                status = 200 if body is not None else 404
                if host == "router.test" and self.headers.get("Authorization") != LOGIN:
                    status, body, extra = 401, "<title>No entry</title>", {"WWW-Authenticate": 'Basic realm="router"'}
                data = (body or "").encode()
                self.send_response(status)
                for k, v in {"Content-Type": kind, "Content-Length": str(len(data)), "Cache-Control": "no-store", **extra}.items():
                    self.send_header(k, v)
                self.end_headers()
                self.wfile.write(data)

            def log_message(self, *a):
                pass

        self.pin = ""
        for port, name in ((HTTP, None), (HTTPS, "good"), (BAD_HTTPS, "bad")):
            server = http.server.ThreadingHTTPServer(("0.0.0.0", port), Handler)
            server.daemon_threads = True
            if name:
                key, cert = folder / f"{name}.key", folder / f"{name}.crt"
                subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "30", "-subj", f"/CN={name}.test",
                                "-addext", "subjectAltName=DNS:*.test", "-keyout", str(key), "-out", str(cert)], check=True, capture_output=True)
                if name == "good":
                    spki = subprocess.run(f"openssl x509 -in {cert} -pubkey -noout | openssl pkey -pubin -outform der", shell=True, check=True, capture_output=True).stdout
                    self.pin = base64.b64encode(hashlib.sha256(spki).digest()).decode()
                ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
                ctx.load_cert_chain(cert, key)
                server.socket = ctx.wrap_socket(server.socket, server_side=True, do_handshake_on_connect=False)
            threading.Thread(target=server.serve_forever, daemon=True).start()

    def webview_flags(self) -> str:
        """10.0.2.2 is the emulator's name for this computer. Only our own certificate's key is waved through."""
        rules = [f"MAP badcert.test:443 10.0.2.2:{BAD_HTTPS}", "MAP plain.test:443 10.0.2.2:9", f"MAP *.test:443 10.0.2.2:{HTTPS}", f"MAP *.test:80 10.0.2.2:{HTTP}"]
        rules += [f"MAP {h}:443 10.0.2.2:{HTTPS}" for h in [*AD_HOSTS, SIGN_IN]]
        return f'_ --host-resolver-rules="{",".join(rules)}" --ignore-certificate-errors-spki-list={self.pin}'

    def reached(self, pattern: str) -> list[str]:
        return [h for h in self.hits if re.search(pattern, h)]
