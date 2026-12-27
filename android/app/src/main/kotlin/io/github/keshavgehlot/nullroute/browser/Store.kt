package io.github.keshavgehlot.nullroute.browser

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import java.io.ByteArrayOutputStream

data class Visit(val url: String, val title: String, val host: String, val visits: Int, val last: Long)

/** Browsing history and the site icons seen on the way. Private tabs never write here. */
class History(context: Context) : SQLiteOpenHelper(context, "browser.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE pages(url TEXT PRIMARY KEY, host TEXT NOT NULL, title TEXT NOT NULL, visits INTEGER NOT NULL, last INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX pages_last ON pages(last)")
        db.execSQL("CREATE TABLE icons(host TEXT PRIMARY KEY, png BLOB NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun visit(url: String, title: String, now: Long = System.currentTimeMillis()) {
        val db = writableDatabase
        val changed = db.compileStatement("UPDATE pages SET visits = visits + 1, last = ?, title = CASE WHEN ? = '' THEN title ELSE ? END WHERE url = ?").use {
            it.bindLong(1, now); it.bindString(2, title); it.bindString(3, title); it.bindString(4, url)
            it.executeUpdateDelete()
        }
        if (changed == 0) db.insert("pages", null, ContentValues().apply {
            put("url", url); put("host", hostOf(url)); put("title", title); put("visits", 1); put("last", now)
        })
        // Old one-off visits go first; a phone doesn't need ten years of them.
        if (now % 50 == 0L) db.execSQL("DELETE FROM pages WHERE url IN (SELECT url FROM pages ORDER BY last DESC LIMIT -1 OFFSET 5000)")
    }

    fun title(url: String, title: String) {
        writableDatabase.update("pages", ContentValues().apply { put("title", title) }, "url = ?", arrayOf(url))
    }

    private fun read(sql: String, vararg args: String): List<Visit> = readableDatabase.rawQuery(sql, args).use { c: Cursor ->
        buildList { while (c.moveToNext()) add(Visit(c.getString(0), c.getString(1), c.getString(2), c.getInt(3), c.getLong(4))) }
    }

    fun recent(limit: Int = 300): List<Visit> = read("SELECT url, title, host, visits, last FROM pages ORDER BY last DESC LIMIT $limit")

    /** Pages whose address or title contains every typed word; sites whose name starts with it come first. */
    fun search(query: String, limit: Int = 8): List<Visit> {
        val words = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }.take(5)
        if (words.isEmpty()) return emptyList()
        fun esc(s: String) = s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        val where = words.joinToString(" AND ") { "(url LIKE ? ESCAPE '\\' OR title LIKE ? ESCAPE '\\')" }
        val args = words.flatMap { listOf("%${esc(it)}%", "%${esc(it)}%") } + listOf("${esc(words[0])}%", "www.${esc(words[0])}%")
        return read(
            "SELECT url, title, host, visits, last FROM pages WHERE $where " +
                "ORDER BY (host LIKE ? ESCAPE '\\' OR host LIKE ? ESCAPE '\\') DESC, visits DESC, last DESC LIMIT $limit",
            *args.toTypedArray(),
        )
    }

    /** Most-visited sites, one entry per host, for the new tab page. */
    fun top(limit: Int = 8): List<Visit> = read(
        "SELECT url, title, host, SUM(visits), MAX(last) FROM (SELECT * FROM pages ORDER BY visits ASC, length(url) DESC) " +
            "GROUP BY host HAVING SUM(visits) > 1 ORDER BY SUM(visits) DESC LIMIT $limit",
    )

    fun delete(url: String) { writableDatabase.delete("pages", "url = ?", arrayOf(url)) }
    fun clear() { writableDatabase.delete("pages", null, null); writableDatabase.delete("icons", null, null) }

    fun icon(host: String): Bitmap? = readableDatabase.rawQuery("SELECT png FROM icons WHERE host = ?", arrayOf(host)).use {
        if (it.moveToFirst()) it.getBlob(0).let { b -> BitmapFactory.decodeByteArray(b, 0, b.size) } else null
    }

    fun saveIcon(host: String, icon: Bitmap) {
        val out = ByteArrayOutputStream()
        icon.compress(Bitmap.CompressFormat.PNG, 100, out)
        if (out.size() < 64 * 1024) writableDatabase.replace("icons", null, ContentValues().apply { put("host", host); put("png", out.toByteArray()) })
    }
}

/** What the user changed for one site. A missing entry means "all shields on". */
class Sites(context: Context) {
    private val prefs = context.getSharedPreferences("sites", Context.MODE_PRIVATE)
    private val session = HashMap<String, Int>()
    var version by mutableIntStateOf(0); private set

    fun flags(site: String): Int = synchronized(session) { session[site] } ?: prefs.getInt(site, 0)
    fun has(site: String, flag: Int) = flags(site) and flag != 0

    /** [private] choices last until the app closes and are never written to disk. */
    fun set(site: String, flag: Int, on: Boolean, private: Boolean) {
        val next = if (on) flags(site) or flag else flags(site) and flag.inv()
        if (private) synchronized(session) { session[site] = next }
        else prefs.edit().apply { if (next == 0) remove(site) else putInt(site, next) }.apply()
        version++
    }

    fun changed(): Map<String, Int> = prefs.all.mapNotNull { (k, v) -> (v as? Int)?.let { k to it } }.toMap()
    fun reset(site: String) { prefs.edit().remove(site).apply(); version++ }

    companion object {
        const val SHIELDS_OFF = 1
        const val POPUPS_OK = 2
        const val NO_SCRIPTS = 4
        const val FINGERPRINT_OK = 8
        const val DESKTOP = 16
        const val PROTECTED_OK = 32
    }
}

data class Saved(val id: Long, val name: String, val from: String, val bytes: Long, val total: Long, val state: Int, val mime: String?, val at: Long)

/** Downloads go through Android's own download manager, which survives the app being closed. */
class Downloads(private val context: Context) {
    private val dm = context.getSystemService(DownloadManager::class.java)

    fun start(url: String, name: String, userAgent: String, mime: String?, referer: String?, cookies: String?): Long =
        dm.enqueue(DownloadManager.Request(url.toUri()).apply {
            setTitle(name)
            mime?.let { setMimeType(it) }
            addRequestHeader("User-Agent", userAgent)
            cookies?.let { addRequestHeader("Cookie", it) }
            referer?.takeIf { it.isNotEmpty() }?.let { addRequestHeader("Referer", it) }
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            // Before Android 10 the shared folder needs a storage permission; the app's own folder never does.
            if (Build.VERSION.SDK_INT >= 29) setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            else setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, name)
        })

    fun list(): List<Saved> = dm.query(DownloadManager.Query())?.use { c ->
        fun s(n: String) = c.getString(c.getColumnIndexOrThrow(n))
        fun l(n: String) = c.getLong(c.getColumnIndexOrThrow(n))
        buildList {
            while (c.moveToNext()) add(
                Saved(
                    l(DownloadManager.COLUMN_ID), s(DownloadManager.COLUMN_TITLE).orEmpty(), hostOf(s(DownloadManager.COLUMN_URI).orEmpty()),
                    l(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR), l(DownloadManager.COLUMN_TOTAL_SIZE_BYTES),
                    l(DownloadManager.COLUMN_STATUS).toInt(), s(DownloadManager.COLUMN_MEDIA_TYPE), l(DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP),
                ),
            )
        }.sortedByDescending { it.at }
    }.orEmpty()

    fun uri(id: Long): Uri? = dm.getUriForDownloadedFile(id)
    fun delete(id: Long) { dm.remove(id) }
}

/** The host part of an http(s) address, lower-cased; "" for anything else. Much cheaper than java.net.URI. */
fun hostOf(url: String): String {
    val s = url.indexOf("://")
    if (s < 0) return ""
    var end = url.length
    for (i in s + 3 until url.length) if (url[i] == '/' || url[i] == '?' || url[i] == '#') { end = i; break }
    val at = url.lastIndexOf('@', end - 1).let { if (it > s) it + 1 else s + 3 }
    if (at >= end) return ""
    val colon = if (url[at] == '[') url.indexOf(']', at) + 1 else url.indexOf(':', at).let { if (it < 0 || it > end) end else it }
    return url.substring(at, colon.coerceIn(at, end)).lowercase().trimEnd('.')
}

private val SECOND_LEVEL = setOf("co", "com", "org", "net", "gov", "ac", "edu", "gen", "nic", "res")

/** The part of a host that names the site: "wikipedia" for en.wikipedia.org, "bbc" for www.bbc.co.uk. */
fun siteWord(host: String): String {
    val p = host.split('.').filter { it.isNotEmpty() }
    val cut = if (p.size > 2 && p.last().length == 2 && p[p.size - 2] in SECOND_LEVEL) 3 else 2
    return p.getOrNull(p.size - cut) ?: host
}

private val WELL_KNOWN = mapOf(
    "duckduckgo" to "DuckDuckGo", "youtube" to "YouTube", "github" to "GitHub", "gitlab" to "GitLab", "linkedin" to "LinkedIn", "whatsapp" to "WhatsApp",
    "stackoverflow" to "Stack Overflow", "bbc" to "BBC", "cnn" to "CNN", "imdb" to "IMDb", "nytimes" to "NY Times", "chatgpt" to "ChatGPT", "ndtv" to "NDTV",
    "irctc" to "IRCTC", "leetcode" to "LeetCode", "geeksforgeeks" to "GeeksforGeeks", "hackerrank" to "HackerRank", "tryhackme" to "TryHackMe", "paypal" to "PayPal",
)

/** What people call a site. Page titles usually spell it out ("Tech news - The Verge"); its address doesn't. */
fun siteName(host: String, title: String = ""): String {
    val word = siteWord(host)
    WELL_KNOWN[word]?.let { return it }
    val key = word.filter { it.isLetterOrDigit() }
    return title.split(" - ", " | ", " – ", " — ", " · ", ": ").map { it.trim() }
        .firstOrNull { it.lowercase().filter(Char::isLetterOrDigit) == key } ?: word.replaceFirstChar { it.uppercase() }
}
