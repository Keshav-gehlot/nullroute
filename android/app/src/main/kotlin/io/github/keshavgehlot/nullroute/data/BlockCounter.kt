package io.github.keshavgehlot.nullroute.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.time.LocalDate

/**
 * How many ads and trackers were stopped: today, over the last seven days, and ever. Counted in
 * memory and saved a few seconds later, so a busy page doesn't cause a disk write per ad.
 */
class BlockCounter(context: Context) {
    private val prefs = context.getSharedPreferences("counters", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private var day: Long
    private var days: LongArray // the last seven, today last
    private var sum: Long
    private var waiting = false

    init {
        val old = context.getSharedPreferences("nullroute", Context.MODE_PRIVATE) // where 1.1 kept them
        day = prefs.getLong("day", old.getLong("blocked_day", now()))
        sum = prefs.getLong("total", old.getLong("blocked_total", 0))
        days = prefs.getString("week", null)?.split(',')?.map { it.toLongOrNull() ?: 0 }?.takeIf { it.size == 7 }?.toLongArray()
            ?: LongArray(7).also { it[6] = old.getLong("blocked_today", 0) }
    }

    private fun now() = LocalDate.now().toEpochDay()

    /** Moves the window on after midnight. */
    private fun turn() {
        val gone = (now() - day).coerceIn(0, 7).toInt()
        if (gone == 0) return
        days = LongArray(7) { if (it + gone < 7) days[it + gone] else 0 }
        day = now()
    }

    @Synchronized fun add(n: Long) {
        if (n <= 0) return
        turn()
        days[6] += n
        sum += n
        if (!waiting) { waiting = true; main.postDelayed(::save, 3_000) }
    }

    @get:Synchronized val today: Long get() { turn(); return days[6] }
    @get:Synchronized val total: Long get() = sum
    @Synchronized fun week(): List<Long> { turn(); return days.toList() }

    @Synchronized fun save() {
        if (!waiting) return
        waiting = false
        prefs.edit().putLong("day", day).putLong("total", sum).putString("week", days.joinToString(",")).apply()
    }
}
