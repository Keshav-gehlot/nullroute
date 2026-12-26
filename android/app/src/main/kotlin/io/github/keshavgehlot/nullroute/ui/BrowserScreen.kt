package io.github.keshavgehlot.nullroute.ui

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import io.github.keshavgehlot.nullroute.browser.Browser
import io.github.keshavgehlot.nullroute.browser.Notice
import io.github.keshavgehlot.nullroute.browser.PageView
import io.github.keshavgehlot.nullroute.browser.Tab
import kotlinx.coroutines.delay

private val BarHeight = 56.dp
private enum class Over { NONE, EDIT, TABS, MENU, SHIELDS }

/** The app's first screen and main job: the page, with one bar under it. */
@Composable
fun BrowserScreen(browser: Browser, open: (Screen) -> Unit) {
    val tab = browser.active ?: return
    val ink = LocalInk.current
    val view = LocalView.current
    val density = LocalDensity.current
    var over by rememberSaveable { mutableStateOf(Over.NONE) }
    var finding by remember(tab.id) { mutableStateOf(false) }
    SideEffect { browser.overlayOpen = over != Over.NONE }

    // ---- the bar steps aside while you read ----
    var barShown by remember(tab.id) { mutableStateOf(true) }
    var travelled by remember(tab.id) { mutableFloatStateOf(0f) }
    var flipped by remember { mutableLongStateOf(0L) }
    val away by animateFloatAsState(if (barShown) 0f else 1f, tween(190), label = "bar")
    val typingInPage = WindowInsets.ime.getBottom(density) > 0 && over == Over.NONE && !finding
    val step = with(density) { 26.dp.toPx() }
    var pull by remember(tab.id) { mutableFloatStateOf(0f) }
    LaunchedEffect(tab.page, tab.url, tab.notice) { barShown = true }
    LaunchedEffect(tab.page) {
        tab.page?.onScroll = { dy ->
            val now = System.currentTimeMillis()
            if (now - flipped > 400) { // resizing the page scrolls it a little; that isn't the reader
                if ((dy > 0) != (travelled > 0)) travelled = 0f
                travelled += dy
                val want = if (travelled > step) false else if (travelled < -step / 2 || tab.page?.scrollY == 0) true else barShown
                if (want != barShown && !finding) { barShown = want; flipped = now; travelled = 0f }
            }
        }
        tab.page?.onPull = { d, released ->
            if (released && d > with(density) { 110.dp.toPx() }) browser.reload(tab)
            pull = if (released) 0f else d
        }
    }

    val pageShown = !tab.isNew && tab.notice == null
    val stripColor = if (pageShown && tab.barColor != null) Color(tab.barColor!!) else ink.background
    val darkIcons = (if (over == Over.TABS || over == Over.EDIT) ink.background else stripColor).luminance() > 0.5f
    LaunchedEffect(darkIcons, ink) {
        (view.context as? android.app.Activity)?.window?.let { w ->
            WindowCompat.getInsetsController(w, view).run { isAppearanceLightStatusBars = darkIcons; isAppearanceLightNavigationBars = !ink.dark }
        }
    }

    BackHandler(enabled = browser.fullscreen == null) {
        when {
            finding -> { finding = false; tab.page?.clearMatches() }
            !browser.back(tab) -> (view.context as? android.app.Activity)?.moveTaskToBack(true)
        }
    }

    Box(Modifier.fillMaxSize().background(ink.background)) {
        val nav = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
        val barSpace = BarHeight + nav
        Column(Modifier.fillMaxSize().imePadding().padding(bottom = if (!typingInPage && barShown && away == 0f) barSpace else 0.dp)) {
            Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(stripColor))
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                val notice = tab.notice
                val page = tab.page
                if (page != null && !tab.isNew) PageHost(page, Modifier.fillMaxSize().offset { IntOffset(0, (pull * 0.35f).toInt()) })
                if (notice != null) NoticePage(browser, tab, notice)
                else if (tab.isNew) NewTabPage(browser, onSearch = { over = Over.EDIT }, open = open)
                if (pull > 0f) PullHint(pull / with(density) { 110.dp.toPx() }, Modifier.align(Alignment.TopCenter))
            }
        }

        if (!typingInPage) {
            val travel = with(density) { barSpace.toPx() }
            Column(Modifier.align(Alignment.BottomCenter).graphicsLayer { translationY = travel * away }) {
                Snacks(browser)
                if (finding) FindBar(tab) { finding = false }
                else BottomBar(
                    browser, tab,
                    onEdit = { over = Over.EDIT },
                    onTabs = { val p = tab.page; if (p != null && pageShown) p.snapshot { over = Over.TABS } else over = Over.TABS },
                    onMenu = { over = Over.MENU },
                    onShields = { over = Over.SHIELDS },
                )
            }
        }

        AnimatedVisibility(over == Over.EDIT, enter = fadeIn(tween(120)), exit = fadeOut(tween(90))) {
            Omnibox(browser, tab, onClose = { over = Over.NONE })
        }
        AnimatedVisibility(over == Over.TABS, enter = fadeIn(tween(140)), exit = fadeOut(tween(110))) {
            TabsOverview(browser, onClose = { over = Over.NONE })
        }
        if (over == Over.MENU) MenuSheet(browser, tab, onClose = { over = Over.NONE }, onFind = { finding = true }, onShields = { over = Over.SHIELDS }, open = open)
        if (over == Over.SHIELDS) ShieldsSheet(browser, tab, onClose = { over = Over.NONE })
        PageDialogs(browser)
        browser.fullscreen?.let { video -> FullscreenVideo(browser, video) }
    }
}

/** Puts the active tab's own WebView on screen; switching tabs swaps the child instead of rebuilding it. */
@Composable
private fun PageHost(page: PageView, modifier: Modifier) {
    AndroidView(
        factory = { FrameLayout(it) },
        modifier = modifier,
        update = { box ->
            if (page.parent !== box) {
                (page.parent as? ViewGroup)?.removeView(page)
                box.removeAllViews()
                box.addView(page, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
        },
        onRelease = { it.removeAllViews() },
    )
}

@Composable
private fun BottomBar(browser: Browser, tab: Tab, onEdit: () -> Unit, onTabs: () -> Unit, onMenu: () -> Unit, onShields: () -> Unit) {
    val ink = LocalInk.current
    val nav = with(LocalDensity.current) { WindowInsets.navigationBars.getBottom(this).toDp() }
    val done by animateFloatAsState(tab.progress / 100f, tween(260), label = "progress")
    val loading = tab.progress < 100
    var drag by remember { mutableFloatStateOf(0f) }
    Column(
        Modifier.fillMaxWidth().background(ink.bar).drawBehind {
            // The top edge doubles as the progress line: the route the page is travelling.
            val h = 1.dp.toPx()
            drawRect(ink.line, Offset.Zero, Size(size.width, h))
            if (loading) drawRect(ink.accent, Offset.Zero, Size(size.width * done, 2.5.dp.toPx()))
        },
    ) {
        Row(Modifier.height(BarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TapIcon(Ic.Back, "Back", enabled = tab.canBack || !tab.isNew, onClick = { browser.back(tab) })
            Row(
                Modifier.weight(1f).height(44.dp).graphicsLayer { translationX = drag * 0.35f }.clip(CircleShape).background(ink.surfaceHigh)
                    .pointerInput(tab.id) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                val far = 56.dp.toPx()
                                val to = if (drag < -far) browser.neighbour(1) else if (drag > far) browser.neighbour(-1) else null
                                drag = 0f
                                to?.let(browser::select)
                            },
                            onDragCancel = { drag = 0f },
                        ) { change, d -> change.consume(); drag += d }
                    }
                    .clickable(onClickLabel = "Edit address", onClick = onEdit),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (tab.isNew) {
                    Icon(Ic.Search, null, tint = ink.text2, modifier = Modifier.padding(start = 15.dp).size(19.dp))
                    Text(
                        "Search or type a URL", style = MaterialTheme.typography.bodyMedium, color = ink.text2, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                    )
                } else {
                    ShieldButton(browser, tab, onShields)
                    if (!tab.secure && tab.notice == null) Icon(Ic.Warning, "Not secure", tint = ink.stop, modifier = Modifier.padding(end = 4.dp).size(15.dp))
                    Text(
                        address(browser, tab, ink), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    if (loading) TapIcon(Ic.Close, "Stop loading", size = 44.dp, iconSize = 19.dp, tint = ink.text2) { browser.stop(tab) }
                    else TapIcon(Ic.Reload, "Reload", size = 44.dp, iconSize = 19.dp, tint = ink.text2) { browser.reload(tab) }
                }
            }
            TabsButton(browser.tabs.count { it.private == tab.private }, onTabs)
            TapIcon(Ic.More, "Menu", onClick = onMenu)
        }
        Spacer(Modifier.height(nav))
    }
}

/** The part of the address that says whose site this is, in full ink; the rest steps back. */
private fun address(browser: Browser, tab: Tab, ink: Ink) = buildAnnotatedString {
    val host = tab.host.removePrefix("www.")
    if (host.isEmpty()) { append(tab.url.take(80)); return@buildAnnotatedString }
    val site = browser.shields.site(host)
    val sub = host.removeSuffix(site)
    if (sub != host) withStyle(SpanStyle(ink.text2)) { append(sub) }
    withStyle(SpanStyle(ink.text, fontWeight = FontWeight.Medium)) { append(if (sub == host) host else site) }
}

@Composable
private fun ShieldButton(browser: Browser, tab: Tab, onClick: () -> Unit) {
    val ink = LocalInk.current
    val site = browser.shields.site(tab.host)
    val on = remember(browser.sites.version, site) { browser.shields.policy(site).shields }
    val n = tab.stopped
    Row(
        Modifier.fillMaxHeight().clip(CircleShape).clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = if (on) "Shields on, $n blocked" else "Shields off" }
            .padding(start = 12.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        NullMark(size = 21.dp, color = if (on) ink.accent else ink.text3, on = on)
        if (on && n > 0) Text(if (n > 99) "99+" else "$n", style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"), color = ink.accent)
    }
}

@Composable
fun TabsButton(count: Int, onClick: () -> Unit) {
    val ink = LocalInk.current
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "$count open tabs" },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(21.dp).border(1.8.dp, ink.text, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
            Text(if (count > 99) ":D" else "$count", fontSize = if (count > 9) 10.sp else 11.5.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, color = ink.text)
        }
    }
}

@Composable
private fun PullHint(amount: Float, modifier: Modifier) {
    val ink = LocalInk.current
    val a = amount.coerceIn(0f, 1f)
    Box(
        modifier.padding(top = 10.dp).size(40.dp).graphicsLayer { alpha = a; rotationZ = a * 220f }.clip(CircleShape).background(ink.surfaceHigh),
        contentAlignment = Alignment.Center,
    ) { Icon(Ic.Reload, null, tint = if (a >= 1f) ink.accent else ink.text2, modifier = Modifier.size(20.dp)) }
}

@Composable
private fun FindBar(tab: Tab, onClose: () -> Unit) {
    val ink = LocalInk.current
    var text by remember { mutableStateOf("") }
    var at by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        tab.page?.setFindListener { i, n, _ -> at = i; total = n }
        focus.requestFocus()
    }
    LaunchedEffect(text) { delay(120); if (text.isEmpty()) { tab.page?.clearMatches(); total = 0 } else tab.page?.findAllAsync(text) }
    val nav = with(LocalDensity.current) { WindowInsets.navigationBars.getBottom(this).toDp() }
    Column(Modifier.fillMaxWidth().imePadding().background(ink.bar)) {
        Row(Modifier.height(BarHeight).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                text, { text = it }, singleLine = true, modifier = Modifier.weight(1f).focusRequester(focus),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = ink.text), cursorBrush = SolidColor(ink.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { tab.page?.findNext(true) }),
                decorationBox = { inner -> Box { if (text.isEmpty()) Text("Find in page", style = MaterialTheme.typography.bodyLarge, color = ink.text2); inner() } },
            )
            if (text.isNotEmpty()) Text(if (total == 0) "No matches" else "${at + 1}/$total", style = MaterialTheme.typography.labelMedium, color = if (total == 0) ink.stop else ink.text2)
            TapIcon(Ic.Up, "Previous match", enabled = total > 0) { tab.page?.findNext(false) }
            TapIcon(Ic.Down, "Next match", enabled = total > 0) { tab.page?.findNext(true) }
            TapIcon(Ic.Close, "Close find") { tab.page?.clearMatches(); onClose() }
        }
        if (WindowInsets.ime.getBottom(LocalDensity.current) == 0) Spacer(Modifier.height(nav))
    }
}

@Composable
fun Snacks(browser: Browser) {
    val ink = LocalInk.current
    val snack = browser.snack
    LaunchedEffect(snack) { if (snack != null) { delay(if (snack.action != null) 6000 else 3000); if (browser.snack == snack) browser.snack = null } }
    AnimatedVisibility(snack != null, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
        val shown = remember { mutableStateOf(snack) }.also { if (snack != null) it.value = snack }.value ?: return@AnimatedVisibility
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp).clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.inverseSurface).padding(start = 18.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(shown.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.inverseOnSurface, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(vertical = 14.dp))
            if (shown.action != null) Text(
                shown.action, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.inversePrimary,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { browser.snack = null; shown.onAction() }.padding(horizontal = 14.dp, vertical = 14.dp),
            ) else Spacer(Modifier.width(12.dp))
        }
    }
}

// ---- pages NullRoute shows itself --------------------------------------------------------------

@Composable
private fun NoticePage(browser: Browser, tab: Tab, notice: Notice) {
    val ink = LocalInk.current
    var details by remember(notice) { mutableStateOf(false) }
    val host = io.github.keshavgehlot.nullroute.browser.hostOf(notice.url).removePrefix("www.")
    Column(
        Modifier.fillMaxSize().background(ink.background).padding(horizontal = 28.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        val danger = notice is Notice.Unsafe || (notice is Notice.Blocked && notice.threat)
        Box(Modifier.size(60.dp).clip(RoundedCornerShape(18.dp)).background(if (danger) ink.stopSoft else ink.surfaceHigh), contentAlignment = Alignment.Center) {
            when (notice) {
                is Notice.Blocked -> NullMark(size = 32.dp, color = if (notice.threat) ink.stop else ink.accent)
                is Notice.Unsafe -> Icon(Ic.Warning, null, tint = ink.stop, modifier = Modifier.size(28.dp))
                is Notice.NotEncrypted -> Icon(Ic.Lock, null, tint = ink.text2, modifier = Modifier.size(28.dp))
                is Notice.Failed -> Icon(if (notice.offline) Ic.Globe else Ic.Reload, null, tint = ink.text2, modifier = Modifier.size(28.dp))
            }
        }
        Spacer(Modifier.height(20.dp))
        val (title, body) = when (notice) {
            is Notice.Blocked ->
                if (notice.threat) "Dangerous site" to "$host is on a list of phishing, scam or malware sites. It may try to steal passwords or install something harmful."
                else "Ad or tracker site" to "$host is on NullRoute's blocklists, so it wasn't opened. If you got here from a link you trust, you can open it anyway."
            is Notice.Unsafe -> "This connection isn't safe" to "${notice.reason} Someone could be pretending to be $host, for example on public Wi-Fi. Don't enter passwords or card details."
            is Notice.NotEncrypted -> "$host has no secure version" to "The site only works over plain HTTP. Others on the same network could read or change what you see there."
            is Notice.Failed ->
                if (notice.offline) "You're offline" to "Check your Wi-Fi or mobile data, then try again."
                else "$host didn't load" to failure(notice.detail)
        }
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(body, style = MaterialTheme.typography.bodyLarge, color = ink.text2)
        Spacer(Modifier.height(24.dp))
        fun go() {
            val h = io.github.keshavgehlot.nullroute.browser.hostOf(notice.url)
            when (notice) {
                is Notice.Unsafe -> browser.shields.trustedAnyway += h
                is Notice.NotEncrypted -> browser.shields.plainHttp += h
                else -> browser.shields.allowOnce(h)
            }
            browser.load(tab, notice.url)
        }
        if (notice is Notice.Failed) {
            BigButton("Try again", Modifier.fillMaxWidth()) { browser.reload(tab) }
            if (notice.detail.isNotBlank() && !notice.offline) {
                Text(notice.detail.removePrefix("net::"), style = MaterialTheme.typography.labelSmall, color = ink.text3, modifier = Modifier.padding(top = 16.dp))
            }
        } else {
            BigButton("Go back", Modifier.fillMaxWidth()) { browser.back(tab) }
            Spacer(Modifier.height(8.dp))
            if (danger && !details) {
                BigButton("Details", Modifier.fillMaxWidth(), soft = true) { details = true }
            } else {
                if (danger) Text(
                    if (notice is Notice.Unsafe) "Only continue if you know exactly why this happens, such as a device on your own network." else "Only continue if you're sure the site was listed by mistake.",
                    style = MaterialTheme.typography.bodySmall, color = ink.text2, modifier = Modifier.padding(vertical = 8.dp),
                )
                BigButton(if (danger) "Open $host anyway" else "Open anyway", Modifier.fillMaxWidth(), soft = true) { go() }
            }
        }
    }
}

private fun failure(detail: String) = when {
    "NAME_NOT_RESOLVED" in detail -> "No site was found at that address. Check the spelling."
    "TIMED_OUT" in detail -> "It took too long to answer. It may be busy or down."
    "CONNECTION_REFUSED" in detail || "CONNECTION_RESET" in detail || "CONNECTION_CLOSED" in detail -> "The site refused the connection. It may be down."
    "crashed" in detail -> "The page used too much memory and was closed."
    else -> "Something went wrong on the way. Trying again often helps."
}
