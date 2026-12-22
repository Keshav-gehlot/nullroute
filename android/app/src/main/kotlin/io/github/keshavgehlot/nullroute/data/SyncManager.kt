package io.github.keshavgehlot.nullroute.data

import android.content.Context
import android.os.Build
import io.github.keshavgehlot.nullroute.vpn.NullRouteVpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Pure URL privacy helpers shared with NullRoute Browser.
 * Mirrors `browser/src/lib/privacy-params.js` and `extension/src/shields/youtube-shield.js`.
 */
object PrivacyUrls {
    private val TRACKING_PARAMS = setOf(
        "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content", "utm_id", "utm_name",
        "fbclid", "gclid", "gbraid", "wbraid", "dclid", "gclsrc", "msclkid", "yclid", "ysclid",
        "twclid", "ttclid", "igshid", "igsh", "mc_eid", "mc_cid", "mkt_tok", "oly_anon_id",
        "oly_enc_id", "_hsenc", "_hsmi", "__hstc", "__hssc", "__hsfp", "vero_id", "vero_conv",
        "wickedid", "rb_clickid", "bsft_clkid", "bsft_uid", "spm", "si",
    )

    private val YT_HOST_REGEX = Regex("""(^|\.)(youtube\.com|youtube-nocookie\.com|youtu\.be)$""")
    private val PRIVATE_IP_REGEX = Regex("""^(192\.168\.|10\.|172\.(1[6-9]|2\d|3[01])\.)""")

    fun hostOf(rawUrl: String): String =
        runCatching { URI(rawUrl).host?.lowercase()?.trimEnd('.') ?: "" }.getOrDefault("")

    fun isYouTubeHost(host: String): Boolean = YT_HOST_REGEX.containsMatchIn(host.lowercase())

    fun stripTrackingParams(rawUrl: String): Pair<String, Int> {
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return rawUrl to 0
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return rawUrl to 0
        val rawQuery = uri.rawQuery ?: return rawUrl to 0
        var removed = 0
        val kept = rawQuery.split('&').filter { part ->
            val key = part.substringBefore('=').lowercase()
            if (key in TRACKING_PARAMS) {
                removed++
                false
            } else {
                true
            }
        }
        if (removed == 0) return rawUrl to 0
        val rebuilt = buildString {
            append(uri.scheme).append("://").append(uri.rawAuthority)
            append(uri.rawPath ?: "")
            if (kept.isNotEmpty()) append('?').append(kept.joinToString("&"))
            uri.rawFragment?.let { append('#').append(it) }
        }
        return rebuilt to removed
    }

    fun upgradeToHttps(rawUrl: String, fallbackHosts: Set<String> = emptySet()): String {
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return rawUrl
        if (uri.scheme?.lowercase() != "http") return rawUrl
        val host = uri.host?.lowercase() ?: return rawUrl
        if (
            host == "localhost" ||
            host == "127.0.0.1" ||
            host == "[::1]" ||
            host == "::1" ||
            host.endsWith(".local") ||
            PRIVATE_IP_REGEX.containsMatchIn(host) ||
            host in fallbackHosts
        ) {
            return rawUrl
        }
        return "https://" + rawUrl.substringAfter("://")
    }

    fun toNavUrl(input: String): String {
        val t = input.trim()
        if (t.startsWith("http://") || t.startsWith("https://")) return t
        if (!t.contains(' ') && t.contains('.')) return "https://$t"
        return "https://duckduckgo.com/?q=" + URLEncoder.encode(t, "UTF-8")
    }

    fun matchesDomainSet(host: String, domains: Set<String>): Boolean {
        var d = host.lowercase().trimEnd('.')
        if (d.isEmpty() || domains.isEmpty()) return false
        while (d.isNotEmpty()) {
            if (d in domains) return true
            val dot = d.indexOf('.')
            d = if (dot < 0) "" else d.substring(dot + 1)
        }
        return false
    }
}

sealed interface SyncResult {
    data class Success(val bookmarks: Int, val rules: Int, val peer: String) : SyncResult
    data class Failure(val message: String) : SyncResult
}

/**
 * Zero-cloud HMAC-SHA256 LAN sync client matching `browser/src/lib/sync.js` (`nullroute-sync/1`).
 */
object SyncManager {
    const val SCHEMA = "nullroute-sync/1"

    fun buildPayload(snapshot: SettingsSnapshot): JSONObject {
        val bookmarks = JSONArray()
        for (b in snapshot.bookmarks) {
            bookmarks.put(
                JSONObject()
                    .put("url", b.url)
                    .put("title", b.title)
                    .put("updatedAt", b.updatedAt)
                    .put("deleted", b.deleted),
            )
        }
        return JSONObject()
            .put("schema", SCHEMA)
            .put("updatedAt", maxOf(snapshot.rulesUpdatedAt, System.currentTimeMillis()))
            .put("deviceName", "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android" })
            .put("userBlocked", JSONArray(snapshot.userBlocked.sorted()))
            .put("userAllowed", JSONArray(snapshot.userAllowed.sorted()))
            .put("bookmarks", bookmarks)
            .put("siteShields", JSONObject())
            .put(
                "settings",
                JSONObject()
                    .put("farbling", snapshot.farbling)
                    .put("httpsOnly", snapshot.httpsOnly)
                    .put("stripTrackingParams", snapshot.stripTrackingParams)
                    .put("youtubeShield", snapshot.youtubeShield),
            )
    }

    private fun signHmacSha256(token: String, timestamp: String, body: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(token.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val bytes = mac.doFinal("$timestamp.$body".toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    suspend fun syncWithDesktop(context: Context, settings: Settings, endpoint: String, token: String): SyncResult =
        withContext(Dispatchers.IO) {
            val base = endpoint.trim().trimEnd('/')
            val key = token.trim()
            if (base.isBlank() || (!base.startsWith("http://") && !base.startsWith("https://"))) {
                return@withContext SyncResult.Failure("Enter a LAN URL like http://192.168.1.10:8788")
            }
            if (key.length < 16) {
                return@withContext SyncResult.Failure("Enter the pairing token shown in Desktop Sync")
            }
            settings.setSyncConfig(base, key)
            val body = buildPayload(settings.current).toString()
            val ts = System.currentTimeMillis().toString()
            val sig = signHmacSha256(key, ts, body)

            runCatching {
                val conn = (URL("$base/v1/sync").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 6_000
                    readTimeout = 8_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("X-NullRoute-Timestamp", ts)
                    setRequestProperty("X-NullRoute-Signature", sig)
                }
                try {
                    conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                    val code = conn.responseCode
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val respText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    when (code) {
                        401 -> return@withContext SyncResult.Failure("Unauthorized — check pairing token & device clock")
                        !in 200..299 -> return@withContext SyncResult.Failure("Desktop returned HTTP $code")
                    }
                    applyRemotePayload(context, settings, JSONObject(respText))
                } finally {
                    conn.disconnect()
                }
            }.getOrElse { err ->
                SyncResult.Failure(err.message ?: "Could not reach Desktop Sync server")
            }
        }

    private fun applyRemotePayload(context: Context, settings: Settings, merged: JSONObject): SyncResult {
        if (merged.optString("schema") != SCHEMA) {
            return SyncResult.Failure("Unsupported sync schema")
        }
        val blocked = mutableSetOf<String>()
        merged.optJSONArray("userBlocked")?.let { arr ->
            for (i in 0 until arr.length()) arr.optString(i).trim().lowercase().takeIf { it.isNotEmpty() }?.let(blocked::add)
        }
        val allowed = mutableSetOf<String>()
        merged.optJSONArray("userAllowed")?.let { arr ->
            for (i in 0 until arr.length()) arr.optString(i).trim().lowercase().takeIf { it.isNotEmpty() }?.let(allowed::add)
        }
        blocked.removeAll(allowed)

        val bookmarks = mutableListOf<BookmarkItem>()
        merged.optJSONArray("bookmarks")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val url = Settings.normalizeBookmarkUrl(o.optString("url")) ?: continue
                val title = o.optString("title").ifBlank { url }.take(160)
                bookmarks.add(BookmarkItem(url, title, o.optLong("updatedAt", 0L), o.optBoolean("deleted", false)))
            }
        }

        val s = merged.optJSONObject("settings")
        val cur = settings.current
        val peer = merged.optString("deviceName").ifBlank { "NullRoute Desktop" }
        settings.applySyncResult(
            userBlocked = blocked,
            userAllowed = allowed,
            bookmarks = bookmarks,
            httpsOnly = s?.optBoolean("httpsOnly", cur.httpsOnly) ?: cur.httpsOnly,
            stripTrackingParams = s?.optBoolean("stripTrackingParams", cur.stripTrackingParams) ?: cur.stripTrackingParams,
            youtubeShield = s?.optBoolean("youtubeShield", cur.youtubeShield) ?: cur.youtubeShield,
            farbling = s?.optBoolean("farbling", cur.farbling) ?: cur.farbling,
            updatedAt = merged.optLong("updatedAt", System.currentTimeMillis()),
            peer = peer,
        )
        NullRouteVpnService.reload(context)
        return SyncResult.Success(
            bookmarks = bookmarks.count { !it.deleted },
            rules = blocked.size + allowed.size,
            peer = peer,
        )
    }
}
