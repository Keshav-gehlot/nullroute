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
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.keshavgehlot.nullroute.NullRouteApp
import io.github.keshavgehlot.nullroute.VpnState
import io.github.keshavgehlot.nullroute.compliance.ComplianceOnboardingFlow
import io.github.keshavgehlot.nullroute.compliance.ComplianceStore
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
                val compliance = remember { ComplianceStore.get(applicationContext) }
                val compSnap by compliance.state.collectAsState()
                if (compSnap.needsOnboarding) {
                    ComplianceOnboardingFlow(store = compliance)
                } else {
                    var tab by rememberSaveable { mutableStateOf(0) }
                    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                    val t = LocalNullRouteTokens.current
                    Box(Modifier.fillMaxSize().background(t.background)) {
                        CompositionLocalProvider(LocalNavClearance provides NavBarHeight + navInset + 16.dp) {
                            AnimatedContent(
                                targetState = tab,
                                transitionSpec = { fadeIn() togetherWith fadeOut() },
                                label = "tab",
                            ) { activeTab ->
                                Box(Modifier.fillMaxSize().background(t.background)) {
                                    val inner = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)
                                    when (activeTab) {
                                        0 -> HomeScreen(app, inner, onStart = ::requestStart, onStop = ::stopVpn)
                                        1 -> BrowserScreen(app, inner)
                                        2 -> ActivityScreen(app, inner)
                                        else -> SettingsScreen(app, inner)
                                    }
                                }
                            }
                        }
                        DockedNavBar(
                            selected = tab,
                            onSelect = { tab = it },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .background(t.surface)
                                .padding(bottom = navInset),
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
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
        runCatching {
            ContextCompat.startForegroundService(this, NullRouteVpnService.startIntent(this))
        }.onFailure { err ->
            app.vpnState.value = VpnState.Failed(err.message ?: "Could not start VPN service")
        }
    }

    private fun stopVpn() {
        runCatching {
            startService(NullRouteVpnService.stopIntent(this))
        }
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

/** Clean, docked industrial bottom navigation bar with hairline top divider and amber active rule. */
@Composable
private fun DockedNavBar(selected: Int, onSelect: (Int) -> Unit, modifier: Modifier) {
    val t = LocalNullRouteTokens.current
    Column(modifier) {
        HorizontalDivider(thickness = 1.dp, color = t.borderSubtle)
        Row(
            Modifier
                .fillMaxWidth()
                .height(NavBarHeight)
                .selectableGroup()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            tabs.forEachIndexed { i, (label, outlined, filled) ->
                val on = i == selected
                val fg by animateColorAsState(if (on) t.primaryText else t.textSecondary, label = "navFg")
                val indicator by animateColorAsState(if (on) t.primary else Color.Transparent, label = "navInd")
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .selectable(selected = on, role = Role.Tab, onClick = { onSelect(i) })
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        Modifier
                            .width(24.dp)
                            .height(2.dp)
                            .background(indicator),
                    )
                    Icon(if (on) filled else outlined, contentDescription = null, tint = fg, modifier = Modifier.size(20.dp))
                    Text(label, color = fg, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
    }
}
