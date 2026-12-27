package io.github.keshavgehlot.nullroute.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.keshavgehlot.nullroute.browser.Browser
import io.github.keshavgehlot.nullroute.browser.Tab
import io.github.keshavgehlot.nullroute.browser.hostOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** One line above the address bar. [completes] is what the typed text would grow into. */
private class Hint(
    val title: String, val detail: String, val go: String, val icon: ImageVector? = null, val host: String = "",
    val tab: Tab? = null, val completes: String? = null, val fill: String? = null,
)

private val RowHeight = 58.dp

/**
 * Typing an address. The list is a reel that ends at the text field: whichever line rests on the
 * bar is the one Enter opens, and it finishes your text in lighter ink. Scroll to pick another,
 * or just tap one.
 */
@Composable
fun Omnibox(browser: Browser, tab: Tab, onClose: () -> Unit) {
    val ink = LocalInk.current
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val start = if (tab.isNew) "" else tab.url
    var value by remember { mutableStateOf(TextFieldValue(start, TextRange(0, start.length))) }
    val typed = value.text.trim().let { if (it == start) "" else it }
    var hints by remember { mutableStateOf(emptyList<Hint>()) }
    val list = rememberLazyListState()
    val focus = remember { FocusRequester() }

    LaunchedEffect(Unit) { focus.requestFocus(); keyboard?.show() }
    LaunchedEffect(typed) {
        if (typed.isNotEmpty()) delay(40)
        hints = suggest(browser, tab, typed)
        list.scrollToItem(0)
        if (typed.length > 1 && browser.app.settings.current.suggestions && !tab.private && !typed.contains("://")) {
            delay(130)
            val more = remote(typed)
            if (more.isNotEmpty()) hints = (hints + more.filter { m -> hints.none { it.title.equals(m.title, true) } }).take(12)
        }
    }
    val chosen by remember { derivedStateOf { hints.getOrNull(list.firstVisibleItemIndex) } }
    // Grey completion, unless the last thing you did was delete.
    var deleting by remember { mutableStateOf(false) }
    val ghost = chosen?.completes?.takeIf { !deleting && typed.isNotEmpty() && it.startsWith(typed, true) }?.drop(typed.length).orEmpty()

    fun open(h: Hint) {
        keyboard?.hide(); onClose()
        val t = h.tab
        if (t != null) {
            browser.select(t)
            if (tab.isNew && tab !== t) browser.close(tab)
        } else browser.load(tab, h.go)
    }
    fun submit() {
        val h = chosen
        when {
            typed.isEmpty() && value.text.isNotBlank() -> { keyboard?.hide(); onClose(); if (value.text != tab.url) browser.load(tab, value.text) }
            h != null && (list.firstVisibleItemIndex > 0 || ghost.isNotEmpty()) -> open(h)
            typed.isNotEmpty() -> { keyboard?.hide(); onClose(); browser.load(tab, typed) }
        }
    }
    BackHandler { keyboard?.hide(); onClose() }

    Column(Modifier.fillMaxSize().background(ink.background).statusBarsPadding().navigationBarsPadding().imePadding()) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = list, reverseLayout = true, modifier = Modifier.fillMaxSize(),
                // Room above the last line, so every line can come to rest on the bar.
                contentPadding = PaddingValues(top = (maxHeight - RowHeight).coerceAtLeast(0.dp), bottom = 6.dp),
                flingBehavior = rememberSnapFlingBehavior(list, SnapPosition.Start),
            ) {
                itemsIndexed(hints, key = { i, h -> "$i${h.go}${h.tab?.id}" }) { i, h ->
                    val on by remember(i, typed) { derivedStateOf { i == list.firstVisibleItemIndex && typed.isNotEmpty() } }
                    HintRow(browser, h, typed, on = on, onFill = { value = TextFieldValue(it, TextRange(it.length)) }) { open(h) }
                }
                if (typed.isEmpty() && !tab.isNew) item { PageActions(tab, onClose) }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 8.dp).clip(CircleShape).background(ink.surfaceHigh).height(50.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(if (tab.private) Ic.Mask else Ic.Search, null, tint = ink.text2, modifier = Modifier.padding(start = 17.dp, end = 12.dp).size(20.dp))
            BasicTextField(
                value,
                { v -> deleting = v.text.length < value.text.length; value = v },
                modifier = Modifier.weight(1f).focusRequester(focus), singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = ink.text), cursorBrush = SolidColor(ink.accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { submit() }),
                visualTransformation = remember(ghost, ink) {
                    VisualTransformation { t ->
                        TransformedText(
                            buildAnnotatedString { append(t); withStyle(SpanStyle(ink.text3)) { append(ghost) } },
                            object : OffsetMapping {
                                override fun originalToTransformed(offset: Int) = offset
                                override fun transformedToOriginal(offset: Int) = offset.coerceAtMost(t.length)
                            },
                        )
                    }
                },
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.text.isEmpty()) Text("Search or type a URL", style = MaterialTheme.typography.bodyLarge, color = ink.text2, maxLines = 1)
                        inner()
                    }
                },
            )
            if (value.text.isNotEmpty()) TapIcon(Ic.Close, "Clear", iconSize = 20.dp, tint = ink.text2) { value = TextFieldValue("") }
            else Spacer(Modifier.width(16.dp))
        }
    }
}

@Composable
private fun HintRow(browser: Browser, h: Hint, typed: String, on: Boolean, onFill: (String) -> Unit, onClick: () -> Unit) {
    val ink = LocalInk.current
    var icon by remember(h.host) { mutableStateOf<ImageBitmap?>(null) }
    if (h.host.isNotEmpty()) LaunchedEffect(h.host) { icon = browser.icon(h.host) }
    Row(
        Modifier.fillMaxWidth().height(RowHeight).padding(horizontal = 10.dp).clip(MaterialTheme.shapes.medium)
            .background(if (on) ink.surface else ink.background).clickable(role = Role.Button, onClick = onClick).padding(start = 14.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
            if (h.icon != null) Icon(h.icon, null, tint = ink.text2, modifier = Modifier.size(20.dp)) else SiteIcon(icon, h.host, 22.dp)
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(marked(h.title, typed, ink), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (h.detail.isNotEmpty()) Text(
                h.detail, style = MaterialTheme.typography.bodySmall, color = if (h.tab != null) ink.accent else ink.text2, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (h.fill != null) TapIcon(Ic.Edit, "Edit ${h.title}", iconSize = 18.dp, tint = ink.text3) { onFill(h.fill) }
    }
}

/** What you typed stays regular; what it would become is bold. That's the part you are choosing between. */
private fun marked(title: String, typed: String, ink: Ink): AnnotatedString = buildAnnotatedString {
    val at = if (typed.isEmpty()) -1 else title.indexOf(typed, ignoreCase = true)
    if (at < 0) { append(title); return@buildAnnotatedString }
    append(title.take(at))
    withStyle(SpanStyle(ink.text2)) { append(title.substring(at, at + typed.length)) }
    append(title.drop(at + typed.length))
}

@Composable
private fun PageActions(tab: Tab, onClose: () -> Unit) {
    val ink = LocalInk.current
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 10.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        SiteIcon(tab.icon, tab.host, 22.dp)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(tab.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(tab.url.substringAfter("://"), style = MaterialTheme.typography.bodySmall, color = ink.text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TapIcon(Ic.Copy, "Copy address", iconSize = 20.dp, tint = ink.text2) {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Link", tab.url)); onClose()
        }
        TapIcon(Ic.Share, "Share", iconSize = 20.dp, tint = ink.text2) { onClose(); shareText(context, tab.url, tab.title) }
    }
}

fun shareText(context: android.content.Context, url: String, title: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url).putExtra(Intent.EXTRA_SUBJECT, title)
    runCatching { context.startActivity(Intent.createChooser(send, null)) }
}

private suspend fun suggest(browser: Browser, tab: Tab, typed: String): List<Hint> = withContext(Dispatchers.IO) {
    val engine = browser.app.settings.current.searchEngine
    val saved = browser.app.settings.current.activeBookmarks
    if (typed.isEmpty()) {
        if (tab.private) return@withContext emptyList()
        val recent = runCatching { browser.history.recent(40) }.getOrDefault(emptyList()).distinctBy { it.host }.filter { it.url != tab.url }.take(7)
        return@withContext recent.map { Hint(it.title.ifBlank { it.host }, it.host.removePrefix("www."), it.url, host = it.host) }
    }
    val out = ArrayList<Hint>()
    fun short(url: String) = url.substringAfter("://").removePrefix("www.").trimEnd('/')
    val url = browser.toUrl(typed)
    val address = !url.startsWith(engine.url)
    val visits = runCatching { browser.history.search(typed, 8) }.getOrDefault(emptyList())
    // A site whose name starts with what you typed is almost always what you mean.
    val site = visits.firstOrNull { it.host.removePrefix("www.").startsWith(typed, true) }
    if (site != null && !address) {
        val name = site.host.removePrefix("www.")
        out += Hint(name, site.title.ifBlank { "Visited before" }, "https://${site.host}/", host = site.host, completes = name)
    }
    if (address) out += Hint(typed, "Open this address", url, icon = Ic.Globe)
    val search = Hint(typed, "Search ${engine.label}", engine.url + URLEncoder.encode(typed, "UTF-8"), icon = Ic.Search)
    if (!address) out += search
    browser.tabs.filter { it !== tab && it.private == tab.private && !it.isNew && (it.title.contains(typed, true) || it.url.contains(typed, true)) }.take(2)
        .forEach { out += Hint(it.label, "Switch to open tab", it.url, host = it.host, tab = it) }
    saved.filter { it.title.contains(typed, true) || it.url.contains(typed, true) }.take(3)
        .forEach { out += Hint(it.title, short(it.url), it.url, icon = Ic.Star, completes = short(it.url)) }
    visits.filter { v -> out.none { it.go == v.url || it.go == v.url.trimEnd('/') + "/" } }.take(6)
        .forEach { out += Hint(it.title.ifBlank { short(it.url) }, short(it.url), it.url, host = it.host, completes = short(it.url)) }
    if (address) out += search
    out
}

/** DuckDuckGo's suggestion endpoint: no cookies, no identifiers, and only when you turned it on. */
private suspend fun remote(typed: String): List<Hint> = withContext(Dispatchers.IO) {
    runCatching {
        val c = URL("https://duckduckgo.com/ac/?type=list&q=" + URLEncoder.encode(typed, "UTF-8")).openConnection() as HttpURLConnection
        c.connectTimeout = 1500; c.readTimeout = 1500; c.useCaches = false
        c.setRequestProperty("User-Agent", "Mozilla/5.0")
        val list = JSONArray(c.inputStream.bufferedReader().use { it.readText().take(20_000) }).getJSONArray(1)
        List(minOf(list.length(), 6)) { list.getString(it) }.map { Hint(it, "", it, icon = Ic.Search, completes = it, fill = it) }
    }.getOrDefault(emptyList())
}
