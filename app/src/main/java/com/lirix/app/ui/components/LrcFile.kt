package com.lirix.app.ui.components

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException

private const val MAX_LRC_FILE_BYTES = 512 * 1024

/** Text of an LRC file picked by the user; null for anything that is not UTF-8 text of a sane size. */
internal fun readLrcFile(input: InputStream): String? {
    val bytes = ByteArray(MAX_LRC_FILE_BYTES + 1)
    var size = 0
    while (size < bytes.size) {
        val read = input.read(bytes, size, bytes.size - size)
        if (read < 0) break
        size += read
    }
    if (size == 0 || size > MAX_LRC_FILE_BYTES) return null
    return try {
        // A fresh decoder reports broken input instead of replacing it.
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes, 0, size)).toString().removePrefix("\uFEFF").takeIf { '\u0000' !in it }
    } catch (_: CharacterCodingException) {
        null
    }
}
