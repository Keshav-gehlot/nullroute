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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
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
    val dark = isSystemInDarkTheme()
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
    val allowedAccent = if (dark) AllowedColorDark else AllowedColorLight
    val blockedAccent = if (dark) BlockedColorDark else BlockedColorLight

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
            running -> allowedAccent
            failed -> blockedAccent
            busy -> cs.tertiary
            else -> cs.outline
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
                    shape = RoundedCornerShape(14.dp),
                    color = if (running) cs.primary else cs.primaryContainer,
                    contentColor = if (running) cs.onPrimary else cs.onPrimaryContainer,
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

        // ---- Hero Protection Card ---------------------------------------------
        val heroTop by animateColorAsState(
            when {
                running -> if (dark) Color(0xFF1E3572) else Color(0xFF2855E8)
                failed -> cs.errorContainer
                else -> cs.surface
            },
            spring(stiffness = Spring.StiffnessLow),
            label = "heroTop",
        )
        val heroBottom by animateColorAsState(
            when {
                running -> if (dark) Color(0xFF111D3F) else Color(0xFF1B3CAE)
                failed -> cs.surface
                else -> cs.surfaceContainer
            },
            spring(stiffness = Spring.StiffnessLow),
            label = "heroBottom",
        )
        val heroFg = when {
            running -> Color.White
            failed -> cs.onErrorContainer
            else -> cs.onSurface
        }
        val heroMuted = heroFg.copy(alpha = if (running) 0.78f else 0.68f)
        val heroBorder = when {
            running -> Color.White.copy(alpha = 0.16f)
            failed -> cs.error.copy(alpha = 0.35f)
            else -> cs.outlineVariant
        }

        val pulseTransition = rememberInfiniteTransition(label = "shieldPulse")
        val pulse by pulseTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart),
            label = "pulse",
        )

        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            border = BorderStroke(1.dp, heroBorder),
            color = Color.Transparent,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                Modifier
                    .background(Brush.linearGradient(listOf(heroTop, heroBottom)))
                    .padding(24.dp),
            ) {
                // Subtle radar arcs drawn behind the hero content when active.
                if ((running || busy) && animationsOn) {
                    Canvas(Modifier.matchParentSize()) {
                        val origin = Offset(size.width * 0.88f, size.height * 0.24f)
                        val maxR = size.minDimension * 0.82f
                        listOf(pulse, (pulse + 0.5f) % 1f).forEach { p ->
                            drawCircle(
                                color = Color.White.copy(alpha = (1f - p) * 0.14f),
                                radius = 24.dp.toPx() + maxR * p,
                                center = origin,
                                style = Stroke(width = 1.5.dp.toPx()),
                            )
                        }
                        drawCircle(
                            color = Color.White.copy(alpha = 0.08f),
                            radius = maxR * 0.45f,
                            center = origin,
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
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
                            shape = CircleShape,
                            color = if (running) Color.White.copy(alpha = 0.14f) else cs.surfaceContainerHigh,
                            contentColor = if (running) Color.White else cs.primary,
                            modifier = Modifier.size(48.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (busy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(22.dp),
                                        strokeWidth = 2.5.dp,
                                        color = heroFg,
                                    )
                                } else {
                                    Icon(
                                        if (running) Icons.Outlined.GppGood else Icons.Outlined.Shield,
                                        contentDescription = null,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                            }
                        }
                    }

                    (state as? VpnState.Failed)?.let {
                        Text(it.message, style = MaterialTheme.typography.bodySmall, color = cs.error)
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            nf.format(blockedToday),
                            style = MaterialTheme.typography.displayMedium.copy(
                                fontSize = 64.sp,
                                lineHeight = 64.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            color = heroFg,
                        )
                        Text(
                            "requests blocked today",
                            style = MaterialTheme.typography.bodyMedium,
                            color = heroMuted,
                        )
                    }

                    // Live blocked/allowed ratio bar driven by session telemetry.
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                "Session filter rate",
                                style = MaterialTheme.typography.labelSmall,
                                color = heroMuted,
                            )
                            Text(
                                if (sessionQueries > 0) "${(blockRatio * 100).toInt()}% blocked" else "No queries yet",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = heroFg,
                            )
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(50))
                                .background(heroFg.copy(alpha = if (running) 0.22f else 0.12f)),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(animatedRatio)
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(if (running) Color.White else cs.primary),
                            )
                        }
                    }

                    if (running || busy) {
                        OutlinedButton(
                            onClick = onStop,
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth().height(54.dp),
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, heroFg.copy(alpha = 0.38f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = heroFg),
                        ) {
                            Icon(Icons.Outlined.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Pause protection", style = MaterialTheme.typography.labelLarge)
                        }
                    } else {
                        Button(
                            onClick = onStart,
                            modifier = Modifier.fillMaxWidth().height(54.dp),
                            shape = RoundedCornerShape(50),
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
            ) { context.startActivity(Intent(AndroidSettings.ACTION_WIRELESS_SETTINGS)) }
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
                accent = if (dark) AllowedColorDark else AllowedColorLight,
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
                            shape = RoundedCornerShape(50),
                            color = cs.primaryContainer,
                            contentColor = cs.onPrimaryContainer,
                        ) {
                            Text(
                                nf.format(count),
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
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
                        shape = RoundedCornerShape(50),
                        color = cs.surfaceContainerHigh,
                        contentColor = cs.onSurfaceVariant,
                    ) {
                        Row(
                            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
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
                        shape = RoundedCornerShape(50),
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
        shape = RoundedCornerShape(50),
        color = cs.surface,
        border = BorderStroke(1.dp, cs.outlineVariant),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor.copy(alpha = alpha)))
            Text(label, style = MaterialTheme.typography.labelMedium, color = cs.onSurface)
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
                shape = CircleShape,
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
                        shape = RoundedCornerShape(50),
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
