package io.github.keshavgehlot.nullroute.ui

import android.Manifest
import android.app.SearchManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import io.github.keshavgehlot.nullroute.NullRouteApp
import io.github.keshavgehlot.nullroute.VpnState
import io.github.keshavgehlot.nullroute.browser.Browser
import io.github.keshavgehlot.nullroute.browser.BrowserHost
import io.github.keshavgehlot.nullroute.vpn.NullRouteVpnService

/** Pages that open over the browser. Back always leads one step up, and in the end to the page you were on. */
enum class Screen {
    PROTECTION, ACTIVITY, APPS, RULES, DNS, BOOKMARKS, HISTORY, DOWNLOADS,
    SETTINGS, SEARCH, SHIELDS, SITES, APPEARANCE, COMPAT, COMPAT_APPS, LISTS, SYNC, PRIVACY, ABOUT,
}

class MainActivity : ComponentActivity(), BrowserHost {
    private val app by lazy { NullRouteApp.from(this) }
    private val browser get() = app.browser

    private val vpnConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) startVpn()
        else app.vpnState.value = VpnState.Failed("Android's VPN permission is needed to filter other apps.")
    }
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private var pendingFiles: ValueCallback<Array<Uri>>? = null
    private val filePicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        pendingFiles?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))
        pendingFiles = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        LocalProtection.toggle = { if (it) requestStart() else stopVpn() }
        browser.webContext.baseContext = this
        browser.host = this
        if (savedInstanceState == null) handle(intent)
        setContent {
            val settings by app.settings.state.collectAsState()
            val private = browser.active?.private == true
            LaunchedEffect(private) {
                // Private pages don't belong in the recent-apps list or in screenshots.
                if (private) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            NullRouteTheme(settings.theme, private) {
                var agreed by remember { mutableStateOf(app.settings.agreed) }
                if (agreed) App() else WelcomeScreen { agreed = true; app.agree() }
            }
        }
    }

    @Composable
    private fun App() {
        var stack by rememberSaveable { mutableStateOf(listOf<Screen>()) }
        val open: (Screen) -> Unit = { stack = stack + it }
        val back: () -> Unit = { stack = stack.dropLast(1) }
        val visit: (String) -> Unit = { url ->
            stack = emptyList()
            val tab = browser.active
            if (tab != null && tab.isNew) browser.load(tab, url) else browser.newTab(url, private = tab?.private == true)
        }
        Box(Modifier.fillMaxSize().background(LocalInk.current.background)) {
            BrowserScreen(browser, open)
            SideEffect { browser.screenOpen = stack.isNotEmpty() }
            if (stack.isNotEmpty()) BackHandler(onBack = back)
            AnimatedContent(
                stack, contentKey = { it.lastOrNull() }, label = "screen",
                transitionSpec = {
                    val deeper = targetState.size >= initialState.size
                    (slideInHorizontally(tween(220)) { if (deeper) it / 6 else -it / 12 } + fadeIn(tween(160))) togetherWith
                        (slideOutHorizontally(tween(200)) { if (deeper) -it / 12 else it / 6 } + fadeOut(tween(120)))
                },
            ) { s -> s.lastOrNull()?.let { Show(it, back, open, visit) } }
        }
    }

    @Composable
    private fun Show(screen: Screen, back: () -> Unit, open: (Screen) -> Unit, visit: (String) -> Unit) {
        val s by app.settings.state.collectAsState()
        when (screen) {
            Screen.PROTECTION -> ProtectionScreen(app, back, { if (it) requestStart() else stopVpn() }, open)
            Screen.ACTIVITY -> ActivityScreen(app, back)
            Screen.APPS -> AppPicker(app, "Apps to leave alone", "These apps use your normal DNS and aren't filtered. Useful when an app stops working.", back, s.excludedApps) { pkg, on ->
                app.settings.setExcluded(pkg, on); NullRouteVpnService.restart(this)
            }
            Screen.RULES -> RulesScreen(app, back)
            Screen.DNS -> DnsSettings(app, back)
            Screen.BOOKMARKS -> BookmarksScreen(browser, back, visit)
            Screen.HISTORY -> HistoryScreen(browser, back, visit)
            Screen.DOWNLOADS -> DownloadsScreen(browser, back)
            Screen.SETTINGS -> SettingsScreen(app, back, open)
            Screen.SEARCH -> SearchSettings(app, back)
            Screen.SHIELDS -> ShieldSettings(app, back, open)
            Screen.SITES -> SitesScreen(app, back)
            Screen.APPEARANCE -> AppearanceSettings(app, back)
            Screen.COMPAT -> CompatSettings(app, back, open)
            Screen.COMPAT_APPS -> AppPicker(app, "Avoid detection in", "These apps may load their ad loader, so they don't notice the blocker. The ads stay blocked.", back, s.compatApps) { pkg, on ->
                app.settings.setCompatApp(pkg, on); NullRouteVpnService.reload(this)
            }
            Screen.LISTS -> ListsScreen(app, back)
            Screen.SYNC -> SyncScreen(app, back)
            Screen.PRIVACY -> PrivacyScreen(app, back)
            Screen.ABOUT -> AboutScreen(app, back, visit)
        }
    }

    // ---- links from other apps, launcher shortcuts ------------------------------------------

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(EXTRA_REQUEST_START, false)) requestStart()
        val text = when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_WEB_SEARCH -> intent.getStringExtra(SearchManager.QUERY)
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.let { t -> Regex("""https?://\S+""").find(t)?.value ?: t }
            ACTION_NEW_TAB -> { browser.newTab(); null }
            ACTION_NEW_PRIVATE_TAB -> { browser.newTab(private = true); null }
            else -> null
        }?.trim().orEmpty()
        // Another app may hand over a web address or a search, and nothing else.
        if (text.isEmpty() || (intent.action == Intent.ACTION_VIEW && !text.startsWith("http://", true) && !text.startsWith("https://", true))) return
        val tab = browser.active
        val into = if (tab != null && tab.isNew && !tab.private) tab.also { browser.load(it, text) } else browser.newTab(text)
        into.external = intent.action == Intent.ACTION_VIEW
    }

    override fun chooseFiles(params: WebChromeClient.FileChooserParams, callback: ValueCallback<Array<Uri>>): Boolean {
        pendingFiles?.onReceiveValue(null)
        pendingFiles = callback
        return runCatching { filePicker.launch(params.createIntent()) }.onFailure { pendingFiles = null }.isSuccess
    }

    override fun open(intent: Intent): Boolean = runCatching { startActivity(intent) }.isSuccess

    // ---- phone-wide protection --------------------------------------------------------------

    private fun requestStart() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val consent = VpnService.prepare(this)
        if (consent != null) vpnConsent.launch(consent) else startVpn()
    }

    private fun startVpn() {
        app.vpnState.value = VpnState.Starting
        runCatching { ContextCompat.startForegroundService(this, NullRouteVpnService.startIntent(this)) }
            .onFailure { app.vpnState.value = VpnState.Failed(it.message ?: "Android didn't let the filter start.") }
    }

    private fun stopVpn() { runCatching { startService(NullRouteVpnService.stopIntent(this)) } }

    // ---- lifecycle --------------------------------------------------------------------------

    override fun onResume() { super.onResume(); browser.active?.page?.onResume() }

    override fun onPause() { super.onPause(); browser.capture() }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) browser.active?.page?.onPause()
        browser.saveNow()
        app.counter.save()
        browser.io { CookieManager.getInstance().flush() } // a sign-in shouldn't be lost when Android closes the app
    }

    override fun onDestroy() {
        if (isFinishing && app.settings.current.closeOnExit) browser.forgetAll()
        if (browser.host === this) { browser.host = null; browser.webContext.baseContext = applicationContext }
        super.onDestroy()
    }

    override fun onTrimMemory(level: Int) { super.onTrimMemory(level); if (level >= TRIM_MEMORY_BACKGROUND) browser.rest(limit = 1) }

    companion object {
        const val EXTRA_REQUEST_START = "request_start"
        const val ACTION_NEW_TAB = "io.github.keshavgehlot.nullroute.NEW_TAB"
        const val ACTION_NEW_PRIVATE_TAB = "io.github.keshavgehlot.nullroute.NEW_PRIVATE_TAB"
    }
}
