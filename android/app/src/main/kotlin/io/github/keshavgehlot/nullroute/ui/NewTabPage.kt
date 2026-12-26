package io.github.keshavgehlot.nullroute.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.keshavgehlot.nullroute.VpnState
import io.github.keshavgehlot.nullroute.browser.Browser
import io.github.keshavgehlot.nullroute.browser.SearchEngine
import io.github.keshavgehlot.nullroute.browser.Visit
import io.github.keshavgehlot.nullroute.browser.hostOf
import io.github.keshavgehlot.nullroute.browser.siteName
import io.github.keshavgehlot.nullroute.browser.siteWord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat

private class Shortcut(val label: String, val url: String)

private val Starters = listOf(
    Shortcut("YouTube", "https://m.youtube.com/"), Shortcut("Wikipedia", "https://www.wikipedia.org/"),
    Shortcut("Reddit", "https://www.reddit.com/"), Shortcut("GitHub", "https://github.com/"),
    Shortcut("Instagram", "https://www.instagram.com/"), Shortcut("Amazon", "https://www.amazon.com/"),
    Shortcut("X", "https://x.com/"), Shortcut("BBC News", "https://www.bbc.com/news"),
)

@Composable
fun NewTabPage(browser: Browser, onSearch: () -> Unit, open: (Screen) -> Unit) {
    val tab = browser.active ?: return
    if (tab.private) return PrivateTabPage()
    val app = browser.app
    val ink = LocalInk.current
    val vpn by app.vpnState.collectAsState()
    val tick by app.logVersion.collectAsState()
    val settings by app.settings.state.collectAsState()
    val nf = remember { NumberFormat.getIntegerInstance() }
    val total = remember(tick, tab.id) { app.counter.total }
    val today = remember(tick, tab.id) { app.counter.today }

    // Your own most-visited sites push the starters out one by one.
    val sites by produceState(Starters, tab.id, settings.bookmarks) {
        value = withContext(Dispatchers.IO) {
            val top = runCatching { browser.history.top(20) }.getOrDefault(emptyList())
                .filter { v -> SearchEngine.entries.none { hostOf(it.url) == v.host } } // the bar already searches
                .map { Shortcut(nameOf(it), it.url.takeIf { u -> u.count { c -> c == '/' } <= 3 } ?: "https://${it.host}/") }
            (top + Starters).distinctBy { siteWord(hostOf(it.url)) }.take(8)
        }
    }

    HeroOver(
        least = 150.dp, modifier = Modifier.fillMaxSize(),
        hero = {
            Box {
                RouteLine(Modifier.fillMaxSize(), key = tab.id, top = 52.dp)
                Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("NullRoute", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TapIcon(Ic.Mask, "New private tab", tint = ink.text2) { browser.newTab(private = true) }
                }
            }
        },
    ) {
        Column {
            Column(Modifier.padding(horizontal = 24.dp).semantics(mergeDescendants = true) { }) {
                Text(
                    if (total == 0L) "Ads end here" else nf.format(total),
                    style = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum"),
                )
                Text(
                    when {
                        total == 0L -> "Trackers and pop-ups too. Open a site and watch the count."
                        today == 0L -> "ads and trackers stopped so far"
                        else -> "ads and trackers stopped · ${nf.format(today)} today"
                    },
                    style = MaterialTheme.typography.bodyMedium, color = ink.text2,
                )
            }
            Spacer(Modifier.height(24.dp))
            for (row in sites.chunked(4)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                    for (s in row) SiteTile(browser, s, Modifier.weight(1f)) { browser.load(tab, s.url) }
                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                }
                Spacer(Modifier.height(8.dp))
            }
            Spacer(Modifier.height(10.dp))
            Surface(
                onClick = { open(Screen.PROTECTION) }, shape = MaterialTheme.shapes.large, color = ink.surface,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            ) {
                Row(Modifier.padding(start = 18.dp, end = 14.dp, top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Block ads in other apps too", style = MaterialTheme.typography.titleSmall)
                        Text(
                            when (vpn) {
                                VpnState.Running -> "On for the whole phone"
                                VpnState.Starting -> "Starting…"
                                is VpnState.Failed -> "Couldn't start. Tap to see why."
                                VpnState.Stopped -> "Off. Filters games, news and social apps."
                            },
                            style = MaterialTheme.typography.bodySmall, color = if (vpn is VpnState.Failed) ink.stop else ink.text2,
                        )
                    }
                    InkSwitch(vpn == VpnState.Running || vpn == VpnState.Starting, { on -> LocalProtection.toggle(on) }, enabled = vpn != VpnState.Starting)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** Set by MainActivity, which owns Android's VPN permission dialog. */
object LocalProtection { var toggle: (Boolean) -> Unit = {} }

private fun nameOf(v: Visit): String =
    Starters.firstOrNull { siteWord(hostOf(it.url)) == siteWord(v.host) }?.label ?: siteName(v.host, v.title)

@Composable
private fun SiteTile(browser: Browser, s: Shortcut, modifier: Modifier, onClick: () -> Unit) {
    val ink = LocalInk.current
    val host = hostOf(s.url)
    var icon by remember(host) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(host) { icon = browser.icon(host) ?: browser.icon(host.removePrefix("m.")) ?: browser.icon("www." + host.removePrefix("m.")) }
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) {
            Box(Modifier.size(54.dp).clip(RoundedCornerShape(17.dp)).background(ink.surface), contentAlignment = Alignment.Center) { SiteIcon(icon, host, 28.dp) }
        } else SiteIcon(null, host, 54.dp)
        Text(s.label, style = MaterialTheme.typography.labelSmall, color = ink.text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PrivateTabPage() {
    val ink = LocalInk.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp), verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(64.dp).clip(RoundedCornerShape(20.dp)).background(ink.surfaceHigh), contentAlignment = Alignment.Center) {
            Icon(Ic.Mask, null, tint = ink.accent, modifier = Modifier.size(34.dp))
        }
        Spacer(Modifier.height(22.dp))
        Text("Private tab", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(10.dp))
        Text(
            "NullRoute won't remember the pages you open here. Cookies and site data are deleted when you close your last private tab.",
            style = MaterialTheme.typography.bodyLarge, color = ink.text2,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "Your network provider and the sites themselves can still see your visits. Downloads and bookmarks are kept.",
            style = MaterialTheme.typography.bodyMedium, color = ink.text3,
        )
        Spacer(Modifier.height(48.dp))
    }
}
