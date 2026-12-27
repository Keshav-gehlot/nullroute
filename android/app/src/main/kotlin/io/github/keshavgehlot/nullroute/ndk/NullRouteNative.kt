package io.github.keshavgehlot.nullroute.ndk

import io.github.keshavgehlot.nullroute.core.NativeAccel
import io.github.keshavgehlot.nullroute.core.ServerName
import io.github.keshavgehlot.nullroute.core.TlsSni

/**
 * JNI bridge to `libnullroute_native.so` (C++20 NDK engine).
 *
 * Offloads packet checksums, TLS ClientHello SNI/ECH scanning, DGA character-bigram
 * scoring, and Golomb-Rice NRP1 prefix-set decoding/lookup from the JVM to native code.
 */
object NullRouteNative {
    val isLoaded: Boolean = try {
        System.loadLibrary("nullroute_native")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    fun engineLabel(): String = if (isLoaded) nativeVersion() else "kotlin-fallback"

    fun install() {
        if (!isLoaded) return
        NativeAccel.checksum = { data, off, len, initial ->
            nativeChecksum(data, off, len, initial)
        }
        NativeAccel.tlsParseSni = { data, len ->
            when (val res = nativeParseTlsSni(data, len)) {
                "NEED" -> ServerName.NeedMore
                "NONE" -> ServerName.None
                else -> {
                    val ech = res.startsWith("FOUND:1:")
                    val raw = res.removePrefix("FOUND:1:").removePrefix("FOUND:0:")
                    TlsSni.normalizeHost(raw)?.let { ServerName.Found(it, ech) } ?: ServerName.None
                }
            }
        }
        NativeAccel.dgaScore = { alphabet, flatTable, label ->
            val s = nativeDgaScore(alphabet, flatTable, label)
            if (s.isNaN()) null else s
        }
        NativeAccel.prefixDecode = { blob -> nativeDecodePrefixSet(blob) }
        NativeAccel.prefixContains = { sorted, prefix -> nativePrefixSetContains(sorted, prefix) }
    }

    private external fun nativeVersion(): String
    private external fun nativeChecksum(data: ByteArray, off: Int, len: Int, initial: Long): Int
    private external fun nativeParseTlsSni(data: ByteArray, len: Int): String
    private external fun nativeDgaScore(alphabet: String, flatTable: DoubleArray, label: String): Double
    private external fun nativeDecodePrefixSet(blob: ByteArray): IntArray?
    private external fun nativePrefixSetContains(sorted: IntArray, prefix: Int): Boolean
}
