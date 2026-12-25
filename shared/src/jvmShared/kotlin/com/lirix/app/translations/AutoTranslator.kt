package com.lirix.app.translations

import com.lirix.app.translations.engine.NotEnoughSpaceException
import com.lirix.app.translations.engine.SongLanguage
import com.lirix.app.translations.engine.SongLanguageDetector
import com.lirix.app.ui.i18n.InterfaceLanguage
import com.lirix.app.ui.i18n.LirixStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale

/** An engine that works without sending the words anywhere. */
interface OnDeviceTranslator {
    val downloadProgress: StateFlow<MachineDownloadProgress?>?
    /** Identifies the engine and its models in the cache; null when it cannot translate this pair. */
    fun version(source: String, target: String): String?
    suspend fun missingBytes(source: String, target: String): Long
    /** Without [allowMetered] it stops when the network becomes a metered one. */
    suspend fun download(source: String, target: String, allowMetered: Boolean)
    /** A download may go on after the song it was started for. */
    fun downloading(source: String, target: String): Boolean = false
    fun stopDownload() = Unit
    /** One result per non-blank line; null where the engine has no answer. */
    suspend fun translate(lines: List<String>, source: String, target: String): List<String?>
    suspend fun storedBytes(): Long
    suspend fun clear()
}

/** Small device-only settings; never part of a backup. */
interface TranslationSettings {
    fun read(name: String): String?
    fun write(name: String, value: String?)
}

/**
 * Translates a song without questions about engines: finds its language, takes the cached result, the
 * engine on the device or, with permission, the online service. Results live in their own disposable
 * cache and never reach the translations made by people.
 */
class AutoTranslator(
    private val onDevice: OnDeviceTranslator,
    private val online: OnlineTranslator?,
    private val settings: TranslationSettings,
    private val cache: File,
    private val unmetered: () -> Boolean,
    private val onDeviceName: String = "Lirix",
    override val notice: MachineTranslationNotice? = null,
    detector: () -> SongLanguageDetector = SongLanguageDetector::load
) : MachineTranslationFallback {
    @Serializable private class Stored(val version: String, val source: String?, val target: String, val original: List<String>, val translated: List<String>)

    private val detector by lazy(detector)
    private val gate = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    private val mutableEnabled = MutableStateFlow(settings.read(ENABLED) != "false")
    override val enabled = mutableEnabled.asStateFlow()
    override fun setEnabled(value: Boolean) {
        settings.write(ENABLED, value.toString())
        mutableEnabled.value = value
        if (!value) onDevice.stopDownload()
    }

    private val mutableOnline = MutableStateFlow(settings.read(ONLINE) == "true")
    override val onlineAllowed: StateFlow<Boolean>? = mutableOnline.asStateFlow().takeIf { online != null }
    override fun setOnlineAllowed(value: Boolean) { settings.write(ONLINE, value.toString()); mutableOnline.value = value }

    private val mutableSources = MutableStateFlow(
        runCatching { json.decodeFromString<Map<String, String>>(settings.read(SOURCES)!!) }.getOrDefault(emptyMap()))
    override val sourceLanguages = mutableSources.asStateFlow()
    override fun setSourceLanguage(trackKey: String, language: String?) {
        require(language == null || language in TranslationLanguages.labels)
        val changed = LinkedHashMap(mutableSources.value).apply {
            remove(trackKey)
            if (language != null) put(trackKey, language)
            while (size > MAX_SOURCES) remove(keys.first())
        }
        settings.write(SOURCES, json.encodeToString<Map<String, String>>(changed))
        mutableSources.value = changed
    }

    override fun languageName(language: String): String {
        val reader = if (LirixStrings.currentLanguage == InterfaceLanguage.RU) Locale.forLanguageTag("ru") else Locale.ENGLISH
        return Locale.forLanguageTag(language).getDisplayName(reader).ifBlank { language }
    }

    override val downloadProgress = onDevice.downloadProgress

    override suspend fun translate(request: MachineTranslationRequest, allowDownload: Boolean): MachineTranslationResult {
        check(enabled.value)
        require(request.title.isNotBlank() && request.targetLanguage in TranslationLanguages.labels)
        require(request.original.isNotBlank() && request.original.length <= 50_000)
        val lines = request.original.lines()
        require(lines.size <= 1_000)
        return gate.withLock { withContext(Dispatchers.IO) { withTimeout(LONGEST_WORK_MS) {
            val language = request.sourceLanguage?.let { detector.assume(lines, it) } ?: detector.detect(lines, request.targetLanguage)
            if (language?.source == request.targetLanguage) MachineTranslationResult.SameLanguage
            else try { route(request, lines, language, allowDownload) }
            catch (_: NotEnoughSpaceException) { MachineTranslationResult.NoSpace }
            catch (_: IOException) { MachineTranslationResult.NoConnection }
            // A model takes tens of megabytes: on a full heap the song stays as it is, the app goes on.
            catch (e: OutOfMemoryError) { throw IllegalStateException("Not enough memory for the translation", e) }
        } } }
    }

    private suspend fun route(request: MachineTranslationRequest, lines: List<String>, language: SongLanguage?, allowDownload: Boolean): MachineTranslationResult {
        val target = request.targetLanguage
        val source = language?.source
        val deviceVersion = source?.let { onDevice.version(it, target) }
        fun done(translated: List<String>, engine: String) = MachineTranslationResult.Translated(
            SongTranslation("", request.title, request.artist, "", "", lines.zip(translated, ::TranslationBlock), target, engine), source)

        if (deviceVersion != null) read(deviceVersion, source, target, lines)?.let { return done(it, onDeviceName) }
        if (online != null) read(online.version, source, target, lines)?.let { return done(it, "Lirix") }

        if (deviceVersion != null) {
            val missing = onDevice.missingBytes(source, target)
            if (missing > 0) {
                if (!allowDownload && !unmetered() && !onDevice.downloading(source, target)) return MachineTranslationResult.DownloadNeeded(source, missing)
                try { onDevice.download(source, target, allowDownload) }
                catch (e: IOException) {
                    // Wi-Fi gave way to a mobile network: the reader decides again.
                    if (e is NotEnoughSpaceException || allowDownload || unmetered()) throw e
                    return MachineTranslationResult.DownloadNeeded(source, missing)
                }
            }
            val translated = translateGroups(lines, language, target) { group, from -> onDevice.translate(group, from, target) }
            remember(Stored(deviceVersion, source, target, lines, translated))
            return done(translated, onDeviceName)
        }
        if (online == null) return if (source == null) MachineTranslationResult.UnknownLanguage else MachineTranslationResult.Unsupported(source)
        if (!mutableOnline.value) return MachineTranslationResult.OnlineConsentNeeded(source)
        val permission = { if (!mutableOnline.value) throw ConsentWithdrawn() }
        val translated = try {
            if (language != null) translateGroups(lines, language, target) { group, from -> online.translate(group, from, target, permission) }
            else lines.indices.filter { lines[it].any(Char::isLetter) }.let { spoken -> merge(lines, spoken, online.translate(spoken.map(lines::get), null, target, permission)) }
        } catch (_: ConsentWithdrawn) { return MachineTranslationResult.OnlineConsentNeeded(source) }
        remember(Stored(online.version, source, target, lines, translated))
        return done(translated, "Lirix")
    }

    /** Lines of one language go together; the ones already in the target language stay. */
    private suspend fun translateGroups(lines: List<String>, language: SongLanguage, target: String, translate: suspend (List<String>, String) -> List<String?>): List<String> {
        var result = lines
        var asked = 0
        var answered = 0
        for ((from, group) in lines.indices.groupBy { language.lines[it] }) {
            if (from == null || from == target) continue
            currentCoroutineContext().ensureActive()
            val answers = translate(group.map(lines::get), from)
            asked += answers.size
            answered += answers.count { it != null }
            result = merge(result, group, answers)
        }
        check(answered * 2 >= asked) { "Most lines could not be translated" }
        return result
    }

    private fun merge(lines: List<String>, positions: List<Int>, answers: List<String?>): List<String> {
        check(positions.size == answers.size) { "Translation does not match the lines" }
        return lines.toMutableList().apply { positions.forEachIndexed { index, position -> answers[index]?.takeIf(String::isNotBlank)?.let { set(position, it) } } }
    }

    override suspend fun storedBytes(): Long = onDevice.storedBytes()
    override suspend fun clearStorage() {
        onDevice.stopDownload()
        gate.withLock { onDevice.clear() }
    }

    private fun fileFor(version: String, source: String?, target: String, original: List<String>): File {
        val key = (listOf(version, source.orEmpty(), target) + original).joinToString("\n")
        val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }
        return File(cache, "$hash.json")
    }

    private fun read(version: String, source: String?, target: String, original: List<String>): List<String>? {
        val file = fileFor(version, source, target, original)
        if (!file.isFile || file.length() > 2_000_000) return null
        return runCatching {
            val stored = json.decodeFromString<Stored>(file.readText())
            stored.translated.takeIf {
                stored.version == version && stored.source == source && stored.target == target && stored.original == original && it.size == original.size
            }
        }.getOrNull()
    }

    /** A full disk must not cost the reader a finished translation. */
    private fun remember(stored: Stored) { try { write(stored) } catch (_: IOException) { } }

    private fun write(stored: Stored) {
        if (!cache.isDirectory && !cache.mkdirs()) throw IOException("No folder for translations")
        val file = fileFor(stored.version, stored.source, stored.target, stored.original)
        val draft = File(cache, "${file.name}.tmp")
        try {
            draft.writeText(json.encodeToString(stored))
            java.nio.file.Files.move(draft.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } finally { draft.delete() }
        val files = cache.listFiles { entry -> entry.name.endsWith(".json") }.orEmpty().sortedByDescending { it.lastModified() }
        var total = 0L
        files.forEachIndexed { index, entry ->
            total += entry.length()
            if (index >= MAX_FILES || total > MAX_CACHE_BYTES) entry.delete()
        }
    }

    private class ConsentWithdrawn : Exception()

    private companion object {
        const val ENABLED = "machine_enabled"
        const val ONLINE = "online_allowed"
        const val SOURCES = "source_languages"
        const val LONGEST_WORK_MS = 15 * 60_000L
        const val MAX_SOURCES = 300
        const val MAX_FILES = 256
        const val MAX_CACHE_BYTES = 20 * 1024 * 1024L
    }
}
