package io.github.keshavgehlot.nullroute.compliance

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class DataCategory(
    val name: String,
    val purpose: String,
    val legalBasis: String,
    val storage: String,
    val retention: String,
    val thirdParties: String,
)

data class PermissionRationale(
    val permission: String,
    val title: String,
    val why: String,
    val requiredForCore: Boolean,
)

data class DocSection(val heading: String, val body: String)

enum class ConsentPurpose(val title: String, val description: String, val optional: Boolean) {
    ESSENTIAL(
        title = "Essential local processing",
        description = "Strictly necessary local state required to run core features. Stored only on-device.",
        optional = false,
    ),
    DIAGNOSTICS(
        title = "Optional local diagnostics & error logs",
        description = "Encrypted operational events and error metadata retained 30 days for troubleshooting.",
        optional = true,
    ),
    ANALYTICS(
        title = "Optional local usage analytics",
        description = "Aggregate local feature counts stored on-device only. Never sold or sent to ad networks.",
        optional = true,
    ),
    BACKGROUND_SYNC(
        title = "Optional scheduled background checks",
        description = "Periodic WorkManager maintenance for retention pruning and health checks while battery permits.",
        optional = true,
    ),
}

data class ConsentAuditEntry(
    val purpose: String,
    val granted: Boolean,
    val policyVersion: String,
    val noticeVersion: String,
    val timestamp: Long,
    val withdrawnAt: Long?,
    val metadata: String,
)

data class DiagnosticEvent(
    val id: String,
    val category: String,
    val code: String,
    val message: String,
    val dedupeKey: String,
    val timestamp: Long,
    val synced: Boolean,
)

data class CorrectionRequest(
    val id: String,
    val note: String,
    val timestamp: Long,
)

data class ComplianceSnapshot(
    val subjectId: String,
    val onboardingComplete: Boolean,
    val acceptedTermsVersion: String,
    val acceptedPolicyVersion: String,
    val acceptedAt: Long,
    val consents: Map<ConsentPurpose, Boolean>,
    val auditLog: List<ConsentAuditEntry>,
    val events: List<DiagnosticEvent>,
    val correctionRequests: List<CorrectionRequest>,
    val lastSyncAt: Long,
    val lastError: String?,
    val workerActive: Boolean,
) {
    val needsOnboarding: Boolean
        get() = !onboardingComplete ||
            acceptedPolicyVersion != AppComplianceConfig.POLICY_VERSION ||
            acceptedTermsVersion != AppComplianceConfig.TERMS_VERSION

    val optionalCollectionEnabled: Boolean
        get() = consents[ConsentPurpose.DIAGNOSTICS] == true ||
            consents[ConsentPurpose.ANALYTICS] == true ||
            consents[ConsentPurpose.BACKGROUND_SYNC] == true

    val pendingSyncCount: Int
        get() = events.count { !it.synced }
}

/** Hardware/Keystore-backed AES-256-GCM envelope for sensitive local compliance state. */
private object KeystoreCipher {
    private const val PROVIDER = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_LEN = 12
    private const val TAG_BITS = 128

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(PROVIDER).apply { load(null) }
        val existing = ks.getKey(AppComplianceConfig.PREFS_KEY_ALIAS, null)
        if (existing is SecretKey) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        gen.init(
            KeyGenParameterSpec.Builder(
                AppComplianceConfig.PREFS_KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return gen.generateKey()
    }

    fun encrypt(plaintext: String): String = try {
        encryptOnce(plaintext)
    } catch (_: Exception) {
        // Handle invalidated or corrupted Keystore key (e.g., after OS restore/biometric reset).
        runCatching {
            val ks = KeyStore.getInstance(PROVIDER).apply { load(null) }
            if (ks.containsAlias(AppComplianceConfig.PREFS_KEY_ALIAS)) {
                ks.deleteEntry(AppComplianceConfig.PREFS_KEY_ALIAS)
            }
        }
        encryptOnce(plaintext)
    }

    private fun encryptOnce(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val out = ByteArray(iv.size + ct.size)
        System.arraycopy(iv, 0, out, 0, iv.size)
        System.arraycopy(ct, 0, out, iv.size, ct.size)
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    fun decrypt(encoded: String): String? = runCatching {
        val raw = Base64.decode(encoded, Base64.NO_WRAP)
        if (raw.size <= IV_LEN) return null
        val iv = raw.copyOfRange(0, IV_LEN)
        val ct = raw.copyOfRange(IV_LEN, raw.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, iv))
        String(cipher.doFinal(ct), Charsets.UTF_8)
    }.getOrNull()
}

/**
 * Thread-safe, Keystore-encrypted compliance, consent, and deduplicated diagnostics store.
 * Never collects IMEI, Android ID, contacts, location, mic, or unrelated personal info.
 */
class ComplianceStore private constructor(private val appContext: Context) {
    private val vaultFile = File(appContext.filesDir, "compliance_vault.enc")
    private val lock = Any()
    private val _state = MutableStateFlow(loadInternal())
    val state: StateFlow<ComplianceSnapshot> = _state.asStateFlow()
    val current: ComplianceSnapshot get() = _state.value

    private fun defaultSnapshot() = ComplianceSnapshot(
        subjectId = UUID.randomUUID().toString(),
        onboardingComplete = false,
        acceptedTermsVersion = "",
        acceptedPolicyVersion = "",
        acceptedAt = 0L,
        consents = mapOf(
            ConsentPurpose.ESSENTIAL to true,
            ConsentPurpose.DIAGNOSTICS to false,
            ConsentPurpose.ANALYTICS to false,
            ConsentPurpose.BACKGROUND_SYNC to false,
        ),
        auditLog = emptyList(),
        events = emptyList(),
        correctionRequests = emptyList(),
        lastSyncAt = 0L,
        lastError = null,
        workerActive = false,
    )

    private fun loadInternal(): ComplianceSnapshot = synchronized(lock) {
        if (!vaultFile.exists()) return defaultSnapshot()
        val raw = runCatching { vaultFile.readText(Charsets.UTF_8) }.getOrNull() ?: return defaultSnapshot()
        val jsonText = KeystoreCipher.decrypt(raw) ?: return defaultSnapshot()
        return runCatching { decode(JSONObject(jsonText)) }.getOrElse { defaultSnapshot() }
    }

    private fun persist(next: ComplianceSnapshot) {
        synchronized(lock) {
            val encoded = KeystoreCipher.encrypt(encode(next).toString())
            val tmp = File(appContext.filesDir, "compliance_vault.enc.tmp")
            tmp.writeText(encoded, Charsets.UTF_8)
            if (!tmp.renameTo(vaultFile)) {
                vaultFile.writeText(encoded, Charsets.UTF_8)
                tmp.delete()
            }
            _state.value = next
        }
    }

    fun completeOnboarding(diagnostics: Boolean, analytics: Boolean, backgroundSync: Boolean) {
        val now = System.currentTimeMillis()
        val prev = current
        val nextConsents = mapOf(
            ConsentPurpose.ESSENTIAL to true,
            ConsentPurpose.DIAGNOSTICS to diagnostics,
            ConsentPurpose.ANALYTICS to analytics,
            ConsentPurpose.BACKGROUND_SYNC to backgroundSync,
        )
        val entries = nextConsents.map { (purpose, granted) ->
            ConsentAuditEntry(
                purpose = purpose.name,
                granted = granted,
                policyVersion = AppComplianceConfig.POLICY_VERSION,
                noticeVersion = AppComplianceConfig.TERMS_VERSION,
                timestamp = now,
                withdrawnAt = if (granted) null else now,
                metadata = "onboarding_v${AppComplianceConfig.POLICY_VERSION}",
            )
        }
        val next = prev.copy(
            onboardingComplete = true,
            acceptedTermsVersion = AppComplianceConfig.TERMS_VERSION,
            acceptedPolicyVersion = AppComplianceConfig.POLICY_VERSION,
            acceptedAt = now,
            consents = nextConsents,
            auditLog = (entries + prev.auditLog).take(MAX_AUDIT),
            workerActive = backgroundSync,
        )
        persist(next)
        if (backgroundSync) ComplianceWorker.schedule(appContext) else ComplianceWorker.cancel(appContext)
        if (diagnostics) {
            recordEvent("lifecycle", "onboarding_complete", "Onboarding completed with explicit consent choices", "onboarding_${AppComplianceConfig.POLICY_VERSION}")
        }
    }

    fun updateConsent(purpose: ConsentPurpose, granted: Boolean, metadata: String = "privacy_dashboard") {
        if (!purpose.optional) return
        val now = System.currentTimeMillis()
        val prev = current
        val updatedConsents = prev.consents.toMutableMap().apply { put(purpose, granted) }
        val entry = ConsentAuditEntry(
            purpose = purpose.name,
            granted = granted,
            policyVersion = AppComplianceConfig.POLICY_VERSION,
            noticeVersion = AppComplianceConfig.TERMS_VERSION,
            timestamp = now,
            withdrawnAt = if (granted) null else now,
            metadata = metadata,
        )
        val filteredEvents = if (!granted && purpose == ConsentPurpose.DIAGNOSTICS) {
            prev.events.filterNot { it.category == "diagnostics" || it.category == "error" || it.category == "lifecycle" }
        } else if (!granted && purpose == ConsentPurpose.ANALYTICS) {
            prev.events.filterNot { it.category == "analytics" }
        } else {
            prev.events
        }
        val workerOn = updatedConsents[ConsentPurpose.BACKGROUND_SYNC] == true
        persist(
            prev.copy(
                consents = updatedConsents,
                auditLog = (listOf(entry) + prev.auditLog).take(MAX_AUDIT),
                events = filteredEvents,
                workerActive = workerOn,
            ),
        )
        if (purpose == ConsentPurpose.BACKGROUND_SYNC) {
            if (granted) ComplianceWorker.schedule(appContext) else ComplianceWorker.cancel(appContext)
        }
    }

    fun stopAllOptionalCollection() {
        val now = System.currentTimeMillis()
        val prev = current
        val nextConsents = prev.consents.toMutableMap().apply {
            put(ConsentPurpose.DIAGNOSTICS, false)
            put(ConsentPurpose.ANALYTICS, false)
            put(ConsentPurpose.BACKGROUND_SYNC, false)
        }
        val entries = listOf(ConsentPurpose.DIAGNOSTICS, ConsentPurpose.ANALYTICS, ConsentPurpose.BACKGROUND_SYNC).map { p ->
            ConsentAuditEntry(
                purpose = p.name,
                granted = false,
                policyVersion = AppComplianceConfig.POLICY_VERSION,
                noticeVersion = AppComplianceConfig.TERMS_VERSION,
                timestamp = now,
                withdrawnAt = now,
                metadata = "withdraw_all_optional",
            )
        }
        persist(
            prev.copy(
                consents = nextConsents,
                auditLog = (entries + prev.auditLog).take(MAX_AUDIT),
                workerActive = false,
            ),
        )
        ComplianceWorker.cancel(appContext)
    }

    /** Records an event strictly if the matching consent is granted, deduplicated within 5 minutes. */
    fun recordEvent(category: String, code: String, message: String, dedupeKey: String = "$category:$code") {
        val prev = current
        val allowed = when (category) {
            "analytics" -> prev.consents[ConsentPurpose.ANALYTICS] == true
            else -> prev.consents[ConsentPurpose.DIAGNOSTICS] == true
        }
        if (!allowed) return
        val now = System.currentTimeMillis()
        if (prev.events.any { it.dedupeKey == dedupeKey && (now - it.timestamp) < DEDUPE_WINDOW_MS }) return
        val ev = DiagnosticEvent(
            id = UUID.randomUUID().toString(),
            category = category,
            code = code.take(48),
            message = message.take(240),
            dedupeKey = dedupeKey.take(96),
            timestamp = now,
            synced = false,
        )
        persist(
            prev.copy(
                events = (listOf(ev) + prev.events).take(MAX_EVENTS),
                lastError = if (category == "error") message.take(160) else prev.lastError,
            ),
        )
    }

    fun runMaintenanceTick() {
        val now = System.currentTimeMillis()
        val diagCutoff = now - TimeUnit.DAYS.toMillis(AppComplianceConfig.RETENTION_DIAGNOSTICS_DAYS.toLong())
        val auditCutoff = now - TimeUnit.DAYS.toMillis(AppComplianceConfig.RETENTION_AUDIT_DAYS.toLong())
        val prev = current
        val prunedEvents = prev.events
            .filter { it.timestamp >= diagCutoff }
            .map { it.copy(synced = true) }
            .toMutableList()
        if (prev.consents[ConsentPurpose.DIAGNOSTICS] == true) {
            val dedupeKey = "maint_${now / 3_600_000L}"
            if (prunedEvents.none { it.dedupeKey == dedupeKey && (now - it.timestamp) < DEDUPE_WINDOW_MS }) {
                prunedEvents.add(
                    0,
                    DiagnosticEvent(
                        id = UUID.randomUUID().toString(),
                        category = "diagnostics",
                        code = "maintenance_ok",
                        message = "Local retention pruning & health check completed",
                        dedupeKey = dedupeKey,
                        timestamp = now,
                        synced = true,
                    ),
                )
            }
        }
        val prunedAudit = prev.auditLog.filter { it.timestamp >= auditCutoff }
        persist(prev.copy(events = prunedEvents.take(MAX_EVENTS), auditLog = prunedAudit, lastSyncAt = now, lastError = null))
    }

    fun addCorrectionRequest(note: String) {
        val clean = note.trim().take(500)
        if (clean.isEmpty()) return
        val prev = current
        val req = CorrectionRequest(UUID.randomUUID().toString(), clean, System.currentTimeMillis())
        persist(prev.copy(correctionRequests = (listOf(req) + prev.correctionRequests).take(25)))
    }

    fun eraseAllCollectedData() {
        ComplianceWorker.cancel(appContext)
        val fresh = defaultSnapshot().copy(
            onboardingComplete = current.onboardingComplete,
            acceptedTermsVersion = current.acceptedTermsVersion,
            acceptedPolicyVersion = current.acceptedPolicyVersion,
            acceptedAt = current.acceptedAt,
        )
        persist(fresh)
    }

    fun exportUserDataJson(): String {
        val s = current
        return JSONObject()
            .put("app", AppComplianceConfig.APP_NAME)
            .put("package", AppComplianceConfig.PACKAGE_NAME)
            .put("exportedAt", System.currentTimeMillis())
            .put("policyVersion", AppComplianceConfig.POLICY_VERSION)
            .put("termsVersion", AppComplianceConfig.TERMS_VERSION)
            .put("subjectId", s.subjectId)
            .put("storageEncryption", "Android Keystore AES-256-GCM")
            .put("data", encode(s))
            .toString(2)
    }

    private fun encode(s: ComplianceSnapshot): JSONObject {
        val consentsJson = JSONObject()
        s.consents.forEach { (k, v) -> consentsJson.put(k.name, v) }
        val auditArr = JSONArray()
        s.auditLog.forEach { a ->
            auditArr.put(
                JSONObject()
                    .put("purpose", a.purpose)
                    .put("granted", a.granted)
                    .put("policyVersion", a.policyVersion)
                    .put("noticeVersion", a.noticeVersion)
                    .put("timestamp", a.timestamp)
                    .put("withdrawnAt", a.withdrawnAt ?: JSONObject.NULL)
                    .put("metadata", a.metadata),
            )
        }
        val evArr = JSONArray()
        s.events.forEach { e ->
            evArr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("category", e.category)
                    .put("code", e.code)
                    .put("message", e.message)
                    .put("dedupeKey", e.dedupeKey)
                    .put("timestamp", e.timestamp)
                    .put("synced", e.synced),
            )
        }
        val corrArr = JSONArray()
        s.correctionRequests.forEach { c ->
            corrArr.put(JSONObject().put("id", c.id).put("note", c.note).put("timestamp", c.timestamp))
        }
        return JSONObject()
            .put("subjectId", s.subjectId)
            .put("onboardingComplete", s.onboardingComplete)
            .put("acceptedTermsVersion", s.acceptedTermsVersion)
            .put("acceptedPolicyVersion", s.acceptedPolicyVersion)
            .put("acceptedAt", s.acceptedAt)
            .put("consents", consentsJson)
            .put("auditLog", auditArr)
            .put("events", evArr)
            .put("correctionRequests", corrArr)
            .put("lastSyncAt", s.lastSyncAt)
            .put("lastError", s.lastError ?: JSONObject.NULL)
            .put("workerActive", s.workerActive)
    }

    private fun decode(o: JSONObject): ComplianceSnapshot {
        val def = defaultSnapshot()
        val consents = def.consents.toMutableMap()
        o.optJSONObject("consents")?.let { c ->
            ConsentPurpose.entries.forEach { p ->
                if (c.has(p.name)) consents[p] = if (p.optional) c.optBoolean(p.name, false) else true
            }
        }
        val audit = buildList {
            o.optJSONArray("auditLog")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val a = arr.optJSONObject(i) ?: continue
                    add(
                        ConsentAuditEntry(
                            purpose = a.optString("purpose"),
                            granted = a.optBoolean("granted"),
                            policyVersion = a.optString("policyVersion"),
                            noticeVersion = a.optString("noticeVersion"),
                            timestamp = a.optLong("timestamp"),
                            withdrawnAt = if (a.isNull("withdrawnAt")) null else a.optLong("withdrawnAt"),
                            metadata = a.optString("metadata"),
                        ),
                    )
                }
            }
        }
        val events = buildList {
            o.optJSONArray("events")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val e = arr.optJSONObject(i) ?: continue
                    add(
                        DiagnosticEvent(
                            id = e.optString("id"),
                            category = e.optString("category"),
                            code = e.optString("code"),
                            message = e.optString("message"),
                            dedupeKey = e.optString("dedupeKey"),
                            timestamp = e.optLong("timestamp"),
                            synced = e.optBoolean("synced"),
                        ),
                    )
                }
            }
        }
        val corrections = buildList {
            o.optJSONArray("correctionRequests")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val c = arr.optJSONObject(i) ?: continue
                    add(CorrectionRequest(c.optString("id"), c.optString("note"), c.optLong("timestamp")))
                }
            }
        }
        return ComplianceSnapshot(
            subjectId = o.optString("subjectId").ifBlank { def.subjectId },
            onboardingComplete = o.optBoolean("onboardingComplete", false),
            acceptedTermsVersion = o.optString("acceptedTermsVersion"),
            acceptedPolicyVersion = o.optString("acceptedPolicyVersion"),
            acceptedAt = o.optLong("acceptedAt", 0L),
            consents = consents,
            auditLog = audit,
            events = events,
            correctionRequests = corrections,
            lastSyncAt = o.optLong("lastSyncAt", 0L),
            lastError = if (o.isNull("lastError")) null else o.optString("lastError"),
            workerActive = o.optBoolean("workerActive", false),
        )
    }

    companion object {
        private const val MAX_EVENTS = 250
        private const val MAX_AUDIT = 120
        private const val DEDUPE_WINDOW_MS = 300_000L

        @Volatile private var instance: ComplianceStore? = null

        fun get(context: Context): ComplianceStore =
            instance ?: synchronized(this) {
                instance ?: ComplianceStore(context.applicationContext).also { instance = it }
            }

        @Suppress("unused")
        fun randomNonceHex(): String {
            val b = ByteArray(16)
            SecureRandom().nextBytes(b)
            return b.joinToString("") { "%02x".format(it) }
        }
    }
}

/** Persistent WorkManager task for retention pruning and opt-in operational health snapshots. */
class ComplianceWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val store = ComplianceStore.get(applicationContext)
        return runCatching {
            if (store.current.consents[ConsentPurpose.BACKGROUND_SYNC] == true) {
                store.runMaintenanceTick()
            }
            Result.success()
        }.getOrElse { err ->
            store.recordEvent("error", "worker_failure", err.message ?: "Maintenance worker failed")
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    companion object {
        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .build()
            val req = PeriodicWorkRequestBuilder<ComplianceWorker>(12, TimeUnit.HOURS)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                AppComplianceConfig.WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req,
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(AppComplianceConfig.WORK_NAME)
        }
    }
}
