package com.lirix.app.translations.engine

import com.lirix.app.translations.OnDeviceTranslator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.concurrent.atomic.AtomicInteger

/** Translation on the device with downloaded language packs. A model is in memory only while it works. */
class LanguagePackTranslator(
    catalog: Lazy<LanguagePackCatalog>,
    private val store: LanguagePackStore,
    private val unmetered: () -> Boolean,
    kernel: Lazy<Int8Kernel> = lazyOf(JvmInt8Kernel),
    private val workers: Int = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
) : OnDeviceTranslator {
    private val catalog by catalog
    private val kernel by kernel

    private class LoadedPack(val source: SentencePieceTokenizer, val target: SentencePieceTokenizer, val model: MarianStudentModel) {
        /** Null when the model is lost on this text; the reader then sees the original words. */
        fun translate(text: String, checkpoint: () -> Unit): String? {
            val tokens = source.encode(text)
            if (tokens.isEmpty() || tokens.size > LONGEST) return null
            return model.translate(tokens, source.endId, target.endId, checkpoint)?.let(target::decode)?.trim()?.ifEmpty { null }
        }
    }

    override val downloadProgress = store.progress

    override fun version(source: String, target: String): String? =
        catalog.route(source, target)?.joinToString("+", prefix = "$ENGINE:") { it.id }

    override suspend fun missingBytes(source: String, target: String): Long =
        route(source, target).filterNot(store::installed).sumOf { it.bytes }

    override suspend fun download(source: String, target: String, allowMetered: Boolean) =
        store.install(route(source, target)) { allowMetered || unmetered() }

    override fun downloading(source: String, target: String) = store.downloading(route(source, target))
    override fun stopDownload() = store.stop()

    override suspend fun translate(lines: List<String>, source: String, target: String): List<String?> {
        var current: List<String?> = lines.map(::readable)
        for (pack in route(source, target)) {
            currentCoroutineContext().ensureActive()
            val loaded = load(pack)
            val work = current.filterNotNull().distinct()
            val done = work.zip(inParallel(work) { line, checkpoint -> translateLine(loaded, line, checkpoint) }).toMap()
            current = current.map { line -> line?.let(done::get) }
        }
        return current
    }

    override suspend fun storedBytes() = store.size()
    override suspend fun clear() = store.clear()

    private fun route(source: String, target: String) = catalog.route(source, target) ?: error("No language pack for this pair")

    private fun load(pack: LanguagePack): LoadedPack {
        val shared = pack.files.any { it.name == "vocab" }
        val source = SentencePieceTokenizer(store.read(pack, if (shared) "vocab" else "source"))
        val target = if (shared) source else SentencePieceTokenizer(store.read(pack, "target"))
        return LoadedPack(source, target, MarianStudentModel(store.read(pack, "model"), kernel))
    }

    /** Capitals throughout are rare in the training texts and come out as nonsense. */
    private fun readable(line: String): String {
        val text = line.trim()
        val letters = text.count(Char::isLetter)
        return if (letters >= 4 && text.count(Char::isUpperCase) == letters) text.lowercase().replaceFirstChar(Char::titlecase) else text
    }

    /** Whole verses on one line are translated sentence by sentence. */
    private fun translateLine(pack: LoadedPack, line: String, checkpoint: () -> Unit): String? {
        if (line.length <= LONG_LINE) return pack.translate(line, checkpoint)
        val parts = line.split(SENTENCE_END).filter { it.isNotBlank() }.map { pack.translate(it.trim(), checkpoint) ?: return null }
        return parts.joinToString(" ").ifEmpty { null }
    }

    private suspend fun inParallel(items: List<String>, action: (String, () -> Unit) -> String?): List<String?> = coroutineScope {
        val next = AtomicInteger()
        val results = arrayOfNulls<String>(items.size)
        List(minOf(workers, items.size)) {
            async(Dispatchers.Default) {
                val context = currentCoroutineContext()
                while (true) {
                    val index = next.getAndIncrement()
                    if (index >= items.size) break
                    results[index] = action(items[index]) { context.ensureActive() }
                }
            }
        }.awaitAll()
        results.asList()
    }

    private companion object {
        const val ENGINE = "packs-v1"
        const val LONGEST = 480
        const val LONG_LINE = 200
        val SENTENCE_END = Regex("(?<=[.!?…;])\\s+|(?<=[。！？])")
    }
}
