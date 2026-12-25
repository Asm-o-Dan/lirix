package com.lirix.app.transfer

import com.lirix.app.storage.LibraryArchive
import com.lirix.app.storage.LibraryArchives
import com.lirix.app.storage.LibrarySnapshot
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.EOFException
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipException

class LibraryFileException(val problem: LibraryTransferProblem, cause: Throwable? = null) : IOException(problem.name, cause)

/**
 * The library as a file: the [LibraryArchive] JSON, gzipped. It is written and read as a stream, so a library
 * with thousands of lyrics does not have to fit into the memory of a phone three times over.
 */
@OptIn(ExperimentalSerializationApi::class)
object LibraryFiles {
    const val EXTENSION = "lirix"
    const val MIME = "application/octet-stream"
    private const val MAX_FILE = LibraryArchives.MAX_BYTES.toLong()
    private const val MAX_UNPACKED = 4 * MAX_FILE

    /** `Lirix-2026-12-24.lirix`: Latin letters only, messengers and old disks spoil the others. */
    fun fileName(at: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String =
        "Lirix-${DateTimeFormatter.ISO_LOCAL_DATE.format(Instant.ofEpochMilli(at).atZone(zone))}.$EXTENSION"

    /** [origin] tells the reader where the file comes from: [PHONE] or [COMPUTER]. */
    fun write(library: LibrarySnapshot, origin: String, output: OutputStream, at: Long = System.currentTimeMillis()) {
        val data = LibraryArchives.portable(library)
        LibraryArchives.validate(data)
        val zipped = GZIPOutputStream(output)
        LibraryArchives.json.encodeToStream(LibraryArchives.archive(data, origin, checksum(data), at), zipped)
        zipped.finish()
        output.flush()
    }

    /** @throws LibraryFileException with the reason the user can be told */
    fun read(input: InputStream): LibraryArchive {
        val packed = Limited(input, MAX_FILE)
        val start = PushbackInputStream(packed, 2)
        val head = ByteArray(2)
        var length = 0
        while (length < 2) { val n = start.read(head, length, 2 - length); if (n < 0) break; length += n }
        if (length == 0) throw LibraryFileException(LibraryTransferProblem.NOT_LIRIX)
        start.unread(head, 0, length)
        val gzip = length == 2 && head[0] == 0x1f.toByte() && head[1] == 0x8b.toByte()
        val archive = try {
            // A plain archive of an older build opens as well.
            LibraryArchives.json.decodeFromStream<LibraryArchive>(if (gzip) Limited(GZIPInputStream(start), MAX_UNPACKED) else start)
        } catch (e: LibraryFileException) {
            throw e
        } catch (e: ZipException) {
            throw LibraryFileException(LibraryTransferProblem.DAMAGED, e)
        } catch (e: EOFException) {
            throw LibraryFileException(LibraryTransferProblem.DAMAGED, e)
        } catch (e: SerializationException) {
            throw LibraryFileException(LibraryTransferProblem.NOT_LIRIX, e)
        } catch (e: IllegalArgumentException) {
            throw LibraryFileException(LibraryTransferProblem.NOT_LIRIX, e)
        }
        if (archive.version > LibraryArchives.CURRENT_VERSION) throw LibraryFileException(LibraryTransferProblem.NEWER_VERSION)
        val sound = archive.version >= 1 && runCatching { LibraryArchives.validate(archive.data) }.isSuccess && archive.checksum.equals(checksum(archive.data), true)
        if (!sound) throw LibraryFileException(LibraryTransferProblem.DAMAGED)
        return archive.copy(data = LibraryArchives.portable(archive.data))
    }

    private fun checksum(data: LibrarySnapshot): String {
        val digest = MessageDigest.getInstance("SHA-256")
        LibraryArchives.json.encodeToStream(data, DigestOutputStream(Nowhere, digest))
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    const val PHONE = "android"
    const val COMPUTER = "desktop"

    private object Nowhere : OutputStream() {
        override fun write(b: Int) = Unit
        override fun write(b: ByteArray, off: Int, len: Int) = Unit
    }

    /** A small file can unpack into gigabytes: it stops here instead of taking the memory of the phone. */
    private class Limited(input: InputStream, private var left: Long) : FilterInputStream(input) {
        override fun read(): Int = super.read().also { if (it >= 0) count(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) count(it.toLong()) }
        private fun count(n: Long) { left -= n; if (left < 0) throw LibraryFileException(LibraryTransferProblem.TOO_LARGE) }
    }
}
