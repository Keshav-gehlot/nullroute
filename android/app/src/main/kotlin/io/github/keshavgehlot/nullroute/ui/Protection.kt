package io.github.keshavgehlot.nullroute.ui

import android.content.Intent
import android.provider.Settings as AndroidSettings
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.keshavgehlot.nullroute.NullRouteApp
import io.github.keshavgehlot.nullroute.VpnState
import io.github.keshavgehlot.nullroute.core.DnsQuery
import io.github.keshavgehlot.nullroute.core.QueryEvent
import io.github.keshavgehlot.nullroute.data.UserRule
import io.github.keshavgehlot.nullroute.core.Verdict
import io.github.keshavgehlot.nullroute.vpn.NullRouteVpnService
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.TextStyle

/** Blocking for every other app on the phone, through Android's local VPN. */
@Composable
fun ProtectionScreen(app: NullRouteApp, onBack: () -> Unit, onToggle: (Boolean) -> Unit, open: (Screen) -> Unit) {
    val state by app.vpnState.collectAsState()
    val s by app.settings.state.collectAsState()
    val tick by app.logVersion.collectAsState()
    val context = LocalContext.current
    val ink = LocalInk.current
    val nf = remember { NumberFormat.getIntegerInstance() }
    val on = state == VpnState.Running
    val today = remember(tick, on) { app.counter.today }
    val week = remember(tick, on) { app.counter.week() }
    val privateDns = remember(on) { AndroidSettings.Global.getString(context.contentResolver, "private_dns_mode") }

    Page("Protect other apps", onBack) {
        Surface(shape = RoundedCornerShape(28.dp), color = if (on) ink.accentSoft else ink.surface, contentColor = if (on) ink.onAccentSoft else ink.text, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
            Column(Modifier.padding(22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NullMark(size = 40.dp, color = if (on) ink.accent else ink.text3, on = on)
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(
                            when (state) { VpnState.Running -> "On"; VpnState.Starting -> "Starting…"; VpnState.Stopped -> "Off"; is VpnState.Failed -> "Couldn't start" },
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Text(
                            (state as? VpnState.Failed)?.message ?: if (on) "Ads and trackers are blocked in every app" else "Only this browser is protected",
                            style = MaterialTheme.typography.bodySmall, color = if (on) ink.onAccentSoft else ink.text2,
                        )
                    }
                    InkSwitch(on || state == VpnState.Starting, onToggle, enabled = state != VpnState.Starting)
                }
                Spacer(Modifier.height(22.dp))
                Text(nf.format(today), style = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum"))
                Text("stopped today, browser included", style = MaterialTheme.typography.bodyMedium, color = if (on) ink.onAccentSoft else ink.text2)
                if (week.any { it > 0 }) WeekBars(week, on, Modifier.padding(top = 20.dp))
            }
        }

        if (privateDns == "hostname") Surface(shape = MaterialTheme.shapes.large, color = ink.stopSoft, modifier = Modifier.fillMaxWidth().padding(top = 12.dp), onClick = {
            runCatching { context.startActivity(Intent(AndroidSettings.ACTION_WIRELESS_SETTINGS)) }
        }) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Private DNS is getting in the way", style = MaterialTheme.typography.titleSmall, color = ink.stop)
                Text("Your phone sends look-ups straight to its Private DNS provider, so nothing can be filtered. Tap to open network settings and set Private DNS to Off or Automatic.", style = MaterialTheme.typography.bodySmall, color = ink.text)
            }
        }

        Group("What it blocks") {
            SwitchRow("Phishing and malware sites", s.reputation, "Checked against a list on your phone, so the check tells no one which sites you open.") {
                app.settings.setReputation(it); NullRouteVpnService.reload(context)
            }
            SwitchRow("Machine-made addresses", s.blockSuspicious, "New malware and tracker domains that aren't on any list yet. Wrong about once in 700.") {
                app.settings.setBlockSuspicious(it); NullRouteVpnService.reload(context)
            }
            SwitchRow("Check every connection", s.fullTunnel, "Also catches apps that avoid your phone's DNS. Uses more battery.") {
                app.settings.setFullTunnel(it); NullRouteVpnService.restart(context)
            }
        }
        Group("Details") {
            ItemRow("Activity", body = "What apps looked up, and what was stopped", icon = Ic.Pulse, trailing = { Chevron() }) { open(Screen.ACTIVITY) }
            ItemRow("Apps to leave alone", body = if (s.excludedApps.isEmpty()) "None" else "${s.excludedApps.size} apps", icon = Ic.Apps, trailing = { Chevron() }) { open(Screen.APPS) }
            ItemRow("My blocked and allowed sites", body = "${s.userBlocked.size} blocked · ${s.userAllowed.size} allowed", icon = Ic.Rules, trailing = { Chevron() }) { open(Screen.RULES) }
            ItemRow("DNS server", body = s.upstream.label, icon = Ic.Dns, trailing = { Chevron() }) { open(Screen.DNS) }
        }
        Text(
            "It works as a VPN on the phone itself. Your traffic doesn't go through any NullRoute server.",
            style = MaterialTheme.typography.bodySmall, color = ink.text2, modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
        )
    }
}

@Composable
private fun WeekBars(week: List<Long>, on: Boolean, modifier: Modifier) {
    val ink = LocalInk.current
    val most = week.max().coerceAtLeast(1)
    val today = remember { LocalDate.now() }
    val locale = LocalConfiguration.current.locales[0]
    Row(modifier.fillMaxWidth().height(92.dp).clearAndSetSemantics { contentDescription = "Last seven days: " + week.joinToString() }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        week.forEachIndexed { i, n ->
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    Box(
                        Modifier.fillMaxWidth().fillMaxHeight((n / most.toFloat()).coerceAtLeast(0.045f)).clip(RoundedCornerShape(7.dp))
                            .background(if (i == 6) ink.accent else if (on) ink.accent.copy(alpha = 0.32f) else ink.line),
                    )
                }
                Text(
                    if (i == 6) "Today" else today.minusDays(6L - i).dayOfWeek.getDisplayName(TextStyle.SHORT, locale),
                    style = MaterialTheme.typography.labelSmall, color = if (on) ink.onAccentSoft else ink.text2, maxLines = 1, textAlign = TextAlign.Center, modifier = Modifier.wrapContentWidth(unbounded = true).padding(top = 6.dp),
                )
            }
        }
    }
}

// ---- activity ----------------------------------------------------------------------------------

@Composable
fun ActivityScreen(app: NullRouteApp, onBack: () -> Unit) {
    val tick by app.logVersion.collectAsState()
    var show by remember { mutableIntStateOf(0) }
    var picked by remember { mutableStateOf<QueryEvent?>(null) }
    val ink = LocalInk.current
    val all = remember(tick) { app.queryLog.snapshot() }
    val events = remember(all, show) { if (show == 0) all else all.filter { it.verdict.blocked == (show == 1) } }
    Column(Modifier.fillMaxSize().background(ink.background)) {
        PageHeader("Activity", onBack)
        Segments(listOf("All", "Blocked", "Allowed"), show, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) { show = it }
        if (events.isEmpty()) EmptyState(
            Ic.Pulse, if (all.isEmpty()) "Nothing here yet" else "None of these",
            if (all.isEmpty()) "Turn on protection for other apps and their look-ups appear here. The list lives in memory only and is gone when protection restarts." else "Switch to All to see everything.",
        )
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
            items(events) { e -> // no key: identical look-ups can share a millisecond
                ItemRow(
                    e.name, maxBodyLines = 1, body = "${app.apps.label(e.uid)} · ${DateUtils.formatDateTime(LocalContext.current, e.timeMillis, DateUtils.FORMAT_SHOW_TIME)}",
                    leading = { NullMark(size = 24.dp, color = if (e.verdict.blocked) ink.stop else ink.text3, on = e.verdict.blocked) },
                    trailing = { Text(label(e), style = MaterialTheme.typography.labelMedium, color = if (e.verdict.blocked || e.suspicious) ink.stop else ink.text2) },
                ) { picked = e }
            }
        }
    }
    picked?.let { e -> EventSheet(app, e) { picked = null } }
}

@Composable
private fun EventSheet(app: NullRouteApp, e: QueryEvent, onClose: () -> Unit) {
    val s by app.settings.state.collectAsState()
    val context = LocalContext.current
    val ink = LocalInk.current
    val rule = when (e.name) { in s.userAllowed -> UserRule.ALLOW; in s.userBlocked -> UserRule.BLOCK; else -> null }
    fun set(r: UserRule?) { app.settings.setUserRule(e.name, r); NullRouteVpnService.reload(context) }
    Sheet(onClose) { then ->
        Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(e.name, style = MaterialTheme.typography.titleLarge)
            Text("${label(e)} · ${app.apps.label(e.uid)} · ${DnsQuery.typeName(e.type)}", style = MaterialTheme.typography.bodySmall, color = if (e.verdict.blocked) ink.stop else ink.text2)
            Text(explain(e), style = MaterialTheme.typography.bodyMedium, color = ink.text2, modifier = Modifier.padding(vertical = 8.dp))
            if (rule != null) BigButton("Remove my rule", Modifier.fillMaxWidth(), soft = true) { then { set(null) } }
            else BigButton(if (e.verdict.blocked) "Always allow this site" else "Always block this site", Modifier.fillMaxWidth(), soft = e.verdict.blocked) {
                then { set(if (e.verdict.blocked) UserRule.ALLOW else UserRule.BLOCK) }
            }
        }
    }
}

private fun label(e: QueryEvent) = if (e.suspicious && !e.verdict.blocked) "Suspicious" else when (e.verdict) {
    Verdict.BLOCKED_BY_LIST, Verdict.BLOCKED_BY_SNI -> "Blocked"
    Verdict.BLOCKED_BY_CNAME -> "Disguised"
    Verdict.BLOCKED_BY_HEURISTIC -> "Machine-made"
    Verdict.BLOCKED_BY_USER -> "Your rule"
    Verdict.BLOCKED_BY_REPUTATION -> "Dangerous"
    Verdict.DOH_CANARY -> "DNS check"
    Verdict.ALLOWED_BY_USER -> "Your rule"
    Verdict.ALLOWED_FOR_COMPAT, Verdict.ALLOWED_BY_LIST, Verdict.ALLOWED -> "Allowed"
}

private fun explain(e: QueryEvent): String = when (e.verdict) {
    Verdict.BLOCKED_BY_LIST -> "It's on a filter list. Allow it if an app or site stopped working."
    Verdict.BLOCKED_BY_USER -> "You blocked this site."
    Verdict.ALLOWED_BY_USER -> "You allowed this site."
    Verdict.ALLOWED_BY_LIST -> "A filter list says to leave this one alone."
    Verdict.ALLOWED -> "It isn't on any blocklist."
    Verdict.BLOCKED_BY_CNAME -> "It looks like part of the site you're using, but it's an alias for the tracker ${e.cnameTarget ?: "behind it"}. Allow it if the site breaks."
    Verdict.BLOCKED_BY_HEURISTIC -> "It isn't on a list, but the name looks machine-made, the way malware and throwaway trackers name themselves."
    Verdict.BLOCKED_BY_REPUTATION -> "${e.reputationMatch ?: "This site"} is on a phishing, scam or malware list. Only allow it if you're sure."
    Verdict.BLOCKED_BY_SNI -> "An app went around your phone's DNS to reach this site. NullRoute read the name from the connection itself and stopped it."
    Verdict.ALLOWED_FOR_COMPAT -> "Sites and players check for this ad loader to spot ad blockers, so it's let through. The ads it asks for are still blocked. You can change this in Settings."
    Verdict.DOH_CANARY -> "Firefox asks for this name to decide whether to skip your phone's DNS. NullRoute answers so that Firefox stays filtered."
} + if (e.suspicious && !e.verdict.blocked) " The name does look machine-made, so it's worth a second look." else ""
