package io.github.keshavgehlot.nullroute.browser

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import io.github.keshavgehlot.nullroute.NullRouteApp
import io.github.keshavgehlot.nullroute.core.DomainMatcher
import io.github.keshavgehlot.nullroute.core.FilterPack
import io.github.keshavgehlot.nullroute.core.ReputationChecker
import io.github.keshavgehlot.nullroute.core.ReqType
import io.github.keshavgehlot.nullroute.core.RequestRules
import io.github.keshavgehlot.nullroute.core.Verdict
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * Everything that decides what a page may load, shared by all tabs: the host blocklist the VPN
 * uses, the compiled browser rules, the phishing list, and the script that runs in every page.
 */
class Shields(private val app: NullRouteApp, private val sites: Sites) {
    /** What applies to one page. Read from network threads, so it never changes once made. */
    data class Policy(val shields: Boolean, /** Allowed here by the user. */ val popups: Boolean, val farble: Boolean, val youtube: Boolean, val nags: Boolean) {
        companion object { val DEFAULT = Policy(shields = true, popups = false, farble = false, youtube = true, nags = true) }
    }

    @Volatile private var pack: FilterPack? = null
    @Volatile private var hosts: DomainMatcher? = null
    @Volatile private var threats: ReputationChecker? = null

    /** Hosts that only answer plain HTTP, learned this session. */
    val plainHttp: MutableSet<String> = ConcurrentHashMap.newKeySet()
    /** Hosts whose bad certificate you chose to accept, this session only. */
    val trustedAnyway: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val once: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Opens once the rules are in memory. Until then the first page's requests wait rather than slip through. */
    private val ready = CountDownLatch(1)
    private fun await() { if (ready.count > 0) ready.await(4, TimeUnit.SECONDS) }

    suspend fun load() = withContext(Dispatchers.IO) {
        val at = System.nanoTime()
        fun CoroutineScope.part(what: String, read: suspend () -> Unit) = launch {
            runCatching { read() }.onFailure { Log.e(TAG, "$what not loaded", it) }
            Log.i(TAG, "$what after ${(System.nanoTime() - at) / 1_000_000} ms")
        }
        coroutineScope {
            part("host list") { hosts = app.lists.matcher() }
            part("page rules") { if (pack == null) pack = app.lists.rules() }
            part("phishing list") { threats = if (app.settings.current.reputation) app.lists.reputationChecker() else null }
        }
        ready.countDown()
    }

    /** After a list update: drop the old rules and read the new ones. */
    suspend fun reload() { pack = null; load() }

    fun site(host: String): String = pack?.suffixes?.site(host) ?: host.split('.').takeLast(2).joinToString(".")

    /** "node.js" and "etc.passwd" look like addresses, but js and passwd aren't top-level domains. */
    fun couldBeHost(host: String): Boolean {
        val s = pack?.suffixes?.takeIf { it.loaded } ?: return true
        return host.last().isDigit() || host == "localhost" || host.endsWith(".local") || host.endsWith(".lan") || s.isPublic(host.substringAfterLast('.'))
    }

    fun policy(site: String): Policy {
        val s = app.settings.current
        val f = sites.flags(site)
        val on = f and Sites.SHIELDS_OFF == 0
        return Policy(
            shields = on, popups = f and Sites.POPUPS_OK != 0,
            farble = on && s.farbling && f and Sites.FINGERPRINT_OK == 0, youtube = on && s.youtubeShield, nags = on,
        )
    }

    // ---- whole sites -----------------------------------------------------------------------

    fun isAdHost(host: String): Boolean = hosts?.verdict(host)?.blocked == true

    fun isPopupAd(url: String, from: String): Boolean {
        val rules = pack?.requests ?: return false
        if (hosts?.verdict(hostOf(url)) == Verdict.ALLOWED_BY_USER) return false
        return rules.decide(url, hostOf(url), ReqType.POPUP or ReqType.PAGE, rules.origin(from), listed = false).action != RequestRules.Action.ALLOW
    }

    fun allowOnce(host: String) { once += host }
    fun allowedOnce(host: String) = host in once

    /** Sign-in and payment pages open in their own window for a reason. */
    fun opensWindows(host: String) = SIGN_IN.any { host == it || host.endsWith(".$it") }

    /** The listed name if this host is on a phishing or malware feed. May wait for one small download. */
    fun threat(host: String): String? {
        await()
        val t = threats ?: return null
        if (host in once || hosts?.verdict(host) == Verdict.ALLOWED_BY_USER || !t.hasLocalHit(host)) return null
        return (t.check(host) as? ReputationChecker.Result.Listed)?.expression
    }

    fun online(): Boolean {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        return cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    // ---- single requests -------------------------------------------------------------------

    /** The answer to give instead of going to the network, or null to let the request through. */
    fun intercept(url: String, request: WebResourceRequest, page: String, policy: Policy): WebResourceResponse? {
        if (!policy.shields || !url.startsWith("http")) return null
        await()
        val headers = request.requestHeaders
        // The frame that asks. Referer is at least its origin; without one, the tab's own page.
        val from = hostOf(headers["Referer"] ?: page).ifEmpty { hostOf(page) }
        val type = typeOf(url, headers)
        val decision = decide(url, from, type, request.method ?: "GET", page) ?: return null
        val standIn = decision.standIn ?: standInFor(url)
        return if (standIn != null) file(standIn, headers) else empty(type, headers)
    }

    private fun decide(url: String, from: String, type: Int, method: String, page: String): RequestRules.Decision? {
        val host = hostOf(url)
        if (host.isEmpty()) return null
        val verdict = hosts?.verdict(host) ?: return null
        if (verdict == Verdict.ALLOWED_BY_USER) return null
        if (verdict == Verdict.BLOCKED_BY_USER) return HOST_BLOCK
        val rules = pack?.requests ?: return HOST_BLOCK.takeIf { verdict.blocked }
        val d = rules.decide(url, host, type, rules.origin(from), listed = verdict.blocked, method = method)
        if (d.action == RequestRules.Action.ALLOW) return null
        // "@@||site^$document" in a list: this whole page is meant to be left alone.
        return d.takeUnless { rules.pageExempt(page, hostOf(page)) }
    }

    private fun typeOf(url: String, headers: Map<String, String>): Int {
        headers["Sec-Fetch-Dest"]?.let { d -> DEST[d]?.let { return it } }
        val accept = headers["Accept"].orEmpty()
        if (accept.startsWith("image/")) return ReqType.IMAGE
        if (accept.startsWith("text/css")) return ReqType.STYLE
        if (accept.startsWith("text/html")) return ReqType.FRAME
        val end = url.indexOfAny(charArrayOf('?', '#')).let { if (it < 0) url.length else it }
        val dot = url.lastIndexOf('.', end - 1)
        return EXTENSION[if (dot > 0 && end - dot in 2..6) url.substring(dot + 1, end).lowercase() else ""]
            ?: (ReqType.SCRIPT or ReqType.XHR or ReqType.PING or ReqType.OTHER) // "*/*" says nothing; any of these could be meant
    }

    // ---- page script -----------------------------------------------------------------------

    private val bridgeName = "n" + Random.nextLong().toULong().toString(36)

    private val script: String by lazy {
        fun asset(name: String) = app.assets.open(name).bufferedReader().use { it.readText() }
        val library = asset("lists/web/library.js").replace("/* __UBO__ */", asset("lists/web/ubo.js"))
        asset("web/page.js").replace("__BRIDGE__", bridgeName)
            .replace("/* __LIBRARY__ */", library)
            .replace("/* __FARBLE__ */", asset("lists/web/farble.js"))
            .replace("/* __YOUTUBE__ */", asset("lists/web/youtube-shield.js"))
            .replace("/* __ANTINAG__ */", asset("web/antinag.js"))
    }

    private val early = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)

    fun attach(web: WebView, policy: () -> Policy, count: (String) -> Unit, popups: () -> Int) {
        web.addJavascriptInterface(Bridge(policy, count, popups), bridgeName)
        if (early) WebViewCompat.addDocumentStartJavaScript(web, script, setOf("*"))
    }

    /** Very old WebViews can't run a script before the page; a little late is better than never. */
    fun started(web: WebView, url: String) { if (!early && url.startsWith("http")) web.evaluateJavascript(script, null) }

    /**
     * The only thing a page's world could ever reach, and page.js deletes the reference before the
     * page runs. It answers questions about public filter lists and holds nothing private.
     */
    @Suppress("unused")
    inner class Bridge(private val policy: () -> Policy, private val count: (String) -> Unit, private val popups: () -> Int) {
        @JavascriptInterface
        fun rules(url: String?): String {
            await()
            val p = policy()
            val host = hostOf(url.orEmpty())
            if (!p.shields || host.isEmpty() || hosts?.verdict(host) == Verdict.ALLOWED_BY_USER) return "null"
            val site = pack?.pages?.site(host)
            val youtube = p.youtube && YOUTUBE.containsMatchIn(host)
            return "{\"css\":${JSONObject.quote(site?.css.orEmpty())},\"calls\":${site?.scripts ?: "[]"}," +
                "\"generic\":${site?.generic == true},\"farble\":${p.farble},\"youtube\":$youtube,\"nags\":${p.nags},\"noPopups\":${!p.popups}}"
        }

        @JavascriptInterface
        fun hide(url: String?, tokens: String?): String =
            if (tokens == null || tokens.length > 500_000) "" else pack?.pages?.site(hostOf(url.orEmpty()))?.forTokens(tokens).orEmpty()

        @JavascriptInterface
        fun blocks(page: String?, url: String?, type: Int): Boolean =
            policy().shields && url != null && decide(url, hostOf(page.orEmpty()), type, "GET", page.orEmpty()) != null

        @JavascriptInterface
        fun count(url: String?) = count.invoke(hostOf(url.orEmpty()))

        @JavascriptInterface
        fun popups(): Int = popups.invoke()
    }

    /** Requests a site's service worker makes on its own belong to no tab. Every profile has its own workers. */
    fun guard(workers: ServiceWorkerController) {
        runCatching {
            workers.setServiceWorkerClient(object : ServiceWorkerClient() {
                override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? {
                    val page = request.requestHeaders["Referer"] ?: request.requestHeaders["Origin"] ?: return null
                    return intercept(request.url.toString(), request, page, policy(site(hostOf(page))))
                }
            })
        }
    }

    // ---- stand-ins -------------------------------------------------------------------------

    /** Ad loaders that sites and players probe for. Answering with a harmless copy keeps both working. */
    private fun standInFor(url: String): String? {
        val at = url.indexOf("://") + 3
        return LOADERS.firstOrNull { url.startsWith(it.first, at) }?.second
    }

    private fun file(name: String, headers: Map<String, String>): WebResourceResponse {
        val body = runCatching { app.assets.open(if ('/' in name) "web/$name" else "web/standins/$name").use { it.readBytes() } }.getOrDefault(ByteArray(0))
        return answer(MIME[name.substringAfterLast('.')] ?: "text/plain", body, headers)
    }

    companion object {
        const val HTML = ReqType.FRAME
        private const val TAG = "NullRoute"
        private val HOST_BLOCK = RequestRules.Decision(RequestRules.Action.BLOCK)
        private val YOUTUBE = Regex("""(^|\.)(youtube\.com|youtube-nocookie\.com|youtu\.be)$""")
        private val SIGN_IN = listOf(
            "accounts.google.com", "appleid.apple.com", "login.microsoftonline.com", "login.live.com", "github.com", "gitlab.com",
            "facebook.com", "x.com", "twitter.com", "linkedin.com", "discord.com", "auth0.com", "okta.com",
            "paypal.com", "stripe.com", "razorpay.com", "payu.in", "paytm.com", "phonepe.com",
        )
        private val LOADERS = listOf(
            "pagead2.googlesyndication.com/pagead/js/adsbygoogle.js" to "surrogates/adsbygoogle.js",
            "securepubads.g.doubleclick.net/tag/js/gpt.js" to "surrogates/gpt.js",
            "www.googletagservices.com/tag/js/gpt.js" to "surrogates/gpt.js",
            "imasdk.googleapis.com/js/sdkloader/ima3" to "surrogates/ima3.js",
            "www.googletagmanager.com/gtm.js" to "googletagmanager_gtm.js",
            "www.googletagmanager.com/gtag/js" to "noop.js",
            "www.google-analytics.com/analytics.js" to "google-analytics_analytics.js",
            "c.amazon-adsystem.com/aax2/apstag.js" to "amazon_apstag.js",
        )
        private val DEST = mapOf(
            "script" to ReqType.SCRIPT, "worker" to ReqType.SCRIPT, "sharedworker" to ReqType.SCRIPT, "image" to ReqType.IMAGE, "style" to ReqType.STYLE,
            "iframe" to ReqType.FRAME, "frame" to ReqType.FRAME, "font" to ReqType.FONT, "video" to ReqType.MEDIA, "audio" to ReqType.MEDIA,
            "track" to ReqType.OTHER, "object" to ReqType.OBJECT, "embed" to ReqType.OBJECT, "empty" to (ReqType.XHR or ReqType.PING),
        )
        private val EXTENSION: Map<String, Int> = buildMap {
            listOf("js", "mjs").forEach { put(it, ReqType.SCRIPT) }
            put("css", ReqType.STYLE)
            listOf("woff", "woff2", "ttf", "otf").forEach { put(it, ReqType.FONT) }
            listOf("png", "jpg", "jpeg", "gif", "webp", "avif", "svg", "ico").forEach { put(it, ReqType.IMAGE) }
            listOf("mp4", "webm", "mp3", "m4a", "ogg", "ts", "m4s").forEach { put(it, ReqType.MEDIA or ReqType.XHR) }
            listOf("m3u8", "mpd", "json", "xml", "vtt").forEach { put(it, ReqType.XHR or ReqType.MEDIA) }
        }
        private val MIME = mapOf(
            "js" to "application/javascript", "css" to "text/css", "html" to "text/html", "json" to "application/json", "xml" to "application/xml",
            "gif" to "image/gif", "png" to "image/png", "mp3" to "audio/mpeg", "mp4" to "video/mp4",
        )
        private val PIXEL = byteArrayOf(
            71, 73, 70, 56, 57, 97, 1, 0, 1, 0, -128, 0, 0, 0, 0, 0, -1, -1, -1, 33, -7, 4, 1, 0, 0, 0, 0, 44, 0, 0, 0, 0, 1, 0, 1, 0, 0, 2, 1, 68, 0, 59,
        )

        /**
         * A successful but empty answer. A failed one would tell the page it was blocked, and is what
         * most ad-blocker detectors look for.
         */
        fun empty(type: Int, headers: Map<String, String> = emptyMap()): WebResourceResponse = when {
            type == ReqType.IMAGE -> answer("image/gif", PIXEL, headers)
            type == ReqType.FRAME -> answer("text/html", ByteArray(0), headers)
            type == ReqType.STYLE -> answer("text/css", ByteArray(0), headers)
            type and ReqType.SCRIPT != 0 -> answer("application/javascript", ByteArray(0), headers)
            else -> answer("text/plain", ByteArray(0), headers)
        }

        private fun answer(mime: String, body: ByteArray, headers: Map<String, String>): WebResourceResponse {
            val origin = headers["Origin"]
            val reply = mutableMapOf("Access-Control-Allow-Origin" to (origin ?: "*"), "Cache-Control" to "no-store")
            if (origin != null) reply["Access-Control-Allow-Credentials"] = "true"
            return WebResourceResponse(mime, "utf-8", 200, "OK", reply, ByteArrayInputStream(body))
        }
    }
}
