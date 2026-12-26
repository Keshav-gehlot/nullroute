package io.github.keshavgehlot.nullroute

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.util.Log
import androidx.work.Configuration
import io.github.keshavgehlot.nullroute.data.AppResolver
import io.github.keshavgehlot.nullroute.data.BlockCounter
import io.github.keshavgehlot.nullroute.data.BlocklistRepository
import io.github.keshavgehlot.nullroute.data.ListUpdateWorker
import io.github.keshavgehlot.nullroute.data.Settings
import io.github.keshavgehlot.nullroute.browser.Browser
import io.github.keshavgehlot.nullroute.compliance.ComplianceStore
import io.github.keshavgehlot.nullroute.compliance.ConsentPurpose
import io.github.keshavgehlot.nullroute.core.QueryLog
import io.github.keshavgehlot.nullroute.ndk.NullRouteNative
import io.github.keshavgehlot.nullroute.widget.StatusWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface VpnState {
    data object Stopped : VpnState
    data object Starting : VpnState
    data object Running : VpnState
    data class Failed(val message: String) : VpnState
}

/** Process-wide singletons. The VPN service and UI run in the same process. */
class NullRouteApp : Application(), Configuration.Provider {
    lateinit var settings: Settings; private set
    lateinit var counter: BlockCounter; private set
    lateinit var lists: BlocklistRepository; private set
    lateinit var apps: AppResolver; private set
    /** Open tabs and pages. Created on first use, so starting only the VPN never touches WebView. */
    val browser by lazy { Browser(this) }
    val queryLog = QueryLog(capacity = 500)
    val vpnState = MutableStateFlow<VpnState>(VpnState.Stopped)

    /** Bumped (throttled) whenever the query log changes so Compose can refresh. */
    val logVersion = MutableStateFlow(0L)

    /** WorkManager opens its own database, so it starts on first use instead of before the first frame. */
    override val workManagerConfiguration get() = Configuration.Builder().setMinimumLoggingLevel(Log.WARN).build()

    override fun onCreate() {
        super.onCreate()
        NullRouteNative.install()
        settings = Settings(this)
        counter = BlockCounter(this)
        lists = BlocklistRepository(this, settings)
        apps = AppResolver(this)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_STATUS, getString(R.string.channel_status), NotificationManager.IMPORTANCE_LOW).apply {
                description = getString(R.string.channel_status_desc)
                setShowBadge(false)
            }
        )
        MainScope().launch {
            delay(5_000)
            withContext(Dispatchers.Default) { ListUpdateWorker.schedule(this@NullRouteApp, settings.current.autoUpdate) }
        }
        MainScope().launch { vpnState.collect { if (it is VpnState.Failed) note("protection", it.message) } }
        // Keep the home-screen widget in step with the tunnel; collectLatest + delay debounces log ticks.
        MainScope().launch {
            combine(vpnState, logVersion) { s, _ -> s }.collectLatest {
                delay(1500)
                StatusWidget.refresh(this@NullRouteApp)
            }
        }
    }

    /** The welcome screen was accepted. The encrypted record is written in the background. */
    fun agree() {
        settings.agreed = true
        MainScope().launch(Dispatchers.IO) {
            runCatching {
                val store = ComplianceStore.get(this@NullRouteApp)
                fun had(p: ConsentPurpose) = store.current.consents[p] == true
                store.completeOnboarding(had(ConsentPurpose.DIAGNOSTICS), had(ConsentPurpose.ANALYTICS), had(ConsentPurpose.BACKGROUND_SYNC))
            }
        }
    }

    /** One line for the error log, which only exists if the user turned it on. Never put a site's name in here. */
    fun note(code: String, message: String) {
        MainScope().launch(Dispatchers.IO) { runCatching { ComplianceStore.get(this@NullRouteApp).recordEvent("error", code, message) } }
    }

    companion object {
        const val CHANNEL_STATUS = "status"
        fun from(context: Context) = context.applicationContext as NullRouteApp
    }
}
