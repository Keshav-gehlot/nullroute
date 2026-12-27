package io.github.keshavgehlot.nullroute.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap

/** What a request is for, as bits; an unknown request may carry several. In step with compiler targets/engine.py. */
object ReqType {
    const val SCRIPT = 1; const val IMAGE = 2; const val STYLE = 4; const val OBJECT = 8; const val XHR = 16; const val FRAME = 32
    const val PING = 64; const val MEDIA = 128; const val FONT = 256; const val SOCKET = 512; const val OTHER = 1024
    const val POPUP = 2048; const val PAGE = 4096
}

/**
 * The compiled rules for the built-in browser (dist/web/engine.bin): which requests to stop,
 * what to hide on a page, and which page scripts to defuse. Everything stays in the flat arrays
 * it was compiled into, so loading is a few array copies and matching allocates next to nothing.
 */
class FilterPack private constructor(r: Reader) {
    constructor(bytes: ByteArray) : this(Reader(bytes))

    /** Copies sections out of the file; not kept, so the file's own bytes can be freed. */
    private class Reader(private val bytes: ByteArray) {
        private val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        private val sections = HashMap<Int, Pair<Int, Int>>()

        init {
            require(bytes.size > 8 && String(bytes, 0, 4, Charsets.ISO_8859_1) == "NRE1") { "not a NullRoute rule pack" }
            repeat(buf.getInt(4)) { i ->
                val at = 8 + i * 12
                val off = buf.getInt(at + 4); val len = buf.getInt(at + 8)
                require(off >= 0 && len >= 0 && off + len <= bytes.size) { "damaged rule pack" }
                sections[buf.getInt(at)] = off to len
            }
        }

        private inline fun <T> read(tag: Int, none: T, use: (ByteBuffer, Int) -> T): T {
            val (off, len) = sections[tag] ?: return none
            val part = buf.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            part.position(off)
            return use(part, len)
        }

        fun raw(tag: Int) = read(tag, ByteArray(0)) { b, n -> ByteArray(n).also { b.get(it) } }
        fun ints(tag: Int) = read(tag, IntArray(0)) { b, n -> IntArray(n / 4).also { b.asIntBuffer().get(it) } }
        fun chars(tag: Int) = read(tag, CharArray(0)) { b, n -> CharArray(n / 2).also { b.asCharBuffer().get(it) } }
        fun longs(tag: Int) = read(tag, LongArray(0)) { b, n -> LongArray(n / 8).also { b.asLongBuffer().get(it) } }
    }

    val suffixes = Suffixes(r.longs(1))
    val requests = RequestRules(
        suffixes, flags = r.ints(2), patOff = r.ints(3), pool = r.raw(4), tokenAt = r.chars(5), domains = r.ints(6), lists = r.ints(7), extra = r.ints(8),
        starts = r.ints(9), posts = r.ints(10), always = r.ints(11), standIns = String(r.raw(12)).split('\n').filter { it.isNotEmpty() },
    )
    val pages = PageRules(
        suffixes, selOff = r.ints(20), selPool = r.raw(21), generic = Table(r.ints(22), r.ints(23), r.ints(24)), always = r.ints(25),
        sites = Table(r.ints(26), r.ints(27), r.ints(28)), noHiding = r.ints(29), noGeneric = r.ints(30),
        fixes = Table(r.ints(31), r.ints(32), r.ints(33)), fixOff = r.ints(34), fixPool = r.raw(35),
    )

    /** Sorted (as unsigned) 32-bit keys, each with a run of values. */
    class Table(private val keys: IntArray, private val starts: IntArray, private val values: IntArray) {
        fun each(key: Int, use: (Int) -> Unit) {
            val i = find(keys, key)
            if (i >= 0) for (j in starts[i] until starts[i + 1]) use(values[j])
        }
    }

    companion object {
        const val FLAG = 1 shl 31

        fun fnv32(s: CharSequence, from: Int = 0, to: Int = s.length): Int {
            var h = 0x811C9DC5.toInt()
            for (i in from until to) h = (h xor s[i].code) * 0x01000193
            return h
        }

        fun fnv64(s: CharSequence, from: Int = 0, to: Int = s.length, seed: Long = -0x340d631b7bdddcdbL): Long {
            var h = seed
            for (i in from until to) h = (h xor s[i].code.toLong()) * 0x100000001b3L
            return h
        }

        /** Binary search over values sorted as unsigned ints. */
        internal fun find(a: IntArray, key: Int, from: Int = 0, to: Int = a.size): Int {
            var lo = from; var hi = to - 1
            val k = key xor Int.MIN_VALUE
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val v = a[mid] xor Int.MIN_VALUE
                if (v < k) lo = mid + 1 else if (v > k) hi = mid - 1 else return mid
            }
            return -1
        }
    }
}

/** The public suffix list, as hashes: tells `bbc.co.uk` (a site) from `co.uk` (not one). */
class Suffixes(private val hashes: LongArray) {
    private val cache = ConcurrentHashMap<String, String>()

    init {
        // Compiled in unsigned order; Arrays.binarySearch wants signed.
        for (i in hashes.indices) if (i > 0 && hashes[i] < hashes[i - 1]) { hashes.sort(); break }
    }

    private fun has(h: Long) = java.util.Arrays.binarySearch(hashes, h) >= 0
    val loaded get() = hashes.isNotEmpty()

    /** How many characters of [host], counted from the end, are its public suffix. */
    private fun suffixLength(host: String): Int {
        var at = 0
        while (true) {
            val h = FilterPack.fnv64(host, at)
            if (has(FilterPack.fnv64(host, at, seed = FilterPack.fnv64("!")))) return host.length - host.indexOf('.', at) - 1
            if (has(h)) return host.length - at
            val dot = host.indexOf('.', at)
            if (dot < 0) return host.length - at // unknown top level: the last label counts as the suffix
            if (has(FilterPack.fnv64(host, dot + 1, seed = FilterPack.fnv64("*.")))) return host.length - at
            at = dot + 1
        }
    }

    /** The registrable domain: `news.bbc.co.uk` -> `bbc.co.uk`. IP addresses and bare suffixes are their own site. */
    fun site(host: String): String {
        cache[host]?.let { return it }
        val s = if (host.isEmpty() || host[0] == '[' || host.last().isDigit()) host else {
            val cut = host.length - suffixLength(host) - 1
            if (cut <= 0) host else host.substring(host.lastIndexOf('.', cut - 1) + 1)
        }
        if (cache.size > 2000) cache.clear()
        cache[host] = s
        return s
    }

    fun isPublic(suffix: String) = has(FilterPack.fnv64(suffix))

    /** Every key a rule for this host may be filed under: the host, its parents, and `name.*` forms. */
    fun keys(host: String): IntArray {
        val out = ArrayList<Int>(8)
        val tail = if (host.isEmpty() || host.last().isDigit()) 0 else suffixLength(host)
        var at = 0
        while (true) {
            out += FilterPack.fnv32(host, at)
            val stem = host.length - tail
            if (tail in 1 until host.length && at < stem) {
                var h = FilterPack.fnv32(host, at, stem) // "name."
                h = (h xor '*'.code) * 0x01000193
                out += h
            }
            val dot = host.indexOf('.', at)
            if (dot < 0) break
            at = dot + 1
        }
        return out.toIntArray()
    }
}

/** The page (or frame) that asks for something. Built once per host and reused. */
class Origin internal constructor(val host: String, val site: String, internal val keys: IntArray, internal val always: IntArray)

/** Decides on single requests. Safe to call from any thread. */
class RequestRules internal constructor(
    private val suffixes: Suffixes,
    private val flags: IntArray,
    private val patOff: IntArray,
    private val pool: ByteArray,
    private val tokenAt: CharArray,
    private val domains: IntArray,
    private val lists: IntArray,
    private val extra: IntArray,
    private val starts: IntArray,
    private val posts: IntArray,
    private val always: IntArray,
    private val standIns: List<String>,
) {
    enum class Action { ALLOW, BLOCK, STAND_IN }

    /** [rule] is the filter that decided, for the log; -1 when it was the host list. */
    class Decision(val action: Action, val standIn: String? = null, val rule: Int = -1)

    val size get() = flags.size
    private val mask = starts.size - 2
    private val origins = ConcurrentHashMap<String, Origin>()
    private val regexes = ConcurrentHashMap<Int, Regex>()

    fun origin(host: String): Origin = origins[host] ?: run {
        val keys = suffixes.keys(host)
        // Filters without a usable token are tried on every request, so weed out those for other sites up front.
        val o = Origin(host, suffixes.site(host), keys, always.filter { domainOk(domains[it], keys) }.toIntArray())
        if (origins.size > 300) origins.clear()
        origins[host] = o
        o
    }

    /** True if a filter list switches blocking off for the whole page (`@@||site^$document`). */
    fun pageExempt(url: String, host: String): Boolean {
        val r = scan(url, host, ReqType.PAGE or ReqType.FRAME, origin(host), "GET", exemptOnly = true)
        return r.exemptPage
    }

    /**
     * @param listed the host is on the plain host blocklist
     * @param type one or more [ReqType] bits; several when the caller can't tell which it is
     */
    fun decide(url: String, host: String, type: Int, from: Origin, listed: Boolean, method: String = "GET"): Decision {
        val r = scan(url, host, type, from, method, exemptOnly = false)
        val blocked = listed || r.block >= 0
        if (r.important >= 0) return stand(r, r.important)
        if (r.redirect >= 0 && !r.noRedirect && r.allow < 0) return stand(r, r.redirect)
        if (!blocked) return PASS
        if (r.allow >= 0) return Decision(Action.ALLOW, rule = r.allow)
        return stand(r, r.block)
    }

    private fun stand(r: Scan, rule: Int): Decision {
        val at = if (r.noRedirect) -1 else if (r.redirect >= 0) r.redirect else r.redirectOnly
        val name = if (at < 0) null else standIns.getOrNull(field(at, 3) - 1)
        return if (name != null) Decision(Action.STAND_IN, name, rule) else Decision(Action.BLOCK, rule = rule)
    }

    private class Scan {
        var block = -1; var important = -1; var allow = -1; var redirect = -1; var redirectOnly = -1
        var noRedirect = false; var exemptPage = false
    }

    private fun scan(raw: String, host: String, type: Int, from: Origin, method: String, exemptOnly: Boolean): Scan {
        val url = ByteArray(minOf(raw.length, MAX_URL))
        for (i in url.indices) {
            val c = raw[i].code
            url[i] = (if (c in 65..90) c + 32 else if (c > 127) 63 else c).toByte()
        }
        val hostAt = raw.indexOf("://").let { if (it < 0) 0 else it + 3 }
        val req = Request(raw, url, hostAt, minOf(hostAt + host.length, url.size), host, type, from, suffixes.site(host) != from.site, method)
        val out = Scan()
        for (id in from.always) test(id, req, -1, out, exemptOnly)
        var h = OFFSET; var start = -1
        for (i in 0..url.size) {
            val c = if (i < url.size) url[i].toInt() else 0
            if (c in 97..122 || c in 48..57 || c == 37) {
                if (start < 0) start = i
                h = (h xor c) * 0x01000193
            } else if (start >= 0) {
                val slot = h and mask
                for (p in starts[slot] until starts[slot + 1]) test(posts[p], req, start, out, exemptOnly)
                h = OFFSET; start = -1
            }
        }
        return out
    }

    private class Request(
        val raw: String, val url: ByteArray, val hostAt: Int, val hostEnd: Int, val host: String, val type: Int, val from: Origin,
        val third: Boolean, val method: String,
    ) { val hostKeys by lazy(LazyThreadSafetyMode.NONE) { keysOf(host) } }

    private fun test(id: Int, r: Request, tokenStart: Int, out: Scan, exemptOnly: Boolean) {
        val f = flags[id]
        if (exemptOnly) { if (f and (EXCEPTION or DOCUMENT) != (EXCEPTION or DOCUMENT)) return } else {
            if (f and DOCUMENT != 0) return
            if (f and r.type and TYPES == 0) return
        }
        if (f and THIRD != 0 && !r.third) return
        if (f and FIRST != 0 && r.third) return
        // Once decided, more of the same kind can't change anything.
        if (f and EXCEPTION != 0) { if (out.allow >= 0 && f and (REDIRECT_ONLY or DOCUMENT) == 0) return } else if (f and (IMPORTANT or REDIRECT or REDIRECT_ONLY) == 0 && out.block >= 0) return
        if (tokenStart >= 0 && !domainOk(domains[id], r.from.keys)) return
        if (!matches(id, f, r, tokenStart)) return
        if (f and EXTRA != 0) {
            val deny = field(id, 1)
            if (deny != 0 && anyIn(lists, deny + 2, lists[deny], r.hostKeys)) return
            val not = field(id, 2)
            if (not != 0 && not and (1 shl METHODS.indexOf(r.method.lowercase()).let { if (it < 0) METHODS.lastIndex else it }) != 0) return
        }
        when {
            f and DOCUMENT != 0 -> out.exemptPage = true
            f and EXCEPTION != 0 -> if (f and REDIRECT_ONLY != 0) out.noRedirect = true else out.allow = id
            f and REDIRECT_ONLY != 0 -> out.redirectOnly = id
            f and REDIRECT != 0 -> { out.redirect = id; if (f and IMPORTANT != 0) out.important = id }
            f and IMPORTANT != 0 -> out.important = id
            else -> out.block = id
        }
    }

    private fun field(id: Int, n: Int): Int {
        var lo = 0; var hi = extra.size / 4 - 1
        while (lo <= hi) {
            val m = (lo + hi) ushr 1
            val v = extra[m * 4]
            if (v < id) lo = m + 1 else if (v > id) hi = m - 1 else return extra[m * 4 + n]
        }
        return 0
    }

    /** `$domain=a|~b.a`: on a listed site, and not on an excluded one. */
    private fun domainOk(list: Int, keys: IntArray): Boolean {
        if (list == 0) return true
        val inc = lists[list]; val exc = lists[list + 1]
        if (exc > 0 && anyIn(lists, list + 2 + inc, exc, keys)) return false
        return inc == 0 || anyIn(lists, list + 2, inc, keys)
    }

    private fun anyIn(a: IntArray, at: Int, n: Int, keys: IntArray): Boolean {
        for (k in keys) if (FilterPack.find(a, k, at, at + n) >= 0) return true
        return false
    }

    // ---- pattern matching: ^ is a separator or the end, * is anything ----

    private fun matches(id: Int, f: Int, r: Request, tokenStart: Int): Boolean {
        if (f and REGEX != 0) {
            val re = regexes.getOrPut(id) {
                val text = String(pool, patOff[id], patOff[id + 1] - patOff[id], Charsets.UTF_8)
                runCatching { if (f and MATCH_CASE != 0) Regex(text) else Regex(text, RegexOption.IGNORE_CASE) }.getOrDefault(NEVER)
            }
            return re.containsMatchIn(r.raw)
        }
        val p = patOff[id]; val pe = patOff[id + 1]
        if (p == pe) return true
        val u = r.url
        val right = f and RIGHT_ANCHOR != 0
        val ok = when {
            // No wildcard: the token's place in the pattern pins the only possible position.
            f and WILDCARD == 0 && tokenStart >= 0 -> {
                val at = tokenStart - tokenAt[id].code
                at >= 0 && anchored(f, r, at) && literal(p, pe, u, at, right)
            }
            f and HOST_ANCHOR != 0 -> {
                var at = r.hostAt
                var hit = false
                while (at < r.hostEnd) {
                    if (glob(p, pe, u, at, right)) { hit = true; break }
                    while (at < r.hostEnd && u[at] != DOT) at++
                    at++
                }
                hit
            }
            f and LEFT_ANCHOR != 0 -> glob(p, pe, u, 0, right)
            else -> { var hit = false; for (at in 0..u.size) if (glob(p, pe, u, at, right)) { hit = true; break }; hit }
        }
        return ok && (f and MATCH_CASE == 0 || caseMatches(p, pe, r.raw))
    }

    private fun anchored(f: Int, r: Request, at: Int): Boolean = when {
        f and HOST_ANCHOR != 0 -> at == r.hostAt || (at > r.hostAt && at < r.hostEnd && r.url[at - 1] == DOT)
        f and LEFT_ANCHOR != 0 -> at == 0
        else -> true
    }

    private fun literal(p: Int, pe: Int, u: ByteArray, from: Int, right: Boolean): Boolean {
        var i = p; var j = from
        while (i < pe) {
            val c = pool[i]
            if (j >= u.size) return c == CARET && i == pe - 1
            if (c == CARET) { if (!separator(u[j])) return false } else if (lower(c) != u[j]) return false
            i++; j++
        }
        return !right || j == u.size
    }

    private fun glob(p0: Int, pe: Int, u: ByteArray, from: Int, right: Boolean): Boolean {
        var p = p0; var j = from; var starP = -1; var starJ = 0
        while (true) {
            if (p == pe) {
                if (!right || j == u.size) return true
            } else if (pool[p] == STAR) {
                starP = ++p; starJ = j
                continue
            } else if (j < u.size) {
                val c = pool[p]
                if (if (c == CARET) separator(u[j]) else lower(c) == u[j]) { p++; j++; continue }
            } else if (pool[p] == CARET && p == pe - 1) return true
            if (starP < 0 || starJ >= u.size) return false
            p = starP; j = ++starJ
        }
    }

    /** `$match-case` is rare: check the pieces between wildcards against the address as written. */
    private fun caseMatches(p: Int, pe: Int, raw: String): Boolean {
        var at = 0
        for (piece in String(pool, p, pe - p, Charsets.UTF_8).split('*', '^')) {
            if (piece.isEmpty()) continue
            at = raw.indexOf(piece, at)
            if (at < 0) return false
            at += piece.length
        }
        return true
    }

    companion object {
        private const val TYPES = (1 shl 13) - 1
        private const val THIRD = 1 shl 13; private const val FIRST = 1 shl 14; private const val EXCEPTION = 1 shl 15
        private const val IMPORTANT = 1 shl 16; private const val MATCH_CASE = 1 shl 17; private const val REGEX = 1 shl 18
        private const val HOST_ANCHOR = 1 shl 19; private const val LEFT_ANCHOR = 1 shl 20; private const val RIGHT_ANCHOR = 1 shl 21
        private const val WILDCARD = 1 shl 22; private const val DOCUMENT = 1 shl 23; private const val REDIRECT = 1 shl 24
        private const val REDIRECT_ONLY = 1 shl 25; private const val EXTRA = 1 shl 26
        private const val OFFSET = 0x811C9DC5.toInt()
        private const val MAX_URL = 4096
        private const val DOT = '.'.code.toByte(); private const val STAR = '*'.code.toByte(); private const val CARET = '^'.code.toByte()
        private val METHODS = listOf("get", "post", "head", "options", "put", "delete", "patch", "connect", "other")
        private val NEVER = Regex("(?!)")
        private val PASS = Decision(Action.ALLOW)

        private fun lower(b: Byte): Byte = if (b in 65..90) (b + 32).toByte() else b
        private fun separator(b: Byte): Boolean {
            val c = b.toInt()
            return !(c in 97..122 || c in 48..57 || c in 65..90 || c == 95 || c == 45 || c == 46 || c == 37)
        }

        /** The host and its parents, hashed. */
        private fun keysOf(host: String): IntArray {
            val out = ArrayList<Int>(5)
            var at = 0
            while (true) {
                out += FilterPack.fnv32(host, at)
                at = host.indexOf('.', at) + 1
                if (at == 0) return out.toIntArray()
            }
        }
    }
}

/** What to hide on a page and which of its scripts to defuse. */
class PageRules internal constructor(
    private val suffixes: Suffixes,
    private val selOff: IntArray,
    private val selPool: ByteArray,
    private val generic: FilterPack.Table,
    private val always: IntArray,
    private val sites: FilterPack.Table,
    private val noHiding: IntArray,
    private val noGeneric: IntArray,
    private val fixes: FilterPack.Table,
    private val fixOff: IntArray,
    private val fixPool: ByteArray,
) {
    /** One site's rules. [css] goes in at once; [forTokens] adds the rest as matching elements appear. */
    inner class Site internal constructor(host: String) {
        private val keys = suffixes.keys(host)
        private val except = HashSet<Int>()
        private val hidden = keys.any { FilterPack.find(noHiding, it) >= 0 }
        val generic = !hidden && keys.none { FilterPack.find(noGeneric, it) >= 0 }

        val css: String = if (hidden) "" else {
            val own = LinkedHashSet<Int>()
            for (k in keys) sites.each(k) { if (it < 0) except += it and Int.MAX_VALUE else own += it }
            sheet((if (generic) always.asSequence() else emptySequence()) + own)
        }

        /** JSON array of scriptlet calls, `[["set-constant","ads","false"],...]`. */
        val scripts: String = run {
            val on = LinkedHashSet<Int>(); val off = HashSet<Int>()
            for (k in keys) fixes.each(k) { if (it < 0) off += it and Int.MAX_VALUE else on += it }
            if (off.any { fix(it) == "*" }) "[]" else (on - off).joinToString(",", "[", "]") { fix(it) }
        }

        /** CSS for generic rules whose class or id just appeared. [tokens] look like `.ad-slot #banner`. */
        fun forTokens(tokens: String): String {
            if (!generic) return ""
            val found = LinkedHashSet<Int>()
            var at = 0
            while (at < tokens.length) {
                val end = tokens.indexOf(' ', at).let { if (it < 0) tokens.length else it }
                if (end > at) this@PageRules.generic.each(FilterPack.fnv32(tokens, at, end)) { found += it }
                at = end + 1
            }
            return sheet(found.asSequence())
        }

        private fun sheet(ids: Sequence<Int>): String {
            val out = StringBuilder()
            val alone = StringBuilder()
            // One bad selector voids its whole rule, so rules stay short, and :has(), which
            // WebViews before 105 don't know, gets a rule of its own.
            var n = 0
            for (id in ids) {
                if (id in except) continue
                val sel = String(selPool, selOff[id], selOff[id + 1] - selOff[id], Charsets.UTF_8)
                if (":has(" in sel) { alone.append(sel).append(HIDE); continue }
                if (n > 0) out.append(',')
                out.append(sel)
                if (++n == 64) { out.append(HIDE); n = 0 }
            }
            if (n > 0) out.append(HIDE)
            return out.append(alone).toString()
        }
    }

    private val cache = ConcurrentHashMap<String, Site>()

    fun site(host: String): Site = cache[host] ?: Site(host).also { if (cache.size > 100) cache.clear(); cache[host] = it }

    private fun fix(id: Int) = String(fixPool, fixOff[id], fixOff[id + 1] - fixOff[id], Charsets.UTF_8)

    private companion object { const val HIDE = "{display:none!important}\n" }
}
