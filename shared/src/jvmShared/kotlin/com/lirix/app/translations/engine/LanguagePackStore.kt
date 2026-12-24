package com.lirix.app.translations.engine

import com.lirix.app.translations.MachineDownloadProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest

class NotEnoughSpaceException(val bytes: Long) : IOException("Not enough space for a language pack")

/**
 * Packs on disk. A pack appears under its final name only when every file matched the catalogue, and
 * is checked again on reading. The server learns which language is needed, never the words.
 */
class LanguagePackStore(
    private val root: File,
    private val address: (LanguagePackFile) -> URI,
    /** zstd decoder of the platform. */
    private val unpack: (InputStream) -> InputStream,
    private val open: (URI) -> HttpURLConnection = { it.toURL().openConnection() as HttpURLConnection }
) {
    private val mutableProgress = MutableStateFlow<MachineDownloadProgress?>(null)
    val progress = mutableProgress.asStateFlow()

    fun installed(pack: LanguagePack): Boolean =
        pack.files.all { file -> File(folder(pack), file.name).let { it.isFile && it.length() == file.unpackedBytes } }

    fun read(pack: LanguagePack, name: String): ByteArray {
        val record = pack.files.first { it.name == name }
        val file = File(folder(pack), name)
        val bytes = file.readBytes()
        if (sha256().digest(bytes).hex() != record.unpackedSha256) {
            folder(pack).deleteRecursively()
            error("Language pack is damaged and has to be downloaded again")
        }
        return bytes
    }

    /** [mayContinue] is asked during the download: the network may turn into a metered one. */
    suspend fun install(packs: List<LanguagePack>, mayContinue: () -> Boolean) = withContext(Dispatchers.IO) {
        val missing = packs.filterNot(::installed)
        if (missing.isEmpty()) return@withContext
        if (!root.isDirectory && !root.mkdirs()) throw IOException("No folder for language packs")
        val space = missing.sumOf { it.unpackedBytes } + RESERVE
        if (root.usableSpace < space) throw NotEnoughSpaceException(space)
        val total = missing.sumOf { it.bytes }
        var received = 0L
        try {
            mutableProgress.value = MachineDownloadProgress(0, total)
            for (pack in missing) {
                val staging = File(root, ".part-${pack.pair}")
                staging.deleteRecursively()
                if (!staging.mkdirs()) throw IOException("No folder for language packs")
                try {
                    for (file in pack.files) fetch(this, file, File(staging, file.name), mayContinue) { count ->
                        received += count
                        mutableProgress.value = MachineDownloadProgress(received, total)
                    }
                    // Older versions of the same pair are of no use once the new one is complete.
                    root.listFiles().orEmpty().filter { it.name.substringBeforeLast('-').substringBeforeLast('-') == pack.pair }
                        .forEach { it.deleteRecursively() }
                    if (!staging.renameTo(folder(pack))) throw IOException("Could not keep a language pack")
                } finally { staging.deleteRecursively() }
            }
        } finally { mutableProgress.value = null }
    }

    suspend fun size(): Long = withContext(Dispatchers.IO) { root.walkBottomUp().filter { it.isFile }.sumOf { it.length() } }

    suspend fun clear() = withContext(Dispatchers.IO) {
        if (!root.deleteRecursively()) throw IOException("Could not delete language packs")
    }

    private fun folder(pack: LanguagePack) = File(root, pack.id)

    private fun fetch(scope: CoroutineScope, file: LanguagePackFile, target: File, mayContinue: () -> Boolean, received: (Int) -> Unit) {
        val connection = open(address(file))
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", "Lirix")
            // The stored form is what the catalogue pins; the transport must not unpack it.
            connection.setRequestProperty("Accept-Encoding", "identity")
            if (connection.responseCode != 200) throw IOException("Language pack server answered ${connection.responseCode}")
            val packed = Counted(connection.inputStream, file.bytes, received)
            val digest = sha256()
            var size = 0L
            unpack(packed).use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        scope.ensureActive()
                        if (!mayContinue()) throw IOException("The network has become metered")
                        val count = input.read(buffer)
                        if (count < 0) break
                        size += count
                        if (size > file.unpackedBytes) throw IOException("Language pack is larger than expected")
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                    }
                }
                packed.drain()
            }
            if (packed.count != file.bytes || packed.digest.digest().hex() != file.sha256 ||
                size != file.unpackedBytes || digest.digest().hex() != file.unpackedSha256) throw IOException("Language pack is damaged")
        } finally { connection.disconnect() }
    }

    /** Hashes and counts the bytes as they arrive, and refuses more than was promised. */
    private class Counted(input: InputStream, private val limit: Long, private val received: (Int) -> Unit) : FilterInputStream(input) {
        val digest = sha256()
        var count = 0L
            private set

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 255
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val read = super.read(buffer, offset, length)
            if (read > 0) {
                count += read
                if (count > limit) throw IOException("Language pack is larger than expected")
                digest.update(buffer, offset, read)
                received(read)
            }
            return read
        }

        fun drain() { val rest = ByteArray(4_096); while (read(rest, 0, rest.size) >= 0) Unit }
    }

    private companion object {
        const val RESERVE = 16_000_000L
        fun sha256(): MessageDigest = MessageDigest.getInstance("SHA-256")
        fun ByteArray.hex() = joinToString("") { "%02x".format(it.toInt() and 255) }
    }
}
