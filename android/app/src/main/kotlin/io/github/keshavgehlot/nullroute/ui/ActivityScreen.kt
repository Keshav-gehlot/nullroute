package io.github.keshavgehlot.nullroute.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.keshavgehlot.nullroute.NullRouteApp
import io.github.keshavgehlot.nullroute.core.DnsQuery
import io.github.keshavgehlot.nullroute.core.QueryEvent
import io.github.keshavgehlot.nullroute.core.Verdict
import io.github.keshavgehlot.nullroute.data.UserRule
import io.github.keshavgehlot.nullroute.vpn.NullRouteVpnService
import java.text.DateFormat
import java.util.Date

private enum class Filter(val label: String) { ALL("All"), BLOCKED("Blocked"), ALLOWED("Allowed") }

@Composable
fun ActivityScreen(app: NullRouteApp, modifier: Modifier) {
    val version by app.logVersion.collectAsState()
    val settings by app.settings.state.collectAsState()
    var filter by remember { mutableStateOf(Filter.ALL) }
    var selected by remember { mutableStateOf<QueryEvent?>(null) }
    val context = LocalContextCompat()
    val cs = MaterialTheme.colorScheme
    val dark = isSystemInDarkTheme()
    val blockedColor = if (dark) BlockedColorDark else BlockedColorLight
    val allowedColor = if (dark) AllowedColorDark else AllowedColorLight
    val timeFormat = remember { DateFormat.getTimeInstance(DateFormat.MEDIUM) }

    val snapshot = remember(version) { app.queryLog.snapshot() }
    val blockedCount = remember(snapshot) { snapshot.count { it.verdict.blocked } }
    val allowedCount = remember(snapshot) { snapshot.size - blockedCount }
    val events = remember(snapshot, filter) {
        snapshot.filter {
            when (filter) {
                Filter.ALL -> true
                Filter.BLOCKED -> it.verdict.blocked
                Filter.ALLOWED -> !it.verdict.blocked
            }
        }
    }

    Column(modifier.fillMaxSize()) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Activity", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "In-memory DNS log · cleared on restart",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = cs.surfaceVariant,
                    contentColor = cs.onSurface,
                    border = BorderStroke(1.dp, cs.outlineVariant),
                ) {
                    Text(
                        "${snapshot.size} events",
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 14.dp, bottom = 10.dp),
            ) {
                Filter.entries.forEach { f ->
                    val count = when (f) {
                        Filter.ALL -> snapshot.size
                        Filter.BLOCKED -> blockedCount
                        Filter.ALLOWED -> allowedCount
                    }
                    FilterChip(
                        selected = filter == f,
                        onClick = { filter = f },
                        shape = RoundedCornerShape(8.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = when (f) {
                                Filter.BLOCKED -> blockedColor.copy(alpha = 0.16f)
                                Filter.ALLOWED -> allowedColor.copy(alpha = 0.16f)
                                Filter.ALL -> cs.primaryContainer
                            },
                            selectedLabelColor = when (f) {
                                Filter.BLOCKED -> blockedColor
                                Filter.ALLOWED -> allowedColor
                                Filter.ALL -> cs.onPrimaryContainer
                            },
                        ),
                        label = {
                            Text(
                                "${f.label} · $count",
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            )
                        },
                    )
                }
            }
        }

        if (events.isEmpty()) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp)
                    .padding(bottom = LocalNavClearance.current),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(
                        shape = CircleShape,
                        color = cs.primaryContainer.copy(alpha = 0.65f),
                        contentColor = cs.primary,
                        modifier = Modifier.size(72.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Radar, contentDescription = null, modifier = Modifier.size(34.dp))
                        }
                    }
                    Text("No lookups yet", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Turn protection on and browse as usual. Blocked and allowed DNS requests appear here in real time.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 4.dp,
                    bottom = LocalNavClearance.current,
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // No stable key: identical lookups can repeat within the same millisecond.
                items(events) { e ->
                    val isFlagged = e.verdict.blocked || e.suspicious
                    val accent = if (isFlagged) blockedColor else allowedColor
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = cs.surface,
                        border = BorderStroke(
                            1.dp,
                            if (isFlagged) blockedColor.copy(alpha = 0.22f) else cs.outlineVariant,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .clickable { selected = e },
                    ) {
                        Row(
                            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(accent.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    when {
                                        e.suspicious -> Icons.Outlined.WarningAmber
                                        e.verdict.blocked -> Icons.Outlined.Block
                                        else -> Icons.Outlined.CheckCircle
                                    },
                                    contentDescription = null,
                                    tint = accent,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    e.name,
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = cs.onSurface,
                                )
                                Text(
                                    "${app.apps.label(e.uid)} · ${DnsQuery.typeName(e.type)} · ${timeFormat.format(Date(e.timeMillis))}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = accent.copy(alpha = 0.14f),
                                contentColor = accent,
                            ) {
                                Text(
                                    if (e.suspicious) "Suspicious" else verdictLabel(e.verdict),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    selected?.let { e ->
        val domain = e.name
        val rule = when (domain) {
            in settings.userAllowed -> UserRule.ALLOW
            in settings.userBlocked -> UserRule.BLOCK
            else -> null
        }
        val accent = if (e.verdict.blocked || e.suspicious) blockedColor else allowedColor
        AlertDialog(
            onDismissRequest = { selected = null },
            shape = MaterialTheme.shapes.large,
            icon = {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(accent.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (e.verdict.blocked) Icons.Outlined.Block else Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = accent,
                    )
                }
            },
            title = {
                Text(
                    domain,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = accent.copy(alpha = 0.14f),
                        contentColor = accent,
                    ) {
                        Text(
                            if (e.suspicious) "Suspicious" else verdictLabel(e.verdict),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    Text(
                        when (e.verdict) {
                            Verdict.BLOCKED_BY_LIST -> "Blocked by a filter list. Allow it if an app or site is broken."
                            Verdict.BLOCKED_BY_USER -> "Blocked by your own rule."
                            Verdict.ALLOWED_BY_USER -> "Allowed by your own rule."
                            Verdict.ALLOWED_BY_LIST -> "Explicitly allowed by a filter list."
                            Verdict.ALLOWED -> "Not on any blocklist."
                            Verdict.BLOCKED_BY_CNAME ->
                                "This looks like part of the site, but it secretly points to the tracker " +
                                    "${e.cnameTarget ?: "a tracker"} (CNAME cloaking). Allow it if the site breaks."
                            Verdict.BLOCKED_BY_HEURISTIC ->
                                "This name is on no list, but it looks machine-generated — a pattern used by " +
                                    "malware and throwaway tracking domains. You turned on blocking for these."
                            Verdict.BLOCKED_BY_REPUTATION ->
                                "${e.reputationMatch ?: "This domain"} is on a phishing, scam or malware feed " +
                                    "(HaGeZi Threat Intelligence / Phishing.Database). Only allow it if you're sure it's safe."
                            Verdict.BLOCKED_BY_SNI ->
                                "An app connected to this site without a normal DNS lookup (its own resolver or a " +
                                    "hard-coded address). NullRoute read the site name from the connection and blocked it."
                            Verdict.ALLOWED_FOR_COMPAT ->
                                "This is an ad loader that sites and video players check for to detect ad blockers, so " +
                                    "NullRoute let it through. The ads it would fetch are still blocked. " +
                                    "Change this under Settings › Ad-blocker detection."
                            Verdict.DOH_CANARY ->
                                "Firefox checks this name to decide whether to bypass system DNS. " +
                                    "NullRoute answers \"doesn't exist\" so Firefox stays filtered."
                        } + (if (e.suspicious) " Its name looks machine-generated, a pattern used by malware " +
                            "and throwaway tracking domains, so it's worth a second look." else "") +
                            "\n\nRequested by ${app.apps.label(e.uid)} · ${DnsQuery.typeName(e.type)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                val next = if (e.verdict.blocked) UserRule.ALLOW else UserRule.BLOCK
                TextButton(onClick = {
                    app.settings.setUserRule(domain, if (rule == next) null else next)
                    NullRouteVpnService.reload(context)
                    selected = null
                }) { Text(if (next == UserRule.ALLOW) "Always allow" else "Always block") }
            },
            dismissButton = {
                if (rule != null) TextButton(onClick = {
                    app.settings.setUserRule(domain, null)
                    NullRouteVpnService.reload(context)
                    selected = null
                }) { Text("Remove my rule") }
                else TextButton(onClick = { selected = null }) { Text("Close") }
            },
        )
    }
}

@Composable
private fun LocalContextCompat() = androidx.compose.ui.platform.LocalContext.current

private fun verdictLabel(v: Verdict) = when (v) {
    Verdict.BLOCKED_BY_LIST -> "Blocked"
    Verdict.BLOCKED_BY_CNAME -> "Cloaked"
    Verdict.DOH_CANARY -> "DoH check"
    Verdict.BLOCKED_BY_HEURISTIC -> "Generated"
    Verdict.BLOCKED_BY_USER -> "User block"
    Verdict.BLOCKED_BY_REPUTATION -> "Threat"
    Verdict.BLOCKED_BY_SNI -> "SNI block"
    Verdict.ALLOWED_FOR_COMPAT -> "Compat"
    Verdict.ALLOWED_BY_USER -> "User allow"
    Verdict.ALLOWED_BY_LIST, Verdict.ALLOWED -> "Allowed"
}
