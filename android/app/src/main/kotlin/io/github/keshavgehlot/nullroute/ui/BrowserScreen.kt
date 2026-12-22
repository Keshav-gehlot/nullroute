package io.github.keshavgehlot.nullroute.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import io.github.keshavgehlot.nullroute.NullRouteApp
import io.github.keshavgehlot.nullroute.core.DomainMatcher
import io.github.keshavgehlot.nullroute.core.WebFilter
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.URLEncoder

/**
 * NullRoute Browser: a WebView where NullRoute sees full URLs and page content,
 * so it can do what DNS filtering can't:
 *  - serve stand-ins for ad loaders (AdSense, GPT, the IMA video SDK), so video
 *    players and ad-blocker detectors think ads loaded while none are fetched;
 *  - hide ad slots with the generic element-hiding rules;
 *  - remove "turn off your ad blocker" walls by their message, whatever random
 *    ids and classes they use;
 *  - suppress pop-up windows and redirects to app-store / intent links.
 */
@OptIn(ExperimentalLayoutApi::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(app: NullRouteApp, modifier: Modifier) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val cs = MaterialTheme.colorScheme
    var address by remember { mutableStateOf("") }
    var progress by remember { mutableIntStateOf(100) }
    var canGoBack by remember { mutableStateOf(false) }
    var blocked by remember { mutableIntStateOf(0) }
    var standIns by remember { mutableIntStateOf(0) }
    var hasLoadedPage by remember { mutableStateOf(false) }

    val engine = remember {
        BrowserEngine(
            context,
            onPage = { url ->
                address = url
                blocked = 0
                standIns = 0
                hasLoadedPage = url.isNotBlank() && url != "about:blank"
            },
            onProgress = { progress = it },
            onHistory = { canGoBack = it },
            onBlocked = { blocked++ },
            onStandIn = { standIns++ },
        )
    }
    LaunchedEffect(Unit) { engine.matcher = app.lists.matcher() }
    DisposableEffect(Unit) { onDispose { engine.webView.onPause() } }
    BackHandler(enabled = canGoBack || engine.inFullscreen) { engine.back() }

    Column(modifier.fillMaxSize().padding(bottom = (LocalNavClearance.current - 10.dp).coerceAtLeast(0.dp))) {
        // ---- Pill Address Bar ------------------------------------------------
        Surface(
            shape = RoundedCornerShape(50),
            color = cs.surface,
            border = BorderStroke(1.dp, cs.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Row(
                Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { engine.back() }, enabled = canGoBack, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", modifier = Modifier.size(20.dp))
                }
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(cs.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (address.startsWith("https://")) Icons.Outlined.Lock else Icons.Outlined.Shield,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(14.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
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
                        onValueChange = { address = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = cs.onSurface),
                        cursorBrush = SolidColor(cs.primary),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = {
                            focus.clearFocus()
                            val url = toUrl(address)
                            hasLoadedPage = true
                            engine.load(url)
                        }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                IconButton(
                    onClick = { if (hasLoadedPage) engine.webView.reload() },
                    enabled = hasLoadedPage,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Reload", modifier = Modifier.size(20.dp))
                }
            }
        }

        if (progress < 100) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(50)),
            )
        }

        // ---- Telemetry Pill Strip --------------------------------------------
        if (hasLoadedPage) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = cs.primaryContainer,
                    contentColor = cs.onPrimaryContainer,
                ) {
                    Text(
                        "$blocked blocked",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = cs.secondaryContainer,
                    contentColor = cs.onSecondaryContainer,
                ) {
                    Text(
                        "$standIns stand-ins active",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                factory = { engine.webView.also { it.onResume() } },
                modifier = Modifier.fillMaxSize(),
            )
            if (!hasLoadedPage) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(cs.background)
                        .padding(horizontal = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = cs.primaryContainer,
                        contentColor = cs.primary,
                        modifier = Modifier.size(80.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Shield, contentDescription = null, modifier = Modifier.size(38.dp))
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Text("NullRoute Browser", style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Blocks ads, trackers, pop-ups, and anti-adblock walls with script surrogates and cosmetic filtering.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(22.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            "DuckDuckGo" to "https://duckduckgo.com",
                            "Wikipedia" to "https://www.wikipedia.org",
                            "EFF" to "https://www.eff.org",
                        ).forEach { (label, url) ->
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = cs.surface,
                                border = BorderStroke(1.dp, cs.outlineVariant),
                                modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                                    focus.clearFocus()
                                    address = url
                                    hasLoadedPage = true
                                    engine.load(url)
                                },
                            ) {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = cs.onSurface,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun toUrl(input: String): String {
    val t = input.trim()
    if (t.startsWith("http://") || t.startsWith("https://")) return t
    if (!t.contains(' ') && t.contains('.')) return "https://$t"
    return "https://duckduckgo.com/?q=" + URLEncoder.encode(t, "UTF-8")
}

@SuppressLint("SetJavaScriptEnabled")
private class BrowserEngine(
    private val context: Context,
    private val onPage: (String) -> Unit,
    private val onProgress: (Int) -> Unit,
    private val onHistory: (Boolean) -> Unit,
    private val onBlocked: () -> Unit,
    private val onStandIn: () -> Unit,
) {
    @Volatile var matcher: DomainMatcher? = null
    private val filter = WebFilter { matcher ?: EMPTY }
    private val pageScript: String by lazy { buildPageScript(context) }
    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    val inFullscreen get() = fullscreenView != null

    val webView: WebView = WebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = true
        // Pop-ups and pop-unders: no new windows, scripts can't open them.
        settings.setSupportMultipleWindows(false)
        settings.javaScriptCanOpenWindowsAutomatically = false
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(this, pageScript, setOf("*"))
        }
        webViewClient = Client()
        webChromeClient = Chrome()
    }

    fun load(url: String) = webView.loadUrl(url)

    fun back() {
        if (inFullscreen) fullscreenCallback?.onCustomViewHidden() else if (webView.canGoBack()) webView.goBack()
    }

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
            when (val action = filter.decide(request.url.toString(), request.isForMainFrame)) {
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

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            // Ad redirects love intent:, market: and app-store links; stay on the web.
            val scheme = request.url.scheme?.lowercase()
            return scheme != "http" && scheme != "https"
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            onPage(url)
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                view.evaluateJavascript(pageScript, null) // older WebView: as early as we can
            }
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            onPage(url)
            onHistory(view.canGoBack())
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) = onProgress(newProgress)

        // Full-screen video.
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

        /** Generic element hiding (skipping sites that opted out) + the ad-blocker wall remover. */
        fun buildPageScript(context: Context): String {
            val assets = context.assets
            val css = runCatching { assets.open("lists/web/generic.css").bufferedReader().use { it.readText() } }.getOrDefault("")
            val excluded = runCatching {
                assets.open("lists/web/generic-excluded.txt").bufferedReader().use { r ->
                    r.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
                }
            }.getOrDefault(emptyList())
            val antinag = assets.open("web/antinag.js").bufferedReader().use { it.readText() }
            return """
                (function () {
                  if (window.__nullrouteCss) return; window.__nullrouteCss = true;
                  var ex = new Set(${JSONArray(excluded)});
                  var p = location.hostname.split('.');
                  for (var i = 0; i < p.length - 1; i++) if (ex.has(p.slice(i).join('.'))) return;
                  var s = document.createElement('style');
                  s.textContent = ${JSONObject.quote(css)};
                  (document.head || document.documentElement).appendChild(s);
                })();
            """.trimIndent() + "\n" + antinag
        }
    }
}
