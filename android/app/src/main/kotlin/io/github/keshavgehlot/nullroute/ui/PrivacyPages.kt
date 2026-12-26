package io.github.keshavgehlot.nullroute.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.keshavgehlot.nullroute.NullRouteApp
import io.github.keshavgehlot.nullroute.compliance.AppComplianceConfig
import io.github.keshavgehlot.nullroute.compliance.ComplianceStore
import io.github.keshavgehlot.nullroute.compliance.ConsentPurpose
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

/** One screen before the browser. Everything optional is off, so there is nothing to decide here. */
@Composable
fun WelcomeScreen(onAgree: () -> Unit) {
    val ink = LocalInk.current
    var reading by remember { mutableStateOf<String?>(null) }
    HeroOver(least = 120.dp, modifier = Modifier.fillMaxSize().background(ink.background).safePadding(), hero = { RouteLine(Modifier.fillMaxSize()) }) {
        Column(Modifier.padding(horizontal = 24.dp)) {
            Text("A browser where\nads go nowhere", style = MaterialTheme.typography.headlineLarge)
            Column(Modifier.padding(top = 22.dp, bottom = 34.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Promise(Ic.Bolt, "Ads, trackers and pop-ups are blocked before they load")
                Promise(Ic.Phone, "One switch does the same for your other apps")
                Promise(Ic.Lock, "No account, and nothing you do is sent to us")
            }
            BigButton("Start browsing", Modifier.fillMaxWidth(), onClick = onAgree)
            Text(
                "By starting, you accept the terms and confirm you've read the privacy notice.",
                style = MaterialTheme.typography.bodySmall, color = ink.text2, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            )
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.Center) {
                TextTap("Terms") { reading = "terms" }
                TextTap("Privacy notice") { reading = "privacy" }
            }
        }
    }
    reading?.let { ReaderSheet(it) { reading = null } }
}

@Composable
private fun Promise(icon: ImageVector, text: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, null, tint = LocalInk.current.accent, modifier = Modifier.size(22.dp))
    Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp))
}

@Composable
private fun ReaderSheet(which: String, onClose: () -> Unit) = Sheet(onClose) {
    val terms = which == "terms"
    Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(if (terms) "Terms" else "Privacy notice", style = MaterialTheme.typography.headlineSmall)
        for (s in if (terms) AppComplianceConfig.termsSections else AppComplianceConfig.privacySections) Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(s.heading, style = MaterialTheme.typography.titleSmall)
            Text(s.body, style = MaterialTheme.typography.bodyMedium, color = LocalInk.current.text2)
        }
        Text("Version ${if (terms) AppComplianceConfig.TERMS_VERSION else AppComplianceConfig.POLICY_VERSION}", style = MaterialTheme.typography.labelSmall, color = LocalInk.current.text3)
    }
}

@Composable
fun PrivacyScreen(app: NullRouteApp, onBack: () -> Unit) {
    val context = LocalContext.current
    val ink = LocalInk.current
    val scope = rememberCoroutineScope()
    val store = remember { ComplianceStore.get(context) }
    val snap by store.state.collectAsState()
    var reading by remember { mutableStateOf<String?>(null) }
    var said by remember { mutableStateOf<String?>(null) }
    var erasing by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf(false) }
    val time = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    val saveTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            said = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri)!!.use { it.write(everything(app, store).toByteArray()) } }
            }.fold({ "Saved." }, { "The file couldn't be written." })
        }
    }

    Page("Privacy and your data", onBack) {
        said?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = ink.ok, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
        Group("Your data") {
            ItemRow("Export everything", body = "History, bookmarks, rules and settings in one JSON file", icon = Ic.Share, trailing = { Chevron() }) { said = null; saveTo.launch("nullroute-data.json") }
            ItemRow("Clear browsing data", icon = Ic.Trash, trailing = { Chevron() }) { erasing = true }
            ItemRow("Android permissions", icon = Ic.Phone, trailing = { Chevron() }) {
                runCatching { context.startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }
            }
        }
        Group("When something goes wrong") {
            SwitchRow(ConsentPurpose.DIAGNOSTICS.title, snap.consents[ConsentPurpose.DIAGNOSTICS] == true, ConsentPurpose.DIAGNOSTICS.description) {
                store.updateConsent(ConsentPurpose.DIAGNOSTICS, it)
                store.updateConsent(ConsentPurpose.BACKGROUND_SYNC, it) // deletes entries after 30 days
            }
            for (e in snap.events.filter { it.category == "error" }.take(10)) ItemRow(e.message, body = time.format(Date(e.timestamp)))
        }
        Group("What is stored, and why") {
            for (c in AppComplianceConfig.dataCategories) ItemRow(c.name, body = "${c.purpose}\nKept ${c.kept}\nShared with ${c.shared}", maxBodyLines = 9)
        }
        Group("Documents") {
            ItemRow("Terms", icon = Ic.Document, trailing = { Chevron() }) { reading = "terms" }
            ItemRow("Privacy notice", icon = Ic.Document, trailing = { Chevron() }) { reading = "privacy" }
            ItemRow("What you agreed to", icon = Ic.Check, trailing = { Icon(if (detail) Ic.Up else Ic.Down, null, tint = ink.text3, modifier = Modifier.size(18.dp)) }) { detail = !detail }
            if (detail) Column(Modifier.padding(start = 54.dp, end = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (a in snap.auditLog.take(12)) Text(
                    "${time.format(Date(a.timestamp))}: ${ConsentPurpose.entries.find { it.name == a.purpose }?.title ?: a.purpose}, ${if (a.granted) "yes" else "no"}",
                    style = MaterialTheme.typography.bodySmall, color = ink.text2,
                )
                if (snap.auditLog.isNotEmpty()) TextTap("Erase this record and the error log") { store.eraseAllCollectedData(); said = "Erased." }
            }
        }
    }
    reading?.let { ReaderSheet(it) { reading = null } }
    if (erasing) ClearDataSheet(app.browser) { erasing = false }
}

/** All the app knows about its user, readable by people and programs. */
private fun everything(app: NullRouteApp, store: ComplianceStore): String {
    val s = app.settings.current
    fun iso(ms: Long) = java.time.Instant.ofEpochMilli(ms).toString()
    return JSONObject(store.exportUserDataJson())
        .put("bookmarks", JSONArray(s.activeBookmarks.map { JSONObject().put("url", it.url).put("title", it.title) }))
        .put("history", JSONArray(app.browser.history.recent(5000).map { JSONObject().put("url", it.url).put("title", it.title).put("visits", it.visits).put("last", iso(it.last)) }))
        .put("blockedSites", JSONArray(s.userBlocked.sorted())).put("allowedSites", JSONArray(s.userAllowed.sorted()))
        .put("appsLeftAlone", JSONArray(s.excludedApps.sorted()))
        .put("settings", JSONObject().put("searchEngine", s.searchEngine.label).put("dnsServer", s.upstream.label).put("httpsOnly", s.httpsOnly)
            .put("removeTrackingFromLinks", s.stripTrackingParams).put("youtubeAds", s.youtubeShield).put("fingerprintProtection", s.farbling)
            .put("dangerousSites", s.reputation).put("suggestions", s.suggestions).put("forgetOnClose", s.closeOnExit))
        .toString(2)
}
