package io.github.keshavgehlot.nullroute.compliance

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import java.text.DateFormat
import java.util.Date

@Composable
fun ComplianceOnboardingFlow(store: ComplianceStore, onFinished: () -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    var step by remember { mutableIntStateOf(0) }
    var termsAccepted by remember { mutableStateOf(false) }
    var policyAcknowledged by remember { mutableStateOf(false) }
    var optDiagnostics by remember { mutableStateOf(false) }
    var optAnalytics by remember { mutableStateOf(false) }
    var optBackground by remember { mutableStateOf(false) }

    val titles = listOf("Welcome", "Terms & Conditions", "Privacy Policy", "Permissions", "Consent Preferences")

    Column(
        Modifier
            .fillMaxSize()
            .background(cs.background)
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("${AppComplianceConfig.APP_NAME} · Setup", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                Text("Step ${step + 1} of 5", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(5) { idx ->
                    Box(Modifier.weight(1f).height(3.dp).background(if (idx <= step) cs.primary else cs.outlineVariant))
                }
            }
            Text(titles[step], style = MaterialTheme.typography.headlineMedium, color = cs.onBackground)
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (step) {
                0 -> {
                    DocCard("Local-first by design", "${AppComplianceConfig.APP_NAME} runs its core features directly on your device without mandatory cloud accounts, ad networks, or covert background tracking.")
                    DocCard("What happens in setup", "Review Terms & Conditions, read the Privacy Notice, grant only the permissions you want individually with rationale, and set unbundled consent preferences.")
                    DocCard("Regulatory transparency", "Designed around GDPR (EU) and India's Digital Personal Data Protection Act, 2023. Optional consent is always separate and off by default.")
                }
                1 -> {
                    AppComplianceConfig.termsSections.forEach { DocCard(it.heading, it.body) }
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { termsAccepted = !termsAccepted }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = termsAccepted, onCheckedChange = { termsAccepted = it })
                        Spacer(Modifier.width(8.dp))
                        Text("I accept the Terms & Conditions (v${AppComplianceConfig.TERMS_VERSION}). Optional data consents are chosen separately on Step 5.", style = MaterialTheme.typography.bodySmall)
                    }
                }
                2 -> {
                    AppComplianceConfig.privacySections.forEach { DocCard(it.heading, it.body) }
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { policyAcknowledged = !policyAcknowledged }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = policyAcknowledged, onCheckedChange = { policyAcknowledged = it })
                        Spacer(Modifier.width(8.dp))
                        Text("I have read the Privacy Notice (v${AppComplianceConfig.POLICY_VERSION}).", style = MaterialTheme.typography.bodySmall)
                    }
                }
                3 -> {
                    if (AppComplianceConfig.permissions.isEmpty()) {
                        DocCard("No runtime permissions needed", "This Android version requires no extra runtime permissions to launch ${AppComplianceConfig.APP_NAME}.")
                    } else {
                        Text(
                            "Permissions are requested individually with rationale. Skipping any permission never traps you in onboarding.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                        AppComplianceConfig.permissions.forEach { p -> PermissionRowCard(p, context) }
                    }
                }
                4 -> {
                    Text(
                        "Essential local processing is strictly required for core operation. All optional toggles below default OFF and declining them never blocks core features.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                    ConsentToggleCard(ConsentPurpose.ESSENTIAL.title, ConsentPurpose.ESSENTIAL.description, checked = true, enabled = false) {}
                    ConsentToggleCard(ConsentPurpose.DIAGNOSTICS.title, ConsentPurpose.DIAGNOSTICS.description, checked = optDiagnostics, enabled = true) { optDiagnostics = it }
                    ConsentToggleCard(ConsentPurpose.ANALYTICS.title, ConsentPurpose.ANALYTICS.description, checked = optAnalytics, enabled = true) { optAnalytics = it }
                    ConsentToggleCard(ConsentPurpose.BACKGROUND_SYNC.title, ConsentPurpose.BACKGROUND_SYNC.description, checked = optBackground, enabled = true) { optBackground = it }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (step > 0) {
                OutlinedButton(onClick = { step-- }, shape = MaterialTheme.shapes.small, modifier = Modifier.weight(1f).height(48.dp)) {
                    Text("Back")
                }
            }
            val canAdvance = when (step) {
                1 -> termsAccepted
                2 -> policyAcknowledged
                else -> true
            }
            Button(
                enabled = canAdvance,
                shape = MaterialTheme.shapes.small,
                onClick = {
                    if (step < 4) step++
                    else {
                        store.completeOnboarding(optDiagnostics, optAnalytics, optBackground)
                        onFinished()
                    }
                },
                modifier = Modifier.weight(if (step > 0) 2f else 1f).height(48.dp),
            ) { Text(if (step < 4) "Continue" else "Finish & Open App") }
        }
    }
}

@Composable
fun PrivacySummaryCard(store: ComplianceStore, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val snap by store.state.collectAsState()
    var openDashboard by remember { mutableStateOf(false) }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = cs.surface,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Privacy & Compliance", style = MaterialTheme.typography.titleMedium)
                Surface(
                    shape = MaterialTheme.shapes.extraSmall,
                    color = if (snap.optionalCollectionEnabled) cs.primaryContainer else cs.surfaceVariant,
                    contentColor = if (snap.optionalCollectionEnabled) cs.onPrimaryContainer else cs.onSurfaceVariant,
                ) {
                    Text(
                        if (snap.optionalCollectionEnabled) "OPT-IN ACTIVE" else "MINIMAL ONLY",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            Text(
                "Policy v${AppComplianceConfig.POLICY_VERSION} · Keystore AES-256-GCM vault · ${snap.events.size} encrypted events stored locally.",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
            OutlinedButton(onClick = { openDashboard = true }, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
                Text("Open Privacy Dashboard & Status")
            }
        }
    }

    if (openDashboard) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { openDashboard = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            PrivacyDashboardDialog(store = store, onDismiss = { openDashboard = false })
        }
    }
}

@Composable
fun PrivacyDashboardDialog(store: ComplianceStore, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val snap by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    var activeTab by remember { mutableIntStateOf(0) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var docMode by remember { mutableStateOf<String?>(null) }
    var confirmErase by remember { mutableStateOf(false) }
    var correctionText by remember { mutableStateOf("") }

    Surface(modifier = Modifier.fillMaxSize(), color = cs.background) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Privacy & Data", style = MaterialTheme.typography.headlineSmall)
                    Text("Policy v${AppComplianceConfig.POLICY_VERSION} · GDPR & DPDP controls", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
                TextButton(onClick = onDismiss) { Text("Close") }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TabButton("Privacy & Rights", activeTab == 0, Modifier.weight(1f)) { activeTab = 0 }
                TabButton("Collection Status", activeTab == 1, Modifier.weight(1f)) { activeTab = 1 }
            }

            feedback?.let { msg ->
                Surface(shape = MaterialTheme.shapes.small, color = cs.primaryContainer, border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.35f)), modifier = Modifier.fillMaxWidth()) {
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = cs.onPrimaryContainer, modifier = Modifier.padding(12.dp))
                }
            }

            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (activeTab == 0) {
                    Text("Consent preferences", style = MaterialTheme.typography.titleSmall)
                    ConsentToggleCard(ConsentPurpose.ESSENTIAL.title, ConsentPurpose.ESSENTIAL.description, checked = true, enabled = false) {}
                    listOf(ConsentPurpose.DIAGNOSTICS, ConsentPurpose.ANALYTICS, ConsentPurpose.BACKGROUND_SYNC).forEach { p ->
                        val on = snap.consents[p] == true
                        ConsentToggleCard(p.title, p.description, checked = on, enabled = true) { checked ->
                            store.updateConsent(p, checked)
                            feedback = "${p.title} turned ${if (checked) "ON" else "OFF"} and recorded in consent audit log."
                        }
                    }

                    HorizontalDivider(color = cs.outlineVariant)
                    Text("Data categories & retention", style = MaterialTheme.typography.titleSmall)
                    AppComplianceConfig.dataCategories.forEach { cat ->
                        Surface(shape = MaterialTheme.shapes.medium, color = cs.surface, border = BorderStroke(1.dp, cs.outlineVariant), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(cat.name, style = MaterialTheme.typography.titleSmall)
                                Text("Purpose: ${cat.purpose}", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                                Text("Legal basis: ${cat.legalBasis}", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                                Text("Storage: ${cat.storage}", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                                Text("Retention: ${cat.retention}", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                                Text("Third parties: ${cat.thirdParties}", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                            }
                        }
                    }

                    HorizontalDivider(color = cs.outlineVariant)
                    Text("Your privacy rights", style = MaterialTheme.typography.titleSmall)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val json = store.exportUserDataJson()
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "application/json"
                                    putExtra(Intent.EXTRA_SUBJECT, "${AppComplianceConfig.APP_NAME} data export")
                                    putExtra(Intent.EXTRA_TEXT, json)
                                }
                                val ok = runCatching {
                                    context.startActivity(Intent.createChooser(send, "Export my data (JSON)"))
                                }.isSuccess
                                feedback = if (ok) "Prepared JSON data export (${json.length} bytes)."
                                else "No app available to share JSON export."
                            },
                        ) { Text("Export JSON") }
                        OutlinedButton(
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val intent = Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.fromParts("package", context.packageName, null)
                                }
                                val ok = runCatching {
                                    context.startActivity(intent)
                                }.isSuccess
                                if (!ok) feedback = "Could not open Android App Settings on this device."
                            },
                        ) { Text("Permissions") }
                    }

                    OutlinedTextField(
                        value = correctionText,
                        onValueChange = { correctionText = it },
                        label = { Text("Request data correction (logged locally)") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                    )
                    OutlinedButton(
                        enabled = correctionText.isNotBlank(),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            store.addCorrectionRequest(correctionText)
                            correctionText = ""
                            feedback = "Correction note saved inside the encrypted vault."
                        },
                    ) { Text("Log correction request") }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(shape = MaterialTheme.shapes.small, modifier = Modifier.weight(1f), onClick = { docMode = "terms" }) { Text("Terms") }
                        OutlinedButton(shape = MaterialTheme.shapes.small, modifier = Modifier.weight(1f), onClick = { docMode = "policy" }) { Text("Privacy Policy") }
                    }

                    OutlinedButton(
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = cs.error),
                        border = BorderStroke(1.dp, cs.error.copy(alpha = 0.45f)),
                        onClick = { confirmErase = true },
                    ) { Text("Withdraw all optional & erase data") }

                    if (snap.auditLog.isNotEmpty()) {
                        HorizontalDivider(color = cs.outlineVariant)
                        Text("Consent audit log (last ${snap.auditLog.take(8).size})", style = MaterialTheme.typography.titleSmall)
                        snap.auditLog.take(8).forEach { a ->
                            val ts = remember(a.timestamp) { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(a.timestamp)) }
                            Text(
                                "${a.purpose} · ${if (a.granted) "GRANTED" else "WITHDRAWN"} · v${a.policyVersion} · $ts",
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                } else {
                    DocCard(
                        "Collection state",
                        if (snap.optionalCollectionEnabled) "Opt-in local collection is active for consented categories only."
                        else "Minimal essential mode — optional diagnostics, analytics, and scheduled background checks are OFF.",
                    )
                    Surface(shape = MaterialTheme.shapes.medium, color = cs.surface, border = BorderStroke(1.dp, cs.outlineVariant), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val lastSync = if (snap.lastSyncAt > 0L) {
                                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(snap.lastSyncAt))
                            } else "Not yet run"
                            StatusLine("Subject ID (anonymous)", snap.subjectId.take(12) + "…")
                            StatusLine("Background worker", if (snap.workerActive) "Scheduled (12h, battery-aware)" else "Stopped")
                            StatusLine("Last maintenance / sync", lastSync)
                            StatusLine("Pending queue items", snap.pendingSyncCount.toString())
                            StatusLine("Stored encrypted events", snap.events.size.toString())
                            StatusLine("Last error", snap.lastError ?: "None")
                        }
                    }
                    DocCard("Foreground service disclosure", AppComplianceConfig.FOREGROUND_SERVICE_DESCRIPTION)
                    Text("Active runtime permissions", style = MaterialTheme.typography.titleSmall)
                    if (AppComplianceConfig.permissions.isEmpty()) {
                        Text("No runtime permissions required on this Android version.", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    } else {
                        AppComplianceConfig.permissions.forEach { p ->
                            val granted = ContextCompat.checkSelfPermission(context, p.permission) == PackageManager.PERMISSION_GRANTED
                            StatusLine(p.title, if (granted) "Granted" else "Not granted")
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { store.runMaintenanceTick() }
                                    feedback = "Local retention pruning & status check completed."
                                }
                            },
                        ) { Text("Run check now") }
                        Button(
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.weight(1f),
                            enabled = snap.optionalCollectionEnabled,
                            onClick = {
                                store.stopAllOptionalCollection()
                                feedback = "Stopped all optional background collection."
                            },
                        ) { Text("Stop optional") }
                    }
                    if (snap.events.isNotEmpty()) {
                        Text("Recent local events", style = MaterialTheme.typography.titleSmall)
                        snap.events.take(12).forEach { e ->
                            val ts = remember(e.timestamp) { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(e.timestamp)) }
                            Text(
                                "[$ts] ${e.category}/${e.code}: ${e.message}",
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }

    if (docMode != null) {
        val isTerms = docMode == "terms"
        AlertDialog(
            onDismissRequest = { docMode = null },
            title = { Text(if (isTerms) "Terms & Conditions (v${AppComplianceConfig.TERMS_VERSION})" else "Privacy Policy (v${AppComplianceConfig.POLICY_VERSION})") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    (if (isTerms) AppComplianceConfig.termsSections else AppComplianceConfig.privacySections).forEach { s ->
                        Column {
                            Text(s.heading, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                            Text(s.body, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { docMode = null }) { Text("Close") } },
        )
    }

    if (confirmErase) {
        AlertDialog(
            onDismissRequest = { confirmErase = false },
            title = { Text("Withdraw consent & erase data?") },
            text = { Text("This stops scheduled optional background work and permanently erases locally stored diagnostic events, analytics counts, correction notes, and consent history from the encrypted vault.") },
            confirmButton = {
                TextButton(
                    colors = ButtonDefaults.textButtonColors(contentColor = cs.error),
                    onClick = {
                        store.eraseAllCollectedData()
                        confirmErase = false
                        feedback = "Optional consent withdrawn and local encrypted vault cleared."
                    },
                ) { Text("Erase") }
            },
            dismissButton = { TextButton(onClick = { confirmErase = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun DocCard(title: String, body: String) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = cs.surface,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
            Text(body, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
    }
}

@Composable
private fun ConsentToggleCard(title: String, body: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = cs.surface,
        border = BorderStroke(1.dp, if (checked && enabled) cs.primary.copy(alpha = 0.45f) else cs.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                Text(body, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
            Spacer(Modifier.width(10.dp))
            Switch(checked = checked, enabled = enabled, onCheckedChange = onChange)
        }
    }
}

@Composable
private fun PermissionRowCard(p: PermissionRationale, context: android.content.Context) {
    val cs = MaterialTheme.colorScheme
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, p.permission) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
    }
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = cs.surface,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(p.title, style = MaterialTheme.typography.titleSmall)
                Text(p.why, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
            if (granted) {
                Surface(shape = MaterialTheme.shapes.extraSmall, color = cs.primaryContainer, contentColor = cs.onPrimaryContainer) {
                    Text("Granted", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                }
            } else {
                OutlinedButton(shape = MaterialTheme.shapes.small, onClick = { launcher.launch(p.permission) }) {
                    Text("Allow")
                }
            }
        }
    }
}

@Composable
private fun TabButton(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.clip(MaterialTheme.shapes.small).clickable(onClick = onClick),
        shape = MaterialTheme.shapes.small,
        color = if (selected) cs.primary else cs.surface,
        contentColor = if (selected) cs.onPrimary else cs.onSurfaceVariant,
        border = BorderStroke(1.dp, if (selected) cs.primary else cs.outlineVariant),
    ) {
        Box(Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun StatusLine(label: String, value: String) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = cs.onSurface)
    }
}
