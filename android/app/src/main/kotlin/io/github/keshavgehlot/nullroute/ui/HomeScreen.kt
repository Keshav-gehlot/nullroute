package io.github.keshavgehlot.nullroute.ui

import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.GppGood
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.keshavgehlot.nullroute.NullRouteApp
import io.github.keshavgehlot.nullroute.VpnState
import io.github.keshavgehlot.nullroute.ndk.NullRouteNative
import io.github.keshavgehlot.nullroute.vpn.NullRouteVpnService
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

@Composable
fun HomeScreen(app: NullRouteApp, modifier: Modifier, onStart: () -> Unit, onStop: () -> Unit) {
    val state by app.vpnState.collectAsState()
    val settings by app.settings.state.collectAsState()
    val logVersion by app.logVersion.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    val t = LocalNullRouteTokens.current
    var updateMessage by remember { mutableStateOf<String?>(null) }
    var updating by remember { mutableStateOf(false) }
    val nf = remember { NumberFormat.getIntegerInstance() }
    val animationsOn = remember {
        AndroidSettings.Global.getFloat(
            context.contentResolver,
            AndroidSettings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) > 0f
    }

    val running = state == VpnState.Running
    val busy = state == VpnState.Starting
    val failed = state is VpnState.Failed
    val allowedAccent = t.success
    val blockedAccent = t.error

    // Read on each log tick so the counters stay live while the screen is open.
    val blockedToday = remember(logVersion, running) { app.settings.blockedToday() }
    val blockedTotal = remember(logVersion, running) { app.settings.blockedTotal() }
    val (sessionBlocked, sessionQueries) = remember(logVersion) { app.queryLog.counts() }
    val blockRatio = if (sessionQueries > 0) (sessionBlocked.toFloat() / sessionQueries.toFloat()).coerceIn(0f, 1f) else 0f
    val animatedRatio by animateFloatAsState(
        targetValue = blockRatio,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "ratio",
    )
    val privateDnsMode = remember(running) {
        AndroidSettings.Global.getString(context.contentResolver, "private_dns_mode")
    }

        val statusColor by animateColorAsState(
            when {
                running -> t.primary
                failed -> t.error
                busy -> t.warning
                else -> t.textDisabled
            },
            label = "statusColor",
        )
    val statusText = when (state) {
        VpnState.Running -> "Protected"
        VpnState.Starting -> "Starting"
        VpnState.Stopped -> "Standby"
        is VpnState.Failed -> "Attention"
    }

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // ---- Branded Header ---------------------------------------------------
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (running) t.primaryContainer else t.surfaceElevated,
                    contentColor = if (running) t.primaryText else t.textSecondary,
                    border = BorderStroke(1.dp, if (running) t.primary.copy(alpha = 0.5f) else t.border),
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Shield, contentDescription = null, modifier = Modifier.size(22.dp))
                    }
                }
                Column {
                    Text("NullRoute", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "On-device DNS & SNI firewall",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
            StatusPill(label = statusText, dotColor = statusColor, pulsing = running || busy, animationsOn = animationsOn)
        }

        // ---- Hero Protection Instrument Panel (solid tonal, zero gradient) -----
        val heroBg by animateColorAsState(
            when {
                running -> t.surfaceElevated
                failed -> t.errorContainer
                else -> t.surface
            },
            spring(stiffness = Spring.StiffnessLow),
            label = "heroBg",
        )
        val heroFg = if (failed) t.onErrorContainer else t.textPrimary
        val heroMuted = if (failed) t.onErrorContainer.copy(alpha = 0.8f) else t.textSecondary
        val heroBorder = when {
            running -> t.primary.copy(alpha = 0.55f)
            failed -> t.error.copy(alpha = 0.55f)
            else -> t.border
        }

        Surface(
            shape = MaterialTheme.shapes.large,
            border = BorderStroke(1.dp, heroBorder),
            color = heroBg,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                // Sharp industrial signal bar — amber only when actively protecting.
                Box(
                    Modifier
                        .width(4.dp)
                        .fillMaxHeight()
                        .background(
                            when {
                                running -> t.primary
                                busy -> t.warning
                                failed -> t.error
                                else -> t.border
                            },
                        ),
                )
                Column(Modifier.weight(1f).padding(20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                when (state) {
                                    VpnState.Running -> "Blocking ads & trackers"
                                    VpnState.Starting -> "Starting local VPN…"
                                    VpnState.Stopped -> "Protection is paused"
                                    is VpnState.Failed -> "Couldn't start VPN"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = heroFg,
                            )
                            Text(
                                if (settings.fullTunnel) "Full-tunnel SNI + DNS inspection" else "Lightweight DNS-only tunnel",
                                style = MaterialTheme.typography.bodySmall,
                                color = heroMuted,
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (running) t.primaryContainer else t.surfaceSubtle,
                            contentColor = if (running) t.primaryText else t.textSecondary,
                            border = BorderStroke(1.dp, if (running) t.primary.copy(alpha = 0.4f) else t.borderSubtle),
                            modifier = Modifier.size(44.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (busy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                        color = t.primaryText,
                                    )
                                } else {
                                    Icon(
                                        if (running) Icons.Outlined.GppGood else Icons.Outlined.Shield,
                                        contentDescription = null,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                        }
                    }

                    (state as? VpnState.Failed)?.let {
                        Text(it.message, style = MaterialTheme.typography.bodySmall, color = t.error)
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            nf.format(blockedToday),
                            style = MaterialTheme.typography.displayMedium.copy(
                                fontSize = 54.sp,
                                lineHeight = 56.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            color = heroFg,
                        )
                        Text(
                            "requests blocked today",
                            style = MaterialTheme.typography.bodySmall,
                            color = heroMuted,
                        )
                    }

                    // Precision linear filter-rate bar.
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                "SESSION FILTER RATE",
                                style = MaterialTheme.typography.labelSmall,
                                color = heroMuted,
                            )
                            Text(
                                if (sessionQueries > 0) "${(blockRatio * 100).toInt()}% blocked" else "No queries yet",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = if (running) t.primaryText else heroFg,
                            )
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .background(t.borderSubtle),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(animatedRatio)
                                    .height(4.dp)
                                    .background(if (running) t.primary else t.secondary),
                            )
                        }
                    }

                    if (running || busy) {
                        OutlinedButton(
                            onClick = onStop,
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, t.border),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = heroFg),
                        ) {
                            Icon(Icons.Outlined.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Pause protection", style = MaterialTheme.typography.labelLarge)
                        }
                    } else {
                        Button(
                            onClick = onStart,
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = t.primary, contentColor = t.onPrimary),
                        ) {
                            Icon(Icons.Outlined.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Enable protection", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }

        // ---- Private DNS conflict warning ------------------------------------
        if (privateDnsMode == "hostname") {
            Notice(
                title = "Private DNS is bypassing NullRoute",
                body = "Android sends lookups straight to your Private DNS provider, so nothing can be filtered. " +
                    "Set Private DNS to Off or Automatic.",
                action = "Open network settings",
            ) {
                runCatching { context.startActivity(Intent(AndroidSettings.ACTION_WIRELESS_SETTINGS)) }
            }
        }

        // ---- Live Telemetry Cards --------------------------------------------
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricTile(
                icon = Icons.Outlined.VerifiedUser,
                label = "All time blocked",
                value = nf.format(blockedTotal),
                accent = cs.primary,
                modifier = Modifier.weight(1f),
            )
            MetricTile(
                icon = Icons.Outlined.Dns,
                label = "Session lookups",
                value = nf.format(sessionQueries),
                accent = t.secondary,
                modifier = Modifier.weight(1f),
            )
        }

        // ---- Live Shield Controls --------------------------------------------
        Text(
            "Defense layers",
            style = MaterialTheme.typography.titleSmall,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp, start = 4.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            DefensePill(
                label = "Threat feeds",
                active = settings.reputation,
                icon = Icons.Outlined.Security,
                onClick = {
                    app.settings.setReputation(!settings.reputation)
                    NullRouteVpnService.reload(context)
                },
                modifier = Modifier.weight(1f),
            )
            DefensePill(
                label = "DGA guard",
                active = settings.blockSuspicious,
                icon = Icons.Outlined.WarningAmber,
                onClick = {
                    app.settings.setBlockSuspicious(!settings.blockSuspicious)
                    NullRouteVpnService.reload(context)
                },
                modifier = Modifier.weight(1f),
            )
            DefensePill(
                label = "SNI inspect",
                active = settings.fullTunnel,
                icon = Icons.Outlined.GppGood,
                onClick = {
                    app.settings.setFullTunnel(!settings.fullTunnel)
                    NullRouteVpnService.restart(context)
                },
                modifier = Modifier.weight(1f),
            )
        }

        // ---- Blocklist Freshness Card ----------------------------------------
        Surface(
            shape = MaterialTheme.shapes.large,
            color = cs.surface,
            border = BorderStroke(1.dp, cs.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Compiled blocklists", style = MaterialTheme.typography.titleMedium)
                        val updated = if (settings.listsUpdatedAt > 0) {
                            "Updated " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(settings.listsUpdatedAt))
                        } else {
                            "Bundled with this build"
                        }
                        Text(updated, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                    val count = app.lists.domainCount
                    if (count > 0) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = t.primaryContainer,
                            contentColor = t.onPrimaryContainer,
                            border = BorderStroke(1.dp, t.primary.copy(alpha = 0.35f)),
                        ) {
                            Text(
                                nf.format(count),
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
                Text(
                    "EasyList, EasyPrivacy, StevenBlack hosts & HaGeZi threat prefixes — SHA-256 verified before loading.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
                updateMessage?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (it.startsWith("Update failed")) cs.error else cs.primary,
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = t.surfaceElevated,
                        contentColor = t.textSecondary,
                        border = BorderStroke(1.dp, t.borderSubtle),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Outlined.Memory, contentDescription = null, modifier = Modifier.size(14.dp))
                            Text(
                                NullRouteNative.engineLabel(),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    OutlinedButton(
                        enabled = !updating,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, t.border),
                        onClick = {
                            updating = true
                            scope.launch {
                                updateMessage = try {
                                    val r = app.lists.update()
                                    if (r.changed) {
                                        NullRouteVpnService.reload(context)
                                        "Updated to ${nf.format(r.domains)} domains"
                                    } else {
                                        "Already up to date"
                                    }
                                } catch (e: Exception) {
                                    "Update failed: ${e.message}"
                                }
                                updating = false
                            }
                        },
                    ) {
                        if (updating) {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                            Text("Checking…")
                        } else {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Check updates")
                        }
                    }
                }
            }
        }

        // ---- Privacy note ----------------------------------------------------
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = cs.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(
                    Icons.Outlined.VerifiedUser,
                    contentDescription = null,
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(16.dp).padding(top = 2.dp),
                )
                Text(
                    "All filtering runs locally on your phone. Query history stays in RAM only and clears when protection restarts.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height((LocalNavClearance.current - 16.dp).coerceAtLeast(0.dp)))
    }
}

@Composable
private fun StatusPill(label: String, dotColor: Color, pulsing: Boolean, animationsOn: Boolean) {
    val cs = MaterialTheme.colorScheme
    val alpha = if (pulsing && animationsOn) {
        val transition = rememberInfiniteTransition(label = "statusDot")
        transition.animateFloat(
            0.35f,
            1f,
            infiniteRepeatable(tween(900), RepeatMode.Reverse),
            label = "dotAlpha",
        ).value
    } else 1f

    Surface(
        shape = RoundedCornerShape(6.dp),
        color = cs.surface,
        border = BorderStroke(1.dp, cs.outline),
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor.copy(alpha = alpha)))
            Text(label.uppercase(), style = MaterialTheme.typography.labelSmall, color = cs.onSurface)
        }
    }
}

@Composable
private fun MetricTile(
    icon: ImageVector,
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = cs.surface,
        border = BorderStroke(1.dp, cs.outlineVariant),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = accent.copy(alpha = 0.14f),
                contentColor = accent,
                modifier = Modifier.size(34.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    value,
                    style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(label, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DefensePill(
    label: String,
    active: Boolean,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (active) cs.primaryContainer else cs.surface, label = "dpBg")
    val fg by animateColorAsState(if (active) cs.onPrimaryContainer else cs.onSurfaceVariant, label = "dpFg")
    val border by animateColorAsState(if (active) cs.primary.copy(alpha = 0.45f) else cs.outlineVariant, label = "dpBorder")

    Surface(
        modifier = modifier.clip(MaterialTheme.shapes.medium).clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = bg,
        border = BorderStroke(1.dp, border),
    ) {
        Column(
            Modifier.padding(horizontal = 10.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(icon, contentDescription = null, tint = if (active) cs.primary else fg, modifier = Modifier.size(20.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (active) "ON" else "OFF",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = if (active) cs.primary else cs.onSurfaceVariant.copy(alpha = 0.7f),
            )
        }
    }
}

@Composable
fun Notice(title: String, body: String, action: String?, onAction: () -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.large,
        color = cs.tertiaryContainer,
        border = BorderStroke(1.dp, cs.tertiary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(
                Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = cs.onTertiaryContainer,
                modifier = Modifier.size(22.dp).padding(top = 2.dp),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = cs.onTertiaryContainer)
                Text(body, style = MaterialTheme.typography.bodySmall, color = cs.onTertiaryContainer.copy(alpha = 0.88f))
                if (action != null) {
                    OutlinedButton(
                        onClick = onAction,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, cs.onTertiaryContainer.copy(alpha = 0.4f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = cs.onTertiaryContainer),
                    ) {
                        Text(action, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}
