package io.github.keshavgehlot.nullroute.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.keshavgehlot.nullroute.browser.Browser
import io.github.keshavgehlot.nullroute.browser.Tab
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun TabsOverview(browser: Browser, onClose: () -> Unit) {
    var private by remember { mutableStateOf(browser.active?.private == true) }
    // The private side brings its own colours, so there is never a doubt about which one this is.
    NullRouteTheme(browser.app.settings.current.theme, private) {
        val ink = LocalInk.current
        val tabs = browser.tabs.filter { it.private == private }
        val grid = rememberLazyGridState()
        LaunchedEffect(private) { grid.scrollToItem(tabs.indexOfFirst { it.id == browser.activeId }.coerceAtLeast(0)) }
        fun leave() { if (browser.active?.private != private) tabs.lastOrNull()?.let(browser::select); onClose() }
        BackHandler { leave() }

        Column(Modifier.fillMaxSize().background(ink.background).statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.Center) {
                Segments(
                    listOf("Tabs", "Private"), if (private) 1 else 0, Modifier.widthIn(max = 320.dp).fillMaxWidth(),
                ) { private = it == 1 }
            }
            if (tabs.isEmpty()) {
                EmptyState(
                    if (private) Ic.Mask else Ic.Plus, if (private) "No private tabs" else "No open tabs",
                    if (private) "Pages you open here leave no history or cookies behind on this phone." else "Tap + to open one.",
                    Modifier.weight(1f),
                )
            } else {
                LazyVerticalGrid(
                    GridCells.Adaptive(156.dp), Modifier.weight(1f).fillMaxWidth(), state = grid,
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(tabs, key = { it.id }) { t ->
                        TabCard(t, t.id == browser.activeId, Modifier.animateItem(), onOpen = { browser.select(t); onClose() }, onClose = { browser.close(t) })
                    }
                }
            }
            Snacks(browser)
            Row(
                Modifier.fillMaxWidth().background(ink.bar).navigationBarsPadding().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextTap("Close all", enabled = tabs.any { !it.isNew } || tabs.size > 1, color = ink.text2) { browser.closeAll(private); if (!private || browser.tabs.none { it.private }) private = false }
                Box(
                    Modifier.size(56.dp).clip(CircleShape).background(ink.accent)
                        .clickable(role = Role.Button) { browser.newTab(private = private); onClose() }
                        .semantics { contentDescription = if (private) "New private tab" else "New tab" },
                    contentAlignment = Alignment.Center,
                ) { Icon(Ic.Plus, null, tint = ink.onAccent, modifier = Modifier.size(26.dp)) }
                TextTap("Done", color = ink.text) { leave() }
            }
        }
    }
}

@Composable
fun TextTap(label: String, enabled: Boolean = true, color: androidx.compose.ui.graphics.Color = LocalInk.current.accent, onClick: () -> Unit) {
    Box(
        Modifier.clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick).widthIn(min = 88.dp).height(48.dp).alpha(if (enabled) 1f else 0.4f),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = MaterialTheme.typography.labelLarge, color = color) }
}

@Composable
private fun TabCard(tab: Tab, active: Boolean, modifier: Modifier, onOpen: () -> Unit, onClose: () -> Unit) {
    val ink = LocalInk.current
    val scope = rememberCoroutineScope()
    val slide = remember { Animatable(0f) }
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier.offset { IntOffset(slide.value.roundToInt(), 0) }.alpha(1f - (abs(slide.value) / 900f).coerceIn(0f, 0.8f))
            .pointerInput(tab.id) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        val far = size.width * 0.42f
                        scope.launch { if (abs(slide.value) > far) { slide.animateTo(if (slide.value > 0) size.width * 1.4f else -size.width * 1.4f); onClose() } else slide.animateTo(0f) }
                    },
                    onDragCancel = { scope.launch { slide.animateTo(0f) } },
                ) { change, d -> change.consume(); scope.launch { slide.snapTo(slide.value + d) } }
            }
            .clip(shape).background(ink.surface).then(if (active) Modifier.border(2.dp, ink.accent, shape) else Modifier)
            .clickable(role = Role.Button, onClickLabel = "Open tab", onClick = onOpen),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (tab.isNew) NullMark(size = 18.dp, color = ink.text2) else SiteIcon(tab.icon, tab.host, 17.dp)
            Spacer(Modifier.width(8.dp))
            Text(tab.label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            TapIcon(Ic.Close, "Close ${tab.label}", size = 42.dp, iconSize = 17.dp, tint = ink.text2, onClick = onClose)
        }
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.86f).padding(start = 6.dp, end = 6.dp, bottom = 6.dp).clip(RoundedCornerShape(13.dp)).background(ink.surfaceHigh),
            contentAlignment = Alignment.Center,
        ) {
            val shot = tab.preview
            if (shot != null && !tab.isNew) Image(shot, null, Modifier.fillMaxSize(), alignment = Alignment.TopCenter, contentScale = ContentScale.Crop)
            else if (tab.isNew) NullMark(size = 44.dp, color = ink.text3)
            else SiteIcon(tab.icon, tab.host, 40.dp)
        }
    }
}
