package io.github.keshavgehlot.nullroute.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.Message
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.HttpAuthHandler
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.webkit.UserAgentMetadata
import androidx.webkit.CustomHeader
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import io.github.keshavgehlot.nullroute.data.PrivacyUrls
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/** One live page: a WebView with NullRoute's blocking, pop-up and privacy rules wired in. */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
class PageView(context: Context, private val browser: Browser, val tab: Tab) : WebView(context) {
    private val app get() = browser.app
    private val shields get() = browser.shields
    private val ui = Handler(Looper.getMainLooper())

    /** The page being shown or loaded, readable from the network threads. */
    @Volatile private var main = ""
    @Volatile private var policy = Shields.Policy.DEFAULT
    @Volatile private var hostile = false

    private var loadedAt = 0L

    /** Stopped requests that aren't shown yet, by host. Every page load gets a fresh one. */
    @Volatile private var hits = ConcurrentHashMap<String, Int>()
    private val waiting = AtomicBoolean()
    /** When the page being fetched was asked for; 0 once it has taken over the tab. */
    @Volatile private var arriving = 0L

    private var upgradedFrom = ""
    private var dialogs = 0
    var onScroll: ((dy: Int) -> Unit)? = null
    var onPull: ((Float, Boolean) -> Unit)? = null

    init {
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        if (tab.private) browser.usePrivateProfile(this)
        // Global Privacy Control belongs on every request, not only on the page itself. Names starting
        // with "Sec-" are the only ones that can be added without setting off CORS checks.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) && WebViewFeature.isFeatureSupported(WebViewFeature.CUSTOM_REQUEST_HEADERS)) runCatching {
            val profile = WebViewCompat.getProfile(this)
            if (!profile.hasCustomHeader("Sec-GPC")) profile.addCustomHeader(CustomHeader("Sec-GPC", "1", setOf("*")))
        }
        with(settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            mediaPlaybackRequiresUserGesture = true
            builtInZoomControls = true
            displayZoomControls = false
            // window.open() only works through onCreateWindow below, where it can be judged.
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            setGeolocationEnabled(false)
            if (tab.private) cacheMode = WebSettings.LOAD_NO_CACHE.takeIf { !WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) } ?: WebSettings.LOAD_DEFAULT
        }
        // Google Safe Browsing, WebView's own check, on top of NullRoute's list. One switch for both.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE)) WebSettingsCompat.setSafeBrowsingEnabled(settings, app.settings.current.reputation)
        applyMode(false)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
        shields.attach(this, { policy }, ::countScript, ::popupsBlocked)
        webViewClient = Client()
        webChromeClient = Chrome()
        setDownloadListener { url, agent, disposition, mime, length ->
            val name = URLUtil.guessFileName(url, disposition, mime)
            val from = hostOf(main)
            stay()
            val nothingElse = copyBackForwardList().size == 0
            ui.post {
                if (nothingElse) browser.leave(tab)
                browser.download = DownloadAsk(url, name, mime, length, agent, from)
            }
        }
        setOnLongClickListener { longPress() }
        isFocusableInTouchMode = true
    }

    // ---- loading ---------------------------------------------------------------------------

    fun open(raw: String) {
        val url = clean(raw)
        begin(url)
        val h = hostOf(url)
        if (policy.shields && !shields.allowedOnce(h) && shields.isAdHost(h)) {
            tab.notice = Notice.Blocked(url, h, threat = false)
            return
        }
        loadUrl(url, if (policy.shields) GPC else emptyMap())
    }

    fun stop() { stopLoading(); stay() }

    /** What was being fetched won't replace the page after all, so its requests count as this page's again. */
    private fun stay() {
        arriving = 0
        url?.let(::begin)
    }

    /** Takes over from the stand-in client that held a new window back (see onCreateWindow). */
    internal fun ready(url: String) { webViewClient = Client(); begin(url) }

    private fun begin(url: String) {
        main = url
        val site = shields.site(hostOf(url))
        policy = shields.policy(site)
        settings.javaScriptEnabled = !browser.sites.has(site, Sites.NO_SCRIPTS)
        val desktop = browser.sites.has(site, Sites.DESKTOP)
        if (desktop != tab.desktop) { tab.desktop = desktop; applyMode(desktop) }
    }

    /** HTTPS instead of HTTP, without click IDs. */
    private fun clean(raw: String): String {
        var url = raw
        val s = app.settings.current
        if (s.httpsOnly && url.startsWith("http://", true) && hostOf(url) !in shields.plainHttp) {
            val up = PrivacyUrls.upgradeToHttps(url)
            if (up != url) { upgradedFrom = hostOf(url); url = up }
        }
        if (s.stripTrackingParams) {
            val (stripped, n) = PrivacyUrls.stripTrackingParams(url)
            if (n > 0) { tab.cleaned += n; url = stripped }
        }
        return url
    }

    fun applyMode(desktop: Boolean) {
        val chrome = CHROME.find(MOBILE_AGENT ?: WebSettings.getDefaultUserAgent(context).also { MOBILE_AGENT = it })?.value ?: "Chrome/130.0.0.0"
        // "; wv" and "Version/4.0" mark an in-app WebView, which many sites (Google sign-in too) refuse.
        settings.userAgentString =
            if (desktop) "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) $chrome Safari/537.36"
            else "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) $chrome Mobile Safari/537.36"
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) runCatching {
            val major = chrome.substringAfter('/').substringBefore('.')
            val full = chrome.substringAfter('/')
            fun brand(name: String, m: String, f: String) = UserAgentMetadata.BrandVersion.Builder().setBrand(name).setMajorVersion(m).setFullVersion(f).build()
            WebSettingsCompat.setUserAgentMetadata(
                settings,
                UserAgentMetadata.Builder()
                    .setBrandVersionList(listOf(brand("Chromium", major, full), brand("Not;A=Brand", "24", "24.0.0.0")))
                    .setFullVersion(full).setPlatform(if (desktop) "Linux" else "Android").setMobile(!desktop).setModel("").build(),
            )
        }
    }

    // ---- counting --------------------------------------------------------------------------

    private fun count(host: String) {
        hits.merge(host, 1) { a, b -> a + b }
        if (waiting.compareAndSet(false, true)) ui.postDelayed(::flush, 120)
    }

    /** Called from page scripts for things only they can see, such as a WebSocket. */
    private fun countScript(host: String) = count(host)

    private fun flush() {
        // A page's first requests come in before WebView reports that it has started; they aren't the old page's.
        if (arriving != 0L && SystemClock.uptimeMillis() - arriving < 10_000) { ui.postDelayed(::flush, 150); return }
        waiting.set(false)
        show(hits)
    }

    private fun show(stopped: ConcurrentHashMap<String, Int>) {
        var n = 0
        for (h in stopped.keys.toList()) {
            val c = stopped.remove(h) ?: continue
            tab.hosts[h] = (tab.hosts[h] ?: 0) + c
            n += c
        }
        if (n == 0) return
        tab.blocked += n
        app.counter.add(n.toLong())
    }

    private fun popupsBlocked() = tab.popups

    private fun blockedPopup(url: String) {
        tab.popups++
        hostile = true
        app.counter.add(1)
        val h = hostOf(url).removePrefix("www.")
        // One offer per page. After that the counter is enough; nagging is what pop-ups do.
        if (tab.popups == 1 && h.isNotEmpty()) browser.snack = Snack("Blocked a pop-up from $h", "Open") {
            shields.allowOnce(hostOf(url)); browser.newTab(url, tab.private, after = tab)
        }
    }

    // ---- requests --------------------------------------------------------------------------

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val url = request.url.toString()
            if (request.isForMainFrame) {
                main = url
                policy = shields.policy(shields.site(hostOf(url)))
                val old = hits
                hits = ConcurrentHashMap()
                arriving = SystemClock.uptimeMillis()
                ui.post { show(old) }
                val threat = shields.threat(hostOf(url)) ?: return null
                ui.post { stopLoading(); tab.url = url; tab.notice = Notice.Blocked(url, threat, threat = true) }
                return Shields.empty(Shields.HTML)
            }
            return shields.intercept(url, request, main, policy)?.also { count(hostOf(url)) }
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            val scheme = request.url.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") {
                if (scheme == "about" || scheme == "blob") return false
                if (scheme == "data") return request.isForMainFrame // fine inside a page, but as an address it's only good for fakes
                if (request.isForMainFrame) external(url, request.hasGesture())
                return true
            }
            if (!request.isForMainFrame) return false
            val h = hostOf(url)
            val from = hostOf(main)
            if (policy.shields && !shields.allowedOnce(h) && shields.site(h) != shields.site(from)) {
                val tapped = tappedLink()
                val chosen = request.hasGesture() && tapped != null && sameTarget(tapped, url)
                if (shields.isAdHost(h) || shields.isPopupAd(url, from)) {
                    if (chosen) tab.notice = Notice.Blocked(url, h, threat = false) else blockedPopup(url)
                    return true
                }
                // A page that already threw a pop-up doesn't get to send the tab elsewhere on its own.
                if (hostile && !chosen && !request.isRedirect && SystemClock.uptimeMillis() - loadedAt > 1500) {
                    blockedPopup(url)
                    return true
                }
            }
            // http -> https -> http again: the site insists, so stop upgrading instead of looping.
            if (url.startsWith("http://") && request.isRedirect && h == upgradedFrom) { shields.plainHttp += h; return false }
            val better = clean(url)
            if (better != url) { begin(better); loadUrl(better, if (policy.shields) GPC else emptyMap()); return true }
            begin(url)
            return false
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            if (url == "about:blank") return
            begin(url)
            arriving = 0; hostile = false; dialogs = 0; loadedAt = Long.MAX_VALUE
            browser.resetCounters(tab)
            tab.notice = null
            tab.url = url
            tab.title = ""
            tab.barColor = null
            tab.progress = 5
            val h = hostOf(url)
            val site = this@PageView
            browser.io { browser.history.icon(h)?.asImageBitmap().let { i -> ui.post { if (hostOf(site.main) == h) tab.icon = i } } }
            shields.started(view, url)
        }

        override fun onPageFinished(view: WebView, url: String) {
            loadedAt = SystemClock.uptimeMillis()
            if (url == "about:blank") return
            tab.progress = 100
            history()
            evaluateJavascript(BAR_COLOR) { tab.barColor = parseColor(it) }
            browser.save()
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            if (url == "about:blank") return
            main = url
            tab.url = url
            history()
            if (!isReload && !tab.private) { val t = tab.title; browser.io { browser.history.visit(url, t) } }
        }

        private fun history() { tab.canBack = canGoBack(); tab.canForward = canGoForward() }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            val url = request.url.toString()
            val h = hostOf(url)
            tab.progress = 100
            if (h == upgradedFrom && url.startsWith("https://") && error.errorCode in PLAIN_HTTP_ONLY) {
                tab.notice = Notice.NotEncrypted("http://" + url.removePrefix("https://"), h)
                return
            }
            if (tab.notice != null || error.description?.contains("ERR_ABORTED") == true) return
            tab.url = url
            tab.notice = Notice.Failed(url, offline = !shields.online(), detail = error.description?.toString().orEmpty())
        }

        /** The server's own sign-in, as routers and lab machines have. Never for something embedded in the page. */
        override fun onReceivedHttpAuthRequest(view: WebView, handler: HttpAuthHandler, host: String, realm: String?) {
            if (host != hostOf(main) || browser.activeId != tab.id) return handler.cancel()
            browser.signIn = SignIn(host, main.startsWith("https://")) { name, password ->
                browser.signIn = null
                if (name == null) handler.cancel() else handler.proceed(name, password)
            }
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            val h = hostOf(error.url.orEmpty())
            if (h.isNotEmpty() && h in shields.trustedAnyway) return handler.proceed()
            handler.cancel()
            // A bad certificate on an embedded resource just loses that resource; only the page itself gets a warning.
            if (h.isEmpty() || h != hostOf(main)) return
            tab.url = main
            tab.progress = 100
            tab.notice = Notice.Unsafe(
                main, h,
                when (error.primaryError) {
                    SslError.SSL_EXPIRED -> "Its security certificate has expired."
                    SslError.SSL_NOTYETVALID, SslError.SSL_DATE_INVALID -> "Its certificate isn't valid right now. Check that your phone's date is correct."
                    SslError.SSL_IDMISMATCH -> "Its certificate belongs to a different site."
                    SslError.SSL_UNTRUSTED -> "Its certificate wasn't issued by anyone your phone trusts."
                    else -> "Its security certificate can't be verified."
                },
            )
        }

        /** Android killed the page to free memory, or it crashed. Keep the tab and load it again when it's shown. */
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            val shown = browser.activeId == tab.id
            if (detail.didCrash()) app.note("page_crash", "A page crashed the WebView renderer")
            (parent as? ViewGroup)?.removeView(this@PageView)
            tab.page = null
            tab.progress = 100
            destroy()
            if (shown) {
                if (detail.didCrash()) tab.notice = Notice.Failed(tab.url, offline = false, detail = "The page crashed.") else browser.load(tab, tab.url)
            }
            return true
        }
    }

    /** tel:, mailto:, intent: and the like. Never on a page's own initiative. */
    private fun external(url: String, gesture: Boolean) {
        val intent = runCatching {
            if (url.startsWith("intent:")) Intent.parseUri(url, Intent.URI_INTENT_SCHEME) else Intent(Intent.ACTION_VIEW, Uri.parse(url))
        }.getOrNull() ?: return
        val web = intent.getStringExtra("browser_fallback_url")?.takeIf { it.startsWith("http") }
        if (!gesture || hostile) { if (policy.shields) blockedPopup(web ?: ""); return }
        // A page may name an app and an address, nothing more.
        intent.apply { addCategory(Intent.CATEGORY_BROWSABLE); component = null; selector = null; addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
        val scheme = intent.data?.scheme ?: "another"
        browser.snack = Snack(
            when (scheme) { "tel" -> "Call this number?"; "mailto" -> "Write an email?"; else -> "Open in another app?" }, "Open",
        ) {
            if (browser.host?.open(intent) != true) {
                if (web != null) browser.load(tab, web) else browser.snack = Snack("No app on this phone opens that link")
            }
        }
    }

    private fun tappedLink(): String? = hitTestResult.let {
        if (it.type == HitTestResult.SRC_ANCHOR_TYPE || it.type == HitTestResult.SRC_IMAGE_ANCHOR_TYPE) it.extra else null
    }

    private fun sameTarget(link: String, url: String) = link == url || shields.site(hostOf(link)) == shields.site(hostOf(url))

    private fun longPress(): Boolean {
        val hit = hitTestResult
        val image = hit.extra.takeIf { hit.type == HitTestResult.IMAGE_TYPE || hit.type == HitTestResult.SRC_IMAGE_ANCHOR_TYPE }
        if (image == null && hit.type != HitTestResult.SRC_ANCHOR_TYPE) return false
        val reply = Handler(Looper.getMainLooper()) { m ->
            val href = m.data.getString("url")
            val text = m.data.getString("title")?.trim().orEmpty()
            browser.linkMenu = LinkMenu(href?.takeIf { it.startsWith("http") }, image?.takeIf { it.startsWith("http") }, text)
            true
        }
        requestFocusNodeHref(reply.obtainMessage())
        return true
    }

    // ---- windows, dialogs, media -----------------------------------------------------------

    private inner class Chrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) { if (tab.notice == null) tab.progress = newProgress }

        override fun onReceivedTitle(view: WebView, title: String?) {
            if (title.isNullOrBlank() || title == "about:blank" || tab.notice != null) return
            tab.title = title
            val url = tab.url
            if (!tab.private) browser.io { browser.history.title(url, title) }
        }

        override fun onReceivedIcon(view: WebView, icon: Bitmap?) {
            if (icon == null || icon.width < 16) return
            val small = if (icon.width > 96) icon.scale(96, 96) else icon
            tab.icon = small.asImageBitmap()
            val h = hostOf(tab.url)
            if (!tab.private) browser.io { browser.history.saveIcon(h, small) }
        }

        /**
         * A page wants a new window. A link you tapped gets a tab. Anything else is judged by where it
         * goes, which is only known once the new page starts to navigate, so it waits out of sight.
         */
        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            val guard = policy.shields && !policy.popups
            if (guard && !isUserGesture) { blockedPopup(""); return false }
            val link = tappedLink()
            val from = hostOf(main)
            val next = browser.reserve(tab.private)
            val page = PageView(browser.webContext, browser, next)
            var settled = false
            fun settle(url: String): Boolean {
                if (settled) return false
                settled = true
                val h = hostOf(url)
                val ad = guard && !shields.allowedOnce(h) && (shields.isAdHost(h) || shields.isPopupAd(url, from))
                val wanted = !guard || (link != null && sameTarget(link, url)) || shields.site(h) == shields.site(from) || shields.opensWindows(h)
                if (ad || !wanted) {
                    ui.post { page.stopLoading(); page.destroy() }
                    blockedPopup(url)
                    return true
                }
                browser.adopt(page, next, url, after = tab)
                return false
            }
            page.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                    val url = r.url.toString()
                    if (url.startsWith("about:")) return false
                    return settle(url)
                }
                override fun onPageStarted(v: WebView, url: String, favicon: Bitmap?) { if (!url.startsWith("about:")) settle(url) }
                override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean { settled = true; page.destroy(); return true }
            }
            // A window that never goes anywhere is either being written to by the page, or bait.
            ui.postDelayed({ if (!settled) { settled = true; if (guard) { page.destroy(); blockedPopup("") } else browser.adopt(page, next, main, after = tab) } }, 8000)
            (resultMsg.obj as WebView.WebViewTransport).webView = page
            resultMsg.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView) { browser.tabs.firstOrNull { it.page === window }?.let(browser::close) }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            browser.exitFullscreen = { callback.onCustomViewHidden() }
            browser.fullscreen = view
        }

        override fun onHideCustomView() { browser.fullscreen = null; browser.exitFullscreen = null }

        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean =
            browser.host?.chooseFiles(params, callback) ?: false

        // Sites can't use the camera, microphone or location here, and aren't told why. Films and music with
        // copy protection need an ID made for this one site, which is yours to give.
        override fun onPermissionRequest(request: PermissionRequest) {
            val protected = arrayOf(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID)
            val site = shields.site(hostOf(request.origin.toString()))
            when {
                protected[0] !in request.resources -> request.deny()
                browser.sites.has(site, Sites.PROTECTED_OK) -> request.grant(protected)
                browser.activeId != tab.id -> request.deny()
                else -> browser.snack = Snack("$site wants to play copy-protected video or music", "Allow", seconds = 30) {
                    browser.sites.set(site, Sites.PROTECTED_OK, true, tab.private)
                    request.grant(protected)
                }
            }
        }
        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) = callback.invoke(origin, false, false)

        override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult) = ask(url, message, null, false, result)
        override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult) = ask(url, message, null, true, result)
        override fun onJsPrompt(view: WebView, url: String, message: String, default: String?, result: JsPromptResult) = ask(url, message, default.orEmpty(), true, result)
        /** "Are you sure you want to leave?" is how scam pages hold on to people. Leaving always works. */
        override fun onJsBeforeUnload(view: WebView, url: String, message: String, result: JsResult): Boolean { result.confirm(); return true }

        private fun ask(url: String, message: String, default: String?, confirm: Boolean, result: JsResult): Boolean {
            if (dialogs < 0 || browser.activeId != tab.id) { result.cancel(); return true }
            dialogs++
            browser.dialog = PageDialog(hostOf(url).removePrefix("www."), message, default, confirm, repeat = dialogs > 1) { ok, text, mute ->
                browser.dialog = null
                if (mute) dialogs = -1
                if (!ok) result.cancel() else if (result is JsPromptResult) result.confirm(text.orEmpty()) else result.confirm()
            }
            return true
        }
    }

    // ---- touch and scroll ------------------------------------------------------------------

    private var downY = 0f
    private var pull = 0f
    private var atTop = false

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        onScroll?.invoke(t - oldt)
    }

    /** True only when the page itself had nothing left to scroll, so maps and carousels keep their drags. */
    override fun onOverScrolled(scrollX: Int, scrollY: Int, clampedX: Boolean, clampedY: Boolean) {
        if (clampedY && scrollY == 0) atTop = true
        super.onOverScrolled(scrollX, scrollY, clampedX, clampedY)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downY = event.y; pull = 0f; atTop = false }
            MotionEvent.ACTION_MOVE -> if (atTop && scrollY == 0 && event.pointerCount == 1) {
                if (pull == 0f) downY = event.y
                pull = (event.y - downY).coerceAtLeast(0.001f)
                onPull?.invoke(pull, false)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (pull > 0f) {
                onPull?.invoke(if (event.actionMasked == MotionEvent.ACTION_UP) pull else 0f, true)
                pull = 0f; atTop = false
            }
        }
        return super.onTouchEvent(event)
    }

    /** A small picture of what is on screen, for the tab overview. */
    fun snapshot(done: () -> Unit) {
        val window = ((context as? MutableContextWrapper)?.baseContext as? Activity)?.window
        if (window == null || !isAttachedToWindow || width == 0 || height == 0 || visibility != View.VISIBLE) return done()
        val at = IntArray(2).also { getLocationInWindow(it) }
        val h = (width * 1.25f).toInt().coerceAtMost(height)
        val shot = createBitmap(360, 360 * h / width)
        runCatching {
            PixelCopy.request(window, Rect(at[0], at[1], at[0] + width, at[1] + h), shot, { r ->
                if (r == PixelCopy.SUCCESS) browser.preview(tab, shot)
                done()
            }, ui)
        }.onFailure { done() }
    }

    companion object {
        /** Global Privacy Control: a legally recognised "don't sell or share my data" in several places. */
        private val GPC = mapOf("Sec-GPC" to "1", "DNT" to "1")
        private var MOBILE_AGENT: String? = null
        private val CHROME = Regex("""Chrome/\d+[\d.]*""")
        private val PLAIN_HTTP_ONLY = setOf(
            WebViewClient.ERROR_CONNECT, WebViewClient.ERROR_FAILED_SSL_HANDSHAKE, WebViewClient.ERROR_TIMEOUT, WebViewClient.ERROR_UNKNOWN, WebViewClient.ERROR_IO,
        )
        private const val BAR_COLOR = "(function(){var m=document.querySelector('meta[name=\"theme-color\"]');" +
            "return m&&m.content||getComputedStyle(document.body||document.documentElement).backgroundColor})()"

        private fun parseColor(json: String?): Int? {
            val s = json?.trim('"')?.trim() ?: return null
            Regex("""^rgba?\((\d+), ?(\d+), ?(\d+)(?:, ?([\d.]+))?\)$""").find(s)?.let { m ->
                if ((m.groupValues[4].toFloatOrNull() ?: 1f) < 0.9f) return null
                return Color.rgb(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
            }
            val hex = if (Regex("^#[0-9a-fA-F]{3}$").matches(s)) "#" + s.drop(1).map { "$it$it" }.joinToString("") else s
            return runCatching { Color.parseColor(hex) }.getOrNull()?.takeIf { abs(Color.alpha(it) - 255) < 26 }
        }
    }
}
