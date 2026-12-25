package com.lirix.app.translations

import com.lirix.app.translations.engine.NotEnoughSpaceException
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import kotlin.test.*

class AutoTranslatorTest {
    @get:Rule val folder = TemporaryFolder()

    private class Device(private val supported: (String, String) -> Boolean = { _, _ -> true }) : OnDeviceTranslator {
        override val downloadProgress = null
        var missing = 0L
        var version = "device-v1"
        var failure: Exception? = null
        var onDownload: suspend () -> Unit = {}
        var running = false
        var stops = 0
        override fun downloading(source: String, target: String) = running
        override fun stopDownload() { stops++; stopped.complete(Unit) }
        val stopped = CompletableDeferred<Unit>()
        var answer: suspend (String, String) -> String? = { line, target -> "$target:$line" }
        val downloads = ArrayList<Boolean>()
        val translated = ArrayList<Pair<String, List<String>>>()
        override fun version(source: String, target: String) = "$version:$source-$target".takeIf { supported(source, target) }
        override suspend fun missingBytes(source: String, target: String) = missing
        override suspend fun download(source: String, target: String, allowMetered: Boolean) { downloads += allowMetered; onDownload(); failure?.let { throw it }; missing = 0 }
        override suspend fun translate(lines: List<String>, source: String, target: String): List<String?> {
            translated += source to lines
            return lines.map { answer(it, target) }
        }
        override suspend fun storedBytes() = 5L
        override suspend fun clear() { missing = 7 }
    }

    private class Settings : TranslationSettings {
        val values = HashMap<String, String>()
        override fun read(name: String) = values[name]
        override fun write(name: String, value: String?) { if (value == null) values.remove(name) else values[name] = value }
    }

    private class Service(private val status: Int = 200, private val answer: (JsonObject) -> String = { body ->
        buildJsonObject { putJsonArray("lines") { body["lines"]!!.jsonArray.forEach { add("online:" + it.jsonPrimitive.content) } } }.toString()
    }) {
        val bodies = ArrayList<JsonObject>()
        val headers = ArrayList<String>()
        val addresses = ArrayList<URI>()
        val client = OnlineTranslator(URI("https://translate.test")) { address ->
            addresses += address
            object : HttpURLConnection(address.toURL()) {
                private val sent = ByteArrayOutputStream()
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun setRequestProperty(key: String, value: String) { headers += "$key: $value" }
                override fun getOutputStream() = sent
                override fun getResponseCode(): Int { bodies += Json.parseToJsonElement(sent.toString(Charsets.UTF_8.name())).jsonObject; return status }
                override fun getInputStream() = answer(bodies.last()).byteInputStream()
            }
        }
    }

    private val settings = Settings()
    private val device = Device()
    private var unmetered = true
    private val cache get() = File(folder.root, "cache")
    private fun translator(device: Device = this.device, online: OnlineTranslator? = null) =
        AutoTranslator(device, online, settings, cache, { unmetered }, onDeviceName = "Device", detector = { TranslationEngineTest.detector })

    private val english = "The river keeps a lantern\n\nFor the ones who walk at night\nThe river keeps a lantern"
    private val georgian = "მდინარე ფარანს ინახავს\nმათთვის ვინც ღამით დადის\nარავინ უთხრა დილას"
    private val request = MachineTranslationRequest("Synthetic song", "Artist", english, "ru")
    private fun MachineTranslationResult.lines() = (this as MachineTranslationResult.Translated).document.blocks.map { it.translated }

    @Test fun worksWithoutAnySetupAndKeepsTheLines(): Unit = runBlocking {
        val service = translator()
        assertTrue(service.enabled.value)
        val result = service.translate(request) as MachineTranslationResult.Translated
        assertEquals("en", result.sourceLanguage)
        assertEquals(english.lines(), result.document.blocks.map { it.original })
        assertEquals(listOf("ru:The river keeps a lantern", "", "ru:For the ones who walk at night", "ru:The river keeps a lantern"), result.lines())
        assertEquals("" to "Device", result.document.sourceUrl to result.document.sourceName)
        assertTrue(result.document.aligned)
        TranslationDocuments.encode(result.document)
    }

    @Test fun downloadsByItselfOnlyOnAFreeNetwork(): Unit = runBlocking {
        device.missing = 34_000_000
        unmetered = false
        val service = translator()
        assertEquals(MachineTranslationResult.DownloadNeeded("en", 34_000_000), service.translate(request))
        assertTrue(device.downloads.isEmpty() && device.translated.isEmpty())
        assertIs<MachineTranslationResult.Translated>(service.translate(request, allowDownload = true))
        assertEquals(listOf(true), device.downloads)
        device.missing = 1
        unmetered = true
        service.translate(request.copy(original = "Nobody told the morning that we had already gone"))
        assertEquals(listOf(true, false), device.downloads)
    }

    @Test fun leavingWiFiDuringTheDownloadAsksAgain(): Unit = runBlocking {
        device.missing = 34_000_000
        device.onDownload = { unmetered = false; throw IOException("The network has become metered") }
        assertEquals(MachineTranslationResult.DownloadNeeded("en", 34_000_000), translator().translate(request))
        assertEquals(MachineTranslationResult.NoConnection, translator().translate(request, allowDownload = true))
    }

    @Test fun aRunningDownloadIsJoinedWithoutAnotherQuestion(): Unit = runBlocking {
        device.missing = 34_000_000
        unmetered = false
        device.running = true
        assertIs<MachineTranslationResult.Translated>(translator().translate(request))
        assertEquals(listOf(false), device.downloads)
    }

    @Test fun deletingOrSwitchingOffEndsTheDownload(): Unit = runBlocking {
        device.missing = 1
        val entered = CompletableDeferred<Unit>()
        device.onDownload = { entered.complete(Unit); device.stopped.await(); error("The download was stopped") }
        val service = translator()
        val song = async(Dispatchers.Default) { runCatching { service.translate(request) } }
        entered.await()
        withTimeout(5_000) { service.clearStorage() }
        assertIs<IllegalStateException>(song.await().exceptionOrNull())
        assertEquals(7, device.missing)
        service.setEnabled(false)
        assertEquals(2, device.stops)
        service.setEnabled(true)
        assertEquals(2, device.stops)
    }

    @Test fun aFullHeapIsAnOrdinaryFailure(): Unit = runBlocking {
        device.answer = { _, _ -> throw OutOfMemoryError("test") }
        assertFailsWith<IllegalStateException> { translator().translate(request) }
        device.answer = { _, _ -> "ok" }
        assertEquals("ok", translator().translate(request).lines().first())
    }

    @Test fun withdrawnConsentStopsTheRestOfTheSong(): Unit = runBlocking {
        lateinit var service: AutoTranslator
        val online = Service { body ->
            service.setOnlineAllowed(false)
            buildJsonObject { putJsonArray("lines") { body["lines"]!!.jsonArray.forEach { add("x") } } }.toString()
        }
        service = translator(Device { _, _ -> false }, online.client)
        service.setOnlineAllowed(true)
        val long = (1..OnlineTranslator.MAX_LINES + 50).joinToString("\n") { "The river keeps a lantern number $it" }
        assertIs<MachineTranslationResult.OnlineConsentNeeded>(service.translate(request.copy(original = long)))
        assertEquals(1, online.bodies.size)
    }

    @Test fun aSilentServerDoesNotHoldTheNextSong(): Unit = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = java.util.concurrent.CountDownLatch(1)
        val online = Service { entered.complete(Unit); release.await(); "{}" }
        val service = translator(Device { source, _ -> source != "ka" }, online.client)
        service.setOnlineAllowed(true)
        val first = launch(Dispatchers.Default) { service.translate(request.copy(original = georgian)) }
        withTimeout(10_000) { entered.await() }
        withTimeout(1_000) { first.cancelAndJoin() }
        assertIs<MachineTranslationResult.Translated>(withTimeout(5_000) { service.translate(request) })
        release.countDown()
    }

    @Test fun problemsHaveTheirOwnAnswers(): Unit = runBlocking {
        device.missing = 1
        val service = translator()
        device.failure = IOException("offline")
        assertEquals(MachineTranslationResult.NoConnection, service.translate(request))
        device.failure = NotEnoughSpaceException(5)
        assertEquals(MachineTranslationResult.NoSpace, service.translate(request))
        assertEquals(MachineTranslationResult.SameLanguage, service.translate(request.copy(targetLanguage = "en")))
        assertEquals(MachineTranslationResult.UnknownLanguage, service.translate(request.copy(original = "La la la\nOh oh")))
        assertTrue(device.translated.isEmpty())
        val limited = translator(Device { _, _ -> false })
        assertEquals(MachineTranslationResult.Unsupported("en"), limited.translate(request))
        for (invalid in listOf(request.copy(original = " "), request.copy(original = "x".repeat(50_001)), request.copy(original = "a\n".repeat(1_001)), request.copy(targetLanguage = "xx")))
            assertFailsWith<IllegalArgumentException> { service.translate(invalid) }
        service.setEnabled(false)
        assertFailsWith<IllegalStateException> { service.translate(request) }
        assertFalse(translator().enabled.value)
    }

    @Test fun aLostLineStaysOriginalButALostSongIsAnError(): Unit = runBlocking {
        device.answer = { line, _ -> if ("walk" in line) null else "ok" }
        assertEquals(listOf("ok", "", "For the ones who walk at night", "ok"), translator().translate(request).lines())
        device.answer = { line, _ -> if ("walk" in line) "ok" else null }
        assertFailsWith<IllegalStateException> { translator().translate(request.copy(title = "Again", original = "$english\nAnd one more line of words")) }
    }

    @Test fun mixedSongsAreTranslatedInGroups(): Unit = runBlocking {
        val lines = translator().translate(request.copy(original = "강은 등불을 들고 있네\nBaby, dance with me tonight\n밤을 걷는 사람들을 위해\nПривет, моя река")).lines()
        assertEquals(setOf("ko" to 2, "en" to 1), device.translated.map { it.first to it.second.size }.toSet())
        assertEquals("ru:Baby, dance with me tonight", lines[1])
        assertEquals("Привет, моя река", lines[3])
    }

    @Test fun theUsersLanguageWinsAndIsRemembered(): Unit = runBlocking {
        val service = translator()
        service.setSourceLanguage("track", "uk")
        assertEquals(mapOf("track" to "uk"), translator().sourceLanguages.value)
        service.translate(request.copy(sourceLanguage = service.sourceLanguages.value["track"]))
        assertEquals("uk", device.translated.single().first)
        service.setSourceLanguage("track", null)
        assertTrue(translator().sourceLanguages.value.isEmpty())
        assertFailsWith<IllegalArgumentException> { service.setSourceLanguage("track", "xx") }
        repeat(305) { service.setSourceLanguage("track-$it", "fr") }
        assertEquals(300, service.sourceLanguages.value.size)
        assertTrue("track-304" in service.sourceLanguages.value && "track-0" !in service.sourceLanguages.value)
    }

    @Test fun resultsAreCachedUntilTheWordsOrTheEngineChange(): Unit = runBlocking {
        val first = translator().translate(request)
        device.missing = 9
        unmetered = false
        assertEquals(first, translator().translate(request))
        assertEquals("Other title", (translator().translate(request.copy(title = "Other title")) as MachineTranslationResult.Translated).document.title)
        assertEquals(1, device.translated.size)
        device.missing = 0
        translator().translate(request.copy(original = "$english "))
        translator().translate(request.copy(targetLanguage = "es"))
        device.version = "device-v2"
        translator().translate(request)
        assertEquals(4, device.translated.size)
        cache.listFiles()!!.forEach { it.writeText("{broken") }
        assertEquals(first.lines(), translator().translate(request).lines())
        assertEquals(5, device.translated.size)
        assertTrue(cache.list()!!.all { it.endsWith(".json") })
    }

    @Test fun theCacheIsBounded(): Unit = runBlocking {
        cache.mkdirs()
        repeat(260) { File(cache, "old$it.json").apply { writeText("{}"); setLastModified(1_000L * (it + 1)) } }
        val service = translator()
        val fresh = service.translate(request).lines()
        assertEquals(256, cache.list()!!.size)
        assertFalse(File(cache, "old0.json").exists())
        assertTrue(File(cache, "old259.json").exists())
        device.answer = { _, _ -> error("The new translation was dropped") }
        assertEquals(fresh, service.translate(request).lines())
    }

    @Test fun cancellationLeavesNothingBehind(): Unit = runBlocking {
        val entered = CompletableDeferred<Unit>()
        device.answer = { _, _ -> entered.complete(Unit); awaitCancellation() }
        val service = translator()
        val work = launch { service.translate(request); fail("Cancelled work returned a result") }
        withTimeout(10_000) { entered.await() }
        work.cancelAndJoin()
        assertTrue(cache.list().isNullOrEmpty())
        device.answer = { line, _ -> line }
        assertIs<MachineTranslationResult.Translated>(service.translate(request))
    }

    @Test fun wordsLeaveTheDeviceOnlyAfterConsentAndWithoutTheSong(): Unit = runBlocking {
        val service = Service()
        val translator = translator(Device { source, _ -> source != "ka" }, service.client)
        val georgianRequest = MachineTranslationRequest("Secret title", "Secret artist", "$georgian\n\n[Chorus]", "ru")
        assertEquals(false, translator.onlineAllowed!!.value)
        assertEquals(MachineTranslationResult.OnlineConsentNeeded("ka"), translator.translate(georgianRequest))
        assertTrue(service.addresses.isEmpty())
        translator.setOnlineAllowed(true)
        assertEquals(georgian.lines().map { "online:$it" } + listOf("", "[Chorus]"), translator.translate(georgianRequest).lines())
        assertEquals(URI("https://translate.test/v1/translate"), service.addresses.single())
        assertEquals(setOf("source", "target", "lines"), service.bodies.single().keys)
        assertFalse("Secret" in service.bodies.single().toString() || service.headers.any { "Secret" in it })
        // The device can do English, so it never goes out.
        translator.translate(request)
        assertEquals(1, service.addresses.size)
        translator.translate(georgianRequest)
        assertEquals(1, service.addresses.size)
        translator.setOnlineAllowed(false)
        assertEquals(MachineTranslationResult.OnlineConsentNeeded("ka"), translator.translate(georgianRequest.copy(original = "$georgian\nსხვა")))
        assertNull(translator(online = null).onlineAllowed)
    }

    @Test fun anUnclearLanguageMayBeLeftToTheService(): Unit = runBlocking {
        val service = Service()
        val translator = translator(online = service.client)
        translator.setOnlineAllowed(true)
        assertEquals(listOf("online:La la la", "online:Oh oh"), translator.translate(request.copy(original = "La la la\nOh oh")).lines())
        assertEquals(JsonNull, service.bodies.single()["source"])
    }

    @Test fun theClientSplitsLongSongsAndRefusesBadAnswers(): Unit = runBlocking {
        val service = Service()
        val lines = List(450) { "line number $it" } + "x".repeat(501) + "line number 0"
        val answers = service.client.translate(lines, "en", "ru")
        assertEquals(listOf(80, 80, 80, 80, 80, 50), service.bodies.map { it["lines"]!!.jsonArray.size })
        assertEquals("online:line number 449", answers[449])
        assertNull(answers[450])
        assertEquals("online:line number 0", answers[451])
        assertFails { Service(answer = { """{"lines":[]}""" }).client.translate(listOf("a"), "en", "ru") }
        assertFails { Service(status = 429).client.translate(listOf("a"), "en", "ru") }
        assertEquals(listOf<String?>("two lines"), Service(answer = { """{"lines":["two\nlines"]}""" }).client.translate(listOf("a"), "en", "ru"))
        for (address in listOf("http://translate.test", "https://user@translate.test")) assertFailsWith<IllegalArgumentException> { OnlineTranslator(URI(address)) }
    }

    @Test fun namesOfLanguagesFollowTheInterface() {
        val before = com.lirix.app.ui.i18n.LirixStrings.currentLanguage
        try {
            com.lirix.app.ui.i18n.LirixStrings.currentLanguage = com.lirix.app.ui.i18n.InterfaceLanguage.RU
            assertEquals("грузинский", translator().languageName("ka"))
            com.lirix.app.ui.i18n.LirixStrings.currentLanguage = com.lirix.app.ui.i18n.InterfaceLanguage.EN
            assertEquals("Georgian", translator().languageName("ka"))
        } finally { com.lirix.app.ui.i18n.LirixStrings.currentLanguage = before }
    }
}
