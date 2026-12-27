package io.github.keshavgehlot.nullroute.ui

import android.app.UiModeManager
import android.app.role.RoleManager
import android.content.Intent
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import io.github.keshavgehlot.nullroute.BuildConfig
import io.github.keshavgehlot.nullroute.NullRouteApp
import io.github.keshavgehlot.nullroute.auth.GoogleAccountRow
import io.github.keshavgehlot.nullroute.browser.SearchEngine
import io.github.keshavgehlot.nullroute.browser.Sites
import io.github.keshavgehlot.nullroute.core.CompatMode
import io.github.keshavgehlot.nullroute.core.DomainMatcher
import io.github.keshavgehlot.nullroute.data.UserRule
import io.github.keshavgehlot.nullroute.data.AppInfo
import io.github.keshavgehlot.nullroute.data.ListUpdateWorker
import io.github.keshavgehlot.nullroute.data.SyncManager
import io.github.keshavgehlot.nullroute.data.SyncResult
import io.github.keshavgehlot.nullroute.data.Upstream
import io.github.keshavgehlot.nullroute.vpn.NullRouteVpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

@Composable
fun SettingsScreen(app: NullRouteApp, onBack: () -> Unit, open: (Screen) -> Unit) {
    val s by app.settings.state.collectAsState()
    val context = LocalContext.current
    val isDefault = remember {
        Build.VERSION.SDK_INT >= 29 && context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_BROWSER) == true
    }
    Page("Settings", onBack) {
        if (!isDefault) {
            Group {
                ItemRow("Make NullRoute your default browser", body = "Links from other apps open here, with ads blocked", icon = Ic.Globe, trailing = { Chevron() }) { askForBrowserRole(context) }
            }
        }
        Group("Browser") {
            ItemRow("Search engine", body = s.searchEngine.label, icon = Ic.Search, trailing = { Chevron() }) { open(Screen.SEARCH) }
            ItemRow("Shields and privacy", body = "Pop-ups, fingerprinting, HTTPS, what is kept", icon = Ic.Lock, trailing = { Chevron() }) { open(Screen.SHIELDS) }
            ItemRow("Appearance", body = s.theme.label, icon = Ic.Theme, trailing = { Chevron() }) { open(Screen.APPEARANCE) }
        }
        Group("Blocking") {
            ItemRow("Protect other apps", body = "Phone-wide blocking, activity, DNS", icon = Ic.Phone, trailing = { Chevron() }) { open(Screen.PROTECTION) }
            ItemRow("My blocked and allowed sites", body = "${s.userBlocked.size} blocked · ${s.userAllowed.size} allowed", icon = Ic.Rules, trailing = { Chevron() }) { open(Screen.RULES) }
            ItemRow("Ad-blocker detection", body = when (s.compatMode) { CompatMode.EVERYWHERE -> "Avoided everywhere"; CompatMode.SELECTED_APPS -> "Avoided in ${s.compatApps.size} apps"; CompatMode.OFF -> "Strictest blocking" }, icon = Ic.Mask, trailing = { Chevron() }) { open(Screen.COMPAT) }
            ItemRow("Filter lists", body = listsLine(app, s.listsUpdatedAt), icon = Ic.Reload, trailing = { Chevron() }) { open(Screen.LISTS) }
        }
        Group("More") {
            ItemRow("Sync with your computer", body = if (s.lastSyncAt > 0) "Last synced ${DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(s.lastSyncAt))}" else "Over your own Wi-Fi, without a cloud", icon = Ic.Sync, trailing = { Chevron() }) { open(Screen.SYNC) }
            GoogleAccountRow()
            ItemRow("Privacy and your data", body = "What is stored, export, error log", icon = Ic.Document, trailing = { Chevron() }) { open(Screen.PRIVACY) }
            ItemRow("About", body = "Version ${BuildConfig.VERSION_NAME}", icon = Ic.Info, trailing = { Chevron() }) { open(Screen.ABOUT) }
        }
    }
}

fun askForBrowserRole(context: android.content.Context) {
    val ask = if (Build.VERSION.SDK_INT >= 29) context.getSystemService(RoleManager::class.java)
        ?.takeIf { it.isRoleAvailable(RoleManager.ROLE_BROWSER) && !it.isRoleHeld(RoleManager.ROLE_BROWSER) }?.createRequestRoleIntent(RoleManager.ROLE_BROWSER) else null
    val activity = context as? android.app.Activity
    // A role request only shows its dialog when started for a result.
    val shown = ask != null && activity != null && runCatching { @Suppress("DEPRECATION") activity.startActivityForResult(ask, 71) }.isSuccess
    if (!shown) runCatching { context.startActivity(Intent(AndroidSettings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
}

private fun listsLine(app: NullRouteApp, at: Long): String {
    val n = app.lists.domainCount.takeIf { it > 0 }?.let { NumberFormat.getIntegerInstance().format(it) + " sites" }
    val whenText = if (at > 0) "updated " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(at)) else "came with the app"
    return listOfNotNull(n, whenText).joinToString(" · ").replaceFirstChar { it.uppercase() }
}

@Composable
fun SearchSettings(app: NullRouteApp, onBack: () -> Unit) {
    val s by app.settings.state.collectAsState()
    Page("Search engine", onBack) {
        Group { SearchEngine.entries.forEach { e -> ChoiceRow(e.label, s.searchEngine == e) { app.settings.setSearchEngine(e) } } }
        Group("While you type") {
            SwitchRow("Search suggestions", s.suggestions, "Sends what you type to DuckDuckGo, without cookies or an ID. Never in private tabs.") { app.settings.setSuggestions(it) }
        }
    }
}

@Composable
fun ShieldSettings(app: NullRouteApp, onBack: () -> Unit, open: (Screen) -> Unit) {
    val s by app.settings.state.collectAsState()
    var clearing by remember { mutableStateOf(false) }
    Page("Shields and privacy", onBack) {
        Group("On every site") {
            SwitchRow("YouTube ads", s.youtubeShield, "Removes ads from videos and feeds, and skips ones that slip through", Ic.Bolt) { app.settings.setYoutubeShield(it) }
            SwitchRow("Fingerprint protection", s.farbling, "Gives sites slightly different graphics and audio readings each time, so they can't recognise your phone", Ic.Fingerprint) { app.settings.setFarbling(it) }
            SwitchRow("Remove tracking from links", s.stripTrackingParams, "Drops click IDs such as fbclid and utm_source", Ic.Link) { app.settings.setStripTrackingParams(it) }
            SwitchRow("Always use HTTPS", s.httpsOnly, "Asks first when a site has no secure version", Ic.Lock) { app.settings.setHttpsOnly(it) }
            SwitchRow("Warn about dangerous sites", s.reputation, "Phishing, scams and malware", Ic.Warning) { app.settings.setReputation(it) }
        }
        Group("One site at a time") {
            ItemRow("Sites with their own settings", body = app.browser.sites.changed().size.let { if (it == 0) "None. Tap the null sign in the address bar to change one." else "$it sites" }, icon = Ic.Globe, trailing = { Chevron() }) { open(Screen.SITES) }
        }
        Group("On this phone") {
            SwitchRow("Forget everything when I close the app", s.closeOnExit, "Tabs, history, cookies and cached files", Ic.Power) { app.settings.setCloseOnExit(it) }
            ItemRow("Clear browsing data", icon = Ic.Trash) { clearing = true }
        }
    }
    if (clearing) ClearDataSheet(app.browser) { clearing = false }
}

@Composable
fun SitesScreen(app: NullRouteApp, onBack: () -> Unit) {
    val sites = app.browser.sites
    val list = sites.version.let { sites.changed().toSortedMap() }
    Page("Sites with their own settings", onBack) {
        if (list.isEmpty()) EmptyState(Ic.Globe, "No exceptions", "When a site misbehaves, open it and tap the null sign in the address bar.")
        else Group {
            for ((site, f) in list) ItemRow(
                site, leading = { SiteIcon(null, site, 26.dp) },
                body = listOfNotNull(
                    "Shields off".takeIf { f and Sites.SHIELDS_OFF != 0 }, "pop-ups allowed".takeIf { f and Sites.POPUPS_OK != 0 },
                    "scripts blocked".takeIf { f and Sites.NO_SCRIPTS != 0 }, "fingerprinting allowed".takeIf { f and Sites.FINGERPRINT_OK != 0 },
                    "desktop version".takeIf { f and Sites.DESKTOP != 0 }, "copy-protected video allowed".takeIf { f and Sites.PROTECTED_OK != 0 },
                ).joinToString(", ").replaceFirstChar { it.uppercase() },
                trailing = { TapIcon(Ic.Close, "Reset $site", iconSize = 18.dp, tint = LocalInk.current.text3) { sites.reset(site) } },
            )
        }
    }
}

@Composable
fun AppearanceSettings(app: NullRouteApp, onBack: () -> Unit) {
    val s by app.settings.state.collectAsState()
    Page("Appearance", onBack) {
        Group {
            ThemeChoice.entries.forEach { t ->
                ChoiceRow(t.label, s.theme == t) {
                    app.settings.setTheme(t)
                    // Tells Android too, so the launch screen, the widget and dark-mode web pages match.
                    if (Build.VERSION.SDK_INT >= 31) app.getSystemService(UiModeManager::class.java).setApplicationNightMode(
                        when (t) { ThemeChoice.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO; ThemeChoice.LIGHT -> UiModeManager.MODE_NIGHT_NO; ThemeChoice.DARK -> UiModeManager.MODE_NIGHT_YES },
                    )
                }
            }
        }
        Text("Private tabs always use their own purple look.", style = MaterialTheme.typography.bodySmall, color = LocalInk.current.text2, modifier = Modifier.padding(16.dp))
    }
}

@Composable
fun DnsSettings(app: NullRouteApp, onBack: () -> Unit) {
    val s by app.settings.state.collectAsState()
    Page("DNS server", onBack) {
        Text("Where look-ups go when they aren't blocked. Used while protection for other apps is on.", style = MaterialTheme.typography.bodyMedium, color = LocalInk.current.text2, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        Group { Upstream.entries.forEach { u -> ChoiceRow(u.label, s.upstream == u, body = u.note) { app.settings.setUpstream(u) } } }
    }
}

@Composable
fun CompatSettings(app: NullRouteApp, onBack: () -> Unit, open: (Screen) -> Unit) {
    val s by app.settings.state.collectAsState()
    val context = LocalContext.current
    fun set(m: CompatMode) { app.settings.setCompatMode(m); NullRouteVpnService.reload(context) }
    Page("Ad-blocker detection", onBack) {
        Text(
            "Some apps and players refuse to work when their ad loader is missing. NullRoute can let that one file through while still blocking the ads it asks for.",
            style = MaterialTheme.typography.bodyMedium, color = LocalInk.current.text2, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        Group {
            ChoiceRow("Avoid detection everywhere", s.compatMode == CompatMode.EVERYWHERE, "Recommended") { set(CompatMode.EVERYWHERE) }
            ChoiceRow("Only in apps I choose", s.compatMode == CompatMode.SELECTED_APPS) { set(CompatMode.SELECTED_APPS) }
            ChoiceRow("Off", s.compatMode == CompatMode.OFF, "Strictest. Some video apps will notice.") { set(CompatMode.OFF) }
        }
        if (s.compatMode == CompatMode.SELECTED_APPS) Group { ItemRow("Choose apps", body = "${s.compatApps.size} chosen", icon = Ic.Apps, trailing = { Chevron() }) { open(Screen.COMPAT_APPS) } }
    }
}

@Composable
fun AppPicker(app: NullRouteApp, title: String, about: String, onBack: () -> Unit, chosen: Set<String>, onToggle: (String, Boolean) -> Unit) {
    var apps by remember { mutableStateOf<List<AppInfo>?>(null) }
    var query by remember { mutableStateOf("") }
    val first = remember { chosen } // chosen apps stay on top, but rows don't jump while you tap
    LaunchedEffect(Unit) { apps = withContext(Dispatchers.IO) { app.apps.launchableApps() } }
    val shown = apps.orEmpty().filter { query.isBlank() || it.label.contains(query, true) || it.packageName.contains(query, true) }.sortedByDescending { it.packageName in first }
    Column(Modifier.fillMaxSize().background(LocalInk.current.background).imePadding()) {
        PageHeader(title, onBack)
        Text(about, style = MaterialTheme.typography.bodyMedium, color = LocalInk.current.text2, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        SearchField(query, "Search apps", Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { query = it }
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
            items(shown, key = { it.packageName }) { a ->
                val on = a.packageName in chosen
                ItemRow(
                    a.label, modifier = Modifier.toggleable(on, role = Role.Switch) { onToggle(a.packageName, it) },
                    leading = {
                        val icon = remember(a.packageName) { a.icon?.toBitmap(96, 96)?.asImageBitmap() }
                        if (icon != null) Image(icon, null, Modifier.size(36.dp).clip(RoundedCornerShape(10.dp))) else SiteIcon(null, a.label, 36.dp)
                    },
                    trailing = { InkSwitch(on, null) },
                )
            }
        }
    }
}

@Composable
fun RulesScreen(app: NullRouteApp, onBack: () -> Unit) {
    val s by app.settings.state.collectAsState()
    val context = LocalContext.current
    val ink = LocalInk.current
    var input by remember { mutableStateOf("") }
    var kind by remember { mutableIntStateOf(0) }
    var wrong by remember { mutableStateOf(false) }
    fun set(d: String, r: UserRule?) {
        app.settings.setUserRule(d, r)
        NullRouteVpnService.reload(context)
        app.browser.reloadRules()
    }
    fun add() {
        val d = DomainMatcher.normalize(input)
        if (d == null) { wrong = true; return }
        set(d, if (kind == 0) UserRule.BLOCK else UserRule.ALLOW); input = ""
    }
    Page("My blocked and allowed sites", onBack) {
        Text("Your choices win over every filter list and cover all parts of a site.", style = MaterialTheme.typography.bodyMedium, color = ink.text2, modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
        Segments(listOf("Block", "Allow"), kind, Modifier.fillMaxWidth()) { kind = it }
        OutlinedTextField(
            input, { input = it; wrong = false }, singleLine = true, isError = wrong, shape = MaterialTheme.shapes.medium,
            placeholder = { Text("example.com") }, supportingText = if (wrong) { { Text("That isn't a site address. Try something like ads.example.com.") } } else null,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        )
        BigButton(if (kind == 0) "Block site" else "Allow site", Modifier.fillMaxWidth().padding(top = 10.dp), enabled = input.isNotBlank(), onClick = ::add)
        for ((title, names) in listOf("Blocked" to s.userBlocked, "Allowed" to s.userAllowed)) if (names.isNotEmpty()) Group(title) {
            for (d in names.sorted()) ItemRow(d, trailing = { TapIcon(Ic.Close, "Remove $d", iconSize = 18.dp, tint = ink.text3) { set(d, null) } })
        }
    }
}

@Composable
fun ListsScreen(app: NullRouteApp, onBack: () -> Unit) {
    val s by app.settings.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    Page("Filter lists", onBack) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 18.dp)) {
            Text(NumberFormat.getIntegerInstance().format(app.lists.domainCount), style = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum"))
            Text(
                "sites blocked everywhere, plus page rules for this browser · " +
                    if (s.listsUpdatedAt > 0) "updated " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(s.listsUpdatedAt)) else "came with the app",
                style = MaterialTheme.typography.bodyMedium, color = LocalInk.current.text2,
            )
        }
        BigButton(if (busy) "Checking…" else "Check for updates", Modifier.fillMaxWidth(), enabled = !busy) {
            busy = true; result = null
            scope.launch {
                runCatching { app.lists.update() }.onSuccess { r ->
                    failed = false
                    result = if (r.changed) "Updated. ${NumberFormat.getIntegerInstance().format(r.domains)} sites are blocked." else "You have the latest lists."
                    if (r.changed) { NullRouteVpnService.reload(context); app.browser.shields.reload() }
                }.onFailure { failed = true; result = "The update didn't work: ${it.message ?: "no connection"}. Your current lists stay in use."; app.note("list_update", "List update failed: ${it.message}") }
                busy = false
            }
        }
        result?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = if (failed) LocalInk.current.stop else LocalInk.current.ok, modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp)) }
        Spacer(Modifier.height(14.dp))
        Group { SwitchRow("Update automatically", s.autoUpdate, "Once a day, on Wi-Fi only") { app.settings.setAutoUpdate(it); ListUpdateWorker.schedule(context, it) } }
        Group("Where they come from") {
            for ((name, what) in listOf(
                "EasyList and EasyPrivacy" to "Ads and trackers", "uBlock Origin filters" to "Pop-ups, video ads, ad-blocker walls",
                "StevenBlack hosts" to "Ads and malware", "HaGeZi and Phishing.Database" to "Phishing, scams and malware", "Public Suffix List" to "Where one site ends and the next begins",
            )) ItemRow(name, body = what)
        }
        Text("Every download is checked against its published SHA-256 before it is used.", style = MaterialTheme.typography.bodySmall, color = LocalInk.current.text2, modifier = Modifier.padding(16.dp))
    }
}

@Composable
fun SyncScreen(app: NullRouteApp, onBack: () -> Unit) {
    val s by app.settings.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var address by remember(s.syncEndpoint) { mutableStateOf(s.syncEndpoint) }
    var token by remember(s.syncToken) { mutableStateOf(s.syncToken) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<SyncResult?>(null) }
    Page("Sync with your computer", onBack) {
        Text(
            "Shares bookmarks, your site rules and shield settings with NullRoute on your computer, directly over the Wi-Fi you're both on. On the computer, open Settings › Sync to find these two.",
            style = MaterialTheme.typography.bodyMedium, color = LocalInk.current.text2, modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
            OutlinedTextField(address, { address = it; result = null }, label = { Text("Computer's address") }, placeholder = { Text("http://192.168.1.10:8788") }, singleLine = true, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(token, { token = it; result = null }, label = { Text("Pairing code") }, singleLine = true, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth())
            BigButton(if (busy) "Syncing…" else "Sync now", Modifier.fillMaxWidth(), enabled = !busy && address.isNotBlank() && token.isNotBlank()) {
                busy = true; result = null
                scope.launch { result = SyncManager.syncWithDesktop(context, app.settings, address, token); app.browser.reloadRules(); busy = false }
            }
        }
        when (val r = result) {
            is SyncResult.Success -> Text("Synced ${r.bookmarks} bookmarks and ${r.rules} rules with ${r.peer}.", style = MaterialTheme.typography.bodyMedium, color = LocalInk.current.ok, modifier = Modifier.padding(4.dp, 12.dp))
            is SyncResult.Failure -> Text(r.message, style = MaterialTheme.typography.bodyMedium, color = LocalInk.current.stop, modifier = Modifier.padding(4.dp, 12.dp))
            null -> if (s.lastSyncAt > 0) Text(
                "Last synced ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(s.lastSyncAt))}" + if (s.lastSyncPeer.isNotBlank()) " with ${s.lastSyncPeer}" else "",
                style = MaterialTheme.typography.bodySmall, color = LocalInk.current.text2, modifier = Modifier.padding(4.dp, 12.dp),
            )
        }
    }
}

@Composable
fun AboutScreen(app: NullRouteApp, onBack: () -> Unit, onOpen: (String) -> Unit) {
    Page("About", onBack) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 12.dp)) {
            NullMark(size = 56.dp, color = LocalInk.current.accent)
            Text("NullRoute", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 10.dp))
            Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium, color = LocalInk.current.text2)
        }
        Group {
            ItemRow("Source code", body = "github.com/Keshav-gehlot/nullroute", icon = Ic.Code, trailing = { Chevron() }) { onOpen("https://github.com/Keshav-gehlot/nullroute") }
            ItemRow("Report a problem", icon = Ic.Edit, trailing = { Chevron() }) { onOpen("https://github.com/Keshav-gehlot/nullroute/issues") }
        }
        Group("Built on") {
            ItemRow("uBlock Origin", body = "Page fixes and stand-in scripts, by Raymond Hill and contributors. GPL-3.0")
            ItemRow("EasyList, EasyPrivacy, uAssets", body = "Filter lists. GPL-3.0 / CC BY-SA 3.0")
            ItemRow("StevenBlack hosts, HaGeZi, Phishing.Database", body = "MIT / GPL-3.0")
            ItemRow("Public Suffix List", body = "MPL-2.0")
        }
        Text("NullRoute is free software under the GPL-3.0.", style = MaterialTheme.typography.bodySmall, color = LocalInk.current.text2, modifier = Modifier.padding(16.dp))
        Spacer(Modifier.height(4.dp))
    }
}
