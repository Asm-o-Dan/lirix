package com.lirix.app.translations

import com.lirix.app.translations.engine.Int8Kernel
import com.lirix.app.translations.engine.JvmInt8Kernel
import org.junit.Assert.*
import org.junit.Test

class NativeInt8KernelTest {
    @Test fun aMissingLibraryFallsBackToKotlin() = assertSame(JvmInt8Kernel, NativeInt8Kernel.orKotlin())

    @Test fun aWrongLibraryWouldBeNoticed() {
        assertTrue(NativeInt8Kernel.agreesWithKotlin(JvmInt8Kernel))
        // The typical mistake: products added up in 16 bits.
        val overflowing = object : Int8Kernel {
            override fun multiply(a: ByteArray, aRows: Int, b: ByteArray, bFrom: Int, bRows: Int, columns: Int, out: IntArray) {
                JvmInt8Kernel.multiply(a, aRows, b, bFrom, bRows, columns, out)
                for (index in 0 until aRows * bRows) out[index] = out[index].toShort().toInt()
            }
        }
        assertFalse(NativeInt8Kernel.agreesWithKotlin(overflowing))
        val withoutTail = object : Int8Kernel {
            override fun multiply(a: ByteArray, aRows: Int, b: ByteArray, bFrom: Int, bRows: Int, columns: Int, out: IntArray) {
                for (i in 0 until aRows) for (j in 0 until bRows) out[i * bRows + j] = (0 until columns / 16 * 16).sumOf { a[i * columns + it] * b[bFrom + j * columns + it] }
            }
        }
        assertFalse(NativeInt8Kernel.agreesWithKotlin(withoutTail))
    }
}
