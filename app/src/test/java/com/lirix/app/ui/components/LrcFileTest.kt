package com.lirix.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LrcFileTest {
    private fun read(bytes: ByteArray) = readLrcFile(bytes.inputStream())

    @Test
    fun onlyUtf8TextOfASaneSizeIsRead() {
        assertEquals("[00:01.00]Гаснет фонарь", read("\uFEFF[00:01.00]Гаснет фонарь".toByteArray()))
        assertNull("old Russian encoding", read("[00:01.00]Гаснет фонарь".toByteArray(charset("windows-1251"))))
        assertNull("not text", read(byteArrayOf(73, 68, 51, 0, 0, 0)))
        assertNull("empty", read(ByteArray(0)))
        assertNull("too large", read(ByteArray(512 * 1024 + 1) { 'a'.code.toByte() }))
    }
}
