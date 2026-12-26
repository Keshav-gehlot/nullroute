package io.github.keshavgehlot.nullroute.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.net.http.SslError
import android.view.View
import android.view.ViewGroup
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import io.github.keshavgehlot.nullroute.NullRouteApp
import io.github.keshavgehlot.nullroute.core.DomainMatcher
import io.github.keshavgehlot.nullroute.core.WebFilter
import io.github.keshavgehlot.nullroute.data.PrivacyUrls
import io.github.keshavgehlot.nullroute.data.SettingsSnapshot
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream

private class BrowserTab(
    val id: Int,
    context: Context,
    initialSettings: SettingsSnapshot,
    onUpdate: () -> Unit,
) {
    var url by mutableStateOf("")
    var title by mutableStateOf("New tab")
    var progress by mutableIntStateOf(100)
    var canGoBack by mutableStateOf(false)
    var blocked by mutableIntStateOf(0)
    var standIns by mutableIntStateOf(0)
    var stripped by mutableIntStateOf(0)
    var upgraded by mutableIntStateOf(0)
    var hasLoadedPage by mutableStateOf(false)
    var blockedSslHost by mutableStateOf<String?>(null)

    val engine: BrowserEngine = BrowserEngine(
        context = context,
        initialSettings = initialSettings,
        onPage = { nextUrl ->
            if (nextUrl != url) {
                blocked = 0
                standIns = 0
            }
            url = nextUrl
            hasLoadedPage = nextUrl.isNotBlank() && nextUrl != "about:blank"
            if (hasLoadedPage && title == "New tab") title = PrivacyUrls.hostOf(nextUrl).ifBlank { nextUrl }
            onUpdate()
        },
        onTitle = { t ->
            if (t.isNotBlank()) title = t
        },
        onProgress = { progress = it },
        onHistory = { canGoBack = it },
        onBlocked = { blocked++ },
        onStandIn = { standIns++ },
        onStripped = { stripped += it },
        onUpgraded = { upgraded++ },
        onSslBlocked = { host -> blockedSslHost = host.ifBlank { null } },
    )
}

/**
 * NullRoute Browser (Android): Brave / Chrome / Firefox-inspired private WebView.
 *  - Multi-tab strip with lightweight tab switching.
 *  - Shared `youtube-shield.js` (JSON pruning + cosmetic CSS + SSAI skip/fast-forward fallback)
 *    and `farble.js` fingerprint protection injected at document start.
 *  - Surrogate stand-ins, generic element hiding, and `antinag.js`.
 *  - Built-in query-parameter tracking stripper & HTTPS-Only upgrade (with LAN skip + fallback).
 *  - Synced bookmarks (★) and user-defined block/allow rules from NullRoute Desktop.
 *  - Brave-style Shields bottom sheet and Chrome-style Find-in-page bar.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(app: NullRouteApp, modifier: Modifier) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val cs = MaterialTheme.colorScheme
    val settings by app.settings.state.collectAsState()

    var nextTabId by remember { mutableIntStateOf(2) }
    val tabs = remember { mutableStateListOf(BrowserTab(1, context, settings) {}) }
    var activeTabId by remember { mutableIntStateOf(1) }
    val activeTab = tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()

    var address by remember(activeTab.id) { mutableStateOf(activeTab.url) }
    var editingAddress by remember { mutableStateOf(false) }
    var shieldsOpen by remember { mutableStateOf(false) }
    var findOpen by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var findSummary by remember { mutableStateOf("") }
    var matcher by remember { mutableStateOf<DomainMatcher?>(null) }

    LaunchedEffect(activeTab.url, editingAddress) {
        if (!editingAddress) address = activeTab.url
    }

    LaunchedEffect(Unit) {
        matcher = app.lists.matcher()
        tabs.forEach { it.engine.matcher = matcher }
    }

    // Propagate settings / synced user rules into all open tabs.
    LaunchedEffect(settings, matcher) {
        tabs.forEach { tab ->
            tab.engine.matcher = matcher
            tab.engine.applySettings(settings)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            tabs.forEach { tab ->
                runCatching {
                    tab.engine.webView.stopLoading()
                    tab.engine.webView.onPause()
                    (tab.engine.webView.parent as? ViewGroup)?.removeView(tab.engine.webView)
                    tab.engine.webView.destroy()
                }
            }
        }
    }

    BackHandler(enabled = findOpen || activeTab.canGoBack || activeTab.engine.inFullscreen) {
        when {
            findOpen -> {
                findOpen = false
                activeTab.engine.webView.clearMatches()
            }
            else -> activeTab.engine.back()
        }
    }

    fun openNewTab(initialUrl: String? = null) {
        if (tabs.size >= 8) return
        val tab = BrowserTab(nextTabId++, context, settings) {}
        tab.engine.matcher = matcher
        tabs.add(tab)
        activeTabId = tab.id
        editingAddress = false
        if (initialUrl != null) {
            tab.engine.load(initialUrl)
        }
    }

    fun closeTab(id: Int) {
        if (tabs.size <= 1) {
            val only = tabs.first()
            only.url = ""
            only.title = "New tab"
            only.hasLoadedPage = false
            only.blocked = 0
            only.standIns = 0
            only.stripped = 0
            only.upgraded = 0
            only.engine.webView.loadUrl("about:blank")
            address = ""
            return
        }
        val idx = tabs.indexOfFirst { it.id == id }
        if (idx < 0) return
        val removed = tabs.removeAt(idx)
        removed.engine.webView.destroy()
        if (activeTabId == id) activeTabId = tabs[idx.coerceAtMost(tabs.lastIndex)].id
    }

    val isBookmarked = activeTab.hasLoadedPage && settings.activeBookmarks.any {
        it.url == activeTab.url || it.url == activeTab.url.trimEnd('/')
    }
    val totalShielded = activeTab.blocked + activeTab.stripped

    Column(modifier.fillMaxSize().padding(bottom = (LocalNavClearance.current - 10.dp).coerceAtLeast(0.dp))) {
        // ---- Tab Strip -------------------------------------------------------
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { tab ->
                val selected = tab.id == activeTab.id
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (selected) cs.primaryContainer else cs.surface,
                    border = BorderStroke(1.dp, if (selected) cs.primary.copy(alpha = 0.55f) else cs.outlineVariant),
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                        activeTab.engine.webView.onPause()
                        activeTabId = tab.id
                        tab.engine.webView.onResume()
                    },
                ) {
                    Row(
                        Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            tab.title.take(16),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant,
                        )
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = "Close tab",
                            tint = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant,
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .clickable { closeTab(tab.id) },
                        )
                    }
                }
            }
            if (tabs.size < 8) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = cs.surface,
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).clickable { openNewTab() },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Add, contentDescription = "New tab", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        // ---- Address Bar -----------------------------------------------------
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = cs.surface,
            border = BorderStroke(1.dp, cs.outline),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Row(
                Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { activeTab.engine.back() }, enabled = activeTab.canGoBack, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", modifier = Modifier.size(18.dp))
                }
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(cs.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (activeTab.url.startsWith("https://")) Icons.Outlined.Lock else Icons.Outlined.Shield,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(13.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (address.isEmpty()) {
                        Text(
                            "Search or type URL…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    BasicTextField(
                        value = address,
                        onValueChange = { editingAddress = true; address = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = cs.onSurface),
                        cursorBrush = SolidColor(cs.primary),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = {
                            editingAddress = false
                            focus.clearFocus()
                            activeTab.hasLoadedPage = true
                            activeTab.engine.load(PrivacyUrls.toNavUrl(address))
                        }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (activeTab.hasLoadedPage) {
                    IconButton(
                        onClick = { app.settings.toggleBookmark(activeTab.url, activeTab.title) },
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            if (isBookmarked) Icons.Outlined.Star else Icons.Outlined.StarOutline,
                            contentDescription = if (isBookmarked) "Remove bookmark" else "Bookmark page",
                            tint = if (isBookmarked) cs.primary else cs.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                IconButton(
                    onClick = { shieldsOpen = true },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        Icons.Outlined.Shield,
                        contentDescription = "Site shields",
                        tint = if (totalShielded > 0) cs.primary else cs.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    onClick = { if (activeTab.hasLoadedPage) activeTab.engine.webView.reload() },
                    enabled = activeTab.hasLoadedPage,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Reload", modifier = Modifier.size(18.dp))
                }
            }
        }

        if (activeTab.progress < 100) {
            LinearProgressIndicator(
                progress = { activeTab.progress / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(50)),
            )
        }

        // ---- Find-in-page Bar ------------------------------------------------
        if (findOpen) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = cs.surface,
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Outlined.Search, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(16.dp))
                    BasicTextField(
                        value = findQuery,
                        onValueChange = { q ->
                            findQuery = q
                            if (q.isEmpty()) {
                                activeTab.engine.webView.clearMatches()
                                findSummary = ""
                            } else {
                                activeTab.engine.webView.setFindListener { active, count, _ ->
                                    findSummary = if (count > 0) "${active + 1}/$count" else "0/0"
                                }
                                activeTab.engine.webView.findAllAsync(q)
                            }
                        },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(color = cs.onSurface),
                        cursorBrush = SolidColor(cs.primary),
                        modifier = Modifier.weight(1f),
                    )
                    Text(findSummary, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                    IconButton(onClick = { activeTab.engine.webView.findNext(false) }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = "Previous", modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = { activeTab.engine.webView.findNext(true) }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Next", modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = { findOpen = false; activeTab.engine.webView.clearMatches(); findSummary = "" }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close find", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        // ---- Telemetry Pill Strip --------------------------------------------
        if (activeTab.hasLoadedPage) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MetricPill("${activeTab.blocked} blocked", cs.primaryContainer, cs.onPrimaryContainer)
                if (activeTab.standIns > 0) {
                    MetricPill("${activeTab.standIns} stand-ins", cs.secondaryContainer, cs.onSecondaryContainer)
                }
                if (activeTab.stripped > 0) {
                    MetricPill("${activeTab.stripped} params stripped", cs.surfaceContainerHigh, cs.onSurfaceVariant)
                }
                if (activeTab.upgraded > 0) {
                    MetricPill("${activeTab.upgraded} HTTPS+", cs.surfaceContainerHigh, cs.primary)
                }
                if (settings.youtubeShield && PrivacyUrls.isYouTubeHost(PrivacyUrls.hostOf(activeTab.url))) {
                    MetricPill("YouTube Shield active", cs.primaryContainer, cs.primary)
                }
            }
        }

        // ---- WebView + Start Page --------------------------------------------
        Box(Modifier.weight(1f).fillMaxWidth()) {
            key(activeTab.id) {
                AndroidView(
                    factory = {
                        val wv = activeTab.engine.webView
                        (wv.parent as? ViewGroup)?.removeView(wv)
                        wv.onResume()
                        wv
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            activeTab.blockedSslHost?.let { host ->
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(cs.background)
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(Icons.Outlined.Lock, contentDescription = null, tint = cs.error, modifier = Modifier.size(44.dp))
                    Spacer(Modifier.height(14.dp))
                    Text("Connection blocked", style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "TLS certificate verification failed for $host. NullRoute will not silently downgrade to plaintext HTTP.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(18.dp))
                    Button(onClick = {
                        activeTab.blockedSslHost = null
                        activeTab.engine.back()
                    }) {
                        Text("Go back")
                    }
                }
            }
            if (!activeTab.hasLoadedPage && activeTab.blockedSslHost == null) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(cs.background)
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = cs.primaryContainer,
                        contentColor = cs.primary,
                        border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.35f)),
                        modifier = Modifier.size(64.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Shield, contentDescription = null, modifier = Modifier.size(34.dp))
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text("NullRoute Browser", style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "YouTube Shield, farbling, HTTPS-Only, query stripping, surrogates, and Desktop sync.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(20.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            "YouTube" to "https://m.youtube.com",
                            "DuckDuckGo" to "https://duckduckgo.com",
                            "Wikipedia" to "https://www.wikipedia.org",
                            "EFF" to "https://www.eff.org",
                        ).forEach { (label, url) ->
                            QuickChip(label) {
                                editingAddress = false
                                focus.clearFocus()
                                activeTab.hasLoadedPage = true
                                activeTab.engine.load(url)
                            }
                        }
                    }
                    val bms = settings.activeBookmarks
                    if (bms.isNotEmpty()) {
                        Spacer(Modifier.height(20.dp))
                        Text("Synced Bookmarks", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            bms.take(8).forEach { bm ->
                                QuickChip(bm.title.take(20)) {
                                    editingAddress = false
                                    focus.clearFocus()
                                    activeTab.hasLoadedPage = true
                                    activeTab.engine.load(bm.url)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (shieldsOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { shieldsOpen = false }, sheetState = sheetState) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Outlined.Shield, contentDescription = null, tint = cs.primary)
                    Column(Modifier.weight(1f)) {
                        Text("NullRoute Shields", style = MaterialTheme.typography.titleMedium)
                        Text(
                            PrivacyUrls.hostOf(activeTab.url).ifBlank { "Global browser defaults" },
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    if (activeTab.hasLoadedPage) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = cs.surfaceContainerHigh,
                            modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                                shieldsOpen = false
                                findOpen = true
                            },
                        ) {
                            Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Find", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatBox("Blocked", activeTab.blocked, Modifier.weight(1f))
                    StatBox("Params", activeTab.stripped, Modifier.weight(1f))
                    StatBox("HTTPS+", activeTab.upgraded, Modifier.weight(1f))
                }
                HorizontalDivider(color = cs.outlineVariant)
                ShieldToggle("YouTube Shield", "Prune ad payloads, hide feed ads & skip SSAI ads", settings.youtubeShield) {
                    app.settings.setYoutubeShield(it)
                    if (activeTab.hasLoadedPage) activeTab.engine.webView.reload()
                }
                ShieldToggle("Fingerprint protection", "Canvas, audio & CPU core farbling", settings.farbling) {
                    app.settings.setFarbling(it)
                    if (activeTab.hasLoadedPage) activeTab.engine.webView.reload()
                }
                ShieldToggle("HTTPS-Only Mode", "Upgrade HTTP links (skips localhost & LAN)", settings.httpsOnly) {
                    app.settings.setHttpsOnly(it)
                }
                ShieldToggle("Strip tracking parameters", "Remove utm_*, fbclid, gclid, si, igsh, etc.", settings.stripTrackingParams) {
                    app.settings.setStripTrackingParams(it)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun MetricPill(text: String, bg: androidx.compose.ui.graphics.Color, fg: androidx.compose.ui.graphics.Color) {
    Surface(shape = RoundedCornerShape(6.dp), color = bg, contentColor = fg) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun QuickChip(label: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = cs.surface,
        border = BorderStroke(1.dp, cs.outline),
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = cs.onSurface,
            modifier = Modifier.padding(horizontal = 15.dp, vertical = 9.dp),
        )
    }
}

@Composable
private fun StatBox(label: String, value: Int, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.medium, color = cs.surfaceContainerHigh, modifier = modifier) {
        Column(Modifier.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value.toString(), style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"), color = cs.primary)
            Text(label, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
        }
    }
}

@Composable
private fun ShieldToggle(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@SuppressLint("SetJavaScriptEnabled")
private class BrowserEngine(
    private val context: Context,
    initialSettings: SettingsSnapshot,
    private val onPage: (String) -> Unit,
    private val onTitle: (String) -> Unit,
    private val onProgress: (Int) -> Unit,
    private val onHistory: (Boolean) -> Unit,
    private val onBlocked: () -> Unit,
    private val onStandIn: () -> Unit,
    private val onStripped: (Int) -> Unit,
    private val onUpgraded: () -> Unit,
    private val onSslBlocked: (String) -> Unit,
) {
    @Volatile var matcher: DomainMatcher? = null
    @Volatile private var curSettings: SettingsSnapshot = initialSettings
    private val filter = WebFilter { matcher ?: EMPTY }
    private var baseScriptHandler: ScriptHandler? = null
    private var ytScriptHandler: ScriptHandler? = null
    private var lastScriptKey: Pair<Boolean, Boolean>? = null
    private val httpsUpgradedHosts = mutableSetOf<String>()
    private val httpsFallbackHosts = mutableSetOf<String>()
    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    val inFullscreen get() = fullscreenView != null

    val webView: WebView = WebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.safeBrowsingEnabled = true
        settings.mediaPlaybackRequiresUserGesture = true
        settings.setSupportMultipleWindows(false)
        settings.javaScriptCanOpenWindowsAutomatically = false
        webViewClient = Client()
        webChromeClient = Chrome()
    }

    init {
        applySettings(initialSettings)
    }

    fun applySettings(snapshot: SettingsSnapshot) {
        curSettings = snapshot
        val key = snapshot.youtubeShield to snapshot.farbling
        if (key == lastScriptKey) return
        lastScriptKey = key
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            baseScriptHandler?.remove()
            ytScriptHandler?.remove()
            baseScriptHandler = WebViewCompat.addDocumentStartJavaScript(
                webView,
                buildBasePageScript(context, snapshot.farbling),
                setOf("*"),
            )
            ytScriptHandler = if (snapshot.youtubeShield) {
                buildYouTubeScript(context)?.let { script ->
                    WebViewCompat.addDocumentStartJavaScript(webView, script, YOUTUBE_ORIGINS)
                }
            } else {
                null
            }
        }
    }

    private fun rewriteUrl(raw: String): String {
        var next = raw
        val s = curSettings
        if (s.httpsOnly) {
            val upgraded = PrivacyUrls.upgradeToHttps(next, httpsFallbackHosts)
            if (upgraded != next) {
                httpsUpgradedHosts.add(PrivacyUrls.hostOf(next))
                webView.post { onUpgraded() }
                next = upgraded
            }
        }
        if (s.stripTrackingParams) {
            val (clean, count) = PrivacyUrls.stripTrackingParams(next)
            if (count > 0) {
                webView.post { onStripped(count) }
                next = clean
            }
        }
        return next
    }

    fun load(rawUrl: String) {
        onSslBlocked("")
        webView.loadUrl(rewriteUrl(rawUrl))
    }

    fun back() {
        if (inFullscreen) fullscreenCallback?.onCustomViewHidden() else if (webView.canGoBack()) webView.goBack()
    }

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val urlStr = request.url.toString()
            if (!request.isForMainFrame) {
                val host = PrivacyUrls.hostOf(urlStr)
                val s = curSettings
                if (PrivacyUrls.matchesDomainSet(host, s.userAllowed)) return null
                if (PrivacyUrls.matchesDomainSet(host, s.userBlocked)) {
                    view.post { onBlocked() }
                    return WebResourceResponse("text/plain", "utf-8", 204, "No Content", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                }
            }
            return when (val action = filter.decide(urlStr, request.isForMainFrame)) {
                WebFilter.Action.Allow -> null
                WebFilter.Action.Block -> {
                    view.post { onBlocked() }
                    WebResourceResponse("text/plain", "utf-8", 204, "No Content", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                }
                is WebFilter.Action.Surrogate -> {
                    view.post { onStandIn() }
                    WebResourceResponse(
                        "application/javascript",
                        "utf-8",
                        context.assets.open("web/surrogates/${action.asset}"),
                    )
                }
            }
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val raw = request.url.toString()
            val scheme = request.url.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") return true
            if (request.isForMainFrame) {
                val rewritten = rewriteUrl(raw)
                if (rewritten != raw) {
                    view.loadUrl(rewritten)
                    return true
                }
            }
            return false
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            val url = request.url.toString()
            val host = PrivacyUrls.hostOf(url)
            if (error.errorCode == WebViewClient.ERROR_CONNECT &&
                url.startsWith("https://") &&
                host in httpsUpgradedHosts &&
                host !in httpsFallbackHosts
            ) {
                httpsUpgradedHosts.remove(host)
                httpsFallbackHosts.add(host)
                view.loadUrl(url.replaceFirst("https://", "http://"))
            }
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            val host = PrivacyUrls.hostOf(error.url ?: "").ifBlank { "this site" }
            handler.cancel()
            view.post { onSslBlocked(host) }
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            onSslBlocked("")
            onPage(url)
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                val base = buildBasePageScript(context, curSettings.farbling)
                view.evaluateJavascript(base, null)
                if (curSettings.youtubeShield && PrivacyUrls.isYouTubeHost(PrivacyUrls.hostOf(url))) {
                    buildYouTubeScript(context)?.let { view.evaluateJavascript(it, null) }
                }
            }
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            onPage(url)
            onHistory(view.canGoBack())
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) = onProgress(newProgress)
        override fun onReceivedTitle(view: WebView, title: String?) {
            if (!title.isNullOrBlank()) onTitle(title)
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            val decor = (context as? Activity)?.window?.decorView as? FrameLayout ?: return callback.onCustomViewHidden()
            fullscreenView = view
            fullscreenCallback = callback
            decor.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }

        override fun onHideCustomView() {
            val decor = (context as? Activity)?.window?.decorView as? FrameLayout
            fullscreenView?.let { decor?.removeView(it) }
            fullscreenView = null
            fullscreenCallback = null
        }
    }

    companion object {
        private val EMPTY = DomainMatcher(emptySet())
        private val YOUTUBE_ORIGINS = setOf(
            "https://youtube.com",
            "https://*.youtube.com",
            "https://youtube-nocookie.com",
            "https://*.youtube-nocookie.com",
            "https://youtu.be",
            "https://*.youtu.be",
        )

        fun buildBasePageScript(context: Context, farbling: Boolean): String {
            val assets = context.assets
            val css = runCatching { assets.open("lists/web/generic.css").bufferedReader().use { it.readText() } }.getOrDefault("")
            val excluded = runCatching {
                assets.open("lists/web/generic-excluded.txt").bufferedReader().use { r ->
                    r.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
                }
            }.getOrDefault(emptyList())
            val antinag = assets.open("web/antinag.js").bufferedReader().use { it.readText() }
            val parts = mutableListOf(
                """
                (function () {
                  if (window.__nullrouteCss) return; window.__nullrouteCss = true;
                  var ex = new Set(${JSONArray(excluded)});
                  var p = location.hostname.split('.');
                  for (var i = 0; i < p.length - 1; i++) if (ex.has(p.slice(i).join('.'))) return;
                  var s = document.createElement('style');
                  s.textContent = ${JSONObject.quote(css)};
                  (document.head || document.documentElement).appendChild(s);
                })();
                """.trimIndent(),
                antinag,
            )
            if (farbling) {
                runCatching { assets.open("web/farble.js").bufferedReader().use { it.readText() } }
                    .getOrNull()?.let(parts::add)
            }
            return parts.joinToString("\n")
        }

        fun buildYouTubeScript(context: Context): String? =
            runCatching { context.assets.open("web/youtube-shield.js").bufferedReader().use { it.readText() } }.getOrNull()
    }
}
