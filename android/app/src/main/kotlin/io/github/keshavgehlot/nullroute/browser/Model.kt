package io.github.keshavgehlot.nullroute.browser

import android.content.Intent
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.webkit.ServiceWorkerController
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.webkit.Profile
import androidx.webkit.ProfileStore
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import io.github.keshavgehlot.nullroute.BuildConfig
import io.github.keshavgehlot.nullroute.NullRouteApp
import io.github.keshavgehlot.nullroute.data.PrivacyUrls
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder

enum class SearchEngine(val label: String, val url: String) {
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q="),
    BRAVE("Brave Search", "https://search.brave.com/search?q="),
    STARTPAGE("Startpage", "https://www.startpage.com/do/search?q="),
    GOOGLE("Google", "https://www.google.com/search?q="),
    BING("Bing", "https://www.bing.com/search?q="),
}

/** Shown in place of a page that didn't load, or shouldn't. */
sealed interface Notice {
    val url: String
    data class Failed(override val url: String, val offline: Boolean, val detail: String) : Notice
    /** The certificate is wrong, so someone could be impersonating the site. */
    data class Unsafe(override val url: String, val host: String, val reason: String) : Notice
    /** Only plain HTTP answers here. */
    data class NotEncrypted(override val url: String, val host: String) : Notice
    data class Blocked(override val url: String, val host: String, val threat: Boolean) : Notice
}

@Stable
class Tab(val id: Long, val private: Boolean, url: String = "", title: String = "") {
    /** The address shown in the bar; empty means the new tab page. */
    var url by mutableStateOf(url)
    var title by mutableStateOf(title)
    var icon by mutableStateOf<ImageBitmap?>(null)
    var preview by mutableStateOf<ImageBitmap?>(null)
    /** 0..99 while loading, 100 when idle. */
    var progress by mutableIntStateOf(100)
    var canBack by mutableStateOf(false)
    var canForward by mutableStateOf(false)
    var notice by mutableStateOf<Notice?>(null)
    var blocked by mutableIntStateOf(0)
    var popups by mutableIntStateOf(0)
    var cleaned by mutableIntStateOf(0)
    /** Which hosts were stopped on this page, and how often. */
    val hosts = mutableStateMapOf<String, Int>()
    var desktop by mutableStateOf(false)
    var barColor by mutableStateOf<Int?>(null)
    var page by mutableStateOf<PageView?>(null)
        internal set
    internal var saved: Bundle? = null
    internal var used = 0L
    /** Opened by a link in another app. Going back past its first page returns there. */
    var external = false
    /** The tab whose page opened this one. Going back past the first page closes this tab and returns to it. */
    internal var opener: Tab? = null

    val isNew get() = url.isEmpty()
    val host get() = hostOf(url)
    val secure get() = url.startsWith("https://")
    val stopped get() = blocked + popups
    val label get() = title.ifBlank { if (isNew) "New tab" else host.removePrefix("www.") }
}

data class Snack(val text: String, val action: String? = null, val seconds: Int = if (action != null) 6 else 3, val onAction: () -> Unit = {})
data class LinkMenu(val url: String?, val image: String?, val text: String)
data class DownloadAsk(val url: String, val name: String, val mime: String?, val bytes: Long, val userAgent: String, val from: String)
/** A server that asks for a name and password itself. Answering with null as the name means "no". */
data class SignIn(val host: String, val encrypted: Boolean, val answer: (String?, String) -> Unit)
data class PageDialog(val host: String, val text: String, val default: String?, val confirm: Boolean, val repeat: Boolean, val answer: (Boolean, String?, Boolean) -> Unit)

/** What only an Activity can do. */
interface BrowserHost {
    fun chooseFiles(params: WebChromeClient.FileChooserParams, callback: ValueCallback<Array<Uri>>): Boolean
    fun open(intent: Intent): Boolean
}

/** Every open tab. Lives as long as the process, so switching screens or rotating never reloads a page. */
@Stable
class Browser(val app: NullRouteApp, private val scope: CoroutineScope = MainScope()) {
    val tabs = mutableStateListOf<Tab>()
    var activeId by mutableLongStateOf(0L); private set
    var snack by mutableStateOf<Snack?>(null)
    var linkMenu by mutableStateOf<LinkMenu?>(null)
    var download by mutableStateOf<DownloadAsk?>(null)
    var dialog by mutableStateOf<PageDialog?>(null)
    var signIn by mutableStateOf<SignIn?>(null)
    var fullscreen by mutableStateOf<View?>(null); internal set
    internal var exitFullscreen: (() -> Unit)? = null

    val history = History(app)
    val sites = Sites(app)
    val downloads = Downloads(app)
    val shields = Shields(app, sites)
    var host: BrowserHost? = null

    /** Tabs are created against this, so they can outlive one Activity and join the next. */
    internal val webContext = MutableContextWrapper(app)

    private var nextId = 1L
    private var clock = 0L
    private val session = File(app.filesDir, "session.json")
    private var saving: Job? = null

    /** Private tabs share one throwaway profile, and the first one opened after the last has closed starts a new one. */
    private var privateRun = 0
    private val privateProfile get() = "private-$privateRun"

    val active: Tab? get() = tabs.firstOrNull { it.id == activeId }

    init {
        // Lets chrome://inspect and android/e2e look into pages. Never in a release build.
        if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)
        restore()
        if (tabs.isEmpty()) newTab()
        runCatching { shields.guard(ServiceWorkerController.getInstance()) }
        sweepPrivate()
        scope.launch { shields.load() }
    }

    // ---- tabs ------------------------------------------------------------------------------

    fun newTab(input: String? = null, private: Boolean = false, background: Boolean = false, after: Tab? = null): Tab {
        val tab = Tab(nextId++, private).also { it.opener = after }
        val at = after?.let { tabs.indexOf(it) + 1 }?.takeIf { it > 0 } ?: tabs.size
        tabs.add(at, tab)
        if (!background) select(tab)
        if (input != null) load(tab, input)
        save()
        return tab
    }

    /** A page opened by another page, already loading. It joins the list once it's known to be wanted. */
    internal fun adopt(page: PageView, tab: Tab, url: String, after: Tab) {
        tab.url = url
        tab.page = page
        tab.opener = after
        tabs.add(tabs.indexOf(after) + 1, tab)
        page.ready(url)
        select(tab)
    }

    internal fun reserve(private: Boolean) = Tab(nextId++, private)

    fun select(tab: Tab) {
        val old = active
        if (old != null && old !== tab) { capture(); old.page?.onPause() }
        tab.used = ++clock
        activeId = tab.id
        wake(tab)
        tab.page?.onResume()
        rest()
        save()
    }

    /** Swipe on the address bar: the neighbour on that side, if there is one. */
    fun neighbour(step: Int): Tab? {
        val same = tabs.filter { it.private == active?.private }
        return same.getOrNull(same.indexOf(active) + step)
    }

    fun close(tab: Tab, quiet: Boolean = false) {
        val at = tabs.indexOf(tab)
        if (at < 0) return
        val same = tabs.filter { it.private == tab.private }
        val next = same.getOrNull(same.indexOf(tab) + 1) ?: same.getOrNull(same.indexOf(tab) - 1) ?: tabs.lastOrNull { it !== tab }
        val url = tab.url; val title = tab.title
        tabs.removeAt(at)
        discard(tab)
        if (tab.private && tabs.none { it.private }) forgetPrivate()
        if (tabs.isEmpty()) newTab() else if (activeId == tab.id) select(next!!)
        if (!quiet && !tab.private && url.isNotEmpty()) snack = Snack("Closed ${title.ifBlank { hostOf(url) }.take(28)}", "Undo") {
            val again = Tab(nextId++, false, url, title)
            tabs.add(at.coerceAtMost(tabs.size), again)
            select(again)
        }
        save()
    }

    fun closeAll(private: Boolean) {
        tabs.filter { it.private == private }.forEach { tabs.remove(it); discard(it) }
        if (private) forgetPrivate()
        if (tabs.isEmpty()) newTab() else if (active == null) select(tabs.last())
        save()
    }

    private fun discard(tab: Tab) {
        tab.page?.let { it.stopLoading(); (it.parent as? android.view.ViewGroup)?.removeView(it); it.destroy() }
        tab.page = null
        tab.saved = null
    }

    // ---- private tabs ----------------------------------------------------------------------

    /** Has to come before anything else is done with a private tab's WebView. */
    internal fun usePrivateProfile(web: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return
        shields.guard(ProfileStore.getInstance().getOrCreateProfile(privateProfile).serviceWorkerController)
        WebViewCompat.setProfile(web, privateProfile)
    }

    private fun profile(tab: Tab?): Profile? {
        if (tab?.private != true || !WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return null
        return runCatching { ProfileStore.getInstance().getProfile(privateProfile) }.getOrNull()
    }

    /** The cookies this tab's pages see: the ordinary ones, or the private session's. */
    fun cookies(tab: Tab?): CookieManager = profile(tab)?.cookieManager ?: CookieManager.getInstance()

    /** The last private tab has closed. WebView won't delete a profile it has used before the app starts again, so empty it now. */
    private fun forgetPrivate() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return
        val old = privateProfile
        privateRun++
        runCatching {
            val used = ProfileStore.getInstance().getProfile(old) ?: return
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) WebStorageCompat.deleteBrowsingData(used.webStorage) { }
            else { used.cookieManager.removeAllCookies(null); used.webStorage.deleteAllData() }
        }
    }

    /** At the start: the empty shells of earlier private sessions, or a full one if the app was killed. */
    private fun sweepPrivate() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return
        runCatching { ProfileStore.getInstance().run { allProfileNames.filter { it != Profile.DEFAULT_PROFILE_NAME }.forEach(::deleteProfile) } }
    }

    // ---- loading ---------------------------------------------------------------------------

    fun load(tab: Tab, input: String) {
        val url = toUrl(input)
        tab.notice = null
        tab.url = url
        tab.title = ""
        tab.saved = null
        (tab.page ?: PageView(webContext, this, tab).also { tab.page = it }).open(url)
        rest()
    }

    /** What the typed text means: an address if it looks like one, otherwise a search. */
    fun toUrl(input: String): String {
        val t = input.trim()
        if (t.startsWith("http://", true) || t.startsWith("https://", true)) return t
        // "node.js" is a search; "node.js/docs" or "printer.office/" is someone naming a place.
        if (!t.contains(' ') && LOOKS_LIKE_ADDRESS.matches(t) && ('/' in t || shields.couldBeHost(hostOf("https://$t")))) return "https://$t"
        return app.settings.current.searchEngine.url + URLEncoder.encode(t, "UTF-8")
    }

    fun home(tab: Tab) {
        discard(tab)
        tab.url = ""; tab.title = ""; tab.icon = null; tab.notice = null; tab.progress = 100
        tab.canBack = false; tab.canForward = false; tab.barColor = null
        resetCounters(tab)
        save()
    }

    fun back(tab: Tab): Boolean {
        if (tab.notice != null) {
            tab.notice = null
            val page = tab.page
            if (page != null && page.url != null) { tab.url = page.url.orEmpty(); return true }
            home(tab); return true
        }
        val page = tab.page ?: return false
        if (page.canGoBack()) { page.goBack(); return true }
        if (tab.external) { close(tab, quiet = true); return false }
        tab.opener?.takeIf { it in tabs }?.let { from -> close(tab, quiet = true); select(from); return true }
        if (!tab.isNew) { home(tab); return true }
        return false
    }

    fun forward(tab: Tab) { tab.notice = null; tab.page?.goForward() }

    /** A tab that turned out to be only a file: there's no page in it to show. */
    internal fun leave(tab: Tab) {
        val from = tab.opener?.takeIf { it in tabs }
        if (from == null && !tab.external) return home(tab)
        val shown = tab.id == activeId
        close(tab, quiet = true)
        if (shown && from != null) select(from)
    }

    fun reload(tab: Tab) {
        val again = tab.notice
        tab.notice = null
        if (again != null) load(tab, again.url) else tab.page?.reload()
    }

    fun exitVideo() { exitFullscreen?.invoke(); exitFullscreen = null; fullscreen = null }

    fun stop(tab: Tab) { tab.page?.stop(); tab.progress = 100 }

    fun setDesktop(tab: Tab, on: Boolean) {
        sites.set(shields.site(tab.host), Sites.DESKTOP, on, tab.private)
        tab.desktop = on
        tab.page?.applyMode(on)
        tab.page?.reload()
    }

    internal fun resetCounters(tab: Tab) { tab.blocked = 0; tab.popups = 0; tab.cleaned = 0; tab.hosts.clear() }

    // ---- live pages ------------------------------------------------------------------------

    /** Brings a parked tab back: its own back/forward list if we kept one, else its address. */
    private fun wake(tab: Tab) {
        if (tab.page != null || tab.isNew || tab.notice != null) return
        val page = PageView(webContext, this, tab)
        tab.page = page
        val state = tab.saved
        tab.saved = null
        if (state == null || page.restoreState(state) == null) page.open(tab.url)
    }

    /** Only the most recently used pages stay in memory; the rest keep their address and history. */
    fun rest(limit: Int = MAX_LIVE) {
        tabs.filter { it.page != null && it.id != activeId }.sortedByDescending { it.used }.drop((limit - 1).coerceAtLeast(0)).forEach { t ->
            val page = t.page ?: return@forEach
            t.saved = Bundle().also { page.saveState(it) }
            (page.parent as? android.view.ViewGroup)?.removeView(page)
            page.destroy()
            t.page = null
        }
    }

    fun preview(tab: Tab, bitmap: Bitmap) { tab.preview = bitmap.asImageBitmap() }

    /** Something of ours is in front of the page: a sheet or the tab grid, or a page such as Settings. */
    var overlayOpen = false
    var screenOpen = false

    /** Photographs the page for the tab grid just before it goes out of sight. */
    fun capture() { val t = active; if (!overlayOpen && !screenOpen && t != null && !t.isNew && t.notice == null) t.page?.snapshot { } }

    // ---- data ------------------------------------------------------------------------------

    /** One at a time and in order: a page's title must not be saved before the visit it belongs to. */
    private val disk = Dispatchers.IO.limitedParallelism(1)
    internal fun io(block: () -> Unit) { scope.launch(disk) { runCatching(block) } }

    suspend fun icon(host: String): ImageBitmap? = withContext(Dispatchers.IO) { runCatching { history.icon(host)?.asImageBitmap() }.getOrNull() }

    fun clearData(pages: Boolean, cookies: Boolean, cache: Boolean) {
        if (pages) io { history.clear() }
        if (cookies) { CookieManager.getInstance().removeAllCookies(null); WebStorage.getInstance().deleteAllData() }
        if (cache) (tabs.firstNotNullOfOrNull { it.page } ?: WebView(webContext)).clearCache(true)
        snack = Snack("Browsing data cleared")
    }

    /** What one site has stored, sub-domains included, in the session this tab belongs to. */
    fun clearSite(tab: Tab) {
        val url = tab.url
        val site = shields.site(tab.host)
        val storage = profile(tab)?.webStorage ?: WebStorage.getInstance()
        val done = WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA) &&
            runCatching { WebStorageCompat.deleteBrowsingDataForSite(storage, site) { } }.isSuccess
        if (!done) {
            val cm = cookies(tab)
            cm.getCookie(url).orEmpty().split(';').map { it.substringBefore('=').trim() }.filter { it.isNotEmpty() }.forEach { name ->
                for (domain in setOf("", "; Domain=${tab.host}", "; Domain=.$site")) cm.setCookie(url, "$name=; Max-Age=0; Path=/$domain")
            }
            cm.flush()
            storage.deleteOrigin(url.substringBefore("://") + "://" + tab.host)
        }
        snack = Snack("Cleared data for $site")
    }

    /** After a change to the user's own rules. */
    fun reloadRules() { scope.launch { shields.load() } }

    /** "Forget everything when I close the app." */
    fun forgetAll() {
        closeAll(true); closeAll(false)
        clearData(pages = true, cookies = true, cache = true)
        snack = null
        io { session.delete() }
    }

    // ---- session ---------------------------------------------------------------------------

    fun save() {
        saving?.cancel()
        saving = scope.launch { delay(400); saveNow() }
    }

    fun saveNow() {
        val open = tabs.filter { !it.private && !it.isNew }
        val json = JSONObject().put("active", open.indexOfFirst { it.id == activeId }).put("at", System.currentTimeMillis())
            .put("tabs", JSONArray(open.map { JSONObject().put("url", it.url).put("title", it.title) })).toString()
        io { File(session.path + ".tmp").apply { writeText(json) }.renameTo(session) }
    }

    private fun restore() {
        if (app.settings.current.closeOnExit) return
        val json = runCatching { JSONObject(session.readText()) }.getOrNull() ?: return
        val list = json.optJSONArray("tabs") ?: return
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val url = o.optString("url").takeIf { it.startsWith("http") } ?: continue
            tabs.add(Tab(nextId++, false, url, o.optString("title")))
        }
        if (tabs.isEmpty()) return
        // Back within half an hour: carry on where you were. Later: a fresh page, the old tabs one tap away.
        val recent = System.currentTimeMillis() - json.optLong("at") < 30 * 60_000L
        val last = tabs.getOrNull(json.optInt("active", -1))
        if (recent && last != null) select(last) else newTab()
    }

    companion object {
        private const val MAX_LIVE = 5
        private val LOOKS_LIKE_ADDRESS = Regex("""^(localhost|[^\s/:?#]+\.[a-zA-Z\u00a1-\uffff-]{2,}|\d{1,3}(\.\d{1,3}){3}|\[[0-9a-fA-F:]+])(:\d+)?([/?#].*)?$""")

        fun isPrivateNetwork(url: String) = PrivacyUrls.upgradeToHttps(url) == url
    }
}
