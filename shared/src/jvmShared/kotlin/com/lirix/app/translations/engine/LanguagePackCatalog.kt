package com.lirix.app.translations.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI

/** One file of a pack: pinned as it is served (zstd) and as it is stored. */
@Serializable
data class LanguagePackFile(
    val name: String, val path: String, val bytes: Long, val sha256: String,
    val unpackedBytes: Long, val unpackedSha256: String
)

data class LanguagePack(val pair: String, val version: String, val files: List<LanguagePackFile>) {
    /** Changes with the content, so an updated catalogue never reads an older model. */
    val id: String get() = "$pair-$version-${files.first { it.name == "model" }.unpackedSha256.take(12)}"
    val bytes: Long get() = files.sumOf { it.bytes }
    val unpackedBytes: Long get() = files.sumOf { it.unpackedBytes }
}

/** Firefox Translations models pinned by `scripts/generate_language_packs.py`; each has English on one side. */
class LanguagePackCatalog(json: String) {
    @Serializable private class Entry(val version: String, val files: List<LanguagePackFile>)
    @Serializable private class Document(val base: String, val packs: Map<String, Entry>)

    private val base: String
    private val packs: Map<String, LanguagePack>

    init {
        val document = Json.decodeFromString<Document>(json)
        base = document.base
        packs = document.packs.mapValues { (pair, entry) -> LanguagePack(pair, entry.version, entry.files) }
        require(URI(base).let { it.scheme == "https" && it.host == HOST && it.path.endsWith("/") }) { "Unexpected pack server" }
        packs.values.forEach { pack ->
            require(pack.pair.matches(Regex("[A-Za-z-]{5,16}")) && pack.version.matches(Regex("[0-9.]{1,12}"))) { "Unexpected pack name" }
            require(pack.files.map { it.name }.sorted() in listOf(listOf("model", "vocab"), listOf("model", "source", "target"))) { "Unexpected pack files" }
            pack.files.forEach { file ->
                require(file.path.matches(Regex("[A-Za-z0-9/_-]+\\.zst")) && file.bytes in 1..MAX_BYTES && file.unpackedBytes in 1..MAX_BYTES &&
                    file.sha256.matches(SHA256) && file.unpackedSha256.matches(SHA256)) { "Unexpected pack file" }
            }
        }
    }

    fun address(file: LanguagePackFile): URI = URI(base + file.path)

    /** Packs to apply one after another, through English when there is no direct one. Null: not available. */
    fun route(source: String, target: String): List<LanguagePack>? {
        val from = packCode(source)
        val to = packCode(target)
        if (from == to) return null
        packs["$from-$to"]?.let { return listOf(it) }
        return listOf(packs["$from-en"] ?: return null, packs["en-$to"] ?: return null)
    }

    val targets: Set<String> get() = packs.keys.filter { it.startsWith("en-") }.map { appCode(it.removePrefix("en-")) }.toSet() + "en"

    companion object {
        private const val HOST = "firefox-settings-attachments.cdn.mozilla.net"
        private const val MAX_BYTES = 120_000_000L
        private val SHA256 = Regex("[0-9a-f]{64}")
        private fun packCode(language: String) = if (language == "zh") "zh-Hans" else language
        private fun appCode(code: String) = if (code == "zh-Hans") "zh" else code

        fun load(): LanguagePackCatalog {
            val json = checkNotNull(LanguagePackCatalog::class.java.getResourceAsStream("/translation/language_packs.json")) { "Pack catalogue is missing" }
            return LanguagePackCatalog(json.use { it.readBytes().toString(Charsets.UTF_8) })
        }
    }
}
