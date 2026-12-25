package com.lirix.app.translations

import com.lirix.app.translations.engine.Int8Kernel
import com.lirix.app.translations.engine.JvmInt8Kernel
import kotlin.random.Random

/** The hot loop of the translator in NEON instructions. */
internal class NativeInt8Kernel private constructor() : Int8Kernel {
    external override fun multiply(a: ByteArray, aRows: Int, b: ByteArray, bFrom: Int, bRows: Int, columns: Int, out: IntArray)

    companion object {
        /** The same arithmetic in Kotlin when the device refuses the library: slower, never wrong. */
        fun orKotlin(): Int8Kernel = try {
            System.loadLibrary("lirix_translate")
            NativeInt8Kernel().takeIf(::agreesWithKotlin) ?: JvmInt8Kernel
        } catch (_: UnsatisfiedLinkError) { JvmInt8Kernel }

        /** Extreme values and a length that is not a multiple of a vector, on the processor it will run on. */
        internal fun agreesWithKotlin(kernel: Int8Kernel): Boolean {
            val columns = 16 * 40 + 7
            val random = Random(1)
            fun rows(count: Int) = ByteArray(count * columns) { index ->
                when (index / columns) { 0 -> 127; 1 -> -127; else -> random.nextInt(-127, 128).toByte() }
            }
            val a = rows(3)
            val b = rows(4)
            val expected = IntArray(9).also { JvmInt8Kernel.multiply(a, 3, b, columns, 3, columns, it) }
            return IntArray(9).also { kernel.multiply(a, 3, b, columns, 3, columns, it) }.contentEquals(expected)
        }
    }
}
