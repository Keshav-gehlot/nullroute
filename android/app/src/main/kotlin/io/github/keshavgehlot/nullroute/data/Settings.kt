package io.github.keshavgehlot.nullroute.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import io.github.keshavgehlot.nullroute.core.CompatMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.security.KeyStore
import java.time.LocalDate
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class Upstream(val label: String, val servers: List<String>) {
    SYSTEM("Network default", emptyList()),
    CLOUDFLARE("Cloudflare (1.1.1.1)", listOf("1.1.1.1", "1.0.0.1", "2606:4700:4700::1111")),
    QUAD9("Quad9 (9.9.9.9)", listOf("9.9.9.9", "149.112.112.112", "2620:fe::fe")),
    GOOGLE("Google (8.8.8.8)", listOf("8.8.8.8", "8.8.4.4", "2001:4860:4860::8888")),
}

data class BookmarkItem(
    val url: String,
    val title: String,
    val updatedAt: Long,
    val deleted: Boolean = false,
)

data class SettingsSnapshot(
    val upstream: Upstream,
    val excludedApps: Set<String>,
    val userBlocked: Set<String>,
    val userAllowed: Set<String>,
    val autoUpdate: Boolean,
    val blockSuspicious: Boolean,
    /** Check unlisted names against phishing/malware feeds via hash-prefix lookups. */
    val reputation: Boolean,
    /** Route all traffic through the tunnel and block by TLS SNI / HTTP Host (more battery). */
    val fullTunnel: Boolean,
    /** Let ad *loader* hosts through so sites and video players don't detect the blocker. */
    val compatMode: CompatMode,
    val compatApps: Set<String>,
    val listsUpdatedAt: Long,
    val listsVersion: String?,
    // Browser & privacy features synced with NullRoute Desktop
    val httpsOnly: Boolean,
    val stripTrackingParams: Boolean,
    val youtubeShield: Boolean,
    val farbling: Boolean,
    val bookmarks: List<BookmarkItem>,
    // Desktop <-> Android LAN Sync
    val syncEndpoint: String,
    val syncToken: String,
    val syncTlsPin: String = "",
    val lastSyncAt: Long,
    val lastSyncPeer: String,
    val rulesUpdatedAt: Long,
) {
    val activeBookmarks: List<BookmarkItem>
        get() = bookmarks.filter { !it.deleted }.sortedByDescending { it.updatedAt }
}

/** SharedPreferences-backed settings exposed as a StateFlow for Compose. */
class Settings(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("nullroute", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<SettingsSnapshot> = _state.asStateFlow()
    val current get() = _state.value

    private fun read() = SettingsSnapshot(
        upstream = prefs.getString("upstream", null)?.let { name -> runCatching { Upstream.valueOf(name) }.getOrNull() } ?: Upstream.SYSTEM,
        excludedApps = prefs.getStringSet("excluded_apps", null).orEmpty().toSet(),
        userBlocked = prefs.getStringSet("user_blocked", null).orEmpty().toSet(),
        userAllowed = prefs.getStringSet("user_allowed", null).orEmpty().toSet(),
        autoUpdate = prefs.getBoolean("auto_update", true),
        blockSuspicious = prefs.getBoolean("block_suspicious", false),
        reputation = prefs.getBoolean("reputation", true),
        fullTunnel = prefs.getBoolean("full_tunnel", false),
        compatMode = prefs.getString("compat_mode", null)?.let { name -> runCatching { CompatMode.valueOf(name) }.getOrNull() }
            ?: CompatMode.EVERYWHERE,
        compatApps = prefs.getStringSet("compat_apps", null).orEmpty().toSet(),
        listsUpdatedAt = prefs.getLong("lists_updated_at", 0L),
        listsVersion = prefs.getString("lists_version", null),
        httpsOnly = prefs.getBoolean("https_only", true),
        stripTrackingParams = prefs.getBoolean("strip_tracking_params", true),
        youtubeShield = prefs.getBoolean("youtube_shield", true),
        farbling = prefs.getBoolean("farbling", true),
        bookmarks = decodeBookmarks(prefs.getString("bookmarks_json", "[]") ?: "[]"),
        syncEndpoint = prefs.getString("sync_endpoint", "") ?: "",
        syncToken = readSyncToken(),
        syncTlsPin = prefs.getString("sync_tls_pin", "") ?: "",
        lastSyncAt = prefs.getLong("last_sync_at", 0L),
        lastSyncPeer = prefs.getString("last_sync_peer", "") ?: "",
        rulesUpdatedAt = prefs.getLong("rules_updated_at", 0L),
    )

    private inline fun edit(block: SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(block).apply()
        _state.value = read()
    }

    fun setUpstream(u: Upstream) = edit { putString("upstream", u.name) }
    fun setAutoUpdate(on: Boolean) = edit { putBoolean("auto_update", on) }
    fun setBlockSuspicious(on: Boolean) = edit { putBoolean("block_suspicious", on) }
    fun setReputation(on: Boolean) = edit { putBoolean("reputation", on) }
    fun setFullTunnel(on: Boolean) = edit { putBoolean("full_tunnel", on) }
    fun setCompatMode(mode: CompatMode) = edit { putString("compat_mode", mode.name) }
    fun setCompatApp(pkg: String, on: Boolean) = edit {
        putStringSet("compat_apps", current.compatApps.toMutableSet().apply { if (on) add(pkg) else remove(pkg) })
    }
    fun setExcluded(pkg: String, excluded: Boolean) = edit {
        putStringSet("excluded_apps", current.excludedApps.toMutableSet().apply { if (excluded) add(pkg) else remove(pkg) })
    }

    fun setHttpsOnly(on: Boolean) = edit {
        putBoolean("https_only", on)
        putLong("rules_updated_at", System.currentTimeMillis())
    }

    fun setStripTrackingParams(on: Boolean) = edit {
        putBoolean("strip_tracking_params", on)
        putLong("rules_updated_at", System.currentTimeMillis())
    }

    fun setYoutubeShield(on: Boolean) = edit {
        putBoolean("youtube_shield", on)
        putLong("rules_updated_at", System.currentTimeMillis())
    }

    fun setFarbling(on: Boolean) = edit {
        putBoolean("farbling", on)
        putLong("rules_updated_at", System.currentTimeMillis())
    }

    fun setSyncConfig(endpoint: String, token: String, tlsPin: String = current.syncTlsPin) = edit {
        putString("sync_endpoint", endpoint.trim().trimEnd('/'))
        putString("sync_tls_pin", tlsPin.trim().lowercase().replace(":", ""))
        val clean = token.trim()
        if (clean.isEmpty()) {
            remove("sync_token_wrapped_v1")
            remove("sync_token")
        } else {
            putString("sync_token_wrapped_v1", wrapSecret(clean))
            remove("sync_token")
        }
    }

    private fun readSyncToken(): String {
        val wrapped = prefs.getString("sync_token_wrapped_v1", null)
        if (wrapped != null) {
            return runCatching { unwrapSecret(wrapped) }.getOrDefault("")
        }
        val legacy = prefs.getString("sync_token", null) ?: return ""
        if (legacy.isNotEmpty()) {
            runCatching {
                prefs.edit()
                    .putString("sync_token_wrapped_v1", wrapSecret(legacy))
                    .remove("sync_token")
                    .apply()
            }
        }
        return legacy
    }

    private fun getOrCreateWrapKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = ks.getKey(SYNC_WRAP_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                SYNC_WRAP_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private fun wrapSecret(plaintext: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateWrapKey())
        val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return "enc1:${Base64.encodeToString(cipher.iv, Base64.NO_WRAP)}:${Base64.encodeToString(ct, Base64.NO_WRAP)}"
    }

    private fun unwrapSecret(wrapped: String): String {
        require(wrapped.startsWith("enc1:")) { "Unexpected token envelope" }
        val body = wrapped.removePrefix("enc1:")
        val sep = body.indexOf(':')
        require(sep > 0) { "Malformed token envelope" }
        val iv = Base64.decode(body.substring(0, sep), Base64.NO_WRAP)
        val ct = Base64.decode(body.substring(sep + 1), Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateWrapKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ct), Charsets.UTF_8)
    }

    fun isBookmarked(url: String): Boolean {
        val norm = normalizeBookmarkUrl(url) ?: return false
        return current.bookmarks.any { it.url == norm && !it.deleted }
    }

    /** Toggles bookmark for url and stores tombstone on removal for LWW LAN sync. */
    fun toggleBookmark(url: String, title: String): Boolean {
        val norm = normalizeBookmarkUrl(url) ?: return false
        val now = System.currentTimeMillis()
        val list = current.bookmarks.toMutableList()
        val idx = list.indexOfFirst { it.url == norm }
        val added: Boolean
        if (idx >= 0 && !list[idx].deleted) {
            list[idx] = list[idx].copy(deleted = true, updatedAt = now)
            added = false
        } else {
            val cleanTitle = title.ifBlank { runCatching { URI(norm).host }.getOrNull() ?: norm }.take(160)
            val entry = BookmarkItem(norm, cleanTitle, now, deleted = false)
            if (idx >= 0) list[idx] = entry else list.add(entry)
            added = true
        }
        edit { putString("bookmarks_json", encodeBookmarks(list)) }
        return added
    }

    /** Adding a domain to one user list removes it from the other. */
    fun setUserRule(domain: String, rule: UserRule?) = edit {
        val blocked = current.userBlocked.toMutableSet().apply { remove(domain) }
        val allowed = current.userAllowed.toMutableSet().apply { remove(domain) }
        when (rule) {
            UserRule.BLOCK -> blocked.add(domain)
            UserRule.ALLOW -> allowed.add(domain)
            null -> Unit
        }
        putStringSet("user_blocked", blocked)
        putStringSet("user_allowed", allowed)
        putLong("rules_updated_at", System.currentTimeMillis())
    }

    fun applySyncResult(
        userBlocked: Set<String>,
        userAllowed: Set<String>,
        bookmarks: List<BookmarkItem>,
        httpsOnly: Boolean,
        stripTrackingParams: Boolean,
        youtubeShield: Boolean,
        farbling: Boolean,
        updatedAt: Long,
        peer: String,
    ) = edit {
        putStringSet("user_blocked", userBlocked)
        putStringSet("user_allowed", userAllowed)
        putString("bookmarks_json", encodeBookmarks(bookmarks))
        putBoolean("https_only", httpsOnly)
        putBoolean("strip_tracking_params", stripTrackingParams)
        putBoolean("youtube_shield", youtubeShield)
        putBoolean("farbling", farbling)
        putLong("rules_updated_at", updatedAt)
        putLong("last_sync_at", System.currentTimeMillis())
        putString("last_sync_peer", peer.take(64))
    }

    fun setListsUpdated(at: Long, version: String?) = edit {
        putLong("lists_updated_at", at)
        putString("lists_version", version)
    }

    // ---- service bookkeeping (not part of the UI snapshot) -------------------
    var vpnWanted: Boolean
        get() = prefs.getBoolean("vpn_wanted", false)
        set(v) = prefs.edit().putBoolean("vpn_wanted", v).apply()

    /** Adds to the persisted counters, resetting "today" at local midnight. */
    fun addBlocked(n: Long) {
        if (n == 0L) return
        val today = LocalDate.now().toEpochDay()
        val sameDay = prefs.getLong("blocked_day", -1) == today
        prefs.edit()
            .putLong("blocked_day", today)
            .putLong("blocked_today", (if (sameDay) prefs.getLong("blocked_today", 0) else 0) + n)
            .putLong("blocked_total", prefs.getLong("blocked_total", 0) + n)
            .apply()
    }

    fun blockedToday(): Long =
        if (prefs.getLong("blocked_day", -1) == LocalDate.now().toEpochDay()) prefs.getLong("blocked_today", 0) else 0

    fun blockedTotal(): Long = prefs.getLong("blocked_total", 0)

    companion object {
        private const val SYNC_WRAP_ALIAS = "nullroute_sync_token_wrap_v1"

        internal fun normalizeBookmarkUrl(raw: String): String? = runCatching {
            val u = URI(raw.trim())
            val scheme = u.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") return null
            if (u.host.isNullOrBlank()) return null
            u.toString()
        }.getOrNull()

        internal fun encodeBookmarks(list: List<BookmarkItem>): String {
            val arr = JSONArray()
            for (b in list) {
                arr.put(
                    JSONObject()
                        .put("url", b.url)
                        .put("title", b.title)
                        .put("updatedAt", b.updatedAt)
                        .put("deleted", b.deleted),
                )
            }
            return arr.toString()
        }

        internal fun decodeBookmarks(json: String): List<BookmarkItem> = runCatching {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val url = normalizeBookmarkUrl(o.optString("url")) ?: continue
                    val title = o.optString("title").ifBlank { url }.take(160)
                    val updatedAt = o.optLong("updatedAt", 0L)
                    val deleted = o.optBoolean("deleted", false)
                    add(BookmarkItem(url, title, updatedAt, deleted))
                }
            }
        }.getOrDefault(emptyList())
    }
}

enum class UserRule { BLOCK, ALLOW }
