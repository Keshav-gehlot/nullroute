package io.github.keshavgehlot.nullroute.ui

import android.app.DownloadManager
import android.content.Intent
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.keshavgehlot.nullroute.browser.Browser
import io.github.keshavgehlot.nullroute.browser.Saved
import io.github.keshavgehlot.nullroute.browser.Visit
import io.github.keshavgehlot.nullroute.browser.hostOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun SearchField(value: String, hint: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    val ink = LocalInk.current
    Row(modifier.fillMaxWidth().clip(CircleShape).background(ink.surfaceHigh).height(46.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Ic.Search, null, tint = ink.text2, modifier = Modifier.size(19.dp))
        BasicTextField(
            value, onChange, singleLine = true, modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = ink.text), cursorBrush = SolidColor(ink.accent),
            decorationBox = { inner -> Box(contentAlignment = Alignment.CenterStart) { if (value.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = ink.text2); inner() } },
        )
        if (value.isNotEmpty()) TapIcon(Ic.Close, "Clear", size = 46.dp, iconSize = 18.dp, tint = ink.text2) { onChange("") }
    }
}

@Composable
private fun listPadding() = PaddingValues(bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())

@Composable
private fun SiteRow(browser: Browser, title: String, detail: String, host: String, removeLabel: String, onRemove: () -> Unit, onClick: () -> Unit) {
    var icon by remember(host) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(host) { icon = browser.icon(host) }
    ItemRow(
        title, body = detail, maxBodyLines = 1, leading = { SiteIcon(icon, host, 26.dp) },
        trailing = { TapIcon(Ic.Close, removeLabel, iconSize = 18.dp, tint = LocalInk.current.text3, onClick = onRemove) }, onClick = onClick,
    )
}

@Composable
fun HistoryScreen(browser: Browser, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    var all by remember { mutableStateOf<List<Visit>?>(null) }
    var query by remember { mutableStateOf("") }
    var version by remember { mutableIntStateOf(0) }
    var clearing by remember { mutableStateOf(false) }
    LaunchedEffect(version, query) {
        all = withContext(Dispatchers.IO) { if (query.isBlank()) browser.history.recent(400) else browser.history.search(query, 200) }
    }
    Column(Modifier.fillMaxSize().background(LocalInk.current.background)) {
        PageHeader("History", onBack) { TapIcon(Ic.Trash, "Clear browsing data", enabled = !all.isNullOrEmpty()) { clearing = true } }
        if (query.isNotEmpty() || !all.isNullOrEmpty()) SearchField(query, "Search history", Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { query = it }
        val list = all ?: return@Column
        if (list.isEmpty()) {
            EmptyState(Ic.History, if (query.isEmpty()) "No history yet" else "Nothing found", if (query.isEmpty()) "Pages you visit are listed here. They never leave this phone." else "Try fewer or different words.")
            return@Column
        }
        LazyColumn(contentPadding = listPadding()) {
            var day = ""
            for (v in list) {
                val d = if (query.isBlank()) DateUtils.getRelativeTimeSpanString(v.last, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS, 0).toString() else ""
                if (d != day) {
                    day = d
                    item(key = "day$d") {
                        Text(d, style = MaterialTheme.typography.labelMedium, color = LocalInk.current.text2, modifier = Modifier.padding(start = 16.dp, top = 18.dp, bottom = 4.dp).semantics { heading() })
                    }
                }
                item(key = v.url) {
                    SiteRow(
                        browser, v.title.ifBlank { v.host }, v.url.substringAfter("://"), v.host, "Remove from history",
                        onRemove = { browser.io { browser.history.delete(v.url) }; all = all?.filter { it.url != v.url } },
                    ) { onOpen(v.url) }
                }
            }
        }
    }
    if (clearing) ClearDataSheet(browser) { clearing = false; version++ }
}

@Composable
fun ClearDataSheet(browser: Browser, onClose: () -> Unit) {
    var pages by remember { mutableStateOf(true) }
    var cookies by remember { mutableStateOf(true) }
    var cache by remember { mutableStateOf(true) }
    Sheet(onClose) { then ->
        Text("Clear browsing data", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 24.dp, top = 8.dp, bottom = 12.dp))
        Column(Modifier.padding(horizontal = 12.dp)) {
            Group {
                SwitchRow("History", pages, "Visited pages and site icons") { pages = it }
                SwitchRow("Cookies and site data", cookies, "Signs you out of most sites") { cookies = it }
                SwitchRow("Cached files", cache, "Pages may load slower the next time") { cache = it }
            }
            BigButton("Clear", Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 6.dp), enabled = pages || cookies || cache) {
                then { browser.clearData(pages, cookies, cache) }
            }
        }
    }
}

@Composable
fun BookmarksScreen(browser: Browser, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val settings by browser.app.settings.state.collectAsState()
    var query by remember { mutableStateOf("") }
    val all = settings.activeBookmarks
    val list = all.filter { query.isBlank() || it.title.contains(query, true) || it.url.contains(query, true) }
    Column(Modifier.fillMaxSize().background(LocalInk.current.background)) {
        PageHeader("Bookmarks", onBack)
        if (all.size > 6 || query.isNotEmpty()) SearchField(query, "Search bookmarks", Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { query = it }
        if (list.isEmpty()) EmptyState(Ic.Bookmark, if (all.isEmpty()) "No bookmarks yet" else "Nothing found", if (all.isEmpty()) "Open a page, then tap the menu and the star." else "Try fewer or different words.")
        LazyColumn(contentPadding = listPadding()) {
            items(list, key = { it.url }) { b ->
                SiteRow(browser, b.title, b.url.substringAfter("://").trimEnd('/'), hostOf(b.url), "Remove bookmark", { browser.app.settings.toggleBookmark(b.url, b.title) }) { onOpen(b.url) }
            }
        }
    }
}

@Composable
fun DownloadsScreen(browser: Browser, onBack: () -> Unit) {
    val context = LocalContext.current
    val ink = LocalInk.current
    var list by remember { mutableStateOf<List<Saved>?>(null) }
    LaunchedEffect(Unit) { while (true) { list = withContext(Dispatchers.IO) { runCatching { browser.downloads.list() }.getOrDefault(emptyList()) }; delay(1200) } }
    Column(Modifier.fillMaxSize().background(ink.background)) {
        PageHeader("Downloads", onBack)
        val files = list ?: return@Column
        if (files.isEmpty()) EmptyState(Ic.Download, "No downloads yet", "Files you save are kept in your phone's Downloads folder.")
        LazyColumn(contentPadding = listPadding()) {
            items(files, key = { it.id }) { d ->
                val busy = d.state == DownloadManager.STATUS_RUNNING || d.state == DownloadManager.STATUS_PENDING || d.state == DownloadManager.STATUS_PAUSED
                Column {
                    ItemRow(
                        d.name.ifBlank { "Download" }, icon = if (d.mime?.startsWith("image/") == true) Ic.Image else Ic.File,
                        body = when (d.state) {
                            DownloadManager.STATUS_FAILED -> "Failed · ${d.from}"
                            DownloadManager.STATUS_PAUSED -> "Waiting for a connection"
                            else -> listOf(if (busy && d.total > 0) "${Formatter.formatShortFileSize(context, d.bytes)} of ${Formatter.formatShortFileSize(context, d.total)}" else Formatter.formatShortFileSize(context, maxOf(d.bytes, 0)), d.from).filter { it.isNotBlank() }.joinToString(" · ")
                        },
                        trailing = { TapIcon(Ic.Trash, "Delete ${d.name}", iconSize = 19.dp, tint = ink.text3) { browser.io { browser.downloads.delete(d.id) }; list = files.filter { it.id != d.id } } },
                        onClick = if (d.state != DownloadManager.STATUS_SUCCESSFUL) null else {
                            {
                                val uri = browser.downloads.uri(d.id)
                                val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, d.mime ?: "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                runCatching { context.startActivity(Intent.createChooser(view, null)) }
                            }
                        },
                    )
                    if (busy && d.total > 0) LinearProgressIndicator({ d.bytes / d.total.toFloat() }, Modifier.fillMaxWidth().padding(start = 54.dp, end = 16.dp).height(3.dp), color = ink.accent, trackColor = ink.surfaceHigh)
                }
            }
        }
    }
}
