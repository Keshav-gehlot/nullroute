package io.github.keshavgehlot.nullroute.data

import android.content.Context
import io.github.keshavgehlot.nullroute.BuildConfig
import io.github.keshavgehlot.nullroute.core.DgaDetector
import io.github.keshavgehlot.nullroute.core.DomainMatcher
import io.github.keshavgehlot.nullroute.core.FilterPack
import io.github.keshavgehlot.nullroute.core.HostSet
import io.github.keshavgehlot.nullroute.core.PrefixSet
import io.github.keshavgehlot.nullroute.core.ReportSignatureVerifier
import io.github.keshavgehlot.nullroute.core.ReputationChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Provides the domain matcher, DGA model and reputation checker used by the VPN.
 *
 * Lists ship inside the APK (assets/lists) so blocking works offline from the
 * first launch. Updates are fetched from the project's `lists` branch, which
 * CI rebuilds from EasyList/EasyPrivacy/StevenBlack. Every download is checked
 * against the SHA-256 published in report.json before it replaces the
 * current list, so a truncated or tampered file is never loaded.
 */
class BlocklistRepository(private val context: Context, private val settings: Settings) {
    private val dir = File(context.filesDir, "lists").apply { mkdirs() }

    init {
        // An app update brings its own lists, newer than any downloaded before it.
        val at = settings.current.listsUpdatedAt
        if (at > 0 && at < runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrDefault(0L)) {
            dir.listFiles()?.forEach { it.delete() }
            settings.setListsUpdated(0, null)
        }
    }

    private val mutex = Mutex()
    private var blocked: HostSet? = null
    private var allowed = HostSet.EMPTY
    private var cnameTargets = HostSet.EMPTY
    private var compat = HostSet.EMPTY

    val domainCount: Int get() = blocked?.size ?: 0

    private var dga: DgaDetector? = null

    /** Heuristic for machine-generated names; null if the model is missing. */
    suspend fun dgaDetector(): DgaDetector? = mutex.withLock {
        dga ?: withContext(Dispatchers.IO) {
            open("dga_model.txt")?.use { runCatching { DgaDetector.read(it.bufferedReader()) }.getOrNull() }
        }.also { dga = it }
    }

    private var reputation: ReputationChecker? = null
    private val reputationLock = Mutex() // its own, so it can load next to the host list

    /**
     * Phishing/malware reputation: a local hash-prefix set (bundled, refreshed
     * with the lists) plus shards fetched from the lists branch only on a
     * local prefix hit. Null if the data is missing.
     */
    suspend fun reputationChecker(): ReputationChecker? = reputationLock.withLock {
        reputation ?: withContext(Dispatchers.IO) {
            open("prefixes.rice")?.use { input ->
                runCatching { ReputationChecker(PrefixSet.decode(input.readBytes()), ::fetchShard) }.getOrNull()
            }
        }.also { reputation = it }
    }

    private fun fetchShard(name: String): ByteArray? =
        runCatching { fetch(BuildConfig.LISTS_BRANCH_URL + "rep/shards/$name.bin") }.getOrNull()

    suspend fun matcher(): DomainMatcher = mutex.withLock {
        val b = blocked ?: load().also { blocked = it }
        val s = settings.current
        DomainMatcher(b, allowed, HostSet.of(s.userBlocked), HostSet.of(s.userAllowed), cnameTargets, compat)
    }

    private suspend fun load(): HostSet = withContext(Dispatchers.IO) {
        fun read(name: String) = open(name)?.use(HostSet::read)
        allowed = read("allowlist.txt") ?: HostSet.EMPTY
        // Trackers that hide behind CNAME aliases; consulted only for answers' CNAME targets.
        cnameTargets = read("cname_targets.txt") ?: HostSet.EMPTY
        // Ad loader hosts let through to avoid ad-blocker detection (compiler/data/antiadblock-compat.txt).
        compat = read("compat.txt") ?: HostSet.EMPTY
        read("blocklist.bin") ?: throw IOException("No blocklist bundled with the app")
    }

    /** Compiled rules for the built-in browser. The bundled copy is the fallback if a download is unreadable. */
    suspend fun rules(): FilterPack = withContext(Dispatchers.IO) {
        File(dir, "engine.bin").takeIf { it.length() > 0 }?.let { f -> runCatching { FilterPack(f.readBytes()) }.getOrNull() }
            ?: context.assets.open("lists/web/engine.bin").use { FilterPack(it.readBytes()) }
    }

    private fun open(name: String) = File(dir, name).takeIf { it.length() > 0 }?.inputStream()
        ?: runCatching { context.assets.open("lists/$name") }.getOrNull()

    data class UpdateResult(val changed: Boolean, val domains: Int, val version: String)

    /** Downloads newer lists if available. Safe to call from a worker or the UI. */
    suspend fun update(): UpdateResult = withContext(Dispatchers.IO) {
        val reportBytes = fetch(BuildConfig.LISTS_BRANCH_URL + "report.json")
        val pinnedPubKey = BuildConfig.LISTS_SIGNING_PUBKEY_PEM.trim()
        if (pinnedPubKey.isNotEmpty()) {
            val sigB64 = String(fetch(BuildConfig.LISTS_BRANCH_URL + "report.json.sig", maxBytes = 16 * 1024), Charsets.UTF_8)
            if (!ReportSignatureVerifier.verifyEcdsaP256(reportBytes, sigB64, pinnedPubKey)) {
                throw IOException("Detached signature verification failed for report.json")
            }
        }
        val report = JSONObject(String(reportBytes, Charsets.UTF_8))
        val version = report.getString("generatedAt")
        val files = report.getJSONObject("files")
        // Same format and time zone on both sides, so comparing the text compares the dates.
        val bundled = runCatching { context.assets.open("lists/report.json").bufferedReader().use { JSONObject(it.readText()).getString("generatedAt") } }.getOrDefault("")
        if (version <= maxOf(bundled, settings.current.listsVersion.orEmpty())) return@withContext UpdateResult(false, domainCount, version)
        // Everything is fetched and checked first, so a failure half-way never leaves a mix of old and new.
        val ready = mutableListOf<Pair<File, File>>()
        for (path in listOf("dns/blocklist.bin", "dns/allowlist.txt", "dns/cname_targets.txt", "dns/dga_model.txt",
            "dns/compat.txt", "rep/prefixes.rice", "web/engine.bin")) {
            val name = path.substringAfter('/')
            val expected = files.optString(path).ifEmpty { null } ?: continue
            val bytes = fetch(BuildConfig.LISTS_BRANCH_URL + path)
            val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            if (!actual.equals(expected, ignoreCase = true)) throw IOException("Checksum mismatch for $name")
            when (name) {
                "prefixes.rice" -> runCatching { PrefixSet.decode(bytes) }.onFailure { throw IOException("Downloaded reputation data is corrupt") }
                "engine.bin" -> runCatching { FilterPack(bytes) }.onFailure { throw IOException("Downloaded browser rules are corrupt") }
                "blocklist.bin" -> HostSet.read(bytes.inputStream()).size.let { n -> if (n < 10_000) throw IOException("Downloaded list looks incomplete ($n domains)") }
            }
            val tmp = File(dir, "$name.tmp")
            tmp.writeBytes(bytes)
            ready += tmp to File(dir, name)
        }
        if (ready.none { it.second.name == "blocklist.bin" }) throw IOException("The published lists are from an older version")
        for ((tmp, target) in ready) if (!tmp.renameTo(target)) throw IOException("Could not save ${target.name}")
        mutex.withLock { blocked = null; dga = null }
        reputationLock.withLock { reputation = null }
        val count = matcher().size
        settings.setListsUpdated(System.currentTimeMillis(), version)
        UpdateResult(true, count, version)
    }

    private fun fetch(url: String, maxBytes: Int = MAX_DOWNLOAD_BYTES): ByteArray {
        val parsed = URL(url)
        if (!parsed.protocol.equals("https", ignoreCase = true)) {
            throw IOException("Refusing non-HTTPS blocklist download: $url")
        }
        val conn = parsed.openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "NullRoute-Android/${BuildConfig.VERSION_NAME}")
        try {
            if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode} for $url")
            val contentLength = conn.contentLengthLong
            if (contentLength > maxBytes) {
                throw IOException("Download exceeds limit ($contentLength bytes)")
            }
            return conn.inputStream.use { inp ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val n = inp.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) {
                        throw IOException("Download exceeded $maxBytes bytes limit")
                    }
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
    }

    private companion object {
        const val MAX_DOWNLOAD_BYTES = 50 * 1024 * 1024
    }
}
