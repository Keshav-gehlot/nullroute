package io.github.keshavgehlot.nullroute.core

/**
 * Optional hooks populated at runtime on Android by the C++ NDK library
 * (`libnullroute_native.so`). Pure JVM builds and unit tests leave these null
 * and transparently execute the Kotlin reference implementations.
 */
object NativeAccel {
    @Volatile var checksum: ((data: ByteArray, off: Int, len: Int, initial: Long) -> Int)? = null
    @Volatile var tlsParseSni: ((data: ByteArray, len: Int) -> ServerName)? = null
    @Volatile var dgaScore: ((alphabet: String, flatTable: DoubleArray, label: String) -> Double?)? = null
    @Volatile var prefixDecode: ((blob: ByteArray) -> IntArray?)? = null
    @Volatile var prefixContains: ((sorted: IntArray, prefix: Int) -> Boolean)? = null
}
