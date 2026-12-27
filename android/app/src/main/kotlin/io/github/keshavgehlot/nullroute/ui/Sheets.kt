package io.github.keshavgehlot.nullroute.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.text.format.Formatter
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.keshavgehlot.nullroute.VpnState
import io.github.keshavgehlot.nullroute.browser.Browser
import io.github.keshavgehlot.nullroute.browser.Sites
import io.github.keshavgehlot.nullroute.browser.Snack
import io.github.keshavgehlot.nullroute.browser.Tab
import kotlinx.coroutines.launch
import java.text.NumberFormat

/** Bottom sheet in the app's own colours. [content] gets a way to close it first and act after. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(onClose: () -> Unit, content: @Composable ColumnScope.(then: (() -> Unit) -> Unit) -> Unit) {
    val ink = LocalInk.current
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = onClose, sheetState = state, containerColor = ink.background, contentColor = ink.text,
        scrimColor = Color.Black.copy(alpha = if (ink.dark) 0.55f else 0.36f),
        dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(34.dp, 4.dp).clip(CircleShape).background(ink.line)) },
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 10.dp)) {
            content { act -> scope.launch { state.hide() }.invokeOnCompletion { onClose(); act() } }
        }
    }
}

// ---- menu --------------------------------------------------------------------------------------

@Composable
fun MenuSheet(browser: Browser, tab: Tab, onClose: () -> Unit, onFind: () -> Unit, onShields: () -> Unit, open: (Screen) -> Unit) = Sheet(onClose) { then ->
    MenuContent(browser, tab, then, onFind, open)
}

@Composable
fun MenuContent(browser: Browser, tab: Tab, then: (() -> Unit) -> Unit, onFind: () -> Unit, open: (Screen) -> Unit) {
    val ink = LocalInk.current
    val context = LocalContext.current
    val settings by browser.app.settings.state.collectAsState()
    val vpn by browser.app.vpnState.collectAsState()
    val page = !tab.isNew
    val saved = remember(settings.bookmarks, tab.url) { page && browser.app.settings.isBookmarked(tab.url) }
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp)) {
        MenuButton(Ic.Forward, "Forward", tab.canForward, Modifier.weight(1f)) { then { browser.forward(tab) } }
        MenuButton(if (saved) Ic.StarFilled else Ic.Star, if (saved) "Saved" else "Save", page, Modifier.weight(1f), if (saved) ink.accent else ink.text) {
            then {
                val added = browser.app.settings.toggleBookmark(tab.url, tab.title)
                browser.snack = Snack(if (added) "Bookmark saved" else "Bookmark removed")
            }
        }
        MenuButton(Ic.Share, "Share", page, Modifier.weight(1f)) { then { shareText(context, tab.url, tab.title) } }
        MenuButton(Ic.Find, "Find", page && tab.page != null, Modifier.weight(1f)) { then(onFind) }
        MenuButton(Ic.Desktop, if (tab.desktop) "Mobile" else "Desktop", page, Modifier.weight(1f), if (tab.desktop) ink.accent else ink.text) { then { browser.setDesktop(tab, !tab.desktop) } }
    }
    Column(Modifier.padding(horizontal = 12.dp)) {
        Group {
            MenuRow(Ic.Plus, "New tab") { then { browser.newTab() } }
            MenuRow(Ic.Mask, "New private tab") { then { browser.newTab(private = true) } }
        }
        Spacer(Modifier.height(10.dp))
        Group {
            MenuRow(Ic.Bookmark, "Bookmarks") { then { open(Screen.BOOKMARKS) } }
            MenuRow(Ic.History, "History") { then { open(Screen.HISTORY) } }
            MenuRow(Ic.Download, "Downloads") { then { open(Screen.DOWNLOADS) } }
        }
        Spacer(Modifier.height(10.dp))
        Group {
            MenuRow(Ic.Phone, "Protect other apps", if (vpn == VpnState.Running) "On" else "Off", vpn == VpnState.Running) { then { open(Screen.PROTECTION) } }
            MenuRow(Ic.Tune, "Settings") { then { open(Screen.SETTINGS) } }
        }
    }
}

@Composable
private fun MenuButton(icon: ImageVector, label: String, enabled: Boolean, modifier: Modifier, tint: Color = LocalInk.current.text, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(vertical = 8.dp).alpha(if (enabled) 1f else 0.35f),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(Modifier.size(46.dp).clip(CircleShape).background(LocalInk.current.surfaceHigh), contentAlignment = Alignment.Center) { Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp)) }
        Text(label, style = MaterialTheme.typography.labelSmall, color = LocalInk.current.text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MenuRow(icon: ImageVector, label: String, state: String? = null, on: Boolean = false, onClick: () -> Unit) {
    val ink = LocalInk.current
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).height(50.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = ink.text, modifier = Modifier.size(21.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(start = 16.dp), maxLines = 1)
        if (state != null) Text(state, style = MaterialTheme.typography.labelLarge, color = if (on) ink.ok else ink.text2)
    }
}

// ---- shields -----------------------------------------------------------------------------------

@Composable
fun ShieldsSheet(browser: Browser, tab: Tab, onClose: () -> Unit) {
    val site = remember(tab.id) { browser.shields.site(tab.host) }
    val before = remember { browser.sites.flags(site) }
    Sheet({ onClose(); if (browser.sites.flags(site) != before) browser.reload(tab) }) { ShieldsContent(browser, tab, site) }
}

@Composable
fun ShieldsContent(browser: Browser, tab: Tab, site: String) {
    val ink = LocalInk.current
    val nf = remember { NumberFormat.getIntegerInstance() }
    val flags = browser.sites.version.let { browser.sites.flags(site) }
    val on = flags and Sites.SHIELDS_OFF == 0
    var all by remember { mutableStateOf(false) }
    fun set(flag: Int, value: Boolean) = browser.sites.set(site, flag, value, tab.private)

    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 20.dp, top = 8.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        SiteIcon(tab.icon, tab.host, 34.dp)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(site, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Icon(if (tab.secure) Ic.Lock else Ic.Warning, null, tint = if (tab.secure) ink.text2 else ink.stop, modifier = Modifier.size(14.dp))
                Text(if (tab.secure) "Encrypted connection" else "Not encrypted", style = MaterialTheme.typography.bodySmall, color = if (tab.secure) ink.text2 else ink.stop)
            }
        }
        InkSwitch(on, { set(Sites.SHIELDS_OFF, !it) })
    }

    Column(Modifier.padding(horizontal = 12.dp)) {
        if (on) {
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(ink.accentSoft).padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(nf.format(tab.stopped), style = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum"), color = ink.onAccentSoft)
                Column(Modifier.padding(start = 16.dp)) {
                    Text("stopped on this page", style = MaterialTheme.typography.titleSmall, color = ink.onAccentSoft)
                    val parts = listOfNotNull(
                        "${tab.blocked} ads and trackers".takeIf { tab.blocked > 0 },
                        (if (tab.popups == 1) "1 pop-up" else "${tab.popups} pop-ups").takeIf { tab.popups > 0 },
                        (if (tab.cleaned == 1) "1 tracking ID removed" else "${tab.cleaned} tracking IDs removed").takeIf { tab.cleaned > 0 },
                    )
                    if (parts.isNotEmpty()) Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = ink.onAccentSoft)
                }
            }
            val hosts = tab.hosts.entries.sortedByDescending { it.value }
            if (hosts.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Group {
                    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { all = !all }.height(50.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Who was stopped", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Text("${hosts.size}", style = MaterialTheme.typography.labelLarge, color = ink.text2)
                        Spacer(Modifier.width(8.dp))
                        Icon(if (all) Ic.Up else Ic.Down, null, tint = ink.text3, modifier = Modifier.size(18.dp))
                    }
                    if (all) for ((host, n) in hosts.take(40)) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp)) {
                        Text(host, style = MaterialTheme.typography.bodySmall, color = ink.text2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text("$n", style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = ink.text2)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Group {
                SwitchRow("Block pop-ups and redirects", flags and Sites.POPUPS_OK == 0, icon = Ic.Popup) { set(Sites.POPUPS_OK, !it) }
                SwitchRow("Block fingerprinting", flags and Sites.FINGERPRINT_OK == 0, icon = Ic.Fingerprint) { set(Sites.FINGERPRINT_OK, !it) }
                SwitchRow("Block all scripts", flags and Sites.NO_SCRIPTS != 0, body = "Strictest. Most sites stop working properly.", icon = Ic.Code) { set(Sites.NO_SCRIPTS, it) }
            }
        } else {
            Text(
                "Shields are off for $site. Ads and trackers load as the site wants them to.",
                style = MaterialTheme.typography.bodyMedium, color = ink.text2, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            TextButton(onClick = { browser.clearSite(tab) }) { Text("Clear cookies and data for this site", style = MaterialTheme.typography.labelLarge, color = ink.accent) }
        }
    }
}

// ---- things a page asks for ---------------------------------------------------------------------

@Composable
fun PageDialogs(browser: Browser) {
    val context = LocalContext.current
    val ink = LocalInk.current
    browser.linkMenu?.let { m ->
        Sheet({ browser.linkMenu = null }) { then ->
            val tab = browser.active
            Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 10.dp)) {
                if (m.text.isNotEmpty()) Text(m.text, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(m.url ?: m.image.orEmpty(), style = MaterialTheme.typography.bodySmall, color = ink.text2, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            fun copy(s: String) { context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Link", s)) }
            Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                m.url?.let { url ->
                    Group {
                        MenuRow(Ic.Plus, if (tab?.private == true) "Open in new private tab" else "Open in new tab") {
                            then { browser.newTab(url, private = tab?.private == true, background = true, after = tab).let { t -> browser.snack = Snack("Opened in a new tab", "Switch") { browser.select(t) } } }
                        }
                        if (tab?.private != true) MenuRow(Ic.Mask, "Open in private tab") { then { browser.newTab(url, private = true) } }
                        MenuRow(Ic.Copy, "Copy link") { then { copy(url) } }
                        MenuRow(Ic.Share, "Share link") { then { shareText(context, url, m.text) } }
                    }
                }
                m.image?.let { image ->
                    Group {
                        MenuRow(Ic.Image, "Open image in new tab") { then { browser.newTab(image, private = tab?.private == true, after = tab) } }
                        MenuRow(Ic.Download, "Save image") {
                            then {
                                val name = android.webkit.URLUtil.guessFileName(image, null, null)
                                val ok = runCatching { browser.downloads.start(image, name, tab?.page?.settings?.userAgentString.orEmpty(), null, tab?.url, browser.cookies(tab).getCookie(image)) }.isSuccess
                                browser.snack = Snack(if (ok) "Saving $name" else "That image can't be saved")
                            }
                        }
                    }
                }
            }
        }
    }
    browser.download?.let { d ->
        val risky = d.name.endsWith(".apk", true) || d.name.endsWith(".exe", true)
        Sheet({ browser.download = null }) { then ->
            Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Download this file?", style = MaterialTheme.typography.titleLarge)
                Text(d.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(d.from.ifEmpty { null }, if (d.bytes > 0) Formatter.formatShortFileSize(context, d.bytes) else null).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = ink.text2,
                )
                if (risky) Text(
                    "This is an app installer. Pages with many ads often push fake ones. Only continue if you asked for it.",
                    style = MaterialTheme.typography.bodySmall, color = ink.stop, modifier = Modifier.padding(top = 6.dp),
                )
                Spacer(Modifier.height(10.dp))
                BigButton("Download", Modifier.fillMaxWidth(), soft = risky) {
                    then {
                        val ok = runCatching { browser.downloads.start(d.url, d.name, d.userAgent, d.mime, browser.active?.url, browser.cookies(browser.active).getCookie(d.url)) }.isSuccess
                        browser.snack = Snack(if (ok) "Downloading ${d.name}" else "This page's file can't be saved from outside the page")
                    }
                }
                if (risky) BigButton("Cancel", Modifier.fillMaxWidth()) { then { } }
            }
        }
    }
    browser.signIn?.let { s ->
        var name by remember(s) { mutableStateOf("") }
        var password by remember(s) { mutableStateOf("") }
        val first = remember { FocusRequester() }
        AlertDialog(
            onDismissRequest = { s.answer(null, "") }, containerColor = ink.background,
            title = { Text("Sign in to ${s.host}", style = MaterialTheme.typography.titleMedium) },
            text = {
                LaunchedEffect(s) { first.requestFocus() }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!s.encrypted) Text("The connection isn't encrypted, so others on this network could read your password.", style = MaterialTheme.typography.bodyMedium, color = ink.stop)
                    OutlinedTextField(
                        name, { name = it }, Modifier.fillMaxWidth().focusRequester(first), label = { Text("Name") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
                    )
                    OutlinedTextField(
                        password, { password = it }, Modifier.fillMaxWidth(), label = { Text("Password") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { s.answer(name, password) }),
                    )
                }
            },
            confirmButton = { TextButton(onClick = { s.answer(name, password) }) { Text("Sign in") } },
            dismissButton = { TextButton(onClick = { s.answer(null, "") }) { Text("Cancel") } },
        )
    }
    browser.dialog?.let { p ->
        var text by remember(p) { mutableStateOf(p.default.orEmpty()) }
        var mute by remember(p) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { p.answer(false, null, mute) }, containerColor = ink.background,
            title = { Text("${p.host} says", style = MaterialTheme.typography.titleMedium) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (p.text.isNotBlank()) SelectionContainer { Text(p.text.take(2000), style = MaterialTheme.typography.bodyMedium, color = ink.text) }
                    if (p.default != null) OutlinedTextField(text, { text = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (p.repeat) Row(Modifier.clickable(role = Role.Checkbox) { mute = !mute }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(mute, { mute = it }); Text("Don't let this page ask again", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { p.answer(true, text, mute) }) { Text("OK") } },
            dismissButton = if (p.confirm) { { TextButton(onClick = { p.answer(false, null, mute) }) { Text("Cancel") } } } else null,
        )
    }
}

@Composable
fun FullscreenVideo(browser: Browser, video: View) {
    val view = LocalView.current
    val window = (view.context as? android.app.Activity)?.window
    DisposableEffect(video) {
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        view.keepScreenOn = true
        onDispose { bars?.show(WindowInsetsCompat.Type.systemBars()); view.keepScreenOn = false }
    }
    BackHandler { browser.exitVideo() }
    AndroidView(
        factory = { FrameLayout(it).apply { setBackgroundColor(android.graphics.Color.BLACK) } }, modifier = Modifier.fillMaxSize(),
        update = { box -> if (video.parent !== box) { (video.parent as? ViewGroup)?.removeView(video); box.removeAllViews(); box.addView(video) } },
        onRelease = { it.removeAllViews() },
    )
}
