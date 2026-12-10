package io.github.keshavgehlot.nullroute.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import androidx.core.content.ContextCompat
import io.github.keshavgehlot.nullroute.NullRouteApp
import io.github.keshavgehlot.nullroute.VpnState
import io.github.keshavgehlot.nullroute.vpn.NullRouteVpnService

class MainActivity : ComponentActivity() {
    private val app by lazy { NullRouteApp.from(this) }

    private val vpnConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) startVpn()
        else app.vpnState.value = VpnState.Failed("VPN permission is needed to filter DNS")
    }
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent?.getBooleanExtra(EXTRA_REQUEST_START, false) == true) requestStart()
        setContent {
            NullRouteTheme {
                var tab by rememberSaveable { mutableStateOf(0) }
                val haze = remember { HazeState() }
                val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    // Screens draw edge to edge and scroll under the glass bar; the trailing
                    // spacer each one adds (LocalNavClearance) keeps the last row reachable.
                    CompositionLocalProvider(LocalNavClearance provides NavBarHeight + navInset + 24.dp) {
                        AnimatedContent(
                            targetState = tab,
                            transitionSpec = {
                                (fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
                                    slideInVertically(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)) { it / 24 })
                                    .togetherWith(fadeOut(spring(stiffness = Spring.StiffnessHigh)))
                            },
                            label = "tab",
                        ) { t ->
                            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).hazeSource(haze)) {
                                val inner = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)
                                when (t) {
                                    0 -> HomeScreen(app, inner, onStart = ::requestStart, onStop = ::stopVpn)
                                    1 -> BrowserScreen(app, inner)
                                    2 -> ActivityScreen(app, inner)
                                    else -> SettingsScreen(app, inner)
                                }
                            }
                        }
                    }
                    GlassNavBar(
                        haze = haze,
                        selected = tab,
                        onSelect = { tab = it },
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = navInset + 12.dp),
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        // singleTop: the widget's "Turn on" lands here when the app is already open.
        if (intent.getBooleanExtra(EXTRA_REQUEST_START, false)) requestStart()
    }

    private fun requestStart() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val consent = VpnService.prepare(this)
        if (consent != null) vpnConsent.launch(consent) else startVpn()
    }

    private fun startVpn() {
        app.vpnState.value = VpnState.Starting
        startService(NullRouteVpnService.startIntent(this))
    }

    private fun stopVpn() {
        startService(NullRouteVpnService.stopIntent(this))
    }

    companion object {
        const val EXTRA_REQUEST_START = "request_start"
    }
}

private val tabs = listOf(
    Triple("Protection", Icons.Outlined.Shield, Icons.Filled.Shield),
    Triple("Browse", Icons.Outlined.Public, Icons.Filled.Public),
    Triple("Activity", Icons.AutoMirrored.Outlined.ListAlt, Icons.AutoMirrored.Filled.ListAlt),
    Triple("Settings", Icons.Outlined.Settings, Icons.Filled.Settings),
)

/**
 * Floating pill nav bar (Material 3 Expressive "short" bar): the selected tab grows into a
 * labelled pill on a spring; the others stay icon-only so four tabs fit on a narrow phone.
 */
@Composable
private fun GlassNavBar(haze: HazeState, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier
            .shadow(18.dp, shape, ambientColor = Color.Black.copy(alpha = 0.18f), spotColor = Color.Black.copy(alpha = 0.22f))
            .liquidGlass(haze, shape, MaterialTheme.colorScheme.surfaceContainer)
            .selectableGroup()
            .height(NavBarHeight)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        tabs.forEachIndexed { i, (label, outlined, filled) ->
            val on = i == selected
            val bg by animateColorAsState(
                if (on) MaterialTheme.colorScheme.primary else Color.Transparent,
                spring(stiffness = Spring.StiffnessMediumLow), label = "navbg",
            )
            val fg by animateColorAsState(
                if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                label = "navfg",
            )
            Row(
                Modifier
                    .clip(shape)
                    .background(bg)
                    .selectable(selected = on, role = Role.Tab, onClick = { onSelect(i) })
                    .animateContentSize(spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow))
                    .heightIn(min = 48.dp)
                    .padding(horizontal = if (on) 18.dp else 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (on) filled else outlined, contentDescription = if (on) null else label, tint = fg)
                if (on) {
                    Spacer(Modifier.width(8.dp))
                    Text(label, color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
    }
}
