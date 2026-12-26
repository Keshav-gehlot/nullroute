package io.github.keshavgehlot.nullroute.core

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A large set of domain names, kept as sorted 64-bit hashes instead of strings: ~140,000 names
 * take 1.1 MB rather than ~14 MB, and load without creating a single object per line. Two
 * different names share a hash about once in 10^14 lookups.
 */
class HostSet private constructor(private val hashes: LongArray) {
    val size: Int get() = hashes.size

    fun has(name: CharSequence, from: Int = 0): Boolean = java.util.Arrays.binarySearch(hashes, FilterPack.fnv64(name, from)) >= 0

    /** The name itself, or any domain above it: "example.com" covers "ads.example.com". */
    fun covers(name: String): Boolean {
        if (hashes.isEmpty()) return false
        var at = 0
        while (true) {
            if (has(name, at)) return true
            at = name.indexOf('.', at) + 1
            if (at == 0) return false
        }
    }

    companion object {
        val EMPTY = HostSet(LongArray(0))

        fun of(names: Collection<String>) = if (names.isEmpty()) EMPTY else HostSet(LongArray(names.size).also { a ->
            names.forEachIndexed { i, n -> a[i] = FilterPack.fnv64(n) }
            a.sort()
        })

        /**
         * Reads the compiler's ready-made hashes (dns/blocklist.bin), or a list with one domain per line;
         * "0.0.0.0 domain" lines and # comments are fine too. Anything that can't be a host name is skipped.
         */
        fun read(source: InputStream): HostSet {
            val input = source.buffered()
            input.mark(4)
            if (input.read() == 'N'.code && input.read() == 'R'.code && input.read() == 'H'.code && input.read() == '1'.code) return packed(input.readBytes())
            input.reset()
            var out = LongArray(160_000)
            var n = 0
            val chunk = ByteArray(64 * 1024)
            var hash = OFFSET; var length = 0; var dots = 0; var digitsOnly = true; var ok = true
            var word = false; var comment = false; var last = 0; var beforeDot = OFFSET
            fun endOfLine() {
                if (last == '.'.code) { hash = beforeDot; length--; dots-- } // "example.com." is example.com
                if (length in 3..253 && ok && dots > 0 && !digitsOnly) {
                    if (n == out.size) out = out.copyOf(n * 3 / 2)
                    out[n++] = hash
                }
                hash = OFFSET; length = 0; dots = 0; digitsOnly = true; ok = true; word = false; comment = false; last = 0
            }
            while (true) {
                val got = input.read(chunk)
                if (got < 0) break
                for (i in 0 until got) {
                    var c = chunk[i].toInt()
                    if (c == 10) { endOfLine(); continue }
                    if (comment) continue
                    if (c == '#'.code) { comment = true; continue }
                    if (c == 32 || c == 9 || c == 13) { word = false; continue }
                    // The last word of a line is the name; an address before it is dropped here.
                    if (!word) { word = true; hash = OFFSET; length = 0; dots = 0; digitsOnly = true; ok = true; last = 0 }
                    if (c in 65..90) c += 32
                    if (c == '.'.code) { if (last == 0 || last == '.'.code) ok = false; dots++; beforeDot = hash }
                    else if (c in 97..122 || c == '-'.code || c == '_'.code) digitsOnly = false
                    else if (c !in 48..57) ok = false
                    hash = (hash xor c.toLong()) * 0x100000001b3L
                    length++; last = c
                }
            }
            endOfLine()
            val sorted = out.copyOf(n).also { it.sort() }
            var kept = 0
            for (i in sorted.indices) if (i == 0 || sorted[i] != sorted[i - 1]) sorted[kept++] = sorted[i]
            return HostSet(if (kept == n) sorted else sorted.copyOf(kept))
        }

        private fun packed(rest: ByteArray): HostSet {
            val buf = ByteBuffer.wrap(rest).order(ByteOrder.LITTLE_ENDIAN)
            require(rest.size >= 4 && rest.size - 4 == buf.getInt(0) * 8) { "damaged host list" }
            buf.position(4)
            val hashes = LongArray(buf.getInt(0)).also { buf.asLongBuffer().get(it) }
            for (i in 1 until hashes.size) require(hashes[i - 1] < hashes[i]) { "damaged host list" }
            return HostSet(hashes)
        }

        private const val OFFSET = -0x340d631b7bdddcdbL
    }
}
