package com.lirix.app.translations

import com.lirix.app.translations.engine.Int8Kernel
import com.lirix.app.translations.engine.JvmInt8Kernel
import com.lirix.app.translations.engine.LanguagePackCatalog
import com.lirix.app.translations.engine.MarianStudentModel
import com.lirix.app.translations.engine.SentencePieceTokenizer
import com.lirix.app.translations.engine.SongLanguageDetector
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.zip.GZIPInputStream
import kotlin.test.*

/** Expected values come from the SentencePiece library and a NumPy implementation (scripts/generate_translation_fixtures.py). */
class TranslationEngineTest {
    @Serializable private class Text(val text: String, val tokens: List<Int>, val decoded: String)
    @Serializable private class Case(val source: List<Int>, val end: Int, val target: List<Int>?)
    @Serializable private class Expected(val texts: List<Text>, val translations: List<Case>)

    private val expected = Json.decodeFromString<Expected>(resource("expected.json").toString(Charsets.UTF_8))

    @Test fun tokensAndTextMatchTheSentencePieceLibrary() {
        val tokenizer = SentencePieceTokenizer(unzipped("tiny.spm.gz"))
        assertEquals(20, expected.texts.size)
        for (case in expected.texts) {
            assertEquals(case.tokens, tokenizer.encode(case.text).toList(), "Tokens of «${case.text}»")
            assertEquals(case.decoded, tokenizer.decode(case.tokens.toIntArray()), "Text of «${case.text}»")
        }
    }

    @Test fun answersMatchAnIndependentImplementationWithEveryKernel() {
        // A kernel in the platform's own order of work must not change anything.
        val reversed = object : Int8Kernel {
            override fun multiply(a: ByteArray, aRows: Int, b: ByteArray, bFrom: Int, bRows: Int, columns: Int, out: IntArray) {
                for (j in bRows - 1 downTo 0) for (i in 0 until aRows) out[i * bRows + j] = (0 until columns).sumOf { a[i * columns + it] * b[bFrom + j * columns + it] }
            }
        }
        for (kernel in listOf(JvmInt8Kernel, reversed)) {
            val model = MarianStudentModel(unzipped("tiny.model.gz"), kernel)
            for (case in expected.translations) {
                assertEquals(case.target, model.translate(case.source.toIntArray(), endOfSource = 0, endOfTarget = case.end)?.toList(), "Source ${case.source}")
            }
        }
        assertTrue(expected.translations.any { it.target == null } && expected.translations.count { it.target.orEmpty().toSet().size > 1 } >= 2)
    }

    @Test fun damagedFilesAreRefused() {
        val model = unzipped("tiny.model.gz")
        assertFails { MarianStudentModel(ByteArray(0)) }
        assertFails { MarianStudentModel(model.copyOf(model.size / 2)) }
        assertFails { MarianStudentModel(model.copyOf().also { it[0] = 2 }) }
        assertFails { SentencePieceTokenizer(ByteArray(40) { 7 }) }
    }

    @Test fun workStopsAtTheCheckpoint() {
        class Stop : RuntimeException()
        val model = MarianStudentModel(unzipped("tiny.model.gz"))
        var steps = 0
        assertFailsWith<Stop> { model.translate(intArrayOf(5, 6), 0, 0) { if (++steps == 4) throw Stop() } }
        assertEquals(4, steps)
    }

    @Test fun everyOfferedLanguageHasPacksBothWaysAndAPivotThroughEnglish() {
        val catalog = LanguagePackCatalog.load()
        assertEquals(TranslationLanguages.labels.keys, catalog.targets)
        for (source in TranslationLanguages.labels.keys) for (target in TranslationLanguages.labels.keys) {
            val route = catalog.route(source, target)
            when {
                source == target -> assertNull(route)
                source == "en" || target == "en" -> assertEquals(1, assertNotNull(route, "$source-$target").size)
                else -> assertEquals(2, assertNotNull(route, "$source-$target").size)
            }
        }
        assertEquals(listOf("ja-en", "en-ru"), catalog.route("ja", "ru")!!.map { it.pair })
        assertEquals(listOf("zh-Hans-en", "en-zh-Hant"), catalog.route("zh", "zh-Hant")!!.map { it.pair })
        assertNull(catalog.route("ka", "ru"))
        val address = catalog.address(catalog.route("en", "ru")!!.single().files.first())
        assertEquals("https", address.scheme)
        assertEquals("firefox-settings-attachments.cdn.mozilla.net", address.host)
    }

    @Test fun cataloguesFromElsewhereAreRefused() {
        fun catalog(base: String = "https://firefox-settings-attachments.cdn.mozilla.net/", path: String = "a/b.zst", hash: String = "a".repeat(64)) =
            """{"base":"$base","packs":{"en-ru":{"version":"1.0","files":[
                {"name":"model","path":"$path","bytes":1,"sha256":"$hash","unpackedBytes":1,"unpackedSha256":"$hash"},
                {"name":"vocab","path":"$path","bytes":1,"sha256":"$hash","unpackedBytes":1,"unpackedSha256":"$hash"}]}}}"""
        LanguagePackCatalog(catalog())
        for (bad in listOf(catalog(base = "http://firefox-settings-attachments.cdn.mozilla.net/"), catalog(base = "https://example.test/"),
            catalog(path = "../b.zst"), catalog(path = "//example.test/b.zst".replace("//", "https://")), catalog(hash = "short"))) assertFails { LanguagePackCatalog(bad) }
    }

    companion object {
        val detector by lazy { SongLanguageDetector.load() }
        fun resource(name: String): ByteArray = TranslationEngineTest::class.java.getResourceAsStream("/translation/$name")!!.use { it.readBytes() }
        fun unzipped(name: String): ByteArray = GZIPInputStream(resource(name).inputStream()).use { it.readBytes() }
    }
}
