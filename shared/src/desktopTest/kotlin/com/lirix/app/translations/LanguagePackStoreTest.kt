package com.lirix.app.translations

import com.lirix.app.translations.engine.LanguagePack
import com.lirix.app.translations.engine.LanguagePackCatalog
import com.lirix.app.translations.engine.LanguagePackFile
import com.lirix.app.translations.engine.LanguagePackStore
import com.lirix.app.translations.engine.LanguagePackTranslator
import com.lirix.app.translations.engine.MarianStudentModel
import com.lirix.app.translations.engine.SentencePieceTokenizer
import kotlinx.coroutines.*
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.test.*

/** gzip stands in for zstd: the decoder is supplied by the platform. */
class LanguagePackStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private val served = HashMap<String, ByteArray>()
    private val requests = ArrayList<URI>()
    private var status = 200
    private var stream: (ByteArray) -> InputStream = { it.inputStream() }

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }
    private fun gzip(bytes: ByteArray) = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()

    private fun pack(pair: String, model: ByteArray, vocab: ByteArray = "vocab of $pair".toByteArray(), version: String = "1.0") = LanguagePack(pair, version,
        listOf("model" to model, "vocab" to vocab).map { (name, content) ->
            val packed = gzip(content)
            val path = "$pair/${version.substringBefore('.')}/$name.zst"
            served[path] = packed
            LanguagePackFile(name, path, packed.size.toLong(), sha(packed), content.size.toLong(), sha(content))
        })

    private fun store(root: File = File(folder.root, "packs")) = LanguagePackStore(root, { URI("https://packs.test/${it.path}") }, ::GZIPInputStream) { address ->
        requests += address
        object : HttpURLConnection(address.toURL()) {
            override fun connect() = Unit
            override fun disconnect() = Unit
            override fun usingProxy() = false
            override fun getResponseCode() = status
            override fun getInputStream() = stream(served.getValue(address.path.removePrefix("/")))
        }
    }
    private fun left() = File(folder.root, "packs").list().orEmpty().toList()

    @Test fun packsAreInstalledOnceAndReadBack(): Unit = runBlocking {
        val store = store()
        val model = ByteArray(300_000) { (it * 31).toByte() }
        val first = pack("ja-en", model)
        val second = pack("en-ru", "other".toByteArray())
        assertFalse(store.installed(first))
        store.install(listOf(first, second)) { true }
        assertTrue(store.installed(first) && store.installed(second))
        assertContentEquals(model, store.read(first, "model"))
        assertEquals("vocab of en-ru", store.read(second, "vocab").decodeToString())
        assertNull(store.progress.value)
        assertEquals(4, requests.size)
        store.install(listOf(first, second)) { error("Nothing is left to download") }
        assertEquals(4, requests.size)
        assertEquals(first.unpackedBytes + second.unpackedBytes, store.size())
        store.clear()
        assertFalse(store.installed(first))
        assertEquals(0, store.size())
    }

    @Test fun nothingUnverifiedIsInstalled(): Unit = runBlocking {
        val good = pack("en-ru", "model".toByteArray())
        val path = good.files.first().path
        val original = served.getValue(path)
        // IOException reads as "no connection", anything else as "could not translate".
        val attacks = listOf(
            Triple("other content", false) { served[path] = gzip("mode1".toByteArray()) },
            Triple("more than promised", true) { served[path] = original + ByteArray(10) },
            Triple("cut short", true) { served[path] = original.copyOf(original.size - 4) },
            Triple("a network that wants a login", true) { status = 302 },
            Triple("a pack that is gone", false) { status = 404 },
        )
        for ((name, connection, attack) in attacks) {
            served[path] = original; status = 200
            attack()
            val error = assertFails(name) { store().install(listOf(good)) { true } }
            assertEquals(connection, error is IOException, "$name: $error")
            assertFalse(store().installed(good), name)
            assertEquals(emptyList(), left(), name)
        }
        // A file that unpacks into far more than the catalogue says is stopped on the way.
        served[path] = original; status = 200
        val bomb = good.copy(files = good.files.map { if (it.name == "model") it.copy(unpackedBytes = 2) else it })
        assertFailsWith<IOException> { store().install(listOf(bomb)) { true } }
        assertEquals(emptyList(), left())
    }

    @Test fun aNetworkThatTurnsMeteredStopsTheDownload(): Unit = runBlocking {
        val first = pack("ja-en", ByteArray(400_000) { it.toByte() })
        val second = pack("en-ru", ByteArray(400_000) { it.toByte() })
        val store = store()
        assertFailsWith<IOException> { store.install(listOf(first, second)) { !store.installed(first) } }
        // The finished pack is kept, so the next attempt is shorter.
        assertTrue(store.installed(first))
        assertFalse(store.installed(second))
        assertNull(store.progress.value)
    }

    /** A server that sends nothing more until [release]. */
    private inner class Stall(private val only: (ByteArray) -> Boolean = { true }) {
        val reading = CompletableDeferred<Unit>()
        val release = java.util.concurrent.CountDownLatch(1)
        init {
            stream = { bytes -> if (!only(bytes)) bytes.inputStream() else object : java.io.FilterInputStream(bytes.inputStream()) {
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int { reading.complete(Unit); release.await(); return super.read(buffer, offset, length) }
            } }
        }
    }
    private suspend fun eventually(what: String, check: () -> Boolean) = withTimeout(10_000) { while (!check()) delay(10); what }

    @Test fun aDownloadGoesOnWhenTheSongChanges(): Unit = runBlocking {
        val stall = Stall()
        val store = store()
        val pack = pack("en-ru", "model".toByteArray())
        val first = launch(Dispatchers.Default) { store.install(listOf(pack)) { true } }
        withTimeout(10_000) { stall.reading.await() }
        // The caller leaves at once although the server is silent.
        withTimeout(1_000) { first.cancelAndJoin() }
        assertTrue(store.downloading(listOf(pack)))
        assertNotNull(store.progress.value)
        val second = async(Dispatchers.Default) { store.install(listOf(pack)) { false } }
        delay(50)
        stall.release.countDown()
        withTimeout(10_000) { second.await() }
        assertTrue(store.installed(pack))
        assertEquals(2, requests.size)
        assertFalse(store.downloading(listOf(pack)))
    }

    @Test fun anotherLanguageDoesNotWaitForTheFirst(): Unit = runBlocking {
        val slow = pack("ja-en", "slow".toByteArray())
        val slowBytes = slow.files.map { served.getValue(it.path) }
        val stall = Stall { bytes -> slowBytes.any { it === bytes } }
        val store = store()
        val first = async(Dispatchers.Default) { runCatching { store.install(listOf(slow)) { true } } }
        withTimeout(10_000) { stall.reading.await() }
        val quick = pack("en-ru", "quick".toByteArray())
        withTimeout(5_000) { store.install(listOf(quick)) { true } }
        assertTrue(store.installed(quick))
        assertNull(store.progress.value)
        assertIs<IllegalStateException>(withTimeout(1_000) { first.await() }.exceptionOrNull())
        stall.release.countDown()
        eventually("no parts") { left() == listOf(quick.id) }
        assertFalse(store.installed(slow))
    }

    @Test fun aStoppedDownloadLeavesNoParts(): Unit = runBlocking {
        val stall = Stall()
        val store = store()
        val pack = pack("en-ru", "model".toByteArray())
        val caller = async(Dispatchers.Default) { runCatching { store.install(listOf(pack)) { true } } }
        withTimeout(10_000) { stall.reading.await() }
        store.stop()
        // Not a cancellation: the song is still open and has to say that it was not translated.
        assertIs<IllegalStateException>(withTimeout(1_000) { caller.await() }.exceptionOrNull())
        assertNull(store.progress.value)
        stall.release.countDown()
        eventually("no parts") { left().isEmpty() }
    }

    @Test fun aNewVersionReplacesTheOldOneOnly(): Unit = runBlocking {
        val store = store()
        val old = pack("en-ru", "old".toByteArray())
        val other = pack("en-uk", "other".toByteArray())
        store.install(listOf(old, other)) { true }
        val new = pack("en-ru", "new".toByteArray(), version = "2.0")
        store.install(listOf(new)) { true }
        assertFalse(store.installed(old))
        assertTrue(store.installed(new) && store.installed(other))
    }

    @Test fun aFileDamagedOnDiskIsDroppedAndDownloadedAgain(): Unit = runBlocking {
        val store = store()
        val pack = pack("en-ru", "model".toByteArray())
        store.install(listOf(pack)) { true }
        File(folder.root, "packs/${pack.id}/model").writeText("mXdel")
        assertTrue(store.installed(pack))
        assertFails { store.read(pack, "model") }
        assertFalse(store.installed(pack))
        store.install(listOf(pack)) { true }
        assertEquals("model", store.read(pack, "model").decodeToString())
    }

    @Test fun linesGoThroughThePackInTheirOwnPlaces(): Unit = runBlocking {
        val model = TranslationEngineTest.unzipped("tiny.model.gz")
        val vocab = TranslationEngineTest.unzipped("tiny.spm.gz")
        val pack = pack("en-ru", model, vocab)
        val files = pack.files.joinToString(",") {
            """{"name":"${it.name}","path":"${it.path}","bytes":${it.bytes},"sha256":"${it.sha256}","unpackedBytes":${it.unpackedBytes},"unpackedSha256":"${it.unpackedSha256}"}"""
        }
        val catalog = LanguagePackCatalog("""{"base":"https://firefox-settings-attachments.cdn.mozilla.net/","packs":{"en-ru":{"version":"1.0","files":[$files]}}}""")
        var metered = true
        val translator = LanguagePackTranslator(lazyOf(catalog), store(), { !metered }, workers = 3)
        assertNull(translator.version("de", "ru"))
        assertTrue(translator.version("en", "ru")!!.contains(pack.id))
        assertEquals(pack.bytes, translator.missingBytes("en", "ru"))
        assertFailsWith<IOException> { translator.download("en", "ru", allowMetered = false) }
        translator.download("en", "ru", allowMetered = true)
        metered = false
        assertEquals(0, translator.missingBytes("en", "ru"))

        val tokenizer = SentencePieceTokenizer(vocab)
        val direct = MarianStudentModel(model)
        fun expected(text: String) = direct.translate(tokenizer.encode(text), tokenizer.endId, tokenizer.endId)?.let(tokenizer::decode)?.trim()?.ifEmpty { null }
        val lines = listOf("the river", "summer", " the river ", "PAPER BOATS", "night", "…")
        assertEquals(listOf("the river", "summer", "the river", "Paper boats", "night", "…").map(::expected), translator.translate(lines, "en", "ru"))
    }
}
