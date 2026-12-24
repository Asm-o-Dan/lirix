package com.lirix.app.desktop.translations

import com.github.luben.zstd.ZstdInputStream
import com.lirix.app.translations.AutoTranslator
import com.lirix.app.translations.MachineTranslationFallback
import com.lirix.app.translations.OnlineTranslator
import com.lirix.app.translations.TranslationSettings
import com.lirix.app.translations.engine.LanguagePackCatalog
import com.lirix.app.translations.engine.LanguagePackStore
import com.lirix.app.translations.engine.LanguagePackTranslator
import java.io.File
import java.util.Properties

/** Choices of the automatic translation on this computer. */
internal class FileTranslationSettings(private val file: File) : TranslationSettings {
    private val values = Properties().apply { if (file.isFile) runCatching { file.reader().use(::load) } }

    @Synchronized override fun read(name: String): String? = values.getProperty(name)

    @Synchronized override fun write(name: String, value: String?) {
        if (value == null) values.remove(name) else values.setProperty(name, value)
        file.parentFile.mkdirs()
        file.writer().use { values.store(it, null) }
    }
}

internal object DesktopTranslationRuntime {
    fun create(root: File = defaultRoot()): MachineTranslationFallback {
        val catalog = lazy { LanguagePackCatalog.load() }
        val store = LanguagePackStore(File(root, "language-packs"), { catalog.value.address(it) }, ::ZstdInputStream)
        // Windows does not tell a desktop program about metered networks; a pack takes 12 to 34 MB.
        val unmetered = { true }
        return AutoTranslator(LanguagePackTranslator(catalog, store, unmetered), OnlineTranslator.SERVICE?.let(::OnlineTranslator),
            FileTranslationSettings(File(root, "translation.properties")), File(root, "cache${File.separator}machine-translations"), unmetered)
    }

    private fun defaultRoot(): File {
        val base = System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + File.separator + ".lirix")
        return File(base, "Lirix")
    }
}
