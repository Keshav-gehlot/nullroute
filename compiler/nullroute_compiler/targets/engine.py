"""Rule pack for the browser engine in the Android app (``web/engine.bin``).

Chrome and Safari match requests themselves and only want a rule list. Inside
its own browser NullRoute does the matching, so this target ships the rules
already indexed: the app copies the file into flat arrays and is ready, with
no parsing and no per-rule objects.

Idea (the same one uBlock Origin and Brave's adblock-rust use): split a URL
into tokens, look each token up, and test only the handful of filters filed
under it. Every filter is filed under the token least likely to turn up in
real traffic, so a typical request tests a few filters out of ~25,000.

Plain ``||host^`` blocks are NOT here. They are in dns/blocklist.bin, which
the app already holds in memory for the VPN.

Layout: ``NRE1``, section count, then (tag, offset, length) per section; all
numbers little-endian, sections aligned to 8 bytes. Kotlin reader:
android/core/.../FilterPack.kt.
"""
from __future__ import annotations

import json
import re
import struct
from array import array
from collections import defaultdict
from typing import Iterable

from ..abp import NetworkFilter, ScriptletFilter

# Request types as bits. Keep in step with ReqType in FilterPack.kt.
TYPES = {name: 1 << i for i, name in enumerate([
    "script", "image", "stylesheet", "object", "xmlhttprequest", "sub_frame",
    "ping", "media", "font", "websocket", "other"])}
POPUP, MAIN = 1 << 11, 1 << 12
ANY = (1 << 11) - 1

THIRD, FIRST, EXCEPTION, IMPORTANT, MATCH_CASE, REGEX = (1 << b for b in range(13, 19))
HOST_ANCHOR, LEFT_ANCHOR, RIGHT_ANCHOR, WILDCARD = (1 << b for b in range(19, 23))
DOCUMENT, REDIRECT, REDIRECT_ONLY, EXTRA = (1 << b for b in range(23, 27))

METHODS = ["get", "post", "head", "options", "put", "delete", "patch", "connect", "other"]
FLAG = 1 << 31  # in per-site lists: this entry is an exception

# Share of real page requests (%) whose address contains the token: brave/adblock-rust's
# benchmark set, 242,945 requests. Anything not listed is rarer than 1.4%.
COMMON = {
    "https": 96, "com": 63, "js": 28, "www": 21, "1": 20, "0": 17, "net": 17, "jpg": 14, "images": 10, "2": 8.5, "png": 8.4,
    "id": 7.7, "de": 7.5, "static": 7.5, "3": 7.1, "google": 6.9, "v": 6.7, "s": 6.5, "g": 5.6, "img": 5.2, "cdn": 5.1, "t": 5,
    "css": 4.9, "h": 4.8, "assets": 4.7, "r": 4.6, "c": 4.5, "u": 4.5, "html": 4.5, "a": 4.4, "doubleclick": 4.3, "en": 4.3,
    "i": 4.3, "pagead": 4.2, "8": 4, "w": 3.9, "min": 3.9, "ru": 3.9, "http": 3.8, "googlesyndication": 3.8, "url": 3.5,
    "gif": 3.5, "ads": 3.5, "4": 3.4, "amazon": 3.3, "content": 3.2, "us": 3.1, "p": 3.1, "facebook": 2.9, "domain": 2.9,
    "pixel": 2.8, "ssl": 2.8, "co": 2.7, "sync": 2.7, "fonts": 2.6, "5": 2.6, "org": 2.6, "m": 2.5, "d": 2.5, "v1": 2.5,
    "api": 2.5, "wp": 2.4, "image": 2.4, "x": 2.3, "php": 2.3, "l": 2.3, "7": 2.3, "svg": 2.3, "eu": 2.2, "cb": 2.2, "6": 2.2,
    "9": 2.2, "tv": 2.2, "analytics": 2.1, "user": 2.1, "media": 2.1, "ad": 2.1, "f": 2, "type": 2, "client": 1.9, "e": 1.9,
    "googleapis": 1.9, "o": 1.9, "json": 1.8, "adnxs": 1.8, "y": 1.8, "v3": 1.8, "callback": 1.8, "ua": 1.8, "cookie": 1.7,
    "consent": 1.7, "v2": 1.7, "uid": 1.6, "video": 1.5, "ts": 1.5, "n": 1.4, "sid": 1.4, "pid": 1.4, "b": 1.4,
}

# uBlock's name (or an alias) for a stand-in -> the file the app bundles in assets/web/standins/.
STAND_INS = {
    "noopjs": "noop.js", "noop.js": "noop.js", "nooptext": "noop.txt", "noop.txt": "noop.txt", "noopcss": "noop.css",
    "noop.css": "noop.css", "noopjson": "noop.json", "noop.json": "noop.json", "noopframe": "noop.html", "noop.html": "noop.html",
    "empty": "noop.txt", "1x1.gif": "1x1.gif", "1x1-transparent.gif": "1x1.gif", "2x2.png": "2x2.png", "3x2.png": "3x2.png",
    "32x32.png": "32x32.png", "noopmp3-0.1s": "noop-0.1s.mp3", "noop-0.1s.mp3": "noop-0.1s.mp3", "noop-0.5s.mp3": "noop-0.5s.mp3",
    "noopmp4-1s": "noop-1s.mp4", "noop-1s.mp4": "noop-1s.mp4", "noopvmap-1.0": "noop-vmap1.xml", "noop-vmap1.xml": "noop-vmap1.xml",
    "noopvast-2.0": "noop-vast2.xml", "noopvast-3.0": "noop-vast3.xml", "noopvast-4.0": "noop-vast4.xml",
    "google-ima.js": "google-ima.js", "google-ima3": "google-ima.js", "google-ima3/ima3.js": "google-ima.js",
    "googletagmanager_gtm.js": "googletagmanager_gtm.js", "googletagmanager.com/gtm.js": "googletagmanager_gtm.js",
    "googletagservices_gpt.js": "googletagservices_gpt.js", "googletagservices.com/gpt.js": "googletagservices_gpt.js",
    "googlesyndication_adsbygoogle.js": "googlesyndication_adsbygoogle.js",
    "googlesyndication.com/adsbygoogle.js": "googlesyndication_adsbygoogle.js",
    "google-analytics_analytics.js": "google-analytics_analytics.js", "google-analytics.com/analytics.js": "google-analytics_analytics.js",
    "google-analytics_ga.js": "google-analytics_ga.js", "google-analytics.com/ga.js": "google-analytics_ga.js",
    "amazon_ads.js": "amazon_ads.js", "amazon-adsystem.com/aax2/amzn_ads.js": "amazon_ads.js", "amazon_apstag.js": "amazon_apstag.js",
    "fingerprint2.js": "fingerprint2.js", "fingerprint3.js": "fingerprint3.js", "chartbeat.js": "chartbeat.js",
    "static.chartbeat.com/chartbeat.js": "chartbeat.js", "fuckadblock.js-3.2.0": "nofab.js", "nofab.js": "nofab.js",
    "popads.js": "popads.js", "popads.net.js": "popads.js", "popads-dummy.js": "popads-dummy.js", "prebid-ads.js": "prebid-ads.js",
    "hd-main.js": "hd-main.js", "sensors-analytics.js": "sensors-analytics.js", "ampproject_v0.js": "ampproject_v0.js",
    "scorecardresearch_beacon.js": "scorecardresearch_beacon.js", "doubleclick_instream_ad_status.js": "doubleclick_instream_ad_status.js",
}


def fnv32(s: str) -> int:
    h = 0x811C9DC5
    for b in s.encode("utf-8"):
        h = ((h ^ b) * 0x01000193) & 0xFFFFFFFF
    return h


def fnv64(s: str) -> int:
    h = 0xCBF29CE484222325
    for b in s.encode("utf-8"):
        h = ((h ^ b) * 0x100000001B3) & 0xFFFFFFFFFFFFFFFF
    return h


# ---- network filters ---------------------------------------------------------------------------

_TOKEN = re.compile(r"[a-z0-9%]+")


def _tokens(pattern: str, left: bool, right: bool) -> Iterable[tuple[str, int]]:
    """Whole tokens of a pattern: runs that can't be part of a longer run in the URL."""
    for m in _TOKEN.finditer(pattern):
        a, b = m.span()
        if (a == 0 and not left) or (a > 0 and pattern[a - 1] == "*"):
            continue
        if (b == len(pattern) and not right) or (b < len(pattern) and pattern[b] == "*"):
            continue
        if a < 65535:
            yield m.group(), a


def _record(f: NetworkFilter) -> tuple[int, str]:
    """(flags, pattern without its anchors) for a filter."""
    kinds = sum(TYPES[t] for t in f.resource_types)
    if not kinds and f.excluded_resource_types:
        kinds = ANY & ~sum(TYPES[t] for t in f.excluded_resource_types)
    if f.popup:
        kinds |= POPUP
    if f.main_frame:
        kinds |= MAIN
    if f.popup and f.main_frame:
        kinds |= ANY  # $all
    if not kinds:
        kinds = ANY
    flags = kinds
    flags |= THIRD if f.party == "third" else FIRST if f.party == "first" else 0
    flags |= EXCEPTION if f.exception else 0
    flags |= IMPORTANT if f.important else 0
    flags |= MATCH_CASE if f.match_case else 0
    if f.document:
        flags |= DOCUMENT
    if f.redirect is not None:
        flags |= REDIRECT_ONLY if f.redirect_only or f.exception else REDIRECT
    if f.regex_pattern:
        return flags | REGEX, f.regex_pattern
    p = f.pattern
    if p.startswith("||"):
        flags |= HOST_ANCHOR
        p = p[2:]
    elif p.startswith("|"):
        flags |= LEFT_ANCHOR
        p = p[1:]
    if p.endswith("|"):
        flags |= RIGHT_ANCHOR
        p = p[:-1]
    # A star at an open end matches anything anyway.
    if not flags & (HOST_ANCHOR | LEFT_ANCHOR):
        p = p.lstrip("*")
    if not flags & RIGHT_ANCHOR:
        p = p.rstrip("*")
    if "*" in p:
        flags |= WILDCARD
    return flags, p if f.match_case else p.lower()


def _network(filters: Iterable[NetworkFilter], stats: dict) -> dict[int, bytes]:
    lists: list[int] = [0]                       # index 0 means "no list"
    list_ids: dict[tuple, int] = {}
    names: list[str] = []

    def domain_list(include: frozenset[str], exclude: frozenset[str]) -> int:
        if not include and not exclude:
            return 0
        key = (include, exclude)
        if key not in list_ids:
            list_ids[key] = len(lists)
            inc, exc = sorted({fnv32(d) for d in include}), sorted({fnv32(d) for d in exclude})
            lists.extend([len(inc), len(exc), *inc, *exc])
        return list_ids[key]

    seen: set = set()
    flags, domains, extra, patterns, offsets, plans = [], [], [], [], [], []
    for f in filters:
        if (f.elemhide or f.generichide) and not f.document:
            continue
        if f.removeparam is not None:
            continue
        if f.pure_domain and not f.has_modifiers and not f.exception and not (f.popup or f.main_frame or f.redirect):
            stats["in_blocklist"] += 1
            continue
        stand_in = None
        if f.redirect:
            stand_in = STAND_INS.get(f.redirect)
            if stand_in is None and not f.exception:
                stats["unknown_stand_in"] += 1
                continue
        flag, pattern = _record(f)
        d = domain_list(f.include_domains, f.exclude_domains)
        deny = domain_list(f.exclude_request_domains, frozenset())
        methods = 0
        for i, m in enumerate(METHODS):
            if (f.request_methods and m not in f.request_methods) or m in f.excluded_request_methods:
                methods |= 1 << i  # methods this filter does NOT apply to
        res = 0
        if stand_in:
            if stand_in not in names:
                names.append(stand_in)
            res = names.index(stand_in) + 1
        key = (flag, pattern, d, deny, methods, res)
        if key in seen:
            continue
        seen.add(key)
        i = len(flags)
        if deny or methods or res:
            flag |= EXTRA
            extra.append((i, deny, methods, res))
        flags.append(flag)
        domains.append(d)
        patterns.append(pattern)
        plans.append([] if flag & REGEX else sorted(set(_tokens(
            pattern.lower(), bool(flag & (HOST_ANCHOR | LEFT_ANCHOR)), bool(flag & RIGHT_ANCHOR)))))

    # File each filter under the token that costs least: how often it turns up x how full its slot is.
    bits = 15
    size: dict[int, int] = defaultdict(int)
    slots: dict[int, list[int]] = defaultdict(list)
    always: list[int] = []
    for i in sorted(range(len(flags)), key=lambda i: len(plans[i])):
        best = None
        for token, at in plans[i]:
            slot = fnv32(token) & ((1 << bits) - 1)
            cost = COMMON.get(token, 0.4 if len(token) < 3 else 0.05) * (1 + size[slot])
            if best is None or cost < best[0]:
                best = (cost, slot, at)
        if best is None or best[0] > 60:
            always.append(i)
            offsets.append((i, 0xFFFF))
            continue
        size[best[1]] += 1
        slots[best[1]].append(i)
        offsets.append((i, best[2]))
    offsets.sort()

    starts, posts = [0], []
    for s in range(1 << bits):
        posts.extend(sorted(slots.get(s, ())))
        starts.append(len(posts))

    pool = bytearray()
    pat_off = [0]
    for p in patterns:
        pool += p.encode("utf-8")
        pat_off.append(len(pool))
    stats.update(filters=len(flags), always=len(always), stand_ins=len(names), domain_lists=len(list_ids),
                 fullest_slot=max((len(v) for v in slots.values()), default=0))
    return {
        2: u32(flags), 3: u32(pat_off), 4: bytes(pool), 5: array("H", [o for _, o in offsets]).tobytes(),
        6: u32(domains), 7: u32(lists), 8: u32([x for row in extra for x in row]), 9: u32(starts), 10: u32(posts),
        11: u32(sorted(always)), 12: "\n".join(names).encode(),
    }


# ---- page rules --------------------------------------------------------------------------------

def _table(entries: dict[int, list[int]]) -> tuple[bytes, bytes, bytes]:
    keys, starts, values = [], [0], []
    for k in sorted(entries):
        keys.append(k)
        values.extend(sorted(set(entries[k])))
        starts.append(len(values))
    return u32(keys), u32(starts), u32(values)


_LEAD = re.compile(r"^([.#])((?:[A-Za-z_]|-[A-Za-z_-])[\w-]*)")


def _cosmetic(ir: dict, stats: dict) -> dict[int, bytes]:
    selectors: dict[str, int] = {}

    def sid(s: str) -> int:
        return selectors.setdefault(s, len(selectors))

    generic, always = defaultdict(list), []
    for s in [*ir["generic"], *ir["genericExcept"]]:
        m = _LEAD.match(s)
        if m:
            generic[fnv32(m.group(0))].append(sid(s))
        else:
            always.append(sid(s))
    sites = defaultdict(list)
    for d, sels in ir["specific"].items():
        sites[fnv32(d)].extend(sid(s) for s in sels)
    for d, sels in ir["exceptions"].items():
        sites[fnv32(d)].extend(sid(s) | FLAG for s in sels)
    for s, doms in ir["genericExcept"].items():
        for d in doms:
            sites[fnv32(d)].append(sid(s) | FLAG)
    pool, off = bytearray(), [0]
    for s in selectors:
        pool += s.encode("utf-8")
        off.append(len(pool))
    gk, gs, gv = _table(generic)
    sk, ss, sv = _table(sites)
    stats.update(selectors=len(selectors), on_demand=sum(len(v) for v in generic.values()), always_hidden=len(always))
    return {
        20: u32(off), 21: bytes(pool), 22: gk, 23: gs, 24: gv, 25: u32(sorted(always)), 26: sk, 27: ss, 28: sv,
        29: u32(sorted({fnv32(d) for d in ir["elemhide"]})), 30: u32(sorted({fnv32(d) for d in ir["generichide"]})),
    }


def _scriptlets(filters: Iterable[ScriptletFilter], stats: dict) -> dict[int, bytes]:
    calls: dict[str, int] = {}

    def cid(f: ScriptletFilter) -> int:
        text = "*" if f.name == "*" else json.dumps([f.name, *f.args], separators=(",", ":"), ensure_ascii=False)
        return calls.setdefault(text, len(calls))

    sites = defaultdict(list)
    for f in filters:
        for d in f.include_domains:
            sites[fnv32(d)].append(cid(f) | (FLAG if f.exception else 0))
        for d in f.exclude_domains:
            sites[fnv32(d)].append(cid(f) | FLAG)
    pool, off = bytearray(), [0]
    for s in calls:
        pool += s.encode("utf-8")
        off.append(len(pool))
    k, s, v = _table(sites)
    stats.update(page_fixes=len(calls), fixed_sites=len(sites))
    return {31: k, 32: s, 33: v, 34: u32(off), 35: bytes(pool)}


def suffix_rules(psl: str) -> list[str]:
    out = []
    for line in psl.splitlines():
        rule = line.split("//", 1)[0].strip().lower()
        if rule:
            try:
                out.append(".".join(p if p in ("*", "") or p.isascii() else p.encode("idna").decode() for p in rule.split(".")))
            except UnicodeError:
                continue
    return out


def host_set(names: Iterable[str]) -> bytes:
    """dns/blocklist.bin: the names of blocklist.txt as sorted 64-bit hashes (HostSet.kt).

    Reading 140,000 lines of text takes a phone up to seconds; copying this takes milliseconds,
    and compressed inside the app both are about the same size.
    """
    hashes = array("q", sorted({h - (1 << 64) if h >> 63 else h for h in map(fnv64, names)}))
    return b"NRH1" + struct.pack("<I", len(hashes)) + hashes.tobytes()


def u32(values: Iterable[int]) -> bytes:
    a = array("I", values)
    assert a.itemsize == 4
    return a.tobytes()


def build(network: Iterable[NetworkFilter], cosmetic_ir: dict,
          scriptlets: Iterable[ScriptletFilter], psl: str) -> tuple[bytes, dict]:
    stats: dict = defaultdict(int)
    suffixes = sorted({fnv64(r) for r in suffix_rules(psl)})
    stats["suffixes"] = len(suffixes)
    sections = {1: array("Q", suffixes).tobytes()}
    sections.update(_network(network, stats))
    sections.update(_cosmetic(cosmetic_ir, stats))
    sections.update(_scriptlets(scriptlets, stats))
    head = 8 + 12 * len(sections)
    body, table, at = bytearray(), [], head + (-head % 8)
    for tag, data in sorted(sections.items()):
        table.append((tag, at + len(body), len(data)))
        body += data + b"\0" * (-len(data) % 8)
    blob = b"NRE1" + struct.pack("<I", len(sections)) + b"".join(struct.pack("<III", *t) for t in table)
    blob += b"\0" * (-len(blob) % 8) + bytes(body)
    stats["bytes"] = len(blob)
    return blob, dict(stats)
