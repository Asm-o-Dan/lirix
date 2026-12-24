package com.lirix.app.translations

import android.content.Context
import androidx.compose.runtime.Composable
import com.github.luben.zstd.ZstdInputStream
import com.lirix.app.translations.engine.LanguagePackCatalog
import com.lirix.app.translations.engine.LanguagePackStore
import com.lirix.app.translations.engine.LanguagePackTranslator
import java.io.File
import kotlin.concurrent.thread

internal object TranslationRuntime {
    private var shared: MachineTranslationFallback? = null

    /** One per process: the karaoke and the text tab share its work and its cache. */
    @Synchronized fun get(context: Context): MachineTranslationFallback = shared ?: create(context.applicationContext).also { shared = it }

    private fun create(context: Context): MachineTranslationFallback {
        thread(name = "old-translation-models") {
            // Models of the engine used before version 2: hundreds of megabytes nothing reads any more.
            File(context.noBackupFilesDir, "translation-models").deleteRecursively()
            File(context.cacheDir, "machine-translations-v1").deleteRecursively()
        }
        // Created with the player screen, so everything heavy waits for the first song to translate.
        val catalog = lazy { LanguagePackCatalog.load() }
        val unmetered = { isNetworkUnmetered(context) }
        val store = LanguagePackStore(File(context.noBackupFilesDir, "language-packs"), { catalog.value.address(it) }, ::ZstdInputStream)
        return AutoTranslator(LanguagePackTranslator(catalog, store, unmetered, lazy { NativeInt8Kernel.orKotlin() }), OnlineTranslator.SERVICE?.let(::OnlineTranslator),
            AndroidTranslationSettings(context), translationCache(context), unmetered)
    }

    @Composable fun Attribution(@Suppress("UNUSED_PARAMETER") document: SongTranslation) = Unit
}
