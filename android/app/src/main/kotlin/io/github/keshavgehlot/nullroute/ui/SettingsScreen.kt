package io.github.keshavgehlot.nullroute.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import io.github.keshavgehlot.nullroute.BuildConfig
import io.github.keshavgehlot.nullroute.NullRouteApp
import io.github.keshavgehlot.nullroute.auth.GoogleAccountCard
import io.github.keshavgehlot.nullroute.compliance.ComplianceStore
import io.github.keshavgehlot.nullroute.compliance.PrivacySummaryCard
import io.github.keshavgehlot.nullroute.core.CompatMode
import io.github.keshavgehlot.nullroute.core.DomainMatcher
import io.github.keshavgehlot.nullroute.data.AppInfo
import io.github.keshavgehlot.nullroute.data.ListUpdateWorker
import io.github.keshavgehlot.nullroute.data.SyncManager
import io.github.keshavgehlot.nullroute.data.SyncResult
import io.github.keshavgehlot.nullroute.data.Upstream
import io.github.keshavgehlot.nullroute.data.UserRule
import io.github.keshavgehlot.nullroute.ndk.NullRouteNative
import io.github.keshavgehlot.nullroute.vpn.NullRouteVpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

private enum class Page { MAIN, APPS, COMPAT_APPS, RULES }

@Composable
fun SettingsScreen(app: NullRouteApp, modifier: Modifier) {
    var page by remember { mutableStateOf(Page.MAIN) }
    BackHandler(enabled = page != Page.MAIN) { page = Page.MAIN }
    AnimatedContent(
        targetState = page,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "settingsPage",
    ) { current ->
        when (current) {
            Page.MAIN -> MainSettings(app, modifier) { page = it }
            Page.APPS -> AppPicker(
                app,
                modifier,
                "Apps that skip NullRoute",
                "Excluded apps use your normal DNS with no blocking. Changes apply instantly.",
                selected = { it.excludedApps },
                onToggle = { pkg, on -> app.settings.setExcluded(pkg, on); NullRouteVpnService.restart(app) },
            ) { page = Page.MAIN }
            Page.COMPAT_APPS -> AppPicker(
                app,
                modifier,
                "Avoid detection in these apps",
                "These apps can load ad loader scripts, so they don't notice the ad blocker. " +
                    "Ads and trackers stay blocked for them.",
                selected = { it.compatApps },
                onToggle = { pkg, on -> app.settings.setCompatApp(pkg, on); NullRouteVpnService.reload(app) },
            ) { page = Page.MAIN }
            Page.RULES -> MyRules(app, modifier) { page = Page.MAIN }
        }
    }
}

@Composable
private fun MainSettings(app: NullRouteApp, modifier: Modifier, open: (Page) -> Unit) {
    val s by app.settings.state.collectAsState()
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column {
            Text("Settings", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Resolver, rules, defense layers & account",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
        }

        SectionCard("DNS resolver", Icons.Outlined.Dns) {
            Text(
                "Where allowed lookups are sent. \"Network default\" uses your Wi-Fi or carrier resolver.",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Upstream.entries.forEach { u ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .selectable(selected = s.upstream == u, role = Role.RadioButton, onClick = { app.settings.setUpstream(u) })
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = s.upstream == u, onClick = null)
                    Spacer(Modifier.width(10.dp))
                    Text(u.label, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        SectionCard("Exceptions & rules", Icons.Outlined.Tune) {
            NavRow("Apps that skip NullRoute", "${s.excludedApps.size} excluded — use for apps that break") { open(Page.APPS) }
            HorizontalDivider(color = cs.outlineVariant)
            NavRow("My blocked & allowed domains", "${s.userBlocked.size} blocked · ${s.userAllowed.size} allowed") { open(Page.RULES) }
        }

        SectionCard("Ad-blocker detection", Icons.Outlined.Security) {
            Text(
                "Let select ad-loader scripts through so players keep working while the ads and trackers stay blocked.",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            for ((mode, label) in listOf(
                CompatMode.EVERYWHERE to "Avoid detection everywhere (recommended)",
                CompatMode.SELECTED_APPS to "Only in apps I choose",
                CompatMode.OFF to "Off — block loaders too (strictest)",
            )) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .selectable(
                            selected = s.compatMode == mode,
                            role = Role.RadioButton,
                            onClick = {
                                app.settings.setCompatMode(mode)
                                NullRouteVpnService.reload(context)
                            },
                        )
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = s.compatMode == mode, onClick = null)
                    Spacer(Modifier.width(10.dp))
                    Text(label, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (s.compatMode == CompatMode.SELECTED_APPS) {
                HorizontalDivider(color = cs.outlineVariant)
                NavRow("Choose apps", "${s.compatApps.size} chosen — add video and streaming apps") { open(Page.COMPAT_APPS) }
            }
        }

        SectionCard("Unlisted domains", Icons.Outlined.Security) {
            ToggleRow(
                "Phishing & malware protection",
                "Checks ~2.4M threat domains privately on-device via prefix hash matching.",
                s.reputation,
            ) {
                app.settings.setReputation(it)
                NullRouteVpnService.reload(context)
            }
            HorizontalDivider(color = cs.outlineVariant)
            ToggleRow(
                "Block machine-generated domains",
                "Catches brand-new DGA malware & tracker domains (~1 in 700 false positive).",
                s.blockSuspicious,
            ) {
                app.settings.setBlockSuspicious(it)
                NullRouteVpnService.reload(context)
            }
        }

        SectionCard("Browser & shields", Icons.Outlined.Security) {
            ToggleRow(
                "YouTube Shield",
                "Prunes ad payloads from player/feed JSON, hides promoted slots & skips SSAI video ads.",
                s.youtubeShield,
            ) { app.settings.setYoutubeShield(it) }
            HorizontalDivider(color = cs.outlineVariant)
            ToggleRow(
                "HTTPS-Only Mode",
                "Upgrades public HTTP links to HTTPS (skips localhost & LAN IPs, falls back on failure).",
                s.httpsOnly,
            ) { app.settings.setHttpsOnly(it) }
            HorizontalDivider(color = cs.outlineVariant)
            ToggleRow(
                "Strip tracking parameters",
                "Removes utm_*, fbclid, gclid, si, igsh, and similar trackers from URLs.",
                s.stripTrackingParams,
            ) { app.settings.setStripTrackingParams(it) }
            HorizontalDivider(color = cs.outlineVariant)
            ToggleRow(
                "Fingerprint protection",
                "Farbles canvas, Web Audio, and CPU core readbacks per page load.",
                s.farbling,
            ) { app.settings.setFarbling(it) }
        }

        DesktopSyncCard(app)

        SectionCard("Advanced & updates", Icons.Outlined.Memory) {
            ToggleRow(
                "Inspect all connections",
                "Routes traffic through NullRoute to block by HTTPS SNI & HTTP Host. Disables QUIC so browsers stay inspectable.",
                s.fullTunnel,
            ) {
                app.settings.setFullTunnel(it)
                NullRouteVpnService.restart(context)
            }
            HorizontalDivider(color = cs.outlineVariant)
            ToggleRow(
                "Update lists automatically",
                "Daily over Wi-Fi only, verified by SHA-256.",
                s.autoUpdate,
            ) {
                app.settings.setAutoUpdate(it)
                ListUpdateWorker.schedule(context, it)
            }
        }

        val compliance = remember { ComplianceStore.get(context) }
        PrivacySummaryCard(compliance)

        GoogleAccountCard()

        SectionCard("About", Icons.Outlined.Info) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(6.dp), color = cs.primaryContainer, contentColor = cs.onPrimaryContainer) {
                    Text(
                        "v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                Surface(shape = RoundedCornerShape(6.dp), color = cs.surfaceVariant, contentColor = cs.onSurfaceVariant) {
                    Text(
                        NullRouteNative.engineLabel(),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
            Text(
                "Filter lists: EasyList & EasyPrivacy (GPLv3 / CC BY-SA 3.0), StevenBlack hosts (MIT). " +
                    "Enable Always-on VPN in Android Settings › Network & internet › VPN for reboot persistence.",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height((LocalNavClearance.current - 12.dp).coerceAtLeast(0.dp)))
    }
}

@Composable
private fun SectionCard(title: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.large,
        color = cs.surface,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)).background(cs.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, tint = cs.primary, modifier = Modifier.size(16.dp))
                }
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            content()
        }
    }
}

@Composable
private fun NavRow(title: String, subtitle: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = cs.onSurfaceVariant)
    }
}

@Composable
private fun SubPageHeader(title: String, onBack: () -> Unit) {
    Row(Modifier.padding(start = 8.dp, top = 16.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
        Text(title, style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun AppPicker(
    app: NullRouteApp,
    modifier: Modifier,
    title: String,
    description: String,
    selected: (io.github.keshavgehlot.nullroute.data.SettingsSnapshot) -> Set<String>,
    onToggle: (String, Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val s by app.settings.state.collectAsState()
    val chosen = selected(s)
    val cs = MaterialTheme.colorScheme
    var apps by remember { mutableStateOf<List<AppInfo>?>(null) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { apps = withContext(Dispatchers.IO) { app.apps.launchableApps() } }
    val shown = apps.orEmpty()
        .filter { query.isBlank() || it.label.contains(query, true) || it.packageName.contains(query, true) }
        .sortedByDescending { it.packageName in chosen }

    Column(modifier.fillMaxSize()) {
        SubPageHeader(title, onBack)
        Text(
            description,
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, contentDescription = "Clear") }
                }
            },
            placeholder = { Text("Search apps") },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        )
        if (apps == null) Text("Loading apps…", modifier = Modifier.padding(20.dp), color = cs.onSurfaceVariant)
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = LocalNavClearance.current),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(shown, key = { it.packageName }) { a ->
                val on = a.packageName in chosen
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = cs.surface,
                    border = BorderStroke(1.dp, if (on) cs.primary.copy(alpha = 0.4f) else cs.outlineVariant),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val bitmap = remember(a.packageName) { a.icon?.toBitmap(96, 96)?.asImageBitmap() }
                        if (bitmap != null) {
                            Image(bitmap, contentDescription = null, modifier = Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)))
                        } else {
                            Spacer(Modifier.size(38.dp))
                        }
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(a.label, style = MaterialTheme.typography.bodyMedium)
                            Text(a.packageName, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                        }
                        Switch(checked = on, onCheckedChange = { onToggle(a.packageName, it) })
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MyRules(app: NullRouteApp, modifier: Modifier, onBack: () -> Unit) {
    val s by app.settings.state.collectAsState()
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var input by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(UserRule.BLOCK) }
    var error by remember { mutableStateOf<String?>(null) }
    val rules = s.userBlocked.map { it to UserRule.BLOCK } + s.userAllowed.map { it to UserRule.ALLOW }

    Column(modifier.fillMaxSize()) {
        SubPageHeader("My domains", onBack)
        Surface(
            shape = MaterialTheme.shapes.large,
            color = cs.surface,
            border = BorderStroke(1.dp, cs.outlineVariant),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Your rules override filter lists and cover all subdomains.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(UserRule.BLOCK to "Block", UserRule.ALLOW to "Allow").forEachIndexed { i, (r, label) ->
                        SegmentedButton(
                            selected = kind == r,
                            onClick = { kind = r },
                            shape = SegmentedButtonDefaults.itemShape(i, 2),
                        ) { Text(label) }
                    }
                }
                val err = error
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it; error = null },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    placeholder = { Text("example.com") },
                    isError = err != null,
                    supportingText = if (err != null) { { Text(err) } } else null,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    shape = RoundedCornerShape(8.dp),
                    onClick = {
                        val d = DomainMatcher.normalize(input)
                        if (d == null) error = "Enter a domain like ads.example.com"
                        else {
                            app.settings.setUserRule(d, kind)
                            NullRouteVpnService.reload(context)
                            input = ""
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (kind == UserRule.BLOCK) "Block domain" else "Allow domain") }
            }
        }
        if (rules.isEmpty()) {
            Text(
                "No rules yet. You can also add them by tapping a lookup on the Activity tab.",
                color = cs.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(20.dp),
            )
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = LocalNavClearance.current),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(rules.sortedBy { it.first }, key = { it.first }) { (domain, rule) ->
                val isBlock = rule == UserRule.BLOCK
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = cs.surface,
                    border = BorderStroke(1.dp, cs.outlineVariant),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(domain, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                if (isBlock) "Blocked" else "Allowed",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isBlock) cs.error else cs.primary,
                            )
                        }
                        IconButton(onClick = {
                            app.settings.setUserRule(domain, null)
                            NullRouteVpnService.reload(context)
                        }) { Icon(Icons.Outlined.Close, contentDescription = "Remove $domain") }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopSyncCard(app: NullRouteApp) {
    val s by app.settings.state.collectAsState()
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var endpoint by remember(s.syncEndpoint) { mutableStateOf(s.syncEndpoint) }
    var token by remember(s.syncToken) { mutableStateOf(s.syncToken) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    SectionCard("Desktop Sync (LAN)", Icons.Outlined.Sync) {
        Text(
            "Zero-cloud HMAC-SHA256 sync with NullRoute Desktop. Merges rules, bookmarks, and privacy settings.",
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant,
        )
        OutlinedTextField(
            value = endpoint,
            onValueChange = { endpoint = it; status = null },
            label = { Text("Desktop LAN URL") },
            placeholder = { Text("http://192.168.1.10:8788") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = token,
            onValueChange = { token = it; status = null },
            label = { Text("Pairing token") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (s.lastSyncAt > 0L) {
            val stamp = remember(s.lastSyncAt) {
                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(s.lastSyncAt))
            }
            Text(
                "Last synced $stamp" + (if (s.lastSyncPeer.isNotBlank()) " · ${s.lastSyncPeer}" else ""),
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
            )
        }
        status?.let { msg ->
            Text(msg, style = MaterialTheme.typography.bodySmall, color = if (isError) cs.error else cs.primary)
        }
        Button(
            enabled = !busy,
            shape = RoundedCornerShape(8.dp),
            onClick = {
                busy = true
                status = null
                scope.launch {
                    val result = SyncManager.syncWithDesktop(context, app.settings, endpoint, token)
                    busy = false
                    when (result) {
                        is SyncResult.Success -> {
                            isError = false
                            status = "Synced ${result.bookmarks} bookmarks & ${result.rules} rules with ${result.peer}."
                        }
                        is SyncResult.Failure -> {
                            isError = true
                            status = result.message
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (busy) "Syncing…" else "Sync with Desktop") }
    }
}

@Composable
private fun ToggleRow(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
